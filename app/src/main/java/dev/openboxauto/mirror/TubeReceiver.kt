package dev.openboxauto.mirror

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.FrameLayout
import dev.openboxauto.Diag
import dev.openboxauto.R
import java.util.Locale
import java.util.UUID

/**
 * «Trasmetti» dell'app YouTube, da Android o da iPhone: il telefono sceglie i video e comanda, il video lo prende
 * direttamente questo telefono e lo mostra in [box]. Sul thread principale, come le chiamate di [ui].
 */
class TubeReceiver(private val context: Context, name: String, private val box: FrameLayout, private val ui: Ui) : TubePlayer.Ui {

    interface Ui {
        /** Comincia un video. */
        fun tubeShowing()
        fun tubeFinished()
    }

    private val main = Handler(Looper.getMainLooper())
    private val queue = TubeQueue()
    private val state = TubeState()
    private var player: TubePlayer? = null
    private var volume = 100
    private var hidden = false
    private var broken = false
    private var told = 0L
    @Volatile private var closed = false

    private val lounge = TubeLounge(context.applicationContext, name, { m -> main.post { if (!closed) message(m) } },
        { on -> if (!on) Diag.log("YouTube: non collegato") })
    private val dial = TubeDial(context.applicationContext, name, lounge.identity.uuid, { lounge.open }, lounge::launch)

    fun start() {
        dial.start()
        lounge.resume()
    }

    /** [done] sul thread principale; null se YouTube non risponde. */
    fun code(done: (String?) -> Unit) = lounge.code { c -> main.post { if (!closed) done(c) } }

    /** Si vede un altro telefono: il video aspetta in pausa. */
    fun hide(on: Boolean) {
        if (hidden == on) return
        hidden = on
        if (on && state.status != TubeState.PAUSED) player?.pause()
    }

    private fun message(m: TubeMessage) {
        val f = m.fields
        when (m.name) {
            "setPlaylist" -> {
                val before = queue.current to queue.index
                queue.set(f)
                val v = queue.current ?: return stop()
                if (before == v to queue.index && state.status != TubeState.IDLE) tell()
                else play(v, f.optString("currentTime").toDoubleOrNull() ?: 0.0)
            }
            "updatePlaylist" -> if (!queue.update(f) && state.status != TubeState.IDLE) stop() else tell()
            "play" -> { if (state.status == TubeState.IDLE) queue.current?.let { play(it, 0.0) } else { ui.tubeShowing(); player?.resume() } }
            "pause" -> player?.pause()
            "seekTo" -> f.optString("newTime").toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }?.let { state.position = it; player?.seek(it); tell() }
            "next" -> queue.next()?.let { play(it, 0.0) }
            "previous" -> queue.previous()?.let { play(it, 0.0) }
            "stopVideo" -> stop()
            "setVolume" -> f.optString("volume").toIntOrNull()?.let { volume = it.coerceIn(0, 100); player?.volume(volume); tellVolume() }
            "getVolume" -> tellVolume()
            "getNowPlaying" -> tell()
            "remoteConnected" -> { Diag.log("YouTube: un telefono si e' collegato"); lounge.send("onAutoplayModeChanged" to mapOf("autoplayMode" to "UNSUPPORTED")) }
            // Chi perde la rete o chiude l'app non ferma il video, chi tocca «Interrompi» si'.
            "remoteDisconnected" -> if (f.optString("ui") == "true") stop()
        }
    }

    private fun play(video: String, position: Double) {
        main.removeCallbacks(skip)
        broken = false
        state.status = TubeState.LOADING
        state.position = position.takeIf { it.isFinite() && it >= 0 } ?: 0.0
        state.duration = 0.0
        state.cpn = UUID.randomUUID().toString().filter { it != '-' }.take(16)
        val p = player ?: TubePlayer(box.context, Locale.getDefault().language, this).also {
            player = it
            box.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            it.volume(volume)
        }
        p.play(video, state.position)
        ui.tubeShowing()
        tell()
    }

    private fun stop() {
        main.removeCallbacks(skip)
        queue.clear()
        state.status = TubeState.IDLE
        state.position = 0.0
        state.duration = 0.0
        drop()
        tell()
        ui.tubeFinished()
    }

    private fun drop() {
        player?.close()
        player = null
    }

    // ---- dal lettore ----

    override fun played(state: Int, position: Double, duration: Double, video: String) {
        if (broken || this.state.status == TubeState.IDLE) return
        if (video != queue.current) queue.alone(TubeRules.video(video) ?: return) // un suggerimento toccato in auto
        if (state == ENDED && queue.hasNext) return play(queue.next()!!, 0.0)
        val now = TubeState.of(state)
        // Lo stato «carica» in partenza non ha ancora la posizione.
        if (position > 0 || now != TubeState.LOADING) this.state.position = position
        this.state.duration = duration
        val changed = now != this.state.status
        this.state.status = now
        if (changed || SystemClock.elapsedRealtime() - told > 10_000) tell()
    }

    /** 101, 150: chi l'ha pubblicato non lo vuole fuori da YouTube. */
    override fun failed(code: Int) {
        Diag.log("YouTube: video non riproducibile ($code)")
        player?.note(context.getString(if (code == 101 || code == 150) R.string.tube_err_owner else R.string.tube_err_video))
        broken = true
        state.status = TubeState.PAUSED
        tell()
        main.removeCallbacks(skip)
        if (queue.hasNext) main.postDelayed(skip, 4000)
    }

    private val skip = Runnable { if (!closed) queue.next()?.let { play(it, 0.0) } }

    override fun gone() {
        val v = queue.current
        val at = state.position
        drop()
        if (v != null) play(v, at)
    }

    // ---- verso il telefono ----

    private fun tell() {
        told = SystemClock.elapsedRealtime()
        lounge.send("nowPlaying" to state.fields(queue), "onStateChange" to state.fields(null),
            "onHasPreviousNextChanged" to mapOf("hasPrevious" to "${queue.hasPrevious}", "hasNext" to "${queue.hasNext}"))
    }

    private fun tellVolume() = lounge.send("onVolumeChanged" to mapOf("volume" to "$volume", "muted" to "false"))

    fun close() {
        if (closed) return
        closed = true
        main.removeCallbacksAndMessages(null)
        dial.close()
        lounge.close()
        drop()
    }

    private companion object { const val ENDED = 0 }
}
