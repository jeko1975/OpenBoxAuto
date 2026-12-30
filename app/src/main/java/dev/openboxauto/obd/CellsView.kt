package dev.openboxauto.obd

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import kotlin.math.abs
import kotlin.math.max

/** Le celle della batteria: una barra per cella, dalla media in su o in giu'; la piu' bassa in un altro colore. */
class CellsView(context: Context, private val volts: Map<Int, Double>, private val scale: Float) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density * scale

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (110 * d).toInt())

    override fun onDraw(c: Canvas) {
        val mean = volts.values.average()
        val top = reach(volts)
        val low = volts.minByOrNull { it.value }?.key
        val mid = (height - 16 * d) / 2
        val step = width / volts.size.toFloat()
        val gap = if (step > 4 * d) d else step * 0.25f
        volts.entries.forEachIndexed { i, (n, v) ->
            val y = ((v - mean) / top * (mid - 2 * d)).toFloat()
            paint.color = if (n == low) ObdUi.WAIT else 0xFF6FA8DC.toInt()
            // Uguale alla media: un segno si vede lo stesso.
            c.drawRect(i * step + gap / 2, mid - max(y, d), (i + 1) * step - gap / 2, mid - minOf(y, -d / 2), paint)
        }
        paint.color = 0x60FFFFFF
        c.drawRect(0f, mid - d / 2, width.toFloat(), mid + d / 2, paint)
        paint.color = ObdUi.OFF
        paint.textSize = 11 * d
        val every = generateSequence(1) { if (it.toString()[0] == '1') it * 5 else it * 2 }.first { it * step > 26 * d }
        volts.keys.forEachIndexed { i, n ->
            if (n == 1 || n % every == 0) {
                paint.textAlign = if (i == 0) Paint.Align.LEFT else if (i > volts.size - 2) Paint.Align.RIGHT else Paint.Align.CENTER
                c.drawText("$n", if (i == 0) 0f else if (i > volts.size - 2) width.toFloat() else (i + 0.5f) * step, height - 2 * d, paint)
            }
        }
    }

    companion object {
        /** Volt a cui arriva il disegno, sopra e sotto la media: almeno 20 mV, se no il rumore sembra un guasto. */
        fun reach(volts: Map<Int, Double>): Double = volts.values.average().let { m -> max(0.02, volts.values.maxOf { abs(it - m) }) }
    }
}
