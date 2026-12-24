package dev.openboxauto.mirror

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import java.io.File
import java.security.SecureRandom

/**
 * Riceve lo schermo di un iPhone o iPad con AirPlay («Duplica schermo»), mentre la schermata «Altro telefono» e' aperta.
 *
 * Sta in un processo suo (:airplay): la libreria e' in C e legge dati dalla rete, e se cade non deve portarsi via
 * l'auto. Finita la schermata il processo si chiude; se cade, [AirPlayLink] lo fa ripartire.
 */
class AirPlayService : Service() {

    private val thread = HandlerThread("airplay-control").apply { start() }
    private val control by lazy { Handler(thread.looper) }
    private var session: Session? = null // solo sul thread di controllo
    @Volatile private var player: AirPlayPlayer? = null
    private var surface: Surface? = null
    private val surfaceLock = Any()

    private val binder = object : IAirPlay.Stub() {
        override fun start(events: IAirPlayEvents, name: String) {
            control.post {
                session?.close()
                session = Session(events, AirPlayRules.name(name)).also { it.open() }
            }
        }

        override fun setSurface(s: Surface?) {
            synchronized(surfaceLock) {
                surface = s
                player?.setSurface(s)
            }
        }

        override fun stop(events: IAirPlayEvents) {
            control.post {
                if (session?.events?.asBinder() == events.asBinder()) { session?.close(); session = null }
            }
        }
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onDestroy() {
        // Aspettare la libreria puo' essere lungo: al peggio il processo finisce lo stesso.
        Handler(mainLooper).postDelayed({ Process.killProcess(Process.myPid()) }, 3_000)
        control.post {
            session?.close()
            session = null
            Process.killProcess(Process.myPid())
        }
        super.onDestroy()
    }

    /** Un'apertura della schermata: un codice, e il server che riparte da solo se la rete cade. */
    private inner class Session(val events: IAirPlayEvents, private val name: String) : AirPlayNative.Events {
        private val pin = SecureRandom().nextInt(10_000)
        private val clients = AirPlayClients.of(noBackupFilesDir)
        private var handle = 0L
        private val announces = ArrayList<MirrorNet.Announce>()
        private var closed = false
        @Volatile private var showing = false
        @Volatile private var client = "iPhone"
        @Volatile private var feedbackAt = 0L

        private val watch = object : Runnable {
            override fun run() {
                if (closed) return
                if (showing && SystemClock.elapsedRealtime() - feedbackAt > SILENCE_MS) {
                    log("nessun segno dall'iPhone, ricomincio")
                    restart()
                }
                control.postDelayed(this, 2_000)
            }
        }

        fun open() {
            player = synchronized(surfaceLock) { AirPlayPlayer(this@AirPlayService, ::log).also { it.setSurface(surface) } }
            if (listen()) tell { it.ready() }
            control.postDelayed(watch, 2_000)
        }

        private fun listen(): Boolean {
            val dir = noBackupFilesDir
            handle = runCatching {
                AirPlayNative.start(this, hardware(File(dir, "airplay_id")), name, File(dir, "airplay_key.pem").path, pin,
                    AirPlayRules.WIDTH, AirPlayRules.HEIGHT, AirPlayRules.FPS, AirPlayRules.PORT)
            }.onFailure { log("non partito: ${it.javaClass.simpleName}: ${it.message}") }.getOrDefault(0L)
            if (handle == 0L) { log("ricevitore non partito"); return false }
            val port = AirPlayNative.port(handle)
            announces += MirrorNet.Announce(this@AirPlayService, name, port, "_airplay._tcp", AirPlayNative.txt(handle, false).toList(), ::log)
            announces += MirrorNet.Announce(this@AirPlayService, AirPlayNative.raopName(handle), port, "_raop._tcp",
                AirPlayNative.txt(handle, true).toList(), ::log)
            log("in attesa sulla porta $port")
            return true
        }

        private fun silence() {
            announces.forEach { it.close() }
            announces.clear()
            if (handle != 0L) AirPlayNative.stop(handle)
            handle = 0L
        }

        private fun restart() {
            if (closed) return
            silence()
            ended()
            listen()
        }

        fun close() {
            closed = true
            control.removeCallbacks(watch)
            silence()
            player?.close()
            player = null
        }

        private fun ended() {
            if (!showing) return
            showing = false
            player?.reset()
            log("finito")
            tell { it.finished() }
        }

        private fun tell(what: (IAirPlayEvents) -> Unit) { runCatching { what(events) } }
        private fun log(line: String) {
            Log.i(TAG, line)
            tell { it.log(line) }
        }

        // ---- dai thread della libreria ----

        override fun onVideo(data: ByteArray) { player?.video(data) }
        override fun onAudioFormat(ct: Int, samplesPerFrame: Int) { player?.audioFormat(ct, samplesPerFrame) }
        override fun onAudio(data: ByteArray) { player?.audio(data) }
        override fun onVolume(db: Float) { player?.volume(AirPlayRules.gain(db)) }

        override fun onSize(width: Int, height: Int) {
            if (width !in 16..8192 || height !in 16..8192) return
            feedbackAt = SystemClock.elapsedRealtime()
            player?.size(width, height)
            if (!showing) {
                showing = true
                log("collegato")
                tell { it.showing(client) }
            }
            tell { it.size(width, height) }
        }

        override fun onRunning(on: Boolean) { if (!on) ended() }
        override fun onPin(pin: String) = tell { it.code(pin) }
        override fun isKnown(publicKey: String) = clients.known(publicKey)
        override fun onRegister(publicKey: String) = clients.add(publicKey)
        override fun onClient(name: ByteArray) { client = name.toString(Charsets.UTF_8).filter { it >= ' ' }.take(40).ifBlank { "iPhone" } }
        override fun onFeedback() { feedbackAt = SystemClock.elapsedRealtime() }
        override fun onReset() { control.post { restart() } }
    }

    /** L'indirizzo con cui l'iPhone ci riconosce: a caso, uno per installazione. Quello vero Android non lo dice. */
    private fun hardware(file: File): ByteArray =
        runCatching { file.readBytes() }.getOrNull()?.takeIf { it.size == 6 } ?: ByteArray(6).also {
            SecureRandom().nextBytes(it)
            it[0] = ((it[0].toInt() and 0xfc) or 0x02).toByte() // locale, non multicast
            file.writeBytes(it)
        }

    companion object {
        private const val TAG = "OpenBoxAirPlay"
        const val SILENCE_MS = 12_000L
    }
}
