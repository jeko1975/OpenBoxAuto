package dev.openboxauto.car

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import dev.openboxauto.radio.RadioEq
import kotlin.math.abs
import kotlin.math.roundToInt

/** Le bande di [RadioEq] unite da una curva: si trascina ogni punto su e giu'. */
@SuppressLint("ViewConstructor")
internal class EqView(context: Context, private val accent: Int, gains: IntArray, private val onChange: (IntArray) -> Unit) : View(context) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 12 * resources.displayMetrics.scaledDensity }
    private val line = Path()
    private val g = gains.copyOf()
    private var held = -1

    fun show(gains: IntArray) { gains.copyInto(g); invalidate() }

    private val top get() = 26 * d
    private val bottom get() = height - 26 * d
    private fun x(i: Int) = width * (i + 0.5f) / g.size
    private fun y(v: Int) = (top + bottom) / 2 - (bottom - top) / 2 * v / RadioEq.MAX

    override fun onDraw(c: Canvas) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = d
        p.color = 0x24FFFFFF
        for (i in g.indices) c.drawLine(x(i), top, x(i), bottom, p)
        c.drawLine(x(0), y(0), x(g.size - 1), y(0), p)
        line.rewind()
        line.moveTo(x(0), y(g[0]))
        for (i in 1 until g.size) { val m = (x(i - 1) + x(i)) / 2; line.cubicTo(m, y(g[i - 1]), m, y(g[i]), x(i), y(g[i])) }
        p.color = accent
        p.strokeWidth = 3 * d
        c.drawPath(line, p)
        line.lineTo(x(g.size - 1), bottom)
        line.lineTo(x(0), bottom)
        line.close()
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, top, 0f, bottom, accent and 0xFFFFFF or 0x59000000, accent and 0xFFFFFF, Shader.TileMode.CLAMP)
        c.drawPath(line, p)
        p.shader = null
        for (i in g.indices) {
            p.color = accent
            c.drawCircle(x(i), y(g[i]), (if (i == held) 11 else 8) * d, p)
            p.color = 0xFFFFFFFF.toInt()
            c.drawText(if (g[i] > 0) "+${g[i]}" else if (g[i] < 0) "\u2212${-g[i]}" else "0", x(i), 14 * d, p)
            p.color = RadioUi.MUTED
            val hz = RadioEq.BANDS[i]
            c.drawText(if (hz < 1000) "$hz" else if (hz % 1000 == 0) "${hz / 1000}k" else "${hz / 1000}.${hz % 1000 / 100}k", x(i), height - 6 * d, p)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { held = g.indices.minByOrNull { abs(x(it) - e.x) } ?: -1; parent.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { held = -1; invalidate(); return true }
        }
        if (held < 0) return true
        val v = (((top + bottom) / 2 - e.y) / ((bottom - top) / 2) * RadioEq.MAX).roundToInt().coerceIn(-RadioEq.MAX, RadioEq.MAX)
        if (v != g[held]) { g[held] = v; onChange(g.copyOf()) }
        invalidate()
        return true
    }
}
