package dev.openboxauto.car

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.widget.ImageView
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Freccia della prossima manovra nella scheda «Navigazione», animata durante la navigazione:
 * la freccia "respira" e dietro parte un'onda circolare che si allarga e sfuma. Quando la
 * manovra e' vicina ([near], meno di [NEAR_M] metri) il ritmo raddoppia e l'onda e' piu'
 * marcata, per richiamare l'occhio senza dover leggere la distanza. Senza navigazione ([idle])
 * il puntatore si gira piano a destra e a sinistra, come se cercasse la strada, con la stessa
 * onda ma lenta; se manca il permesso resta fermo e spento.
 *
 * La freccia puo' essere quella di Google Maps (una bitmap qualsiasi, girata nel verso della
 * manovra) o la nostra: per questo l'animazione non ha una direzione. Il tempo lo da'
 * [IconClock]: 15 fotogrammi al secondo, 10 in attesa, solo mentre la finestra si vede.
 */
class NavArrowView(context: Context) : ImageView(context) {

    private val clock = IconClock(this).apply { fps = IconClock.CALM_FPS }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    /** Navigazione in corso: si anima. */
    var active = false
        set(v) {
            if (field == v) return
            field = v
            sync()
        }

    /** Nessuna navigazione: il puntatore cerca la strada. */
    var idle = false
        set(v) {
            if (field == v) return
            field = v
            sync()
        }

    private fun sync() {
        clock.fps = if (active) IconClock.TRIP_FPS else IconClock.CALM_FPS
        clock.update(active || idle)
        invalidate()
    }

    /** Manovra vicina: ritmo doppio e onda piu' marcata. */
    var near = false

    /** Colore dell'onda (quello della scheda). */
    var ringColor = Color.WHITE

    /** Imposta [near] dalla distanza scritta da Maps ("300 m", "1,2 km", "0.2 mi"...). */
    fun setDistanceText(text: String) {
        near = meters(text)?.let { it <= NEAR_M } ?: false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        clock.update(active || idle)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        clock.update(active || idle)
    }

    override fun onDetachedFromWindow() {
        clock.stop()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        if (!active) { if (idle) drawIdle(canvas) else super.onDraw(canvas); return }
        val period = if (near) 0.8f else 1.6f
        val p = (clock.t / period) % 1f
        val size = min(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        // Onda: parte da sotto la freccia e si allarga fino al bordo, sfumando.
        val alpha = ((1f - p) * (if (near) 170 else 95)).toInt().coerceIn(0, 255)
        ring.color = (alpha shl 24) or (ringColor and 0xFFFFFF)
        ring.strokeWidth = size * (if (near) 0.05f else 0.035f)
        canvas.drawCircle(cx, cy, size * (0.28f + 0.2f * p), ring)
        // Respiro della freccia, nello stesso ritmo dell'onda.
        val k = 1f + (if (near) 0.08f else 0.045f) * sin(p * 2 * PI).toFloat()
        canvas.save()
        canvas.scale(k, k, cx, cy)
        super.onDraw(canvas)
        canvas.restore()
    }

    private fun drawIdle(canvas: Canvas) {
        val size = min(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        val p = (clock.t / 3.6f) % 1f
        ring.color = ((90 * (1f - p)).toInt().coerceIn(0, 255) shl 24) or (ringColor and 0xFFFFFF)
        ring.strokeWidth = size * 0.035f
        canvas.drawCircle(cx, cy, size * (0.28f + 0.2f * p), ring)
        canvas.save()
        canvas.rotate(NavIdle.heading(clock.t), cx, cy)
        canvas.scale(0.72f, 0.72f, cx, cy)
        super.onDraw(canvas)
        canvas.restore()
    }

    companion object {
        /** Sotto questa distanza la manovra e' "vicina". */
        const val NEAR_M = 300.0

        private val DISTANCE = Regex("""(\d+(?:[.,]\d+)?)\s*(km|mi|ft|yd|m)\b""", RegexOption.IGNORE_CASE)

        /** Metri dalla distanza scritta da Maps; null se non si capisce. */
        fun meters(text: String): Double? {
            val m = DISTANCE.find(text) ?: return null
            val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
            return v * when (m.groupValues[2].lowercase()) {
                "km" -> 1000.0
                "mi" -> 1609.34
                "ft" -> 0.3048
                "yd" -> 0.9144
                else -> 1.0
            }
        }
    }
}
