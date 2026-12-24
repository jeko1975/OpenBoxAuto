package dev.openboxauto.car

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.annotation.StringRes
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.Trip
import dev.openboxauto.tr
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Stili della scheda "Viaggio", scelti nelle impostazioni sul telefono (valgono per l'auto e per
 * la dashboard del telefono), come quelli delle altre schede. Il classico e' [TripCard] com'era;
 * gli altri li disegna [TripView].
 */
object TripStyle {
    const val KEY = "trip_style"

    /** [id] e' il valore salvato nelle preferenze; nome e descrizione sono tradotti. */
    class Style(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Style("classic", R.string.info_trip_classic, R.string.info_trip_classic_hint),
        Style("tiles", R.string.info_trip_tiles, R.string.info_trip_tiles_hint),
        Style("odometer", R.string.info_trip_odometer, R.string.info_trip_odometer_hint),
        Style("ring", R.string.info_trip_ring, R.string.info_trip_ring_hint),
        Style("bars", R.string.info_trip_bars, R.string.info_trip_bars_hint),
    )

    /** Stile salvato; un valore sconosciuto torna al classico (lo stile di sempre). */
    fun get(context: Context): String {
        val id = LauncherPrefs.prefs(context).getString(KEY, null)
        return if (all.any { it.id == id }) id!! else "classic"
    }

    fun set(context: Context, id: String) {
        LauncherPrefs.prefs(context).edit().putString(KEY, id).apply()
    }

    fun label(context: Context): String = all.first { it.id == get(context) }.label
}

/**
 * Scheda Viaggio disegnata negli stili non classici: Riquadri (quattro numeri in riquadri),
 * Contachilometri (rulli che girano come quelli dell'auto, decimi in evidenza), Anello (quota del
 * tempo passato a guidare) e Barre (guida, media e massima in barre). I numeri nuovi arrivano
 * con un'animazione breve; [set] lo chiama il cruscotto ogni secondo.
 */
class TripView(context: Context, private val kind: String, private val accent: Int) : View(context) {

    private val d = resources.displayMetrics.density
    private var s: Trip.Snapshot? = null
    private var miles = false
    private var look: TripLook? = null

    /** Valori mostrati, che corrono verso quelli veri: decimi di km (o mi) e quota di guida. */
    private var tenths = 0f
    private var share = 0f
    private var avgFrac = 0f
    private var maxFrac = 0f
    private var anim: ValueAnimator? = null

    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()
    private val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val mono = Typeface.create("sans-serif-condensed", Typeface.BOLD)

    /**
     * Chiamata ogni secondo. A viaggio in corso le durate cambiano sempre, ma si ridisegna solo se
     * cambia qualcosa che si vede ([TripLook]) e si anima solo se c'e' un salto da percorrere.
     */
    fun set(snapshot: Trip.Snapshot?, miles: Boolean) {
        if (snapshot == s && miles == this.miles) return
        s = snapshot
        this.miles = miles
        val t = snapshot ?: run { anim?.cancel(); look = null; tenths = 0f; share = 0f; avgFrac = 0f; maxFrac = 0f; invalidate(); return }
        val to = TripLook.of(t, miles, rolls = kind == "odometer")
        if (to == look) return
        look = to
        val (toTenths, toShare, toAvg, toMax) = TripLook.targets(t, miles)
        val from = floatArrayOf(tenths, share, avgFrac, maxFrac)
        anim?.cancel()
        val still = !TripLook.jumps(kind, from, floatArrayOf(toTenths, toShare, toAvg, toMax))
        if (still || !isAttachedToWindow || CarScreen.hides(this)) { tenths = toTenths; share = toShare; avgFrac = toAvg; maxFrac = toMax; invalidate(); return }
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val f = it.animatedValue as Float
                tenths = from[0] + (toTenths - from[0]) * f
                share = from[1] + (toShare - from[1]) * f
                avgFrac = from[2] + (toAvg - from[2]) * f
                maxFrac = from[3] + (toMax - from[3]) * f
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() { anim?.cancel(); look = null; super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        if (width < 20 || height < 20) return
        val t = s
        if (t == null) { drawEmpty(c); return }
        when (kind) {
            "tiles" -> drawTiles(c, t)
            "odometer" -> drawOdometer(c, t)
            "ring" -> drawRing(c, t)
            else -> drawBars(c, t)
        }
    }

    // ---- testi ----

    private fun unit() = if (miles) "mi" else "km"

    private fun distance(v: Float): String {
        val x = v / 10f
        return if (x < 100) String.format(Locale.getDefault(), "%.1f", x) else String.format(Locale.getDefault(), "%d", x.toLong())
    }

    private fun duration(ms: Long): String {
        val min = (ms / 60_000L).toInt()
        return if (min < 60) context.getString(R.string.trip_min, min) else context.getString(R.string.trip_hm, min / 60, min % 60)
    }

    private fun speed(kmh: Float?): String {
        kmh ?: return "—"
        return if (miles) "${(kmh / Trip.KM_PER_MILE).roundToInt()} mph" else "${kmh.roundToInt()} km/h"
    }

    private fun label(@StringRes id: Int) = context.getString(id)

    /** Testo su una riga: grandezza [size] ridotta finche' non sta in [maxW], poi tagliato. */
    private fun line(c: Canvas, s: String, x: Float, y: Float, size: Float, maxW: Float, color: Int,
                     face: Typeface = Typeface.DEFAULT, align: Paint.Align = Paint.Align.LEFT, minSize: Float = 9 * d) {
        text.typeface = face
        text.textAlign = align
        text.color = color
        text.textSize = size
        val w = text.measureText(s)
        if (w > maxW && w > 0) text.textSize = max(minSize, size * maxW / w)
        val shown = TextUtils.ellipsize(s, text, maxW, TextUtils.TruncateAt.END).toString()
        c.drawText(shown, x, y, text)
    }

    private fun drawEmpty(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        line(c, label(R.string.trip_none), cx, cy, 17 * d, width.toFloat(), Color.WHITE, align = Paint.Align.CENTER)
        line(c, label(R.string.trip_none_hint), cx, cy + 18 * d, 11 * d, width.toFloat(), MUTED, align = Paint.Align.CENTER)
    }

    // ---- Riquadri: distanza, guida, media, massima ----

    private fun drawTiles(c: Canvas, t: Trip.Snapshot) {
        val gap = 6 * d
        val inRow = width > height * 3.2f
        val cols = if (inRow) 4 else 2
        val rows = if (inRow) 1 else 2
        val tw = (width - gap * (cols - 1)) / cols
        val th = (height - gap * (rows - 1)) / rows
        val items = listOf(
            Triple(label(R.string.trip_distance), "${distance(tenths)} ${unit()}", accent),
            Triple(label(R.string.trip_driving), duration(t.drivingMs), Color.WHITE),
            Triple(label(R.string.trip_avg), speed(t.avgKmh), Color.WHITE),
            Triple(label(R.string.trip_max), speed(t.maxKmh.takeIf { it > 0f }), SpeedStyle.color(t.maxKmh.takeIf { it > 0f })),
        )
        items.forEachIndexed { i, (name, value, color) ->
            val x = (i % cols) * (tw + gap)
            val y = (i / cols) * (th + gap)
            rect.set(x, y, x + tw, y + th)
            fill.color = 0x16FFFFFF
            c.drawRoundRect(rect, 8 * d, 8 * d, fill)
            val pad = 7 * d
            val labelSize = min(10 * d, th * 0.26f)
            line(c, name.uppercase(Locale.getDefault()), x + pad, y + pad + labelSize * 0.85f, labelSize, tw - 2 * pad, MUTED)
            val valueSize = min(th * 0.46f, 22 * d)
            line(c, value, x + pad, y + th - pad - valueSize * 0.08f, valueSize, tw - 2 * pad, color, Typeface.DEFAULT_BOLD)
        }
    }

    // ---- Contachilometri a rulli ----

    private fun drawOdometer(c: Canvas, t: Trip.Snapshot) {
        val digits = 5 // 4 interi + 1 decimale
        val infoH = min(14 * d, height * 0.24f)
        val unitW = 22 * d
        val gap = 3 * d
        val boxH = min(height - infoH - 8 * d, (width - unitW - gap * digits) / digits * 1.45f)
        val boxW = boxH / 1.45f
        val total = digits * boxW + (digits - 1) * gap + 4 * d + unitW
        var x = (width - total) / 2f
        val top = (height - infoH - 6 * d - boxH) / 2f
        val v = tenths.coerceIn(0f, 99999f)
        for (i in 0 until digits) {
            val place = digits - 1 - i // 0 = decimi
            val p = pow10(place)
            val digit = floor(v / p).toInt() % 10
            // Rullo: l'ultimo gira sempre col valore; gli altri solo mentre quello a destra passa da 9 a 0.
            val below = v % p
            val roll = if (place == 0) v - floor(v) else max(0f, below - (p - 1))
            val decimal = place == 0
            rect.set(x, top, x + boxW, top + boxH)
            fill.color = if (decimal) accent else 0xFF0E1216.toInt()
            c.drawRoundRect(rect, 4 * d, 4 * d, fill)
            c.save()
            c.clipRect(rect)
            text.typeface = mono
            text.textAlign = Paint.Align.CENTER
            text.textSize = boxH * 0.78f
            text.color = if (decimal) 0xFF12161B.toInt() else Color.WHITE
            val base = top + boxH / 2 + text.textSize * 0.36f
            c.drawText(digit.toString(), x + boxW / 2, base - roll * boxH, text)
            c.drawText(((digit + 1) % 10).toString(), x + boxW / 2, base - roll * boxH + boxH, text)
            // Ombra sopra e sotto: sembra un tamburo.
            fill.shader = LinearGradient(0f, top, 0f, top + boxH,
                intArrayOf(0x99000000.toInt(), 0x00000000, 0x00000000, 0x99000000.toInt()), floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(rect, fill)
            fill.shader = null
            c.restore()
            stroke.strokeWidth = 1 * d
            stroke.color = 0x33FFFFFF
            c.drawRoundRect(rect, 4 * d, 4 * d, stroke)
            x += boxW + gap
            if (place == 1) x += 2 * d
        }
        line(c, unit(), x + 2 * d, top + boxH * 0.9f, min(14 * d, boxH * 0.4f), unitW, MUTED)
        val info = "${label(R.string.trip_driving)} ${duration(t.drivingMs)} · ${label(R.string.trip_avg)} ${speed(t.avgKmh)} · " +
            "${label(R.string.trip_max)} ${speed(t.maxKmh.takeIf { it > 0f })}"
        line(c, info, width / 2f, height - infoH * 0.25f, infoH * 0.8f, width.toFloat(), MUTED, align = Paint.Align.CENTER)
    }

    private fun pow10(n: Int): Float { var r = 1f; repeat(n) { r *= 10f }; return r }

    // ---- Anello: quota di tempo alla guida, distanza al centro ----

    private fun drawRing(c: Canvas, t: Trip.Snapshot) {
        val side = min(height.toFloat(), width * 0.42f)
        val thick = side * 0.11f
        val r = side / 2 - thick / 2
        val cx = side / 2
        val cy = height / 2f
        rect.set(cx - r, cy - r, cx + r, cy + r)
        stroke.strokeWidth = thick
        stroke.color = 0x24FFFFFF
        c.drawArc(rect, 0f, 360f, false, stroke)
        stroke.color = accent
        if (share > 0.005f) c.drawArc(rect, -90f, 360f * share, false, stroke)
        val inner = (r - thick) * 2
        line(c, distance(tenths), cx, cy + side * 0.07f, side * 0.26f, inner, Color.WHITE, Typeface.DEFAULT_BOLD, Paint.Align.CENTER)
        line(c, unit(), cx, cy + side * 0.25f, side * 0.12f, inner, MUTED, align = Paint.Align.CENTER)
        // A destra le righe, quante ne stanno.
        val left = side + 12 * d
        val colW = width - left
        if (colW < 40 * d) return
        val rows = listOf(
            Triple(R.string.trip_driving, duration(t.drivingMs), accent),
            Triple(R.string.trip_total, duration(t.totalMs), Color.WHITE),
            Triple(R.string.trip_avg, speed(t.avgKmh), Color.WHITE),
            Triple(R.string.trip_max, speed(t.maxKmh.takeIf { it > 0f }), Color.WHITE),
        )
        val rowH = max(15 * d, min(22 * d, height / 4.4f))
        val n = min(rows.size, (height / rowH).toInt())
        var y = (height - n * rowH) / 2 + rowH * 0.72f
        val size = rowH * 0.62f
        for (i in 0 until n) {
            val (name, value, color) = rows[i]
            line(c, label(name), left, y, size, colW * 0.55f, MUTED)
            line(c, value, width.toFloat(), y, size, colW * 0.45f, color, Typeface.DEFAULT_BOLD, Paint.Align.RIGHT)
            y += rowH
        }
    }

    // ---- Barre: distanza a sinistra; guida su totale, media e massima su 160 km/h ----

    private fun drawBars(c: Canvas, t: Trip.Snapshot) {
        val wideEnough = width > 260 * d
        var left = 0f
        if (wideEnough) {
            val colW = width * 0.32f
            line(c, distance(tenths), 0f, height / 2f + 6 * d, min(34 * d, height * 0.42f), colW, Color.WHITE, light)
            line(c, unit(), 0f, height / 2f + 22 * d, 12 * d, colW, MUTED)
            left = colW + 10 * d
        }
        val maxKmh = t.maxKmh.takeIf { it > 0f }
        val bars = listOf(
            Triple("${label(R.string.trip_driving)} ${duration(t.drivingMs)} / ${duration(t.totalMs)}", share, accent),
            Triple("${label(R.string.trip_avg)} ${speed(t.avgKmh)}", avgFrac, SpeedStyle.color(t.avgKmh)),
            Triple("${label(R.string.trip_max)} ${speed(maxKmh)}", maxFrac, SpeedStyle.color(maxKmh)),
        ).let { if (wideEnough) it else listOf(Triple("${distance(tenths)} ${unit()}", -1f, accent)) + it }
        val rowH = height / bars.size.toFloat()
        val barH = max(4 * d, min(7 * d, rowH * 0.2f))
        val w = width - left
        bars.forEachIndexed { i, (caption, frac, color) ->
            val y0 = i * rowH
            val textSize = min(12 * d, rowH * 0.42f)
            if (frac < 0f) {
                line(c, caption, left, y0 + rowH * 0.72f, rowH * 0.62f, w, Color.WHITE, Typeface.DEFAULT_BOLD)
                return@forEachIndexed
            }
            line(c, caption, left, y0 + textSize + (rowH - textSize - barH - 4 * d) / 2, textSize, w, MUTED)
            val by = y0 + rowH - barH - (rowH - textSize - barH - 4 * d) / 2
            rect.set(left, by, left + w, by + barH)
            fill.color = 0x24FFFFFF
            c.drawRoundRect(rect, barH / 2, barH / 2, fill)
            if (frac > 0.003f) {
                rect.right = left + max(barH, w * frac)
                fill.color = color
                c.drawRoundRect(rect, barH / 2, barH / 2, fill)
            }
        }
    }

    private companion object {
        const val MUTED = 0xFF9AA3AD.toInt()
    }
}

/** Quello che della scheda Viaggio disegnata si vede: due letture con lo stesso [TripLook] danno lo stesso disegno. */
internal data class TripLook(
    val distance: Int, val drivingMin: Long, val totalMin: Long, val avg: Int?, val max: Int,
    val shareBar: Int, val avgBar: Int, val maxBar: Int,
) {
    companion object {
        /** Fondo scala delle barre: come il tachimetro (160 km/h, che in mph sono 100). */
        private const val FULL_KMH = 160f
        /** Passi in cui si divide una barra: piu' fitti non si vedono. */
        private const val STEPS = 400
        /** Parte dell'ultima cifra del contachilometri che si vede girare. */
        private const val ROLL = 20

        /** Decimi di km (o mi), quota di guida, media e massima sul fondo scala. */
        fun targets(t: Trip.Snapshot, miles: Boolean) = floatArrayOf(
            ((if (miles) t.meters / 1609.344 else t.meters / 1000.0) * 10).toFloat(),
            if (t.totalMs > 0) (t.drivingMs.toFloat() / t.totalMs).coerceIn(0f, 1f) else 0f,
            ((t.avgKmh ?: 0f) / FULL_KMH).coerceIn(0f, 1f),
            (t.maxKmh / FULL_KMH).coerceIn(0f, 1f),
        )

        /** [rolls]: contachilometri a rulli, dove si vedono anche le frazioni dell'ultima cifra. */
        fun of(t: Trip.Snapshot, miles: Boolean, rolls: Boolean): TripLook {
            val (tenths, share, avg, max) = targets(t, miles)
            fun speed(kmh: Float) = (if (miles) kmh / Trip.KM_PER_MILE else kmh).roundToInt()
            return TripLook(
                if (rolls) (tenths * ROLL).toInt() else if (tenths < 999.5f) tenths.roundToInt() else (tenths / 10).toInt() * 10,
                t.drivingMs / 60_000L, t.totalMs / 60_000L, t.avgKmh?.let(::speed), speed(t.maxKmh),
                (share * STEPS).toInt(), (avg * STEPS).toInt(), (max * STEPS).toInt(),
            )
        }

        /**
         * C'e' un salto da animare, fra i valori mostrati e quelli nuovi? Un decimo di km o un pelo di
         * barra in piu' si scrivono e basta: non c'e' niente in mezzo da far vedere. I rulli girano sempre.
         */
        fun jumps(kind: String, from: FloatArray, to: FloatArray): Boolean {
            fun far(i: Int, by: Float) = abs(to[i] - from[i]) >= by
            // Due unita' dell'ultima cifra scritta: decimi, e da 100 km in su chilometri interi.
            val number = far(0, if (to[0] < 999.5f) 2f else 20f)
            return when (kind) {
                "odometer" -> far(0, 1f / ROLL)
                "tiles" -> number
                "ring" -> number || far(1, 0.02f)
                else -> number || (1..3).any { far(it, 0.02f) }
            }
        }
    }
}
