package dev.openboxauto

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import dev.openboxauto.obd.ObdPid
import dev.openboxauto.obd.ObdUi
import dev.openboxauto.obd.ObdRecFile
import dev.openboxauto.obd.Recent
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.max

/**
 * Una striscia per valore, ognuna con la sua scala, e il tempo in comune: gli ultimi [window] ms ([Recent]), con l'ora
 * vera sotto. Un dito di lato mostra i valori in quel momento.
 */
class LiveChartView(context: Context) : View(context) {
    var pids: List<ObdPid> = emptyList()
        set(v) { field = v; requestLayout(); invalidate() }
    var window = 2 * 60_000L
        set(v) { field = v; invalidate() }

    private var cursor = -1L
    private val d = resources.displayMetrics.density
    private val left = 46 * d
    private val right = 8 * d
    private val head = 22 * d
    private val strip = 96 * d
    private val axis = 22 * d
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * d; strokeJoin = Paint.Join.ROUND; color = ObdUi.ACCENT }
    private val thin = Paint().apply { strokeWidth = max(1f, d * 0.7f) }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val hours = DateFormat.getTimeInstance(DateFormat.MEDIUM)

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (pids.size * strip + axis).toInt())

    private fun range() = Recent.ms - window to Recent.ms

    override fun onDraw(c: Canvas) {
        val (a, b) = range()
        val w = width - left - right
        fun x(t: Long) = left + (t - a).toFloat() / (b - a) * w
        val at = cursor
        pids.forEachIndexed { k, p ->
            val y0 = k * strip
            val s = Recent.lines[p]
            val first = max(0, s?.upTo(a) ?: 0)
            val last = if (s == null) -1 else minOf(s.n - 1, s.upTo(b) + 1)
            var lo = Double.MAX_VALUE
            var hi = -Double.MAX_VALUE
            if (s != null) for (i in first..last) { lo = minOf(lo, s.v[i]); hi = max(hi, s.v[i]) }
            val i = if (s == null) -1 else if (at < 0) s.n - 1 else s.upTo(at)
            val fresh = i >= 0 && (at < 0 || at - s!!.t[i] < ObdRecFile.STEP_MS)
            val value = if (fresh) p.text(s!!.v[i]) else "--"
            text.textSize = 13 * d
            text.typeface = Typeface.DEFAULT_BOLD
            text.color = PhoneUi.TEXT
            text.textAlign = Paint.Align.RIGHT
            c.drawText(value, width - right, y0 + 15 * d, text)
            val room = w - text.measureText(value) - 8 * d
            text.typeface = Typeface.DEFAULT
            text.color = PhoneUi.MUTED
            text.textAlign = Paint.Align.LEFT
            c.drawText(android.text.TextUtils.ellipsize(p.label, android.text.TextPaint(text), room, android.text.TextUtils.TruncateAt.END).toString(), left, y0 + 15 * d, text)
            if (s == null || hi < lo) return@forEachIndexed
            // Un valore quasi fermo non deve sembrare agitato.
            val least = when (p) { ObdPid.SPEED -> 20.0; ObdPid.RPM -> 1000.0; else -> max(Math.pow(10.0, -p.decimals.toDouble()) * 4, abs(hi) * 0.02) }
            var bottom = lo
            var top = hi
            if (hi - lo < least) { val m = (hi + lo) / 2; bottom = m - least / 2; top = m + least / 2; if (lo >= 0 && bottom < 0) { top -= bottom; bottom = 0.0 } }
            val y1 = y0 + head + 4 * d
            val y2 = y0 + strip - 6 * d
            fun y(v: Double) = (y2 - (v - bottom) / (top - bottom) * (y2 - y1)).toFloat()
            text.textSize = 11 * d
            text.textAlign = Paint.Align.RIGHT
            thin.color = 0x18FFFFFF
            for (v in listOf(bottom, top)) { c.drawLine(left, y(v), width - right, y(v), thin); c.drawText(p.format(v), left - 5 * d, y(v) + 4 * d, text) }
            c.save()
            c.clipRect(left, y0, width - right, y0 + strip)
            path.rewind()
            var gap = Recent.gaps.indexOfFirst { it >= s.t[first] }
            var before = -1L
            for (n in first..last) {
                var broken = before < 0 || s.t[n] - before > ObdRecFile.STEP_MS
                while (gap >= 0 && gap < Recent.gaps.size && Recent.gaps[gap] < s.t[n]) { broken = true; gap++ }
                if (broken) path.moveTo(x(s.t[n]), y(s.v[n])) else path.lineTo(x(s.t[n]), y(s.v[n]))
                before = s.t[n]
            }
            c.drawPath(path, line)
            if (at >= 0) {
                thin.color = 0x90FFFFFF.toInt()
                c.drawLine(x(at), y0 + head, x(at), y0 + strip, thin)
                if (fresh) { dot.color = PhoneUi.SURFACE; c.drawCircle(x(at), y(s.v[i]), 6 * d, dot); dot.color = ObdUi.ACCENT; c.drawCircle(x(at), y(s.v[i]), 4.5f * d, dot) }
            }
            c.restore()
        }
        val step = STEPS.firstOrNull { (b - a) / 1000.0 / it <= max(2f, w / (84 * d)) } ?: 28_800
        text.textSize = 11 * d
        text.color = PhoneUi.MUTED
        text.textAlign = Paint.Align.CENTER
        var t = Math.floorDiv(a + step * 1000L - 1, step * 1000L) * step * 1000L
        while (t <= b) {
            if (t >= 0) c.drawText(hours.format(Date(Recent.start + t)), x(t).coerceIn(28 * d, width - 28 * d), height - 6 * d, text)
            t += step * 1000L
        }
    }

    // ---- dita ----

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var held = false

    private fun time(x: Float): Long { val (a, b) = range(); return (a + ((x - left) / (width - left - right)).coerceIn(0f, 1f) * (b - a)).toLong() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; held = false }
            MotionEvent.ACTION_MOVE -> {
                // Di lato si leggono i valori, in su e in giu' scorre la pagina.
                if (!held && abs(e.x - downX) > slop && abs(e.x - downX) > abs(e.y - downY)) { held = true; parent.requestDisallowInterceptTouchEvent(true) }
                if (held) { cursor = time(e.x).coerceAtLeast(0); invalidate() }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { held = false; cursor = -1; invalidate() }
        }
        return true
    }

    private companion object { val STEPS = listOf(1, 2, 5, 10, 15, 30, 60, 120, 300, 600, 900, 1800, 3600, 7200, 14_400) }
}
