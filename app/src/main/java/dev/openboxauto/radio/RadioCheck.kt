package dev.openboxauto.radio

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import dev.openboxauto.Diag

/**
 * Prova se le radio di un elenco suonano davvero: le apre col lettore vero, a volume zero, [WORKERS] per volta, e aspetta che
 * l'audio scorra. Chi non parte si riprova alla fine con piu' calma; solo al secondo no finisce in [RadioHealth]. Se manca la rete
 * si ferma: non e' colpa delle radio.
 */
@OptIn(UnstableApi::class)
object RadioCheck {
    private const val WORKERS = 5
    private const val PLAYED_MS = 200L
    private const val FIRST_MS = 9_000L
    private const val SECOND_MS = 15_000L

    /** Dati per stazione, misurati sul Realme: per dirlo prima di cominciare. */
    const val KB_EACH = 150

    @Volatile var running = false
        private set
    @Volatile var total = 0
        private set
    /** Quelle di cui si sa com'e' andata. */
    @Volatile var done = 0
        private set
    @Volatile var mute = 0
        private set

    val percent get() = if (total == 0) 0 else done * 100 / total

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var players: List<Worker> = emptyList()
    private var app: Context? = null
    private val waiting = ArrayDeque<Station>()
    private val again = ArrayList<Station>()
    private var second = false
    /** Quante ci si aspetta che suonino: quelle non gia' segnate mute. */
    private var hopeful = 0
    private var from = 0L
    private var bytes = 0L

    /** [end] sul thread principale: null se si e' fermata prima della fine. */
    private var end: (Int?) -> Unit = {}

    fun start(context: Context, list: List<Station>, onEnd: (Int?) -> Unit) {
        if (running || list.isEmpty()) return
        running = true
        total = list.size; done = 0; mute = 0
        app = context.applicationContext
        end = onEnd
        waiting.clear(); waiting += list
        again.clear()
        second = false
        hopeful = list.count { !RadioHealth.muted(it) }
        from = SystemClock.elapsedRealtime()
        bytes = TrafficStats.getUidRxBytes(Process.myUid())
        Diag.log("Prova delle radio: ${list.size}")
        val t = HandlerThread("radio-prova").also { it.start(); thread = it }
        handler = Handler(t.looper).also { h -> h.post { players = List(WORKERS) { Worker(h) }; players.forEach { it.next() } } }
        Radio.repaint()
    }

    fun stop() { handler?.post { finish("fermata") } }

    /** Con internet davvero: un Wi-Fi collegato ma senza uscita non basta. [free]: e senza consumare il traffico dati. */
    internal fun online(free: Boolean = false) = dev.openboxauto.OpenBoxApp.instance.getSystemService(ConnectivityManager::class.java)?.let { it.getNetworkCapabilities(it.activeNetwork) }
        ?.let { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) && (!free || it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) } == true

    private fun finish(why: String?) {
        if (!running) return
        running = false
        players.forEach { it.close() }
        players = emptyList()
        val mb = (TrafficStats.getUidRxBytes(Process.myUid()) - bytes) / 1_000_000
        Diag.log("Prova delle radio: ${why ?: "finita"}, $done su $total, $mute mute, ${(SystemClock.elapsedRealtime() - from) / 1000} s, $mb MB")
        thread?.quitSafely()
        Handler(android.os.Looper.getMainLooper()).post { end(if (why == null) mute else null); end = {}; Radio.repaint() }
    }

    private fun verdict(s: Station, plays: Boolean, why: String) {
        when {
            plays -> { RadioHealth.works(s); done++ }
            !online() -> return finish("manca la rete")
            !second -> again += s
            else -> { RadioHealth.failed(s); done++; mute++; Diag.log("Radio muta: ${s.name} ($why)") }
        }
        Radio.repaint()
    }

    private class Worker(private val handler: Handler) : Player.Listener {
        private var station: Station? = null
        private var since = 0L
        private val player = ExoPlayer.Builder(app!!).setLooper(handler.looper).setMediaSourceFactory(Radio.sources())
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(1_000, 2_000, 250, 500).build())
            .setWakeMode(C.WAKE_MODE_NETWORK).build().also { it.volume = 0f; it.addListener(this) }
        private val look = object : Runnable {
            override fun run() {
                val limit = if (second) SECOND_MS else FIRST_MS
                if (player.currentPosition - start >= PLAYED_MS && player.isPlaying) result(true, "")
                else if (SystemClock.elapsedRealtime() - since > limit) result(false, "non parte")
                else handler.postDelayed(this, 100)
            }
        }
        /** Le dirette HLS non cominciano da zero. */
        private var start = 0L

        fun next() {
            if (!running) return
            val s = waiting.removeFirstOrNull() ?: return idle()
            station = s
            since = SystemClock.elapsedRealtime()
            start = Long.MAX_VALUE / 2
            player.setMediaItem(Radio.item(s))
            player.prepare()
            player.play()
            handler.postDelayed(look, 100)
        }

        private fun idle() {
            station = null
            if (players.any { it.station != null }) return
            if (second || again.isEmpty()) return finish(null)
            // Tutte mute insieme, fra quelle che andavano, non esiste: e' la rete (un Wi-Fi senza internet, un portale di accesso).
            if (hopeful > 20 && again.count { !RadioHealth.muted(it) } > hopeful * 0.7) return finish("la rete non va")
            second = true
            waiting += again
            again.clear()
            players.forEach { it.next() }
        }

        private fun result(plays: Boolean, why: String) {
            val s = station ?: return
            handler.removeCallbacks(look)
            station = null
            player.stop()
            player.clearMediaItems()
            verdict(s, plays, why)
            next()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying && start > Long.MAX_VALUE / 4) start = player.currentPosition }

        override fun onPlayerError(e: PlaybackException) {
            val why = e.errorCodeName + (e.cause?.message?.let { ", ${it.take(80)}" } ?: "")
            val s = station
            handler.post { if (s != null && station === s) result(false, why) } // non sulla stazione dopo
        }

        fun close() { handler.removeCallbacks(look); station = null; player.release() }
    }
}
