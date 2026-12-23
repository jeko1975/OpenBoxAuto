package dev.openboxauto

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import dev.openboxauto.PhoneUi.dp
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.pow

/**
 * Barre in ordine di tempo, una serie sola, da zero: consumo dei pieni o spesa dei mesi. La linea tratteggiata e' la
 * media ([set]). Un tocco sceglie la barra piu' vicina e la passa a [onBar]; un valore che manca lascia il posto vuoto.
 */
@SuppressLint("ViewConstructor")
class RefuelChart(context: Context, private val onBar: (Int?) -> Unit) : View(context) {

    class Bar(val label: String, val value: Double?)

    private var bars: List<Bar> = emptyList()
    private var average: Double? = null
    private var top = 1.0
    private var step = 1.0
    private var selected: Int? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grid = Paint().apply { color = ChartColors.GRID; strokeWidth = 1f }
    private val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ChartColors.CURSOR
        strokeWidth = 1.5f * resources.displayMetrics.density
        pathEffect = DashPathEffect(floatArrayOf(dp(context, 5).toFloat(), dp(context, 4).toFloat()), 0f)
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PhoneUi.MUTED; textSize = 11 * resources.displayMetrics.scaledDensity }
    private val path = Path()
    private val left get() = text.measureText(axis(top)) + dp(context, 14)
    private val right get() = width - dp(context, 12).toFloat()
    private val base get() = height - dp(context, 26).toFloat()
    private val ceiling get() = dp(context, 12).toFloat()

    fun set(bars: List<Bar>, average: Double?) {
        this.bars = bars
        this.average = average
        val max = maxOf(bars.maxOfOrNull { it.value ?: 0.0 } ?: 0.0, average ?: 0.0).coerceAtLeast(0.1)
        step = niceStep(max / 3)
        top = ceil(max / step) * step
        selected = null
        onBar(null)
        invalidate()
    }

    /** 1, 2 o 5 per una potenza di dieci. */
    private fun niceStep(v: Double): Double {
        val p = 10.0.pow(kotlin.math.floor(log10(v)))
        return p * when { v / p <= 1 -> 1.0; v / p <= 2 -> 2.0; v / p <= 5 -> 5.0; else -> 10.0 }
    }

    private fun axis(v: Double) = "%.${if (step < 1) 1 else 0}f".format(Locale.getDefault(), v)
    private fun y(v: Double) = (base - (base - ceiling) * v / top).toFloat()

    override fun onDraw(c: Canvas) {
        text.textAlign = Paint.Align.RIGHT
        for (i in 0..(top / step + 0.5).toInt()) {
            c.drawLine(left, y(i * step), right, y(i * step), grid)
            c.drawText(axis(i * step), left - dp(context, 6), y(i * step) + text.textSize / 3, text)
        }
        if (bars.isEmpty()) return
        val slot = (right - left) / bars.size
        val w = (slot - dp(context, 2)).coerceIn(dp(context, 2).toFloat(), dp(context, 26).toFloat())
        val r = dp(context, 4).toFloat().coerceAtMost(w / 2)
        bars.forEachIndexed { i, b ->
            val v = b.value ?: return@forEachIndexed
            val x = left + slot * (i + 0.5f)
            fill.color = ChartColors.SERIES[0]
            fill.alpha = if (selected == null || selected == i) 255 else 110
            path.reset() // punta arrotondata, base dritta
            path.addRoundRect(x - w / 2, y(v).coerceAtMost(base - 1), x + w / 2, base, floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f), Path.Direction.CW)
            c.drawPath(path, fill)
        }
        average?.let { path.reset(); path.moveTo(left, y(it)); path.lineTo(right, y(it)); c.drawPath(path, dash) }
        val foot = height - dp(context, 6).toFloat()
        text.textAlign = Paint.Align.LEFT
        c.drawText(bars.first().label, left, foot, text)
        text.textAlign = Paint.Align.RIGHT
        if (bars.size > 1) c.drawText(bars.last().label, right, foot, text)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (bars.isEmpty()) return false
        // Al rilascio: se il dito scorre la pagina il tocco se lo prende lei.
        if (e.actionMasked != MotionEvent.ACTION_UP) return true
        selected = ((e.x - left) / ((right - left) / bars.size)).toInt().coerceIn(0, bars.lastIndex)
        onBar(selected)
        invalidate()
        return true
    }
}
