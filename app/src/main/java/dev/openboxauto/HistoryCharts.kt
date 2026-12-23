package dev.openboxauto

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.OverScroller
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.obd.BatteryDay
import dev.openboxauto.obd.ObdRecFile
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Colori delle serie dei grafici sul telefono: distinguibili anche da chi confonde rosso e verde. */
object ChartColors {
    val SERIES = intArrayOf(0xFF338CED.toInt(), 0xFFE76624.toInt(), 0xFF00A888.toInt(), 0xFFD28E05.toInt())
    const val GRID = 0x1FFFFFFF
    const val CURSOR = 0x99FFFFFF.toInt()
}

/**
 * Tensioni della batteria giorno per giorno, stessa scala in volt per tutte e due le serie. Un tocco
 * sceglie il giorno piu' vicino e lo passa a [onDay]; i giorni senza misura restano vuoti.
 */
@SuppressLint("ViewConstructor")
class BatteryChartView(context: Context, private val onDay: (BatteryDay?) -> Unit) : View(context) {

    private var days: List<BatteryDay> = emptyList()
    private var from = 0L
    private var to = 1L
    private var low = 12.0
    private var high = 15.0
    private var selected: BatteryDay? = null

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(context, 2).toFloat(); strokeJoin = Paint.Join.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grid = Paint().apply { color = ChartColors.GRID; strokeWidth = 1f }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PhoneUi.MUTED; textSize = 11 * resources.displayMetrics.scaledDensity }
    private val left get() = text.measureText("00,0") + dp(context, 10)
    private val right get() = width - dp(context, 12).toFloat()
    private val bottom get() = height - dp(context, 26).toFloat()
    private val top get() = dp(context, 12).toFloat()

    fun set(list: List<BatteryDay>, from: Long, to: Long) {
        days = list.filter { it.day in from..to }
        this.from = from
        this.to = maxOf(to, from + 1)
        val v = days.flatMap { listOfNotNull(it.rest, it.charge) }
        // Mezzo volt di margine almeno: un'oscillazione di pochi centesimi non deve sembrare un crollo.
        low = floor(((v.minOrNull() ?: 12.0) - 0.2) * 2) / 2
        high = ceil(((v.maxOrNull() ?: 14.5) + 0.2) * 2) / 2
        if (high - low < 1.5) low = high - 1.5
        selected = null
        onDay(null)
        invalidate()
    }

    private fun x(day: Long) = left + dp(context, 4) + (right - left - dp(context, 4)) * (day - from) / (to - from)
    private fun y(v: Double) = (bottom - (bottom - top) * (v - low) / (high - low)).toFloat()

    override fun onDraw(c: Canvas) {
        text.textAlign = Paint.Align.RIGHT
        val step = if (high - low > 3) 1.0 else 0.5
        var g = low
        while (g <= high + 1e-6) {
            c.drawLine(left, y(g), right, y(g), grid)
            c.drawText("%.1f".format(Locale.getDefault(), g), left - dp(context, 6), y(g) + text.textSize / 3, text)
            g += step
        }
        text.textAlign = Paint.Align.LEFT
        c.drawText(label(from), left, height - dp(context, 6).toFloat(), text)
        text.textAlign = Paint.Align.RIGHT
        c.drawText(label(to), right, height - dp(context, 6).toFloat(), text)
        selected?.let { d ->
            line.color = ChartColors.CURSOR
            line.strokeWidth = 1f * resources.displayMetrics.density
            c.drawLine(x(d.day), top, x(d.day), bottom, line)
            line.strokeWidth = dp(context, 2).toFloat()
        }
        series(c, ChartColors.SERIES[1]) { it.charge }
        series(c, ChartColors.SERIES[0]) { it.rest }
    }

    private fun series(c: Canvas, color: Int, value: (BatteryDay) -> Double?) {
        val p = days.mapNotNull { d -> value(d)?.let { d.day to it } }
        line.color = color
        dot.color = color
        val path = Path()
        p.forEachIndexed { i, (day, v) ->
            // Un vuoto di piu' di due settimane non si unisce: in mezzo non si sa.
            if (i == 0 || day - p[i - 1].first > 14) path.moveTo(x(day), y(v)) else path.lineTo(x(day), y(v))
        }
        c.drawPath(path, line)
        val r = dp(context, if (p.size > 60) 2 else 4).toFloat()
        for ((day, v) in p) c.drawCircle(x(day), y(v), if (day == selected?.day) r * 1.6f else r, dot)
    }

    private fun label(day: Long): String = LocalDate.ofEpochDay(day).format(
        DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "dMMM"), Locale.getDefault()))

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (days.isEmpty()) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (e.actionMasked == MotionEvent.ACTION_MOVE && abs(e.x - downX) > dp(context, 8)) parent.requestDisallowInterceptTouchEvent(true)
                if (e.actionMasked == MotionEvent.ACTION_DOWN) downX = e.x
                selected = days.minByOrNull { abs(x(it.day) - e.x) }
                onDay(selected)
                invalidate()
            }
        }
        return true
    }
    private var downX = 0f
}

/**
 * Valori di una registrazione sovrapposti nel tempo: ognuno nella propria scala, dal suo minimo al
 * suo massimo, perche' giri e gradi non stanno sullo stesso asse. Trascinare scorre, due dita
 * allargano, il tocco mette il cursore ([onCursor], ms dall'inizio). Le righe verticali sono i codici guasto.
 */
@SuppressLint("ViewConstructor")
class RecChartView(context: Context, private val rec: ObdRecFile.Recording, private val onCursor: (Long?) -> Unit) : View(context) {

    /** PID scelti e il loro colore. */
    var shown: List<Pair<Int, Int>> = emptyList()
        set(v) { field = v; invalidate() }

    private val total = rec.durationMs.coerceAtLeast(1000).toDouble()
    private val minSpan = minOf(10_000.0, total)
    /** Parte visibile, ms. */
    private var from = 0.0
    private var span = total
    private var cursor: Long? = null

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(context, 2).toFloat(); strokeJoin = Paint.Join.ROUND }
    private val thin = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = resources.displayMetrics.density }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PhoneUi.MUTED; textSize = 11 * resources.displayMetrics.scaledDensity }
    private val range = rec.series.mapValues { (_, s) -> s.v.min() to s.v.max() }
    private val top get() = dp(context, 24).toFloat()
    private val bottom get() = height - dp(context, 32).toFloat()
    private val w get() = width.toFloat().coerceAtLeast(1f)
    private val scroller = OverScroller(context)

    private fun x(t: Long) = ((t - from) / span * w).toFloat()
    private fun clamp() { span = span.coerceIn(minSpan, total); from = from.coerceIn(0.0, total - span) }

    override fun onDraw(c: Canvas) {
        // ---- tempo ----
        val steps = longArrayOf(2, 5, 10, 20, 30, 60, 120, 300, 600, 900, 1800, 3600, 7200)
        val step = (steps.firstOrNull { it * 1000 / span * w >= text.measureText("00:00:00") * 1.6f } ?: 14400L) * 1000
        val zone = ZoneId.systemDefault()
        val fmt = DateTimeFormatter.ofPattern(if (step >= 60_000) "HH:mm" else "HH:mm:ss")
        thin.color = ChartColors.GRID
        thin.pathEffect = null
        for (i in 0..2) (top + (bottom - top) * i / 2).let { c.drawLine(0f, it, w, it, thin) }
        text.textAlign = Paint.Align.CENTER
        text.color = PhoneUi.MUTED
        // Tacche agli orari tondi, non ai multipli dall'inizio.
        val base = rec.header.start
        var k = ceil((base + from) / step).toLong() * step
        while (k - base <= from + span) {
            val px = x(k - base)
            c.drawLine(px, top, px, bottom, thin)
            val s = fmt.format(Instant.ofEpochMilli(k).atZone(zone))
            val half = text.measureText(s) / 2
            if (px - half >= 0 && px + half <= w) c.drawText(s, px, bottom + dp(context, 14), text)
            k += step
        }

        // ---- serie ----
        for ((pid, color) in shown) rec.series[pid]?.let { drawSeries(c, it, color) }

        // ---- codici guasto ----
        thin.color = PhoneUi.CORAL
        thin.pathEffect = DashPathEffect(floatArrayOf(dp(context, 4).toFloat(), dp(context, 3).toFloat()), 0f)
        text.color = PhoneUi.TEXT
        text.textAlign = Paint.Align.LEFT
        var free = 0f // le etichette vicine non si sovrappongono: resta la prima
        for (e in rec.codes) if (e.isNew) {
            val px = x(e.t)
            if (px < 0 || px > w) continue
            c.drawLine(px, top - dp(context, 6), px, bottom, thin)
            val s = "⚠ " + e.code
            val tx = px.coerceAtMost(w - text.measureText(s))
            if (tx >= free) { c.drawText(s, tx, text.textSize + dp(context, 2), text); free = tx + text.measureText(s) + dp(context, 6) }
        }
        thin.pathEffect = null

        // ---- cursore e posizione nella registrazione ----
        cursor?.let { t ->
            thin.color = ChartColors.CURSOR
            c.drawLine(x(t), top, x(t), bottom, thin)
            for ((pid, color) in shown) {
                val s = rec.series[pid] ?: continue
                val i = at(s, t)
                if (i < 0) continue
                fill.color = PhoneUi.SURFACE
                c.drawCircle(x(t), y(pid, s.v[i]), dp(context, 6).toFloat(), fill)
                fill.color = color
                c.drawCircle(x(t), y(pid, s.v[i]), dp(context, 4).toFloat(), fill)
            }
        }
        if (span < total) {
            val h = dp(context, 4).toFloat()
            val yy = height - h - dp(context, 4)
            fill.color = ChartColors.GRID
            c.drawRoundRect(0f, yy, w, yy + h, h / 2, h / 2, fill)
            fill.color = PhoneUi.GREY
            c.drawRoundRect((from / total * w).toFloat(), yy, ((from + span) / total * w).toFloat(), yy + h, h / 2, h / 2, fill)
        }
    }

    private fun y(pid: Int, v: Double): Float {
        val (lo, hi) = range.getValue(pid)
        // Un valore che non cambia sta a meta', non in fondo come se fosse zero.
        return if (hi - lo < 1e-9) (top + bottom) / 2 else (bottom - (bottom - top) * (v - lo) / (hi - lo)).toFloat()
    }

    private val path = Path()

    private fun drawSeries(c: Canvas, s: ObdRecFile.Series, color: Int) {
        path.rewind()
        var i = (firstAfter(s, from.toLong()) - 1).coerceAtLeast(0)
        val end = (firstAfter(s, (from + span).toLong()) + 1).coerceAtMost(s.size)
        var prev = -1L
        // Con tante letture per pixel si disegnano solo minimo e massimo di ognuno.
        while (i < end) {
            val px = floor(x(s.t[i]))
            var j = i
            var lo = i
            var hi = i
            while (j + 1 < end && floor(x(s.t[j + 1])) == px) { j++; if (s.v[j] < s.v[lo]) lo = j; if (s.v[j] > s.v[hi]) hi = j }
            for (n in sortedSetOf(i, lo, hi, j)) {
                val break_ = prev < 0 || s.t[n] - prev > BREAK_MS || rec.gapBetween(prev, s.t[n])
                if (break_) { path.moveTo(x(s.t[n]), y(s.pid, s.v[n])); path.rLineTo(0.5f, 0f) }
                else path.lineTo(x(s.t[n]), y(s.pid, s.v[n]))
                prev = s.t[n]
            }
            i = j + 1
        }
        line.color = color
        c.save()
        c.clipRect(0f, 0f, w, height.toFloat())
        c.drawPath(path, line)
        c.restore()
    }

    private fun firstAfter(s: ObdRecFile.Series, t: Long): Int {
        val i = java.util.Arrays.binarySearch(s.t, t)
        return if (i >= 0) i else -i - 1
    }

    /** Ultima lettura fino a [t], -1 se non c'e' o se e' di prima di un'interruzione. */
    private fun at(s: ObdRecFile.Series, t: Long): Int {
        val i = firstAfter(s, t).let { if (it < s.size && s.t[it] == t) it else it - 1 }
        return if (i < 0 || t - s.t[i] > BREAK_MS || rec.gapBetween(s.t[i], t)) -1 else i
    }

    fun valueAt(pid: Int, t: Long): Double? = rec.series[pid]?.let { s -> at(s, t).takeIf { it >= 0 }?.let { s.v[it] } }

    // ---- gesti ----

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean { scroller.forceFinished(true); return true }
        override fun onSingleTapUp(e: MotionEvent): Boolean { put(e.x); return true }
        override fun onLongPress(e: MotionEvent) = put(e.x)
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (span >= total) return false
            parent.requestDisallowInterceptTouchEvent(true)
            from += dx / w * span
            clamp()
            invalidate()
            return true
        }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (span >= total) return false
            val px = w / span
            scroller.fling((from * px).toInt(), 0, -vx.toInt(), 0, 0, ((total - span) * px).toInt(), 0, 0)
            postInvalidateOnAnimation()
            return true
        }
        private fun put(px: Float) {
            cursor = (from + px / w * span).toLong().coerceIn(0, rec.durationMs)
            onCursor(cursor)
            invalidate()
        }
    })

    private val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            parent.requestDisallowInterceptTouchEvent(true)
            val at = from + d.focusX / w * span
            span /= d.scaleFactor
            span = span.coerceIn(minSpan, total)
            from = at - d.focusX / w * span
            clamp()
            invalidate()
            return true
        }
    })

    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        from = scroller.currX * span / w
        clamp()
        postInvalidateOnAnimation()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.pointerCount > 1) parent.requestDisallowInterceptTouchEvent(true)
        scale.onTouchEvent(e)
        if (!scale.isInProgress) gestures.onTouchEvent(e)
        return true
    }

    private companion object {
        /** I valori lenti si rileggono ogni 10-15 s; oltre questo buco la linea si interrompe. */
        const val BREAK_MS = 60_000L
    }
}
