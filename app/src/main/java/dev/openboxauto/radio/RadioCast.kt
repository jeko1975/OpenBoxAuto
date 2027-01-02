package dev.openboxauto.radio

import android.content.Context
import android.media.AudioAttributes
import android.media.VolumeProvider
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import dev.openboxauto.Diag
import dev.openboxauto.OpenBoxApp
import org.json.JSONObject
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * La radio su una cassa o un televisore della stessa rete: il telefono gli dice che cosa suonare e lui si collega da solo alla
 * stazione. Chromecast qui ([CastWire]), Sonos e DLNA in [RadioDlna]. [Radio] resta quella che comanda. Thread principale, tranne la rete.
 */
internal object RadioCast {
    data class Device(val id: String, val name: String, val model: String, val host: String, val port: Int, val dlna: DlnaWire.Found? = null)

    private const val STEPS = 20
    private const val QUIET_MS = 20_000
    private val main = Handler(Looper.getMainLooper())
    private val app: Context get() = OpenBoxApp.instance
    private var line: Line? = null

    /** Dove si trasmette; null = suona il telefono. */
    val device: Device? get() = line?.device
    val on: Boolean get() = line != null

    fun open(d: Device) {
        if (d.id == device?.id) return
        line?.close(true)
        Diag.log("Trasmetto: ${d.name} (${d.model})")
        line = d.dlna?.let { RadioDlna.Line(d, it) } ?: CastLine(d)
        Radio.moved()
    }

    /** Torna a suonare il telefono, se suonava. */
    fun leave() { if (drop()) Radio.moved() }

    /** Chiude senza far partire niente; false se non si trasmetteva. */
    fun drop(): Boolean {
        val l = line ?: return false
        line = null
        l.close(true)
        Radio.volumeHere()
        return true
    }

    fun load(s: Station) { line?.play(s) }
    fun pause() { line?.pause() }

    /** Il volume del dispositivo coi tasti del telefono. */
    private fun remote(level: Double) = object : VolumeProvider(VOLUME_CONTROL_ABSOLUTE, STEPS, (level * STEPS).roundToInt().coerceIn(0, STEPS)) {
        override fun onSetVolumeTo(v: Int) { currentVolume = v.coerceIn(0, STEPS); line?.volume(currentVolume.toDouble() / STEPS) }
        override fun onAdjustVolume(by: Int) { if (by != 0) onSetVolumeTo(currentVolume + by) }
    }
    val here: AudioAttributes get() = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()

    /** Un collegamento, di un tipo o dell'altro. Le risposte arrivano da qualunque thread; valgono finche' e' quello aperto. */
    abstract class Line(val device: Device) {
        private val wake = app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OpenBoxAuto:radio").apply { setReferenceCounted(false); acquire(12 * 3_600_000L) }
        private var provider: VolumeProvider? = null
        @Volatile protected var closed = false
            private set

        abstract fun play(s: Station)
        abstract fun pause()
        abstract fun volume(v: Double)
        /** [end]: ferma anche il dispositivo, se no continuerebbe a suonare. */
        protected abstract fun shut(end: Boolean)

        fun close(end: Boolean) {
            if (closed) return
            closed = true
            shut(end)
            if (wake.isHeld) wake.release()
        }

        protected fun say(n: CastWire.Now) { main.post { if (line === this) Radio.cast(n) } }

        protected fun level(v: Double) { main.post {
            val n = (v * STEPS).roundToInt()
            val p = provider
            if (line === this) { if (p == null) remote(v).let { provider = it; Radio.volumeThere(it) } else if (p.currentVolume != n) p.currentVolume = n }
        } }

        protected fun lost(why: String) { main.post {
            if (closed) return@post
            Diag.log("Trasmetto: perso ($why)")
            close(false)
            if (line !== this) return@post
            line = null
            Radio.volumeHere()
            Radio.castLost()
        } }
    }

    /** Un Chromecast. Cade se il Chromecast tace per [QUIET_MS]: allora suona ancora da solo, ma non lo si comanda piu'. */
    private class CastLine(device: Device) : Line(device) {
        private val out = Executors.newSingleThreadScheduledExecutor()
        @Volatile private var socket: Socket? = null
        // Solo sul thread di chi legge o, per i comandi, su [out].
        private var requests = 0
        @Volatile private var transport = ""
        @Volatile private var session = ""
        @Volatile private var media = 0
        @Volatile private var loading = 0
        @Volatile private var wanted: Station? = null

        init { thread(name = "chromecast") { run() } }

        private fun run() {
            val why = runCatching {
                val raw = Socket()
                socket = raw
                raw.connect(InetSocketAddress(device.host, device.port), 6_000)
                val trust = object : X509TrustManager {
                    override fun checkServerTrusted(chain: Array<out X509Certificate>?, type: String?) = CastWire.trust(chain)
                    override fun checkClientTrusted(chain: Array<out X509Certificate>?, type: String?) = throw java.security.cert.CertificateException("qui non ci sono clienti")
                    override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
                }
                val s = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }.socketFactory.createSocket(raw, device.host, device.port, true)
                socket = s
                s.soTimeout = QUIET_MS
                s.tcpNoDelay = true
                send(CastWire.IT, CastWire.CONNECTION, JSONObject().put("type", "CONNECT"))
                ask(CastWire.IT, CastWire.RECEIVER, "LAUNCH") { put("appId", CastWire.PLAYER) }
                out.scheduleWithFixedDelay({ write(CastWire.IT, CastWire.HEARTBEAT, JSONObject().put("type", "PING")) }, 5, 5, TimeUnit.SECONDS)
                val i = DataInputStream(s.getInputStream())
                while (!closed) {
                    val n = i.readInt()
                    if (n !in 1..CastWire.MOST) error("lunghezza $n")
                    val b = ByteArray(n).also(i::readFully)
                    CastWire.read(b)?.let(::heard)
                }
            }.exceptionOrNull()
            if (!closed) lost(if (why is SocketTimeoutException) "tace" else why?.let { "${it.javaClass.simpleName} ${it.message?.take(80)}" } ?: "fine")
        }

        private fun heard(m: CastWire.Message) {
            val j = runCatching { JSONObject(m.text) }.getOrNull() ?: return
            when (j.optString("type")) {
                "PING" -> send(m.from, CastWire.HEARTBEAT, JSONObject().put("type", "PONG"))
                "CLOSE" -> if (m.from == transport || m.from == CastWire.IT) lost("chiuso di la'")
                "LAUNCH_ERROR" -> lost("non si apre il lettore")
                "RECEIVER_STATUS" -> receiver(j.optJSONObject("status") ?: return)
                "MEDIA_STATUS" -> {
                    val s = j.optJSONArray("status")?.optJSONObject(0) ?: return
                    // La risposta al caricamento dice quale: quelle di prima non contano piu'.
                    if (j.optInt("requestId") == loading && loading != 0) { media = s.optInt("mediaSessionId"); loading = 0 }
                    if (loading == 0 && s.optInt("mediaSessionId") == media) CastWire.now(s)?.let(::say)
                }
                "LOAD_FAILED", "LOAD_CANCELLED", "INVALID_REQUEST", "INVALID_PLAYER_STATE" -> if (j.optInt("requestId") == loading && loading != 0) { loading = 0; say(CastWire.Now.FAILED) }
            }
        }

        private fun receiver(status: JSONObject) {
            status.optJSONObject("volume")?.let { v -> level(v.optDouble("level", 1.0)) }
            val apps = status.optJSONArray("applications")
            val mine = (0 until (apps?.length() ?: 0)).map { apps!!.getJSONObject(it) }.firstOrNull { it.optString("appId") == CastWire.PLAYER }
            val to = mine?.optString("transportId").orEmpty()
            if (to.isEmpty()) { if (transport.isNotEmpty()) lost("un'altra app"); return }
            if (to == transport) return
            transport = to
            session = mine!!.optString("sessionId")
            send(to, CastWire.CONNECTION, JSONObject().put("type", "CONNECT"))
            wanted?.let(::play)
        }

        override fun play(s: Station) {
            wanted = s
            if (transport.isEmpty()) return // appena il lettore e' aperto
            out.execute { loading = ++requests; media = 0; write(transport, CastWire.MEDIA, CastWire.load(s, loading, session)) }
        }

        override fun pause() {
            wanted = null
            if (media != 0) ask(transport, CastWire.MEDIA, "STOP") { put("mediaSessionId", media) }
        }

        override fun volume(v: Double) = ask(CastWire.IT, CastWire.RECEIVER, "SET_VOLUME") { put("volume", JSONObject().put("level", v)) }

        override fun shut(end: Boolean) {
            if (end && session.isNotEmpty()) ask(CastWire.IT, CastWire.RECEIVER, "STOP") { put("sessionId", session) }
            out.execute { runCatching { socket?.close() } }
            out.shutdown()
        }

        private fun ask(to: String, space: String, type: String, more: JSONObject.() -> Unit) { out.execute { write(to, space, JSONObject().put("type", type).put("requestId", ++requests).apply(more)) } }
        private fun send(to: String, space: String, j: JSONObject) { out.execute { write(to, space, j) } }
        private fun write(to: String, space: String, j: Any) {
            runCatching { socket?.getOutputStream()?.run { write(CastWire.write(CastWire.Message(CastWire.ME, to, space, j.toString()))); flush() } }
        }
    }

    // ---- ricerca ----

    private const val TYPE = "_googlecast._tcp."
    private val nsd get() = app.getSystemService(NsdManager::class.java)
    @Volatile private var search: NsdManager.DiscoveryListener? = null
    private val waiting = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    /** Cerca nella rete di casa finche' non si dice [quiet]; [found] riceve ogni volta tutti quelli trovati. */
    fun look(found: (List<Device>) -> Unit) {
        quiet()
        val all = LinkedHashMap<String, Device>()
        var others = emptyList<Device>()
        fun tell() = found((all.values + others).sortedBy { it.name.lowercase() })
        val me = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String?) {}
            override fun onDiscoveryStopped(t: String?) {}
            override fun onStartDiscoveryFailed(t: String?, e: Int) { Diag.log("Chromecast: ricerca non partita ($e)") }
            override fun onStopDiscoveryFailed(t: String?, e: Int) {}
            override fun onServiceLost(s: NsdServiceInfo) { main.post { if (search === this && all.remove(s.serviceName) != null) tell() } }
            override fun onServiceFound(s: NsdServiceInfo) { main.post { if (search === this) { waiting += s; next() } } }

            /** Android ne risolve uno alla volta. */
            fun next() {
                if (resolving) return
                val s = waiting.removeFirstOrNull() ?: return
                resolving = true
                val done = { r: NsdServiceInfo? ->
                    main.post {
                        resolving = false
                        if (search === this) {
                            if (r != null) device(r)?.let { all[s.serviceName] = it; tell() }
                            next()
                        }
                    }
                }
                @Suppress("DEPRECATION")
                runCatching { nsd.resolveService(s, object : NsdManager.ResolveListener {
                    override fun onServiceResolved(r: NsdServiceInfo) { done(r) }
                    override fun onResolveFailed(r: NsdServiceInfo?, e: Int) { done(null) }
                }) }.onFailure { done(null) }
            }
        }
        search = me
        waiting.clear()
        RadioDlna.look({ search === me }) { l -> main.post { if (search === me) { others = l.map { Device(it.id, it.name, it.model, it.host, 0, it) }; tell() } } }
        runCatching { nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, me) }.onFailure { Diag.error("ricerca dei Chromecast", it) }
    }

    fun quiet() {
        search?.let { s -> runCatching { nsd.stopServiceDiscovery(s) } }
        search = null
    }

    private fun device(r: NsdServiceInfo): Device? {
        fun text(k: String) = r.attributes[k]?.let { String(it) }.orEmpty()
        @Suppress("DEPRECATION") val host = r.host?.hostAddress ?: return null
        return Device(text("id").ifEmpty { r.serviceName }, text("fn").ifEmpty { r.serviceName }, text("md"), host, r.port)
    }
}
