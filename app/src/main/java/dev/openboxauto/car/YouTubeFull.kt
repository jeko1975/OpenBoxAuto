package dev.openboxauto.car

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import dev.openboxauto.Diag
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.ServiceBridge
import java.util.concurrent.Executors

/**
 * I video scelti in YouTube partono a schermo intero. Nei riquadri larghi (e nei «riquadri grandi», [RenderScale]) YouTube si
 * comporta come su un tablet: il video occupa due terzi e accanto restano i consigli. Dopo un tocco si guarda com'e' cambiata
 * la schermata ([TubeRule]) e si fa lo stesso gesto che farebbe chi guida: scorrere in su sul video. Nessun tasto lo fa
 * (F non fa niente, 27/12/2026, YouTube 21.51).
 */
class YouTubeFull(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val rule = TubeRule() // solo sul thread di lavoro
    @Volatile private var turn = 0

    /** Prima di mandare il tocco all'app. */
    fun onTap(displayId: Int) {
        val mine = ++turn
        if (displayId < 0 || !enabled(context) || worker.isShutdown) return
        worker.execute { rule.tap() }
        look(displayId, mine, 0, 0)
    }

    /** Indietro, o un'altra app nel riquadro: chi esce dallo schermo intero non ci torna da solo. */
    fun cancel() {
        turn++
        if (!worker.isShutdown) worker.execute { rule.stop() }
    }

    fun release() {
        turn++
        worker.shutdown()
    }

    private fun look(displayId: Int, mine: Int, step: Int, tries: Int) {
        main.postDelayed({
            if (turn != mine || worker.isShutdown) return@postDelayed
            worker.execute {
                val screen = TubeScreen.unpack(runCatching { ServiceBridge.service?.youTube(displayId) }.getOrNull())
                var n = tries
                val more = when {
                    turn != mine -> return@execute // il tocco di dopo riparte da com'era prima di questo
                    screen == null -> false
                    // Ingrandito: si guarda ancora una volta che sia riuscito.
                    screen.state == TubeScreen.Player.FULL && n > 0 -> false
                    rule.seen(screen) -> {
                        n++
                        if (n == 1) Diag.log("YouTube: video a schermo intero")
                        swipeUp(displayId, screen.player!!) { turn == mine }
                        n < MAX_TRIES
                    }
                    else -> true
                }
                if (more && step + 1 < WAITS.size) look(displayId, mine, step + 1, n)
                else if (turn == mine) rule.stop()
            }
        }, WAITS[step])
    }

    private fun swipeUp(displayId: Int, box: ViewDump.Box, wanted: () -> Boolean) {
        val s = ServiceBridge.service ?: return
        if (!wanted()) return
        val x = (box.left + box.right) / 2f
        val from = box.top + box.height * 0.75f
        val to = box.top + box.height * 0.25f
        val down = SystemClock.uptimeMillis()
        runCatching {
            s.injectMotion(displayId, MotionEvent.ACTION_DOWN, x, from, down, down)
            for (i in 1..STEPS) {
                Thread.sleep(STEP_MS)
                s.injectMotion(displayId, MotionEvent.ACTION_MOVE, x, from + (to - from) * i / STEPS, down, SystemClock.uptimeMillis())
            }
            s.injectMotion(displayId, MotionEvent.ACTION_UP, x, to, down, SystemClock.uptimeMillis())
        }.onFailure { Diag.error("YouTube a schermo intero", it) }
    }

    companion object {
        private const val KEY = "youtube_full"

        fun enabled(context: Context): Boolean = LauncherPrefs.prefs(context).getBoolean(KEY, true)

        fun setEnabled(context: Context, on: Boolean) {
            LauncherPrefs.prefs(context).edit().putBoolean(KEY, on).apply()
            Diag.log("YouTube a schermo intero: ${if (on) "acceso" else "spento"}")
        }

        /** Dopo il tocco: subito (com'era), poi finche' la pagina del video non si apre, anche con la rete lenta. */
        private val WAITS = longArrayOf(0, 350, 350, 350, 400, 500, 600, 700, 800, 1000, 1000, 1200, 1500, 2000)
        private const val MAX_TRIES = 3
        private const val STEPS = 8
        private const val STEP_MS = 16L
    }
}
