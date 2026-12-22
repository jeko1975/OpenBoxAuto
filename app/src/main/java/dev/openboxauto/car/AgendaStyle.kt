package dev.openboxauto.car

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import androidx.annotation.StringRes
import dev.openboxauto.Agenda
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.Weather
import dev.openboxauto.tr
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Calendar
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Stili della scheda "Agenda", scelti nelle impostazioni sul telefono (valgono per l'auto e per
 * la dashboard del telefono), come quelli delle altre schede. L'elenco e' quello di sempre (lo
 * costruisce il cruscotto); gli altri li disegna [AgendaView].
 */
object AgendaStyle {
    const val KEY = "agenda_style"

    /** [id] e' il valore salvato nelle preferenze; nome e descrizione sono tradotti. */
    class Style(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Style("list", R.string.info_agenda_list, R.string.info_agenda_list_hint),
        Style("next", R.string.info_agenda_next, R.string.info_agenda_next_hint),
        Style("timeline", R.string.info_agenda_timeline, R.string.info_agenda_timeline_hint),
        Style("days", R.string.info_agenda_days, R.string.info_agenda_days_hint),
        Style("tiles", R.string.info_agenda_tiles, R.string.info_agenda_tiles_hint),
    )

    /** Stile salvato; un valore sconosciuto torna all'elenco (lo stile di sempre). */
    fun get(context: Context): String {
        val id = LauncherPrefs.prefs(context).getString(KEY, null)
        return if (all.any { it.id == id }) id!! else "list"
    }

    fun set(context: Context, id: String) {
        LauncherPrefs.prefs(context).edit().putString(KEY, id).apply()
    }

    fun label(context: Context): String = all.first { it.id == get(context) }.label
}

/**
 * Agenda disegnata negli stili non elenco: Prossimo (il primo impegno in grande, con il conto
 * alla rovescia o l'anello di quanto ne e' passato), Linea del tempo (pallini su una linea, quello
 * in corso pulsa), Calendario (foglietto con giorno e numero accanto a ogni impegno) e Riquadri
 * (un riquadro per impegno, affiancati). Il cruscotto chiama [set] ogni minuto; in piu' la vista
 * si ridisegna da sola ogni minuto per i conti alla rovescia, e a 30 fotogrammi al secondo solo
 * mentre c'e' un impegno in corso da far pulsare.
 */
class AgendaView(context: Context, private val kind: String, private val accent: Int) : View(context) {

    private val d = resources.displayMetrics.density
    private val clock = IconClock(this)
    private var events: List<Agenda.Event> = emptyList()

    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()

    private val minute = object : Runnable {
        override fun run() { invalidate(); updateClock(); postDelayed(this, 60_000L - System.currentTimeMillis() % 60_000L) }
    }

    fun set(list: List<Agenda.Event>) {
        events = list
        updateClock()
        invalidate()
    }

    private fun inProgress(e: Agenda.Event, now: Long = System.currentTimeMillis()) = !e.allDay && e.begin <= now && e.end > now

    /** L'animazione gira solo dove si vede: Prossimo e Linea del tempo con un impegno in corso. */
    private fun updateClock() = clock.update(isAttachedToWindow && (kind == "timeline" || kind == "next") && events.any { inProgress(it) })

    override fun onAttachedToWindow() { super.onAttachedToWindow(); updateClock(); post(minute) }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); updateClock() }
    override fun onDetachedFromWindow() { removeCallbacks(minute); clock.stop(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        if (width < 20 || height < 20) return
        if (events.isEmpty()) { drawEmpty(c); return }
        when (kind) {
            "next" -> drawNext(c)
            "timeline" -> drawTimeline(c)
            "days" -> drawDays(c)
            else -> drawTiles(c)
        }
    }

    // ---- testi ----

    private fun line(c: Canvas, s: String, x: Float, y: Float, size: Float, maxW: Float, color: Int,
                     face: Typeface = Typeface.DEFAULT, align: Paint.Align = Paint.Align.LEFT, minSize: Float = 10 * d) {
        if (maxW <= 0) return
        text.typeface = face
        text.textAlign = align
        text.color = color
        text.textSize = size
        val w = text.measureText(s)
        if (w > maxW && w > 0) text.textSize = max(minSize, size * maxW / w)
        c.drawText(TextUtils.ellipsize(s, text, maxW, TextUtils.TruncateAt.END).toString(), x, y, text)
    }

    /** Testo su due righe al massimo (spezzato a parole), tagliato in fondo. */
    private fun twoLines(c: Canvas, s: String, x: Float, y: Float, size: Float, maxW: Float, color: Int, face: Typeface): Int {
        text.typeface = face; text.textSize = size; text.textAlign = Paint.Align.LEFT; text.color = color
        val n = text.breakText(s, true, maxW, null)
        if (n >= s.length) { c.drawText(s, x, y, text); return 1 }
        val cut = s.lastIndexOf(' ', n).takeIf { it > 0 } ?: n
        c.drawText(s.substring(0, cut), x, y, text)
        val rest = s.substring(cut).trim()
        c.drawText(TextUtils.ellipsize(rest, text, maxW, TextUtils.TruncateAt.END).toString(), x, y + size * 1.2f, text)
        return 2
    }

    private fun weekday(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).dayOfWeek
        .getDisplayName(TextStyle.SHORT, Locale.getDefault()).trimEnd('.').replaceFirstChar { it.uppercase() }

    private fun dayOfMonth(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.DAY_OF_MONTH)

    private fun isToday(ms: Long) = android.text.format.DateUtils.isToday(ms)

    private fun span(ms: Long): String {
        val min = ((ms + 59_999L) / 60_000L).toInt()
        return if (min < 60) context.getString(R.string.trip_min, min) else context.getString(R.string.trip_hm, min / 60, min % 60)
    }

    /** "tra 25 min", "fino alle 13:30", oppure l'etichetta del giorno se manca piu' di un giorno. */
    private fun countdown(e: Agenda.Event): String {
        val now = System.currentTimeMillis()
        if (e.allDay) return Agenda.whenLabel(e) + " · " + context.getString(R.string.info_agenda_all_day)
        if (inProgress(e, now)) return context.getString(R.string.info_agenda_until, Weather.timeLabel(e.end))
        val left = e.begin - now
        return if (left < 24 * 3600_000L) context.getString(R.string.info_agenda_in, span(left)) + " · " + Weather.timeLabel(e.begin)
        else Agenda.whenLabel(e)
    }

    private fun drawEmpty(c: Canvas) {
        line(c, context.getString(R.string.dash_no_events), 0f, height / 2f, 22 * d, width.toFloat(), Color.WHITE, Typeface.DEFAULT_BOLD)
        line(c, context.getString(R.string.dash_next_7_days), 0f, height / 2f + 18 * d, 12 * d, width.toFloat(), MUTED)
    }

    /** Foglietto del calendario: fascia col giorno della settimana, numero grande sotto. */
    private fun badge(c: Canvas, ms: Long, x: Float, y: Float, w: Float, h: Float) {
        val today = isToday(ms)
        rect.set(x, y, x + w, y + h)
        fill.color = 0xFF20262E.toInt()
        c.drawRoundRect(rect, 6 * d, 6 * d, fill)
        val band = h * 0.32f
        c.save()
        c.clipRect(x, y, x + w, y + band)
        fill.color = if (today) accent else 0xFF3A424C.toInt()
        c.drawRoundRect(rect, 6 * d, 6 * d, fill)
        c.restore()
        line(c, weekday(ms).uppercase(Locale.getDefault()), x + w / 2, y + band * 0.76f, band * 0.68f, w - 4 * d,
            if (today) 0xFF0B1A22.toInt() else Color.WHITE, Typeface.DEFAULT_BOLD, Paint.Align.CENTER, 7 * d)
        line(c, dayOfMonth(ms).toString(), x + w / 2, y + band + (h - band) * 0.78f, (h - band) * 0.72f, w - 4 * d,
            Color.WHITE, Typeface.DEFAULT_BOLD, Paint.Align.CENTER, 8 * d)
    }

    // ---- Prossimo ----

    private fun drawNext(c: Canvas) {
        val e = events[0]
        val now = System.currentTimeMillis()
        val side = min(height.toFloat() * 0.92f, width * 0.3f)
        val top = (height - side) / 2
        if (inProgress(e, now)) {
            // Anello: quanto dell'impegno e' passato; il pallino pulsa.
            val thick = side * 0.1f
            val r = side / 2 - thick / 2
            val cx = side / 2
            val cy = height / 2f
            rect.set(cx - r, cy - r, cx + r, cy + r)
            stroke.strokeWidth = thick
            stroke.color = 0x24FFFFFF
            c.drawArc(rect, 0f, 360f, false, stroke)
            val frac = ((now - e.begin).toFloat() / max(1L, e.end - e.begin)).coerceIn(0f, 1f)
            stroke.color = accent
            c.drawArc(rect, -90f, max(2f, 360f * frac), false, stroke)
            val pulse = 0.5f + 0.5f * sin(clock.t * 4f)
            fill.color = accent
            fill.alpha = (120 + 135 * pulse).toInt()
            c.drawCircle(cx, cy - side * 0.1f, side * (0.06f + 0.025f * pulse), fill)
            fill.alpha = 255
            line(c, span(e.end - now), cx, cy + side * 0.2f, side * 0.17f, (r - thick) * 1.8f, Color.WHITE, Typeface.DEFAULT_BOLD, Paint.Align.CENTER, 8 * d)
        } else {
            badge(c, e.begin, (side - side * 0.82f) / 2, top + side * 0.09f, side * 0.82f, side * 0.82f)
        }
        val left = side + 12 * d
        val w = width - left
        val big = min(19 * d, height * 0.24f)
        val small = min(13 * d, height * 0.16f)
        var y = height / 2f - big * 0.55f
        val second = events.getOrNull(1)
        val extra = e.place ?: second?.let { "${context.getString(R.string.info_agenda_then)}: ${Agenda.whenLabel(it)} · ${it.title}" }
        if (extra == null) y += small * 0.6f
        line(c, e.title, left, y, big, w, Color.WHITE, Typeface.DEFAULT_BOLD, minSize = 13 * d)
        y += small * 1.55f
        line(c, countdown(e), left, y, small, w, accent, Typeface.DEFAULT_BOLD)
        if (extra != null) {
            y += small * 1.45f
            line(c, extra, left, y, small * 0.92f, w, MUTED)
        }
    }

    // ---- Linea del tempo ----

    private fun drawTimeline(c: Canvas) {
        val now = System.currentTimeMillis()
        val rowH = max(22 * d, min(34 * d, height / 3f))
        val n = min(events.size, max(1, (height / rowH).toInt()))
        val top = (height - n * rowH) / 2
        val timeW = min(width * 0.27f, 84 * d)
        val lineX = timeW + 10 * d
        val dot = max(3.5f * d, rowH * 0.13f)
        stroke.strokeWidth = 2 * d
        stroke.color = 0x33FFFFFF
        if (n > 1) c.drawLine(lineX, top + rowH / 2, lineX, top + rowH * (n - 0.5f), stroke)
        val size = min(15 * d, rowH * 0.48f)
        for (i in 0 until n) {
            val e = events[i]
            val cy = top + rowH * (i + 0.5f)
            val live = inProgress(e, now)
            line(c, Agenda.whenLabel(e), timeW, cy + size * 0.35f, size * 0.88f, timeW, accent, Typeface.DEFAULT_BOLD, Paint.Align.RIGHT, 9 * d)
            if (live) {
                val pulse = 0.5f + 0.5f * sin(clock.t * 4f)
                fill.color = accent
                fill.alpha = (90 * (1 - pulse)).toInt() + 30
                c.drawCircle(lineX, cy, dot * (1.6f + 1.2f * pulse), fill)
                fill.alpha = 255
                c.drawCircle(lineX, cy, dot, fill)
            } else {
                fill.color = if (i == 0) accent else 0xFF0E1216.toInt()
                c.drawCircle(lineX, cy, dot, fill)
                stroke.color = accent
                stroke.strokeWidth = 1.6f * d
                c.drawCircle(lineX, cy, dot, stroke)
                stroke.color = 0x33FFFFFF
                stroke.strokeWidth = 2 * d
            }
            val tx = lineX + dot + 10 * d
            line(c, e.title, tx, cy + size * 0.35f, size, width - tx, Color.WHITE, if (i == 0) Typeface.DEFAULT_BOLD else Typeface.DEFAULT)
        }
    }

    // ---- Calendario: foglietto accanto a ogni impegno ----

    private fun drawDays(c: Canvas) {
        // Quanti ne stanno con righe di almeno 34 dp; le righe si prendono tutta l'altezza (al massimo 56 dp).
        val n = min(events.size, max(1, (height / (34 * d)).toInt()))
        val rowH = min(height.toFloat() / n, 56 * d)
        val top = (height - n * rowH) / 2
        val bh = rowH * 0.84f
        val bw = bh * 0.92f
        for (i in 0 until n) {
            val e = events[i]
            val y = top + i * rowH
            badge(c, e.begin, 0f, y + (rowH - bh) / 2, bw, bh)
            val tx = bw + 10 * d
            val w = width - tx
            val size = min(15 * d, rowH * 0.36f)
            val sub = (if (e.allDay) context.getString(R.string.info_agenda_all_day)
                else if (inProgress(e)) context.getString(R.string.info_agenda_until, Weather.timeLabel(e.end))
                else "${Weather.timeLabel(e.begin)}–${Weather.timeLabel(e.end)}") + (e.place?.let { " · $it" } ?: "")
            line(c, e.title, tx, y + rowH * 0.47f, size, w, Color.WHITE, Typeface.DEFAULT_BOLD)
            line(c, sub, tx, y + rowH * 0.47f + size * 1.15f, size * 0.8f, w, MUTED, minSize = 9 * d)
        }
    }

    // ---- Riquadri affiancati ----

    private fun drawTiles(c: Canvas) {
        val gap = 6 * d
        val n = min(events.size, max(1, ((width + gap) / (90 * d + gap)).toInt()).coerceAtMost(3))
        val tw = (width - gap * (n - 1)) / n
        val th = height.toFloat()
        val pad = 7 * d
        for (i in 0 until n) {
            val e = events[i]
            val x = i * (tw + gap)
            rect.set(x, 0f, x + tw, th)
            fill.color = if (inProgress(e)) 0x2E6FD3FF else 0x16FFFFFF
            c.drawRoundRect(rect, 8 * d, 8 * d, fill)
            fill.color = if (isToday(e.begin)) accent else 0xFF5A636E.toInt()
            rect.set(x, 0f, x + 3 * d, th)
            c.save(); c.clipRect(rect)
            rect.set(x, 0f, x + tw, th); c.drawRoundRect(rect, 8 * d, 8 * d, fill)
            c.restore()
            val head = min(12 * d, th * 0.17f)
            val dayLabel = if (isToday(e.begin)) context.getString(R.string.info_today)
                else "${weekday(e.begin)} ${dayOfMonth(e.begin)}"
            line(c, dayLabel.uppercase(Locale.getDefault()), x + pad, pad + head * 0.85f, head * 0.9f, tw - 2 * pad, MUTED, Typeface.DEFAULT_BOLD, minSize = 8 * d)
            val time = when {
                e.allDay -> context.getString(R.string.info_agenda_all_day)
                inProgress(e) -> context.getString(R.string.info_agenda_in_progress)
                else -> Weather.timeLabel(e.begin)
            }
            val ts = min(18 * d, th * 0.24f)
            line(c, time, x + pad, pad + head + ts * 1.05f, ts, tw - 2 * pad, accent, Typeface.DEFAULT_BOLD, minSize = 9 * d)
            val title = min(13 * d, th * 0.17f)
            twoLines(c, e.title, x + pad, pad + head + ts * 1.15f + title * 1.25f, title, tw - 2 * pad, Color.WHITE, Typeface.DEFAULT)
        }
    }

    private companion object {
        const val MUTED = 0xFF9AA3AD.toInt()
    }
}
