package dev.openboxauto.car

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.format.DateFormat
import android.view.View
import androidx.annotation.StringRes
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.tr
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Stili della scheda "Ora", scelti nella configurazione sul telefono (vale per l'auto e per
 * la dashboard del telefono).
 */
object ClockStyle {
    const val KEY = "clock_style"

    /** [id] e' il valore salvato nelle preferenze; nome e descrizione sono tradotti. */
    class Style(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Style("digital", R.string.info_clock_digital, R.string.info_clock_digital_hint),
        Style("seconds", R.string.info_clock_seconds, R.string.info_clock_seconds_hint),
        Style("analog", R.string.info_clock_analog, R.string.info_clock_analog_hint),
        Style("minimal", R.string.info_clock_minimal, R.string.info_clock_minimal_hint),
        Style("flip", R.string.info_clock_flip, R.string.info_clock_flip_hint),
        Style("rings", R.string.info_clock_rings, R.string.info_clock_rings_hint),
        Style("stacked", R.string.info_clock_stacked, R.string.info_clock_stacked_hint),
        Style("segment", R.string.info_clock_segment, R.string.info_clock_segment_hint),
        Style("neon", R.string.info_clock_neon, R.string.info_clock_neon_hint),
    )

    fun get(context: Context): String = LauncherPrefs.prefs(context).getString(KEY, "digital") ?: "digital"

    fun set(context: Context, id: String) {
        LauncherPrefs.prefs(context).edit().putString(KEY, id).apply()
    }

    fun label(context: Context): String = all.firstOrNull { it.id == get(context) }?.label ?: all[0].label
}

/** Quadrante analogico: [numbers] = classico con numeri, altrimenti essenziale. */
class AnalogClockView(context: Context, private val numbers: Boolean, private val accent: Int) : View(context) {

    private val d = resources.displayMetrics.density
    private val face = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x14FFFFFF }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x33FFFFFF; strokeWidth = 1.5f * d }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt(); strokeCap = Paint.Cap.ROUND }
    private val hand = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeCap = Paint.Cap.ROUND }
    private val second = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; strokeCap = Paint.Cap.ROUND }
    private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt(); textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }

    override fun onDraw(canvas: Canvas) {
        val side = min(width, height).toFloat()
        if (side < 20) return
        val cx = width / 2f
        val cy = height / 2f
        val r = side / 2f - 2 * d
        canvas.drawCircle(cx, cy, r, face)
        canvas.drawCircle(cx, cy, r, ring)
        for (i in 0 until 60) {
            val big = i % 5 == 0
            if (!big && (numbers || r < 40 * d)) continue
            if (numbers && r < 48 * d && i % 15 == 0) continue // li' ci sono i numeri
            val a = Math.toRadians(i * 6.0 - 90)
            val outer = r - 4 * d
            val inner = outer - if (big) (if (i % 15 == 0) 0.16f else 0.10f) * r else 0.04f * r
            tick.strokeWidth = (if (big) 2.2f else 1f) * d
            canvas.drawLine(cx + (cos(a) * inner).toFloat(), cy + (sin(a) * inner).toFloat(),
                cx + (cos(a) * outer).toFloat(), cy + (sin(a) * outer).toFloat(), tick)
        }
        if (numbers) {
            // Quadrante piccolo: solo 12, 3, 6, 9, piu' grandi.
            val few = r < 48 * d
            num.textSize = r * if (few) 0.26f else 0.2f
            for (h in 1..12) {
                if (few && h % 3 != 0) continue
                val a = Math.toRadians(h * 30.0 - 90)
                val rr = r * 0.74f
                canvas.drawText("$h", cx + (cos(a) * rr).toFloat(), cy + (sin(a) * rr).toFloat() + num.textSize * 0.35f, num)
            }
        }
        val c = Calendar.getInstance()
        val s = c.get(Calendar.SECOND)
        val m = c.get(Calendar.MINUTE) + s / 60f
        val h = c.get(Calendar.HOUR) + m / 60f
        fun line(p: Paint, deg: Float, len: Float, w: Float, back: Float = 0.12f) {
            p.strokeWidth = w
            val a = Math.toRadians(deg - 90.0)
            canvas.drawLine(cx - (cos(a) * r * back).toFloat(), cy - (sin(a) * r * back).toFloat(),
                cx + (cos(a) * r * len).toFloat(), cy + (sin(a) * r * len).toFloat(), p)
        }
        line(hand, h * 30f, 0.5f, 4.5f * d)
        line(hand, m * 6f, 0.75f, 3f * d)
        line(second, s * 6f, 0.85f, 1.4f * d, 0.18f)
        canvas.drawCircle(cx, cy, 3.5f * d, second)
    }
}

/** Orologio "a palette": ore e minuti su due tessere scure con una riga a meta'. */
class FlipClockView(context: Context) : View(context) {

    private val d = resources.displayMetrics.density
    private val tile = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF22272F.toInt() }
    private val split = Paint().apply { color = 0x990B0E12.toInt(); strokeWidth = 1.5f * d }
    private val digits = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }
    private val colon = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt() }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val gap = 10 * d
        val tw = min((width - gap) / 2f, h * 1.15f)
        val left = (width - (tw * 2 + gap)) / 2f
        val c = Calendar.getInstance()
        // 12 o 24 ore come nelle impostazioni del telefono.
        val hour = if (DateFormat.is24HourFormat(context)) c.get(Calendar.HOUR_OF_DAY) else c.get(Calendar.HOUR).let { if (it == 0) 12 else it }
        val texts = listOf("%02d".format(hour), "%02d".format(c.get(Calendar.MINUTE)))
        digits.textSize = h * 0.62f
        // Tessere strette (4 colonne, schermo diviso): le cifre si rimpiccioliscono per starci,
        // altrimenti debordano e si sovrappongono a quelle dell'altra tessera.
        val fit = tw * 0.86f / digits.measureText("88").coerceAtLeast(1f)
        if (fit < 1f) digits.textSize *= fit
        texts.forEachIndexed { i, t ->
            val x = left + i * (tw + gap)
            rect.set(x, 0f, x + tw, h)
            canvas.drawRoundRect(rect, 10 * d, 10 * d, tile)
            canvas.drawText(t, x + tw / 2f, h / 2f + digits.textSize * 0.36f, digits)
            canvas.drawLine(x, h / 2f, x + tw, h / 2f, split)
        }
        val cx = width / 2f
        canvas.drawCircle(cx, h * 0.38f, 2.5f * d, colon)
        canvas.drawCircle(cx, h * 0.62f, 2.5f * d, colon)
    }
}

/** Ora come nelle impostazioni del telefono: 12 o 24 ore. */
private fun shownHour(context: Context, c: Calendar): Int =
    if (DateFormat.is24HourFormat(context)) c.get(Calendar.HOUR_OF_DAY) else c.get(Calendar.HOUR).let { if (it == 0) 12 else it }

/**
 * Tre anelli che si riempiono: ore (fuori), minuti, secondi (dentro); l'ora in cifre sta
 * accanto, nella scheda (al centro sarebbe troppo piccola).
 * I secondi scorrono fluidi (30 fotogrammi al secondo, solo mentre la scheda si vede).
 */
class RingsClockView(context: Context, private val accent: Int) : View(context) {

    private val d = resources.displayMetrics.density
    private val clock = IconClock(this)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()
    private val colors = intArrayOf(accent, 0xFF5EE0A0.toInt(), 0xFFFF7A6B.toInt())

    override fun onAttachedToWindow() { super.onAttachedToWindow(); clock.update(true) }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); clock.update(true) }
    override fun onDetachedFromWindow() { clock.stop(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        val side = min(width, height).toFloat()
        if (side < 30 * d) return
        val cx = width / 2f
        val cy = height / 2f
        val thick = side * 0.1f
        val gap = thick * 0.35f
        val c = Calendar.getInstance()
        val s = c.get(Calendar.SECOND) + c.get(Calendar.MILLISECOND) / 1000f
        val m = c.get(Calendar.MINUTE) + s / 60f
        val h = c.get(Calendar.HOUR) + m / 60f
        val fractions = floatArrayOf(h / 12f, m / 60f, s / 60f)
        ring.strokeWidth = thick
        for (i in 0 until 3) {
            val r = side / 2f - thick / 2 - i * (thick + gap)
            rect.set(cx - r, cy - r, cx + r, cy + r)
            ring.color = colors[i]
            ring.alpha = 0x2A
            canvas.drawCircle(cx, cy, r, ring)
            ring.alpha = 0xFF
            canvas.drawArc(rect, -90f, 360f * fractions[i], false, ring)
        }
    }
}

/** Ore sopra i minuti, grandi e strette: ore nel colore della scheda, minuti in bianco. */
class StackedClockView(context: Context, private val accent: Int) : View(context) {

    private val hours = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }
    private val minutes = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
    }

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        if (h < 20 || width < 20) return
        val c = Calendar.getInstance()
        // Le due righe si toccano quasi: le cifre senza discendenti lo permettono.
        var size = h * 0.56f
        hours.textSize = size
        val w = hours.measureText("88")
        if (w > width * 0.95f) size *= width * 0.95f / w
        hours.textSize = size
        minutes.textSize = size
        hours.color = accent
        val cx = width / 2f
        val top = (h - size * 1.6f) / 2f
        canvas.drawText("%02d".format(shownHour(context, c)), cx, top + size * 0.74f, hours)
        canvas.drawText("%02d".format(c.get(Calendar.MINUTE)), cx, top + size * 1.56f, minutes)
    }
}

/**
 * Display a 7 segmenti come le sveglie: segmenti accesi rossi, spenti appena visibili,
 * cifre un po' inclinate, i due punti lampeggiano ogni secondo.
 */
class SegmentClockView(context: Context) : View(context) {

    private val on = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFF4F4F.toInt()
        setShadowLayer(4f * resources.displayMetrics.density, 0f, 0f, 0x99FF2020.toInt())
    }
    private val off = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x10FFFFFF }
    private val rect = RectF()

    /** Segmenti a..g accesi per ogni cifra (bit 0 = a ... bit 6 = g). */
    private val digits = intArrayOf(0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F)

    override fun onDraw(canvas: Canvas) {
        val h0 = height.toFloat()
        if (h0 < 20 || width < 40) return
        val c = Calendar.getInstance()
        val hour = shownHour(context, c)
        val text = listOf(hour / 10, hour % 10, c.get(Calendar.MINUTE) / 10, c.get(Calendar.MINUTE) % 10)
        // Misure: cifra larga 0.55 dell'altezza, spazio fra le cifre 0.22, due punti 0.6 della cifra.
        var dh = h0 * 0.86f
        var dw = dh * 0.55f
        fun total() = 4 * dw + 2 * dw * 0.22f + dw * 0.6f
        if (total() > width * 0.92f) { val k = width * 0.92f / total(); dh *= k; dw *= k }
        val t = dw * 0.17f
        var x = (width - total()) / 2f
        val y = (h0 - dh) / 2f
        canvas.save()
        canvas.skew(-0.08f, 0f)
        canvas.translate(h0 * 0.04f, 0f)
        text.forEachIndexed { i, n ->
            if (i == 2) {
                // Due punti: accesi nei secondi pari.
                val p = if (c.get(Calendar.SECOND) % 2 == 0) on else off
                val cxp = x + dw * 0.3f
                canvas.drawCircle(cxp, y + dh * 0.32f, t * 0.6f, p)
                canvas.drawCircle(cxp, y + dh * 0.68f, t * 0.6f, p)
                x += dw * 0.6f
            }
            // Ore da 1 a 9 in 12 ore: niente zero davanti, come le sveglie.
            val blank = i == 0 && n == 0 && !DateFormat.is24HourFormat(context)
            val bits = if (blank) 0 else digits[n]
            for (seg in 0 until 7) {
                val lit = bits and (1 shl seg) != 0
                when (seg) {
                    0 -> rect.set(x + t * 0.7f, y, x + dw - t * 0.7f, y + t)
                    1 -> rect.set(x + dw - t, y + t * 0.7f, x + dw, y + dh / 2 - t * 0.35f)
                    2 -> rect.set(x + dw - t, y + dh / 2 + t * 0.35f, x + dw, y + dh - t * 0.7f)
                    3 -> rect.set(x + t * 0.7f, y + dh - t, x + dw - t * 0.7f, y + dh)
                    4 -> rect.set(x, y + dh / 2 + t * 0.35f, x + t, y + dh - t * 0.7f)
                    5 -> rect.set(x, y + t * 0.7f, x + t, y + dh / 2 - t * 0.35f)
                    else -> rect.set(x + t * 0.7f, y + dh / 2 - t / 2, x + dw - t * 0.7f, y + dh / 2 + t / 2)
                }
                canvas.drawRoundRect(rect, t / 2, t / 2, if (lit) on else off)
            }
            x += dw + if (i == 0 || i == 2) dw * 0.22f else 0f
        }
        canvas.restore()
    }
}

/** Cifre luminose come tubi al neon nel colore della scheda, con l'alone; i due punti lampeggiano. */
class NeonClockView(context: Context, private val accent: Int) : View(context) {

    private val d = resources.displayMetrics.density
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT; typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }
    private val core = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT; typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        if (h < 20 || width < 40) return
        val c = Calendar.getInstance()
        val hh = "%02d".format(shownHour(context, c))
        val mm = "%02d".format(c.get(Calendar.MINUTE))
        var size = h * 0.8f
        glow.textSize = size
        val colonW0 = glow.measureText(":")
        val w0 = glow.measureText(hh) + colonW0 + glow.measureText(mm)
        if (w0 > width * 0.92f) size *= width * 0.92f / w0
        glow.textSize = size
        core.textSize = size
        val colonW = glow.measureText(":")
        val total = glow.measureText(hh) + colonW + glow.measureText(mm)
        var x = (width - total) / 2f
        val base = h / 2f + size * 0.36f
        val blink = c.get(Calendar.SECOND) % 2 == 0
        // Alone largo nel colore della scheda, poi il tubo chiaro con un alone stretto.
        glow.color = accent
        glow.setShadowLayer(max(8f * d, size * 0.22f), 0f, 0f, accent)
        core.color = 0xFFF2F8FF.toInt()
        core.setShadowLayer(max(2f * d, size * 0.04f), 0f, 0f, accent)
        fun part(t: String, lit: Boolean) {
            glow.alpha = if (lit) 0xFF else 0x30
            core.alpha = if (lit) 0xFF else 0x30
            // Due passate dell'alone: da sola una e' troppo tenue sullo schermo dell'auto.
            canvas.drawText(t, x, base, glow)
            canvas.drawText(t, x, base, glow)
            canvas.drawText(t, x, base, core)
            x += glow.measureText(t)
        }
        part(hh, true)
        part(":", blink)
        part(mm, true)
    }
}
