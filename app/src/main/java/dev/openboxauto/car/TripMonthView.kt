package dev.openboxauto.car

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import dev.openboxauto.R
import dev.openboxauto.TripLog
import dev.openboxauto.TripLogUi
import dev.openboxauto.TripTotals
import kotlin.math.max
import kotlin.math.min

/**
 * Totali del mese dal diario dei viaggi, sul retro della scheda Viaggio ([TripCard]): chilometri
 * grandi, poi ore di guida, carburante e costo. Solo somme: niente viaggi singoli ne' luoghi sullo
 * schermo dell'auto. Se litri o costo ci sono solo per una parte dei viaggi, l'etichetta dice per quanti.
 */
class TripMonthView(context: Context, private val accent: Int) : View(context) {

    private val d = resources.displayMetrics.density
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private var t: TripTotals? = null
    private var on = true

    fun update() {
        val enabled = TripLog.enabled(context)
        val now = TripLog.currentMonth(context)
        if (now == t && enabled == on) return
        t = now; on = enabled
        invalidate()
    }

    private fun line(c: Canvas, s: String, x: Float, y: Float, size: Float, maxW: Float, color: Int,
                     face: Typeface = Typeface.DEFAULT, align: Paint.Align = Paint.Align.LEFT) {
        text.typeface = face; text.textAlign = align; text.color = color; text.textSize = size
        val w = text.measureText(s)
        if (w > maxW) text.textSize = max(9 * d, size * maxW / w * 0.97f)
        c.drawText(TextUtils.ellipsize(s, text, maxW, TextUtils.TruncateAt.END).toString(), x, y, text)
    }

    override fun onDraw(c: Canvas) {
        val t = t ?: return
        if (width < 20 || height < 20) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (t.count == 0) {
            line(c, context.getString(if (on) R.string.triplog_car_empty else R.string.triplog_car_off), w / 2, h / 2 + 5 * d, 15 * d, w, MUTED,
                align = Paint.Align.CENTER)
            return
        }
        fun part(label: Int, n: Int) = context.getString(label) + if (n < t.count) " $n/${t.count}" else ""
        val none = context.getString(R.string.triplog_missing)
        val rows = listOf(
            Triple(context.getString(R.string.trip_driving), TripLogUi.duration(context, t.drivingMs), Color.WHITE),
            if (t.withLiters > 0) Triple(part(R.string.triplog_fuel, t.withLiters), TripLogUi.volume(context, t.liters), Color.WHITE)
            else Triple(context.getString(R.string.triplog_fuel), none, MUTED),
            TripLogUi.cost(t)?.let { Triple(part(R.string.triplog_cost, t.withCost), it, Color.WHITE) }
                ?: Triple(context.getString(R.string.triplog_cost), none, MUTED),
        )
        val trips = resources.getQuantityString(R.plurals.triplog_trips, t.count, t.count)
        val wide = w >= TripCard.WIDE_DP * d
        val left: Float
        val top: Float
        if (wide) {
            val colW = w * 0.42f
            val size = min(34 * d, h * 0.42f)
            line(c, TripLogUi.distance(context, t.meters), 0f, h / 2 + size * 0.15f, size, colW, accent, light)
            line(c, trips, 0f, h / 2 + size * 0.15f + 18 * d, 13 * d, colW, MUTED)
            left = colW + 12 * d
            top = 0f
        } else {
            val size = min(28 * d, h * 0.26f)
            line(c, TripLogUi.distance(context, t.meters), 0f, size, size, w * 0.66f, accent, light)
            line(c, trips, w, size, min(12 * d, size * 0.5f), w * 0.32f, MUTED, align = Paint.Align.RIGHT)
            left = 0f
            top = size * 1.3f
        }
        val space = h - top
        val rowH = max(17 * d, min(28 * d, space / rows.size))
        val n = min(rows.size, (space / rowH).toInt())
        var y = top + (space - n * rowH) / 2 + rowH * 0.7f
        for (i in 0 until n) {
            val (label, value, color) = rows[i]
            val size = min(16 * d, rowH * 0.62f)
            line(c, label, left, y, size * 0.9f, (w - left) * 0.52f, MUTED)
            line(c, value, w, y, size, (w - left) * 0.46f, color, Typeface.DEFAULT_BOLD, Paint.Align.RIGHT)
            y += rowH
        }
    }

    private companion object { const val MUTED = 0xFF9AA3AD.toInt() }
}
