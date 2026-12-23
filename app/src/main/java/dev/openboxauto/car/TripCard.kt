package dev.openboxauto.car

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.format.DateUtils
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.R
import dev.openboxauto.Trip
import dev.openboxauto.TripLog
import dev.openboxauto.TripLogUi
import dev.openboxauto.TripTag
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Scheda «Viaggio»: chilometri grandi, poi guida, totale, media e massima ([Trip]).
 *
 * Riceve la scheda gia' costruita dal cruscotto (titolo e colori come le altre) e le fabbriche
 * dei testi, come [StatusCard]. Il cruscotto chiama [update] ogni secondo.
 *
 * Si adatta alla cella: larga (da [WIDE_DP]) i chilometri stanno a sinistra e le righe a
 * destra; stretta tutto in colonna, e le righe che non ci stanno (celle basse) si tralasciano
 * dall'ultima, invece di uscire dalla scheda. Nelle celle grandi la ingrandisce CardGrid.
 *
 * Questo e' lo stile classico; negli altri ([TripStyle]) il contenuto lo disegna [TripView] e
 * qui resta solo il titolo (viaggio in corso o ultimo).
 *
 * Sull'auto un tocco ([flip]) mostra per [BACK_MS] i totali del mese del diario ([TripMonthView]) e, solo da
 * fermi, i pulsanti per dire se il viaggio in corso e' di lavoro o personale. L'etichetta scelta si legge nel titolo.
 */
class TripCard(val view: LinearLayout, row: () -> TextView, big: (Float) -> TextView, style: String = "classic",
               /** Dati da mostrare: di base il viaggio vero; le anteprime degli stili ne passano uno finto. */
               private val source: ((Context) -> Trip.Snapshot?)? = null) {

    private val context: Context = view.context
    private val title = view.getChildAt(0) as? TextView
    private val body = Body(context)
    private val distance = big(30f).apply {
        ellipsize = null
        setAutoSizeTextTypeUniformWithConfiguration(14, 30, 1, TypedValue.COMPLEX_UNIT_SP)
    }
    private val sub = row().apply { maxLines = 1; textSize = 12f }
    private val values = mutableListOf<TextView>()
    private val rows = listOf(R.string.trip_driving, R.string.trip_total, R.string.trip_avg, R.string.trip_max).map { label ->
        LinearLayout(context).apply {
            addView(row().apply { text = context.getString(label); maxLines = 1 },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(context).apply {
                setTextColor(Color.WHITE); textSize = 13f; maxLines = 1
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(6), 0, 0, 0)
            }.also { values.add(it) })
        }
    }

    private val drawn = if (style == "classic") null
        else TripView(context, style, dev.openboxauto.WidgetCenterActivity.TRIP_COLOR)

    /** Retro della scheda: creato al primo tocco. */
    private var month: TripMonthView? = null
    private var back: LinearLayout? = null
    private val tagButtons = mutableMapOf<TripTag, TextView>()
    private var tagRow: LinearLayout? = null
    private var monthUntil = 0L

    /** Passa dal viaggio ai totali del mese e viceversa. */
    fun flip() {
        val front = drawn ?: body
        val m = back ?: back().also {
            back = it
            view.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(4) })
            it.visibility = View.GONE
        }
        val show = m.visibility != View.VISIBLE
        monthUntil = if (show) android.os.SystemClock.elapsedRealtime() + BACK_MS else 0L
        front.visibility = if (show) View.GONE else View.VISIBLE
        m.visibility = if (show) View.VISIBLE else View.GONE
        update()
    }

    private fun back() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(TripMonthView(context, dev.openboxauto.WidgetCenterActivity.TRIP_COLOR).also { month = it },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(LinearLayout(context).also { row ->
            tagRow = row
            row.visibility = View.GONE
            for (tag in listOf(TripTag.WORK, TripTag.PERSONAL)) row.addView(TextView(context).apply {
                text = context.getString(tag.labelRes)
                textSize = 15f
                maxLines = 1
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                setOnClickListener { tap(tag) }
                tagButtons[tag] = this
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { if (tag == TripTag.PERSONAL) marginStart = dp(8) })
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(TAG_DP)).apply { topMargin = dp(4) })
    }

    /** Lo stesso pulsante toccato di nuovo toglie l'etichetta. */
    private fun tap(tag: TripTag) {
        if (!canTag()) return update() // ripartiti fra il disegno e il tocco
        TripLog.setCurrentTag(if (TripLog.currentTag(context) == tag) TripTag.NONE else tag)
        monthUntil = android.os.SystemClock.elapsedRealtime() + BACK_MS
        update()
    }

    /** Solo da fermi, con l'auto collegata e il diario acceso. */
    private fun canTag() = Trip.running && !Trip.moving && TripLog.enabled(context)

    private fun drawTags() {
        val row = tagRow ?: return
        val on = canTag()
        row.visibility = if (on) View.VISIBLE else View.GONE
        // Cella bassa: da fermi contano i pulsanti, i totali tornano appena si riparte.
        val h = back?.height ?: 0
        month?.visibility = if (on && h in 1 until dp(TAG_DP + MONTH_MIN_DP)) View.GONE else View.VISIBLE
        if (!on) return
        val now = TripLog.currentTag(context)
        for ((tag, b) in tagButtons) {
            val sel = tag == now
            b.setTextColor(if (sel) 0xFF0B0E12.toInt() else Color.WHITE)
            b.background = GradientDrawable().apply { setColor(if (sel) TripLogUi.color(tag) else 0x26FFFFFF); cornerRadius = dp(14).toFloat() }
            b.isSelected = sel
        }
    }

    init {
        body.addView(distance)
        body.addView(sub)
        rows.forEach { body.addView(it) }
        view.addView(drawn ?: body, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            .apply { if (drawn != null) topMargin = dp(4) })
        update()
    }

    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()

    fun update() {
        if (monthUntil != 0L) {
            if (android.os.SystemClock.elapsedRealtime() >= monthUntil) return flip()
            title?.text = dev.openboxauto.TripLogUi.month(java.time.YearMonth.now()).uppercase(Locale.getDefault())
            month?.update()
            drawTags()
            return
        }
        val s = source?.invoke(context) ?: Trip.snapshot(context)
        val tag = if (source == null && s?.active == true) TripLog.currentTag(context) else TripTag.NONE
        title?.text = (context.getString(if (s == null || s.active) R.string.dash_card_trip else R.string.dash_card_trip_last) +
            if (tag == TripTag.NONE) "" else " · " + context.getString(tag.labelRes)).uppercase(Locale.getDefault())
        drawn?.let { it.set(s, Trip.miles(view.context)); return }
        body.empty = s == null
        if (s == null) {
            distance.text = context.getString(R.string.trip_none)
            sub.text = context.getString(R.string.trip_none_hint)
            sub.maxLines = 2
            return
        }
        sub.maxLines = 1
        val miles = Trip.miles(view.context)
        distance.text = withUnit(number(if (miles) s.meters / 1609.344 else s.meters / 1000.0), if (miles) "mi" else "km")
        sub.text = when {
            s.active -> context.getString(R.string.trip_since, time(s.startWall))
            else -> DateUtils.formatDateRange(context, s.startWall, s.endWall, DateUtils.FORMAT_SHOW_TIME or
                (if (DateUtils.isToday(s.endWall)) 0 else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL or DateUtils.FORMAT_NO_YEAR))
        }
        values[0].text = duration(s.drivingMs)
        values[1].text = duration(s.totalMs)
        values[2].text = speed(s.avgKmh, miles)
        values[3].text = speed(s.maxKmh.takeIf { it > 0f }, miles)
    }

    private fun time(ms: Long) = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(ms))

    private fun number(v: Double): String =
        if (v < 100) String.format(Locale.getDefault(), "%.1f", v) else String.format(Locale.getDefault(), "%d", v.toLong())

    /** "12,4 km" con l'unita' piu' piccola. */
    private fun withUnit(n: String, unit: String): CharSequence =
        SpannableString("$n $unit").apply { setSpan(RelativeSizeSpan(0.5f), n.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }

    private fun duration(ms: Long): String {
        val min = (ms / 60_000L).toInt()
        return if (min < 60) context.getString(R.string.trip_min, min) else context.getString(R.string.trip_hm, min / 60, min % 60)
    }

    private fun speed(kmh: Float?, miles: Boolean): String {
        kmh ?: return "—"
        return if (miles) "${(kmh / Trip.KM_PER_MILE).roundToInt()} mph" else "${kmh.roundToInt()} km/h"
    }

    /**
     * Impaginazione del contenuto (figli: chilometri, sottotitolo, righe). Le viste che non ci
     * stanno restano a misura zero: niente cambi di visibilita' durante la misura, che
     * richiederebbero un'altra impaginazione a ogni passaggio.
     */
    private inner class Body(context: Context) : ViewGroup(context) {
        var empty = false
            set(v) { if (field != v) { field = v; requestLayout() } }
        private var wide = false
        private val shown = BooleanArray(6)

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val hMode = MeasureSpec.getMode(heightMeasureSpec)
            val h = if (hMode == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else MeasureSpec.getSize(heightMeasureSpec)
            wide = !empty && w >= dp(WIDE_DP)
            val gap = dp(12)
            val colW = if (wide) (w - gap) / 2 else w
            fun exact(v: Int) = MeasureSpec.makeMeasureSpec(v, MeasureSpec.EXACTLY)
            val wrap = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            distance.measure(exact(colW), exact(dp(if (empty) 28 else 36)))
            sub.measure(exact(colW), wrap)
            rows.forEach { it.measure(exact(colW), wrap) }
            shown.fill(false)
            shown[0] = true
            var used: Int
            if (wide) {
                shown[1] = distance.measuredHeight + sub.measuredHeight <= h
                var right = 0
                rows.forEachIndexed { i, r -> if (right + r.measuredHeight <= h) { right += r.measuredHeight; shown[2 + i] = true } }
                used = maxOf(distance.measuredHeight + if (shown[1]) sub.measuredHeight else 0, right)
            } else {
                used = distance.measuredHeight
                if (empty) {
                    shown[1] = used + sub.measuredHeight <= h
                    if (shown[1]) used += sub.measuredHeight
                } else {
                    var all = true
                    rows.forEachIndexed { i, r ->
                        if (all && used + r.measuredHeight <= h) { used += r.measuredHeight; shown[2 + i] = true } else all = false
                    }
                    // Il sottotitolo (orari) solo se ci sono gia' tutte le righe.
                    shown[1] = all && used + sub.measuredHeight <= h
                    if (shown[1]) used += sub.measuredHeight
                }
            }
            setMeasuredDimension(w, if (hMode == MeasureSpec.EXACTLY) h else used)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val h = b - t
            val views = listOf<View>(distance, sub) + rows
            fun place(v: View, x: Int, y: Int) = v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
            views.forEachIndexed { i, v -> if (!shown[i]) v.layout(0, 0, 0, 0) }
            if (wide) {
                val gap = dp(12)
                val leftH = distance.measuredHeight + if (shown[1]) sub.measuredHeight else 0
                var y = (h - leftH) / 2
                place(distance, 0, y); y += distance.measuredHeight
                if (shown[1]) place(sub, 0, y)
                val rightH = rows.indices.filter { shown[2 + it] }.sumOf { rows[it].measuredHeight }
                y = (h - rightH) / 2
                val x = distance.measuredWidth + gap
                rows.forEachIndexed { i, row -> if (shown[2 + i]) { place(row, x, y); y += row.measuredHeight } }
            } else {
                val order = if (empty) listOf(0, 1) else listOf(0, 2, 3, 4, 5, 1)
                val used = order.filter { shown[it] }.sumOf { views[it].measuredHeight }
                var y = ((h - used) / 2).coerceAtLeast(0)
                for (i in order) if (shown[i]) { place(views[i], 0, y); y += views[i].measuredHeight }
            }
        }
    }

    companion object {
        /** Da questa larghezza (dp) chilometri a sinistra e righe a destra. */
        const val WIDE_DP = 300
        /** I totali del mese restano cosi' a lungo, poi torna il viaggio. */
        private const val BACK_MS = 30_000L
        /** Altezza dei pulsanti dell'etichetta, e quella sotto cui i totali non si leggono piu'. */
        private const val TAG_DP = 48
        private const val MONTH_MIN_DP = 30
    }
}
