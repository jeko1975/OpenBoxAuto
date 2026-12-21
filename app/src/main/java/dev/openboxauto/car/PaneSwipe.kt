package dev.openboxauto.car

import android.view.MotionEvent
import kotlin.math.abs

/**
 * Scorrimento orizzontale fra le due schermate iniziali di un riquadro, come il cassetto delle
 * app di Ottocast che si apre anche scorrendo: sui widget, verso sinistra si va alla griglia
 * delle app; sulla griglia, verso destra si torna ai widget.
 *
 * Android Auto passa gli scorrimenti come trascinamenti iniettati nel display del riquadro
 * ([TouchBridge.scroll]), quindi arrivano all'attivita' come tocchi normali: qui si guarda
 * solo il gesto intero (dal DOWN all'UP) in `dispatchTouchEvent`, senza consumarlo, cosi' lo
 * scorrimento verticale delle liste e i tocchi sui pulsanti restano come prima.
 */
class PaneSwipe(
    /** Spostamento orizzontale minimo, in pixel, perche' sia uno scorrimento di pagina. */
    private val minPx: Float,
    private val onLeft: (() -> Unit)? = null,
    private val onRight: (() -> Unit)? = null,
) {
    private var x0 = 0f
    private var y0 = 0f
    private var tracking = false

    fun onTouch(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = ev.x; y0 = ev.y; tracking = true }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> tracking = false
            MotionEvent.ACTION_UP -> {
                if (!tracking) return
                tracking = false
                val dx = ev.x - x0
                val dy = ev.y - y0
                // Deciso e soprattutto orizzontale: uno scorrimento in diagonale della lista no.
                if (abs(dx) < minPx || abs(dx) < 2 * abs(dy)) return
                if (dx < 0) onLeft?.invoke() else onRight?.invoke()
            }
        }
    }
}
