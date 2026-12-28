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
    /** L'ultimo riquadro toccato in cui c'era YouTube. */
    @Volatile private var pane = -1

    /**
     * Un tocco nel riquadro; [send] lo manda all'app. Su YouTube prima si guarda com'e': dalla miniatura il video si apre in meno
     * di 90 ms e, se e' lo stesso di prima, dopo non si distingue piu' da un tocco nella sua pagina (Pixel 7, 28/12/2026).
     */
    fun onTap(displayId: Int, send: () -> Unit) {
        val mine = ++turn
        if (displayId < 0 || !enabled(context) || worker.isShutdown) return send()
        worker.execute { rule.tap() }
        if (displayId != pane) {
            send()
            return look(displayId, mine, 0, 0)
        }
        var sent = false
        val once = Runnable { if (!sent) { sent = true; send() } }
        main.postDelayed(once, BEFORE_MS)
        worker.execute {
            if (turn == mine) read(displayId)?.let { rule.seen(it) } ?: run { pane = -1 }
            main.post(once)
        }
        look(displayId, mine, 1, 0)
    }

    private fun read(displayId: Int): TubeScreen? =
        TubeScreen.unpack(runCatching { ServiceBridge.service?.youTube(displayId) }.getOrNull())

    /** Indietro, o un'altra app in [displayId]: chi esce dallo schermo intero non ci torna da solo. */
    fun cancel(displayId: Int) {
        turn++
        if (!worker.isShutdown) worker.execute { if (displayId == pane) rule.leave() else rule.stop() }
    }

    /** Uno scorrimento nel riquadro: quando il dito si ferma si guarda se e' uscito dallo schermo intero. */
    fun onScroll(displayId: Int) {
        main.removeCallbacks(rested)
        if (displayId >= 0 && displayId == pane && enabled(context)) main.postDelayed(rested, REST_MS)
    }

    private val rested = Runnable {
        val mine = turn
        val id = pane
        if (id >= 0 && !worker.isShutdown) worker.execute {
            read(id)?.let { if (turn == mine) rule.rest(it) }
        }
    }

    /** I riquadri hanno cambiato larghezza: il video da vedere grande va ingrandito adesso, se c'e' posto. */
    fun onLayout() {
        if (pane < 0 || !enabled(context) || worker.isShutdown) return
        val mine = ++turn
        worker.execute { if (rule.widened()) look(pane, mine, 0, 0) }
    }

    fun release() {
        turn++
        main.removeCallbacks(rested)
        worker.shutdown()
    }

    private fun look(displayId: Int, mine: Int, step: Int, tries: Int) {
        main.postDelayed({
            if (turn != mine || worker.isShutdown) return@postDelayed
            worker.execute {
                val screen = read(displayId)
                if (screen != null) pane = displayId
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

        /** Dopo il tocco: subito (com'era, se non si sapeva ancora che li' c'e' YouTube), poi finche' la pagina del video non si apre, anche con la rete lenta. */
        private val WAITS = longArrayOf(0, 350, 350, 350, 400, 500, 600, 700, 800, 1000, 1000, 1200, 1500, 2000)
        private const val MAX_TRIES = 3
        /** Quanto puo' aspettare al massimo un tocco su YouTube, se il servizio non risponde. */
        private const val BEFORE_MS = 300L
        /** Dopo l'ultimo scorrimento: il tempo perche' il video finisca di spostarsi. */
        private const val REST_MS = 700L
        private const val STEPS = 8
        private const val STEP_MS = 16L
    }
}
