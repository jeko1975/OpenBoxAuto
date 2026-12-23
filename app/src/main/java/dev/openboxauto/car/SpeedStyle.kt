package dev.openboxauto.car

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.annotation.StringRes
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.tr
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Stili del tachimetro nella scheda "Velocita'", scelti nelle impostazioni sul telefono (valgono
 * per l'auto e per la dashboard del telefono), come quelli dell'orologio e della batteria.
 */
object SpeedStyle {
    const val KEY = "speed_style"

    /** [id] e' il valore salvato nelle preferenze; nome e descrizione sono tradotti. */
    class Style(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Style("arc", R.string.info_speed_arc, R.string.info_speed_arc_hint),
        Style("needle", R.string.info_speed_needle, R.string.info_speed_needle_hint),
        Style("car", R.string.info_speed_car, R.string.info_speed_car_hint),
        Style("digital", R.string.info_speed_digital, R.string.info_speed_digital_hint),
        Style("led", R.string.info_speed_led, R.string.info_speed_led_hint),
        Style("tape", R.string.info_speed_tape, R.string.info_speed_tape_hint),
        Style("sign", R.string.info_speed_sign, R.string.info_speed_sign_hint),
        Style("sport", R.string.info_speed_sport, R.string.info_speed_sport_hint),
        Style("neon", R.string.info_speed_neon, R.string.info_speed_neon_hint),
        Style("retro", R.string.info_speed_retro, R.string.info_speed_retro_hint),
    )

    /** Stile salvato; un valore sconosciuto torna all'arco. */
    fun get(context: Context): String {
        val id = LauncherPrefs.prefs(context).getString(KEY, null)
        return if (all.any { it.id == id }) id!! else "arc"
    }

    fun set(context: Context, id: String) {
        LauncherPrefs.prefs(context).edit().putString(KEY, id).apply()
    }

    fun label(context: Context): String = all.first { it.id == get(context) }.label

    const val GREEN = 0xFF5EE0A0.toInt()
    const val AMBER = 0xFFFFC857.toInt()
    const val CORAL = 0xFFFF7A6B.toInt()

    /** Verde sotto i 60 km/h, ambra sotto i 110, corallo oltre (anche in mph: soglie in km/h). */
    fun color(kmh: Float?) = when {
        kmh == null || kmh < 60f -> GREEN
        kmh < 110f -> AMBER
        else -> CORAL
    }
}

/**
 * Tachimetro nello stile [kind] ([SpeedStyle]): arco, lancetta, quadrante d'auto, digitale, LED, nastro, cartello,
 * sportivo, neon o retro'. La
 * velocita' nuova ci arriva con un'animazione breve (lancetta e nastro scorrono). Fondo scala
 * 160 km/h o 100 mph ([miles]).
 */
class SpeedView(context: Context, private val kind: String, private val miles: Boolean) : View(context) {

    private val d = resources.displayMetrics.density
    private val unit = if (miles) "mph" else "km/h"
    private val max = if (miles) 100f else 160f
    private val kmPerUnit = if (miles) dev.openboxauto.Trip.KM_PER_MILE else 1f

    private var value: Int? = null
    private var kmh: Float? = null
    private var shown = 0f
    private var animator: ValueAnimator? = null

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x26FFFFFF }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER
        typeface = when (kind) {
            "digital", "led" -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
            "sign", "sport" -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
            "neon" -> Typeface.create("sans-serif-light", Typeface.NORMAL)
            "retro" -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
            else -> Typeface.create("sans-serif-light", Typeface.NORMAL)
        }
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8C96A3.toInt(); textAlign = Paint.Align.CENTER }
    private val rect = RectF()

    /** Velocita' nell'unita' mostrata ([value], null = sconosciuta) e in km/h per il colore. */
    fun set(value: Int?, kmh: Float?) {
        if (value == this.value && kmh == this.kmh) return
        this.value = value
        this.kmh = kmh
        val target = ((value ?: 0).toFloat()).coerceIn(0f, max * 1.25f)
        if (CarScreen.hides(this)) {
            animator?.cancel()
            shown = target
        } else if (target != shown || animator?.isRunning == true) {
            animator?.cancel()
            animator = ValueAnimator.ofFloat(shown, target).apply {
                duration = 600
                interpolator = DecelerateInterpolator()
                addUpdateListener { shown = it.animatedValue as Float; invalidate() }
                start()
            }
        }
        invalidate()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    private val valueText get() = value?.toString() ?: "--"

    /** Colore di una velocita' espressa nell'unita' mostrata. */
    private fun colorAt(units: Float) = SpeedStyle.color(units * kmPerUnit)

    /** Corpo del testo ridotto perche' [sample] stia in [maxW]. */
    private fun fit(p: Paint, size: Float, maxW: Float, sample: String = "188") {
        p.textSize = size
        val w = p.measureText(sample)
        if (w > maxW && w > 0) p.textSize = size * maxW / w
    }

    override fun onDraw(c: Canvas) {
        if (width < 8 || height < 8) return
        when (kind) {
            "needle" -> drawNeedle(c)
            "digital" -> drawDigital(c)
            "led" -> drawLed(c)
            "tape" -> drawTape(c)
            "sign" -> drawSign(c)
            "sport" -> drawSport(c)
            "neon" -> drawNeon(c)
            "retro" -> drawRetro(c)
            "car" -> drawCar(c)
            else -> drawArc(c)
        }
    }

    // ---- arco aperto in basso, come prima ----

    private fun drawArc(c: Canvas) {
        val stroke = 7f * d
        val side = min(width, height).toFloat()
        if (side <= stroke * 2) return
        val cx = width / 2f
        val cy = height / 2f + side * 0.06f
        val r = side / 2f - stroke
        rect.set(cx - r, cy - r, cx + r, cy + r)
        line.strokeWidth = stroke
        line.color = 0x26FFFFFF
        c.drawArc(rect, 150f, 240f, false, line)
        val f = (shown / max).coerceIn(0f, 1f)
        if (f > 0.005f) {
            line.color = SpeedStyle.color(kmh)
            c.drawArc(rect, 150f, 240f * f, false, line)
        }
        text.textSize = r * 0.62f
        small.textSize = r * 0.24f
        c.drawText(valueText, cx, cy + text.textSize * 0.32f, text)
        c.drawText(unit, cx, cy + text.textSize * 0.32f + small.textSize * 1.3f, small)
    }

    // ---- quadrante con lancetta ----

    private fun drawNeedle(c: Canvas) {
        val side = min(width.toFloat(), height * 1.1f)
        val cx = width / 2f
        val cy = height / 2f + side * 0.07f
        val r = min(side / 2f, height * 0.56f) - 2 * d
        if (r < 16 * d) return
        // Fasce colorate sottili all'esterno: verde, ambra, corallo alle soglie in km/h.
        line.strokeCap = Paint.Cap.BUTT
        line.strokeWidth = max(3f * d, r * 0.05f)
        val rr = r - line.strokeWidth / 2
        rect.set(cx - rr, cy - rr, cx + rr, cy + rr)
        val low = (60f / kmPerUnit / max).coerceAtMost(1f)
        val high = (110f / kmPerUnit / max).coerceAtMost(1f)
        fun band(from: Float, to: Float, color: Int) {
            line.color = color
            line.alpha = 0x88
            c.drawArc(rect, 150f + 240f * from, 240f * (to - from), false, line)
        }
        band(0f, low, SpeedStyle.GREEN)
        band(low, high, SpeedStyle.AMBER)
        band(high, 1f, SpeedStyle.CORAL)
        // Tacche: grandi ogni 20 km/h (10 mph) con il numero ogni 40 (20), piccole a meta'.
        val major = if (miles) 10 else 20
        small.textSize = r * 0.15f
        small.color = 0xCCFFFFFF.toInt()
        var u = 0
        while (u <= max.toInt()) {
            val big = u % major == 0
            val a = Math.toRadians(150.0 + 240.0 * u / max)
            val outer = r - line.strokeWidth - 2 * d
            val inner = outer - if (big) r * 0.12f else r * 0.06f
            line.strokeCap = Paint.Cap.ROUND
            line.color = if (big) 0xCCFFFFFF.toInt() else 0x66FFFFFF
            line.strokeWidth = (if (big) 2f else 1.2f) * d
            c.drawLine(cx + (cos(a) * inner).toFloat(), cy + (sin(a) * inner).toFloat(),
                cx + (cos(a) * outer).toFloat(), cy + (sin(a) * outer).toFloat(), line)
            if (big && u % (major * 2) == 0) {
                val lr = inner - small.textSize * 0.9f
                c.drawText("$u", cx + (cos(a) * lr).toFloat(), cy + (sin(a) * lr).toFloat() + small.textSize * 0.35f, small)
            }
            line.strokeWidth = max(3f * d, r * 0.05f)
            u += major / 2
        }
        small.color = 0xFF8C96A3.toInt()
        // Valore in basso, dentro l'apertura del quadrante.
        text.textSize = r * 0.3f
        c.drawText(valueText, cx, cy + r * 0.52f, text)
        small.textSize = r * 0.13f
        c.drawText(unit, cx, cy + r * 0.52f + small.textSize * 1.4f, small)
        // Lancetta (oltre il fondo scala si ferma poco dopo).
        val f = (shown / max).coerceIn(0f, 1.04f)
        val a = Math.toRadians(150.0 + 240.0 * f)
        val needleColor = colorAt(shown)
        line.color = needleColor
        line.strokeCap = Paint.Cap.ROUND
        line.strokeWidth = max(2.5f * d, r * 0.035f)
        c.drawLine(cx - (cos(a) * r * 0.12f).toFloat(), cy - (sin(a) * r * 0.12f).toFloat(),
            cx + (cos(a) * r * 0.78f).toFloat(), cy + (sin(a) * r * 0.78f).toFloat(), line)
        fill.color = 0xFF2A2F36.toInt()
        c.drawCircle(cx, cy, r * 0.09f, fill)
        fill.color = needleColor
        c.drawCircle(cx, cy, r * 0.05f, fill)
    }

    // ---- digitale ----

    private fun drawDigital(c: Canvas) {
        val barH = max(4f * d, height * 0.06f)
        fit(text, height * 0.66f, width * 0.62f)
        small.textSize = max(11f * d, text.textSize * 0.2f)
        val tw = text.measureText(valueText)
        val uw = small.measureText(unit)
        val gap = 6 * d
        val total = text.textSize * 0.74f + 10 * d + barH
        val baseline = (height - total) / 2f + text.textSize * 0.74f
        val x0 = (width - tw - gap - uw) / 2f
        text.color = SpeedStyle.color(kmh)
        text.textAlign = Paint.Align.LEFT
        c.drawText(valueText, x0, baseline, text)
        text.textAlign = Paint.Align.CENTER
        text.color = Color.WHITE
        small.textAlign = Paint.Align.LEFT
        c.drawText(unit, x0 + tw + gap, baseline, small)
        small.textAlign = Paint.Align.CENTER
        val bw = width * 0.8f
        rect.set((width - bw) / 2f, baseline + 10 * d, (width + bw) / 2f, baseline + 10 * d + barH)
        c.drawRoundRect(rect, barH / 2, barH / 2, track)
        val f = (shown / max).coerceIn(0f, 1f)
        if (f > 0.005f) {
            rect.right = rect.left + bw * f
            fill.color = SpeedStyle.color(kmh)
            c.drawRoundRect(rect, barH / 2, barH / 2, fill)
        }
    }

    // ---- fila di LED ----

    private fun drawLed(c: Canvas) {
        val n = 16
        val rowW = width * 0.92f
        val gap = max(2f * d, rowW * 0.012f)
        val ledW = (rowW - gap * (n - 1)) / n
        val ledH = min(height * 0.24f, 22 * d)
        fit(text, height * 0.46f, width * 0.5f)
        small.textSize = max(11f * d, text.textSize * 0.24f)
        val total = text.textSize * 0.74f + 9 * d + ledH
        val baseline = (height - total) / 2f + text.textSize * 0.74f
        val tw = text.measureText(valueText)
        val uw = small.measureText(unit)
        val x0 = (width - tw - 5 * d - uw) / 2f
        text.textAlign = Paint.Align.LEFT
        c.drawText(valueText, x0, baseline, text)
        text.textAlign = Paint.Align.CENTER
        small.textAlign = Paint.Align.LEFT
        c.drawText(unit, x0 + tw + 5 * d, baseline, small)
        small.textAlign = Paint.Align.CENTER
        val top = baseline + 9 * d
        val left = (width - rowW) / 2f
        val corner = max(1.5f * d, ledW * 0.25f)
        for (i in 0 until n) {
            val at = (i + 0.5f) / n * max
            val x = left + i * (ledW + gap)
            rect.set(x, top, x + ledW, top + ledH)
            if (shown >= at) {
                // Ogni LED ha il colore della sua velocita', come i contagiri sportivi.
                fill.color = colorAt(at)
                c.drawRoundRect(rect, corner, corner, fill)
            } else c.drawRoundRect(rect, corner, corner, track)
        }
    }

    // ---- nastro scorrevole ----

    private fun drawTape(c: Canvas) {
        val h = height.toFloat()
        val cy = h / 2f
        // Si vedono 60 unita' (±30): una tacca ogni 5, numero ogni 10.
        val pxPerUnit = h / 60f
        val tapeW = min(width * 0.6f, h * 1.2f)
        val left = (width - tapeW) / 2f
        rect.set(left, 0f, left + tapeW, h)
        fill.color = 0x14FFFFFF
        c.drawRoundRect(rect, 10 * d, 10 * d, fill)
        c.save()
        c.clipRect(rect)
        small.textSize = max(10f * d, h * 0.11f)
        small.color = 0xAAFFFFFF.toInt()
        small.textAlign = Paint.Align.RIGHT
        line.strokeCap = Paint.Cap.BUTT
        val firstTick = (floor((shown - 30f) / 5f) * 5).toInt()
        var u = firstTick
        while (u <= shown + 35f) {
            if (u >= 0) {
                val y = cy - (u - shown) * pxPerUnit
                val big = u % 10 == 0
                line.color = if (big) 0xAAFFFFFF.toInt() else 0x55FFFFFF
                line.strokeWidth = (if (big) 2f else 1.2f) * d
                val len = if (big) tapeW * 0.14f else tapeW * 0.08f
                c.drawLine(left + tapeW - len, y, left + tapeW, y, line)
                if (big) c.drawText("$u", left + tapeW - len - 6 * d, y + small.textSize * 0.35f, small)
            }
            u += 5
        }
        c.restore()
        small.textAlign = Paint.Align.CENTER
        small.color = 0xFF8C96A3.toInt()
        // Finestrella al centro con il valore, bordo del colore della velocita'.
        val col = SpeedStyle.color(kmh)
        fit(text, h * 0.34f, tapeW * 0.62f)
        val boxH = text.textSize * 1.25f
        rect.set(left - 4 * d, cy - boxH / 2, left + tapeW * 0.78f, cy + boxH / 2)
        fill.color = 0xF0151A21.toInt()
        c.drawRoundRect(rect, 8 * d, 8 * d, fill)
        line.color = col
        line.strokeWidth = 2f * d
        c.drawRoundRect(rect, 8 * d, 8 * d, line)
        c.drawText(valueText, rect.centerX(), cy + text.textSize * 0.36f, text)
        // Freccia verso il nastro e unita' sotto.
        fill.color = col
        val ax = rect.right
        val path = android.graphics.Path().apply {
            moveTo(ax, cy - boxH * 0.22f); lineTo(ax + 8 * d, cy); lineTo(ax, cy + boxH * 0.22f); close()
        }
        c.drawPath(path, fill)
        small.textSize = max(10f * d, h * 0.1f)
        c.drawText(unit, rect.centerX(), min(h - 2 * d, rect.bottom + small.textSize * 1.3f), small)
    }

    // ---- cartello stradale: tondo bianco col bordo rosso, come un limite di velocita' ----

    private fun drawSign(c: Canvas) {
        val r = min(width, height) / 2f - 2 * d
        if (r < 12 * d) return
        val cx = width / 2f
        val cy = height / 2f
        // Oltre i 110 km/h il bordo pulsa piano, come un avviso.
        val over = (kmh ?: 0f) >= 110f
        fill.color = Color.WHITE
        c.drawCircle(cx, cy, r, fill)
        line.strokeCap = Paint.Cap.BUTT
        line.strokeWidth = r * 0.2f
        line.color = if (over) 0xFFE53935.toInt() else 0xFFD32F2F.toInt()
        c.drawCircle(cx, cy, r - line.strokeWidth / 2, line)
        text.color = 0xFF111111.toInt()
        fit(text, r * 0.95f, r * 1.2f, if (valueText.length >= 3) "188" else "88")
        c.drawText(valueText, cx, cy + text.textSize * 0.36f, text)
        text.color = Color.WHITE
        small.textSize = max(9f * d, r * 0.16f)
        small.color = 0xFF555555.toInt()
        c.drawText(unit, cx, cy + r * 0.58f, small)
        small.color = 0xFF8C96A3.toInt()
    }

    // ---- sportivo: cifre inclinate e una fila di frecce che si accende ----

    private fun drawSport(c: Canvas) {
        val col = SpeedStyle.color(kmh)
        fit(text, height * 0.6f, width * 0.6f)
        text.textSkewX = -0.22f
        val baseline = height * 0.6f
        text.color = Color.WHITE
        c.drawText(valueText, width / 2f, baseline, text)
        text.textSkewX = 0f
        small.textSize = max(10f * d, text.textSize * 0.2f)
        small.textSkewX = -0.22f
        c.drawText(unit.uppercase(), width / 2f, baseline + small.textSize * 1.3f, small)
        small.textSkewX = 0f
        // Frecce inclinate: si accendono col colore della velocita', l'ultima piu' viva.
        val n = 12
        val y0 = height - max(6f * d, height * 0.12f)
        val h = max(5f * d, height * 0.1f)
        val gap = 3 * d
        val w = (width * 0.9f - gap * (n - 1)) / n
        val x0 = width * 0.05f
        val lit = ((shown / max) * n).coerceIn(0f, n.toFloat())
        val path = android.graphics.Path()
        for (i in 0 until n) {
            val x = x0 + i * (w + gap)
            path.reset()
            path.moveTo(x, y0 + h); path.lineTo(x + w * 0.35f, y0); path.lineTo(x + w + w * 0.35f, y0); path.lineTo(x + w, y0 + h); path.close()
            val on = i < floor(lit)
            fill.color = if (on) colorAt((i + 1) * max / n) else 0x22FFFFFF
            c.drawPath(path, fill)
        }
        fill.color = col
    }

    // ---- neon: cifre sottili luminose col colore della velocita' ----

    private fun drawNeon(c: Canvas) {
        val col = SpeedStyle.color(kmh)
        fit(text, height * 0.72f, width * 0.7f)
        val baseline = height / 2f + text.textSize * 0.3f
        // Tubo al neon: contorno colorato con un alone ampio (ombra sfocata), poi l'anima chiara.
        text.style = Paint.Style.STROKE
        text.strokeWidth = 3f * d
        text.color = col
        text.setShadowLayer(14f * d, 0f, 0f, col)
        c.drawText(valueText, width / 2f, baseline, text)
        text.setShadowLayer(5f * d, 0f, 0f, col)
        c.drawText(valueText, width / 2f, baseline, text)
        text.clearShadowLayer()
        text.strokeWidth = 1.2f * d
        text.color = 0xEEFFFFFF.toInt()
        c.drawText(valueText, width / 2f, baseline, text)
        text.style = Paint.Style.FILL
        text.color = Color.WHITE
        small.textSize = max(10f * d, text.textSize * 0.18f)
        small.color = col
        c.drawText(unit, width / 2f, min(height - 2 * d, baseline + small.textSize * 1.5f), small)
        small.color = 0xFF8C96A3.toInt()
    }

    // ---- retro': quadrante color crema, numeri neri, lancetta rossa ----

    private fun drawRetro(c: Canvas) {
        val r = min(width, height) / 2f - 2 * d
        if (r < 16 * d) return
        val cx = width / 2f
        val cy = height / 2f
        fill.color = 0xFFF1E6C8.toInt()
        c.drawCircle(cx, cy, r, fill)
        line.strokeCap = Paint.Cap.BUTT
        line.strokeWidth = r * 0.06f
        line.color = 0xFF8D6E3F.toInt()
        c.drawCircle(cx, cy, r - line.strokeWidth / 2, line)
        val major = if (miles) 10 else 20
        small.textSize = r * 0.15f
        small.color = 0xFF2B2118.toInt()
        small.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        var u = 0
        while (u <= max.toInt()) {
            val big = u % major == 0
            val a = Math.toRadians(150.0 + 240.0 * u / max)
            val outer = r * 0.88f
            val inner = outer - if (big) r * 0.12f else r * 0.06f
            line.color = 0xFF2B2118.toInt()
            line.strokeWidth = (if (big) 2f else 1f) * d
            c.drawLine(cx + (cos(a) * inner).toFloat(), cy + (sin(a) * inner).toFloat(),
                cx + (cos(a) * outer).toFloat(), cy + (sin(a) * outer).toFloat(), line)
            if (big && u % (major * 2) == 0) {
                val lr = inner - small.textSize * 0.85f
                c.drawText("$u", cx + (cos(a) * lr).toFloat(), cy + (sin(a) * lr).toFloat() + small.textSize * 0.35f, small)
            }
            u += major / 2
        }
        small.typeface = Typeface.DEFAULT
        // Valore in un riquadro come un contachilometri, sotto il perno.
        text.textSize = r * 0.24f
        text.color = 0xFF2B2118.toInt()
        c.drawText(valueText, cx, cy + r * 0.5f, text)
        small.textSize = r * 0.11f
        c.drawText(unit, cx, cy + r * 0.5f + small.textSize * 1.3f, small)
        small.color = 0xFF8C96A3.toInt()
        text.color = Color.WHITE
        val f = (shown / max).coerceIn(0f, 1.04f)
        val a = Math.toRadians(150.0 + 240.0 * f)
        line.color = 0xFFC62828.toInt()
        line.strokeCap = Paint.Cap.ROUND
        line.strokeWidth = max(2f * d, r * 0.03f)
        c.drawLine(cx - (cos(a) * r * 0.15f).toFloat(), cy - (sin(a) * r * 0.15f).toFloat(),
            cx + (cos(a) * r * 0.8f).toFloat(), cy + (sin(a) * r * 0.8f).toFloat(), line)
        fill.color = 0xFF2B2118.toInt()
        c.drawCircle(cx, cy, r * 0.07f, fill)
    }

    // ---- quadrante d'auto: fondo nero, ghiera cromata, lancetta rossa e velocita' in cifre ----

    private val chrome = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val needlePath = android.graphics.Path()

    private fun drawCar(c: Canvas) {
        val r = min(width, height) / 2f - 2 * d
        if (r < 18 * d) return
        val cx = width / 2f
        val cy = height / 2f
        // Fondo con un leggero chiaro al centro e ghiera cromata.
        fill.shader = android.graphics.RadialGradient(cx, cy - r * 0.2f, r * 1.1f,
            0xFF262A31.toInt(), 0xFF0A0B0D.toInt(), android.graphics.Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill)
        fill.shader = null
        chrome.strokeWidth = max(2f * d, r * 0.06f)
        chrome.shader = android.graphics.SweepGradient(cx, cy,
            intArrayOf(0xFFE8EBEF.toInt(), 0xFF6B7078.toInt(), 0xFFF5F6F8.toInt(), 0xFF5A5F66.toInt(), 0xFFE8EBEF.toInt()), null)
        c.drawCircle(cx, cy, r - chrome.strokeWidth / 2, chrome)
        chrome.shader = null
        // Scala su 270 gradi: tacche ogni 5 (km/h) o 5 (mph), numeri ogni 20 (10 in mph);
        // le tacche oltre i 130 km/h sono rosse come la zona alta del contagiri.
        val start = 135f
        val sweep = 270f
        val step = 5
        val numEvery = if (miles) 10 else 20
        val redFrom = 130f / kmPerUnit
        val face = r - chrome.strokeWidth - 2 * d
        small.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        small.textSize = r * 0.15f
        var u = 0
        while (u <= max.toInt()) {
            val a = Math.toRadians((start + sweep * u / max).toDouble())
            val num = u % numEvery == 0
            val mid = u % (numEvery / 2) == 0
            val len = if (num) r * 0.13f else if (mid) r * 0.09f else r * 0.05f
            val red = u >= redFrom
            line.strokeCap = Paint.Cap.BUTT
            line.strokeWidth = (if (num) 2.2f else if (mid) 1.6f else 1f) * d
            line.color = if (red) 0xFFE53935.toInt() else if (num) Color.WHITE else 0xAAFFFFFF.toInt()
            c.drawLine(cx + (cos(a) * (face - len)).toFloat(), cy + (sin(a) * (face - len)).toFloat(),
                cx + (cos(a) * face).toFloat(), cy + (sin(a) * face).toFloat(), line)
            if (num) {
                val lr = face - len - small.textSize * 0.85f
                small.color = if (red) 0xFFFF6E6E.toInt() else Color.WHITE
                c.drawText("$u", cx + (cos(a) * lr).toFloat(), cy + (sin(a) * lr).toFloat() + small.textSize * 0.36f, small)
            }
            u += step
        }
        // Unita' sopra il perno, velocita' in cifre sotto.
        small.typeface = Typeface.DEFAULT
        small.color = 0xFF9AA3AD.toInt()
        small.textSize = r * 0.1f
        c.drawText(unit, cx, cy - r * 0.3f, small)
        drawSpeedWindow(c, cx, cy + r * 0.45f, r)
        small.color = 0xFF8C96A3.toInt()
        // Lancetta affusolata rossa con un alone, poi il coprimozzo.
        val f = (shown / max).coerceIn(0f, 1.03f)
        c.save()
        c.rotate(start + sweep * f, cx, cy)
        val len = face - r * 0.04f
        val w = max(1.6f * d, r * 0.035f)
        needlePath.reset()
        needlePath.moveTo(cx - r * 0.16f, cy - w)
        needlePath.lineTo(cx + len, cy - w * 0.25f)
        needlePath.lineTo(cx + len, cy + w * 0.25f)
        needlePath.lineTo(cx - r * 0.16f, cy + w)
        needlePath.close()
        fill.color = 0xFFFF3B30.toInt()
        fill.setShadowLayer(4f * d, 0f, 0f, 0xAAFF3B30.toInt())
        c.drawPath(needlePath, fill)
        fill.clearShadowLayer()
        c.restore()
        fill.color = 0xFF15171A.toInt()
        c.drawCircle(cx, cy, r * 0.1f, fill)
        chrome.strokeWidth = max(1f * d, r * 0.025f)
        chrome.color = 0xFF8A9099.toInt()
        c.drawCircle(cx, cy, r * 0.1f, chrome)
    }

    /** Velocita' in cifre in una finestrella scura sotto il perno, come i display dei cruscotti. */
    private fun drawSpeedWindow(c: Canvas, cx: Float, cy: Float, r: Float) {
        val ww = r * 0.62f
        val wh = r * 0.3f
        rect.set(cx - ww / 2, cy - wh / 2, cx + ww / 2, cy + wh / 2)
        fill.color = 0xFF000000.toInt()
        c.drawRoundRect(rect, 3 * d, 3 * d, fill)
        line.color = 0xFF3A3F46.toInt()
        line.strokeWidth = 1f * d
        c.drawRoundRect(rect, 3 * d, 3 * d, line)
        text.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        fit(text, wh * 0.82f, ww * 0.86f)
        text.color = SpeedStyle.color(kmh)
        c.drawText(valueText, cx, cy + text.textSize * 0.36f, text)
        text.color = Color.WHITE
        text.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }
}
