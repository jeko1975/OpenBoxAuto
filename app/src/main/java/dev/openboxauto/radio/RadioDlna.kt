package dev.openboxauto.radio

import dev.openboxauto.Diag
import java.io.IOException
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/** Casse Sonos e lettori DLNA nella rete di casa: la ricerca e il collegamento ([DlnaWire]). Non avvisano: si chiede ogni due secondi. */
internal object RadioDlna {
    private const val MOST = 500_000
    private const val EVERY_MS = 2_000L
    /** Domande di fila senza risposta: non c'e' piu'. */
    private const val LOST = 4
    /** "Fermo" di fila, prima di aver suonato: quell'indirizzo non gli va. */
    private const val REFUSED = 4

    /** Il testo della risposta. Nessun rinvio altrove. */
    private fun fetch(url: String, body: String? = null, action: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 4_000
            c.readTimeout = 5_000
            c.instanceFollowRedirects = false
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
                c.setRequestProperty("SOAPACTION", "\"$action\"")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            val b = (if (code == 200) c.inputStream else c.errorStream)?.use { i ->
                val o = java.io.ByteArrayOutputStream()
                val part = ByteArray(8192)
                while (true) { val n = i.read(part); if (n < 0) break; o.write(part, 0, n); if (o.size() > MOST) throw IOException("troppo lungo") }
                o.toString("UTF-8")
            }.orEmpty()
            if (code != 200) throw IOException("$code ${DlnaWire.tag(b, "errorCode")}")
            return b
        } finally { c.disconnect() }
    }

    private fun call(s: DlnaWire.Service, action: String, vararg args: Pair<String, String>) =
        fetch(s.url, DlnaWire.envelope(s.type, action, listOf("InstanceID" to "0").filter { ":ZoneGroupTopology:" !in s.type } + args), "${s.type}#$action")

    /** Un collegamento. I comandi uno alla volta su [out]; i campi si toccano solo li'. */
    class Line(device: RadioCast.Device, private val d: DlnaWire.Found) : RadioCast.Line(device) {
        private val out = Executors.newSingleThreadScheduledExecutor()
        private var station: Station? = null
        private var left: List<String> = emptyList()
        private var played = false
        private var still = 0
        private var silent = 0
        private var asked = 0
        /** Che cosa dice di suonare quando suona la nostra: se cambia, un'altra app ha messo la sua musica. */
        private var ours = ""
        private var top = 100
        private var said: CastWire.Now? = null

        init {
            work {
                val s = d.sound ?: return@work
                s.about?.let { top = runCatching { DlnaWire.top(fetch(it)) }.getOrDefault(100) }
                DlnaWire.tag(call(s, "GetVolume", "Channel" to "Master"), "CurrentVolume").toIntOrNull()?.let { level(it.toDouble() / top) }
            }
            out.scheduleWithFixedDelay({ tell { ask() } }, EVERY_MS, EVERY_MS, TimeUnit.MILLISECONDS)
        }

        private fun work(job: () -> Unit) { runCatching { out.execute { tell(job) } } }
        private fun tell(job: () -> Unit) {
            try { job(); silent = 0 } catch (e: IOException) { if (++silent >= LOST) lost("${e.javaClass.simpleName} ${e.message?.take(80)}") }
            catch (e: RuntimeException) { Diag.error("DLNA", e) }
        }
        private fun now(n: CastWire.Now) { if (n != said) { said = n; say(n) } }

        override fun play(s: Station) = work {
            station = s; left = DlnaWire.addresses(s, d.sonos); played = false; asked = 0; said = null
            next()
        }

        /** Il prossimo indirizzo da provare; finiti, non la suona. */
        private fun next() {
            val s = station ?: return
            while (left.isNotEmpty()) {
                val url = left.first()
                left = left.drop(1)
                still = 0
                ours = ""
                try {
                    call(d.move, "SetAVTransportURI", "CurrentURI" to url, "CurrentURIMetaData" to DlnaWire.about(s, url))
                    call(d.move, "Play", "Speed" to "1")
                    return
                } catch (e: IOException) { Diag.log("DLNA: rifiuta ${url.substringBefore("://")} (${e.message?.take(60)})") }
            }
            station = null
            now(CastWire.Now.FAILED)
        }

        private fun ask() {
            if (station == null || closed) return
            val r = call(d.move, "GetTransportInfo")
            val bad = DlnaWire.tag(r, "CurrentTransportStatus") == "ERROR_OCCURRED"
            when (DlnaWire.tag(r, "CurrentTransportState").takeUnless { bad }) {
                "PLAYING" -> {
                    if (ours.isEmpty() || ++asked % 5 == 0) {
                        val uri = DlnaWire.tag(call(d.move, "GetMediaInfo"), "CurrentURI")
                        if (ours.isNotEmpty() && uri.isNotEmpty() && uri != ours) { station = null; return lost("un'altra app") }
                        ours = uri
                    }
                    played = true; still = 0
                    now(CastWire.Now.PLAYING)
                }
                "PAUSED_PLAYBACK" -> now(CastWire.Now.PAUSED)
                "TRANSITIONING" -> now(CastWire.Now.WAITING)
                else -> if (played && !bad) now(CastWire.Now.PAUSED) else if (bad || ++still >= REFUSED) next()
            }
        }

        override fun pause() = work { if (station != null) { station = null; call(d.move, "Stop") } }

        override fun volume(v: Double) { d.sound?.let { s -> work { call(s, "SetVolume", "Channel" to "Master", "DesiredVolume" to (v * top).roundToInt().toString()) } } }

        override fun shut(end: Boolean) {
            if (end) pause()
            out.shutdown() // quello gia' chiesto si fa
        }
    }

    // ---- ricerca ----

    /** Una ricerca di qualche secondo, da tutte le schede di rete; [found] sul thread di chi cerca. */
    fun look(going: () -> Boolean, found: (List<DlnaWire.Found>) -> Unit) = thread(name = "dlna") {
        val places = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val all = java.util.concurrent.ConcurrentHashMap<String, DlnaWire.Found>()
        val readers = Executors.newFixedThreadPool(4)
        fun tell() {
            val (sonos, others) = all.values.partition { it.sonos }
            val state = sonos.firstNotNullOfOrNull { s -> s.zones?.let { z -> runCatching { DlnaWire.tag(call(z, "GetZoneGroupState"), "ZoneGroupState") }.getOrNull() } }
            if (going()) found(others + if (state.isNullOrEmpty()) sonos else DlnaWire.rooms(sonos, state))
        }
        val cards = runCatching { NetworkInterface.getNetworkInterfaces().toList() }.getOrDefault(emptyList())
            .filter { n -> runCatching { n.isUp && !n.isLoopback && n.supportsMulticast() && !n.isPointToPoint }.getOrDefault(false) }
            .mapNotNull { n -> n.inetAddresses.toList().firstOrNull { it is Inet4Address }?.let { n to it } }
        cards.map { (card, address) -> thread(name = "dlna-${card.name}") {
            runCatching {
                MulticastSocket(InetSocketAddress(address, 0)).use { s ->
                    s.networkInterface = card
                    s.timeToLive = 2
                    s.soTimeout = 500
                    val ask = DlnaWire.QUESTION.toByteArray()
                    val b = ByteArray(9_000)
                    for (i in 0 until 16) {
                        if (!going()) break
                        if (i % 3 == 0) s.send(DatagramPacket(ask, ask.size, InetAddress.getByName(DlnaWire.GROUP), DlnaWire.PORT))
                        val p = DatagramPacket(b, b.size)
                        try { s.receive(p) } catch (e: SocketTimeoutException) { continue }
                        val where = DlnaWire.location(String(p.data, 0, p.length, Charsets.ISO_8859_1), p.address.hostAddress.orEmpty()) ?: continue
                        if (places.size < 40 && places.add(where)) readers.execute { runCatching { DlnaWire.describe(fetch(where), where) }.getOrNull()?.let { all[it.id] = it } }
                    }
                }
            }.onFailure { Diag.log("DLNA: ricerca su ${card.name}: $it") }
        } }.forEach(Thread::join)
        readers.shutdown()
        readers.awaitTermination(6, TimeUnit.SECONDS)
        tell()
    }
}
