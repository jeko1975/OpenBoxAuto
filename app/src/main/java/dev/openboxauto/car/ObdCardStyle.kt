package dev.openboxauto.car

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.annotation.StringRes
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.obd.ObdAlerts
import dev.openboxauto.obd.ObdLimits
import dev.openboxauto.obd.ObdPid
import dev.openboxauto.obd.ObdUi
import dev.openboxauto.tr
import kotlin.math.max
import kotlin.math.min

/**
 * Stili della scheda "OBD" del cruscotto (i valori dell'adattatore), scelti nelle impostazioni
 * OBD sul telefono o da Configura sulla scheda; valgono per l'auto e per la dashboard del
 * telefono. Diversi dagli stili del cruscotto OBD a tutto schermo ([dev.openboxauto.obd.ObdDashStyle]).
 * Il classico sono i numeri grandi di sempre; gli altri li disegna [ObdValuesView].
 */
object ObdCardStyle {
    const val KEY = "obd_card_style"

    /** [id] e' il valore salvato nelle preferenze; nome e descrizione sono tradotti. */
    class Style(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Style("classic", R.string.info_obdc_classic, R.string.info_obdc_classic_hint),
        Style("gauges", R.string.info_obdc_gauges, R.string.info_obdc_gauges_hint),
        Style("bars", R.string.info_obdc_bars, R.string.info_obdc_bars_hint),
        Style("digital", R.string.info_obdc_digital, R.string.info_obdc_digital_hint),
        Style("lights", R.string.info_obdc_lights, R.string.info_obdc_lights_hint),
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

    /** Scala dei quadranti e delle barre per ogni valore. */
    fun range(p: ObdPid): Pair<Float, Float> = when (p) {
        ObdPid.SPEED -> 0f to 200f
        ObdPid.RPM -> 0f to 8000f
        ObdPid.COOLANT -> 40f to 130f
        ObdPid.OIL -> 40f to 150f
        ObdPid.VOLTAGE -> 10f to 16f
        ObdPid.INTAKE -> -20f to 80f
        ObdPid.AMBIENT -> -20f to 50f
        ObdPid.MAP -> 0f to 250f
        ObdPid.MAF -> 0f to 150f
        ObdPid.FUEL_RATE -> 0f to 30f
        ObdPid.LAMBDA -> 0.5f to 2f
        ObdPid.PSA_CURRENT -> -100f to 100f
        ObdPid.PSA_BATTERY_TEMP -> -20f to 80f
        ObdPid.PSA_ODOMETER -> 0f to 300_000f
        ObdPid.PSA_OIL_SINCE, ObdPid.PSA_OIL_NEXT -> 0f to 30_000f
        ObdPid.PSA_REGEN_SINCE, ObdPid.PSA_REGEN_AVERAGE -> 0f to 1000f
        ObdPid.PSA_FILTER_LEFT -> 0f to 200_000f
        ObdPid.PSA_ADBLUE -> 0f to 12_000f
        else -> 0f to 100f
    }

    const val COLD = 0xFF5AB4FF.toInt()
    const val AMBER = 0xFFFFB74D.toInt()
    const val RED = 0xFFFF5A4E.toInt()

    /**
     * Colore d'allarme del valore, null se e' normale: motore e olio freddi (azzurro) o caldi,
     * batteria scarica o in sovraccarico, poco carburante, giri alti. Liquido, tensione e
     * carburante alle stesse soglie degli avvisi alla guida ([ObdAlerts]); [rpm] per la tensione.
     */
    fun warn(context: Context, p: ObdPid, v: Double?, rpm: Double?): Int? {
        v ?: return null
        return when (p) {
            ObdPid.COOLANT, ObdPid.VOLTAGE, ObdPid.FUEL -> when (ObdAlerts.limits(context).level(p, v, rpm)) {
                ObdLimits.Level.ALARM -> RED
                ObdLimits.Level.ATTENTION -> AMBER
                ObdLimits.Level.NORMAL -> if (p == ObdPid.COOLANT && v < 60) COLD else null
            }
            ObdPid.OIL -> when { v > 130 -> RED; v > 120 -> AMBER; v < 60 -> COLD; else -> null }
            ObdPid.RPM -> when { v > 6500 -> RED; v > 5500 -> AMBER; else -> null }
            ObdPid.INTAKE -> if (v > 60) AMBER else null
            else -> null
        }
    }
}

/**
 * Valori OBD disegnati negli stili non classici:
 * - Quadranti: un quadrante ad arco per valore, il numero al centro e il nome sotto;
 * - Barre: una riga per valore col nome, una barra che si riempie e il numero;
 * - Digitale: pannelli da cruscotto a cristalli liquidi, cifre verdi con le "88" spente dietro;
 * - Spie: riquadri che prendono il colore dello stato (normale, freddo, attenzione, allarme).
 * I numeri e le barre scorrono verso la lettura nuova invece di saltare. Con [ObdUi] per
 * i testi ("--" finche' il valore non c'e'), [ObdCardStyle.warn] per i colori d'allarme.
 */
class ObdValuesView(context: Context, private val kind: String) : View(context) {

    private val d = resources.displayMetrics.density
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()
    private val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val condensed = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    private val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

    private var pids: List<ObdPid> = emptyList()
    private var target = mapOf<Int, Double>()
    /** Giri del motore, anche se la scheda non li mostra: la soglia della tensione dipende da li'. */
    private var rpm: Double? = null
    private var from = mapOf<Int, Double>()
    private var shown = mapOf<Int, Double>()
    private var anim: ValueAnimator? = null

    /** Valori da mostrare e letture (per PID); i numeri scorrono dai vecchi ai nuovi. */
    fun set(pids: List<ObdPid>, values: Map<Int, Double>) {
        val changed = pids != this.pids
        this.pids = pids
        rpm = values[ObdPid.RPM.pid]
        val next = pids.mapNotNull { p -> values[p.pid]?.let { p.pid to it } }.toMap()
        if (changed || shown.isEmpty() || CarScreen.hides(this)) { anim?.cancel(); target = next; shown = next; invalidate(); return }
        if (next == target) return
        from = shown
        target = next
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 450
            interpolator = DecelerateInterpolator()
            addUpdateListener { a ->
                val f = a.animatedValue as Float
                shown = target.mapValues { (k, v) -> from[k]?.let { it + (v - it) * f } ?: v }
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() { anim?.cancel(); super.onDetachedFromWindow() }

    // ---- aiuti ----

    private fun value(p: ObdPid): Double? = shown[p.pid]
    private fun valueText(p: ObdPid): String = value(p)?.let { p.format(it) } ?: "--"
    private fun frac(p: ObdPid): Float {
        val v = value(p) ?: return 0f
        val (lo, hi) = ObdCardStyle.range(p)
        return ((v.toFloat() - lo) / (hi - lo)).coerceIn(0f, 1f)
    }
    /** Colore dello stato col valore vero (non quello che sta scorrendo). */
    private fun warn(p: ObdPid): Int? = ObdCardStyle.warn(context, p, target[p.pid], rpm)

    private fun line(c: Canvas, s: String, x: Float, y: Float, size: Float, maxW: Float, color: Int,
                     face: Typeface = Typeface.DEFAULT, align: Paint.Align = Paint.Align.CENTER, minSize: Float = 8 * d) {
        if (maxW <= 0 || s.isEmpty()) return
        text.typeface = face; text.textAlign = align; text.color = color; text.textSize = size
        val w = text.measureText(s)
        if (w > maxW && w > 0) text.textSize = max(minSize, size * maxW / w)
        c.drawText(TextUtils.ellipsize(s, text, maxW, TextUtils.TruncateAt.END).toString(), x, y, text)
    }

    /** Celle della griglia: 2 o 3 in una riga, 4 in due righe da due se l'altezza lo permette. */
    private fun cells(): List<RectF> {
        val n = pids.size
        if (n == 0) return emptyList()
        val twoRows = n == 4 && height > 104 * d
        val cols = if (twoRows) 2 else n
        val rows = if (twoRows) 2 else 1
        val gap = 6 * d
        val cw = (width - gap * (cols - 1)) / cols
        val ch = (height - gap * (rows - 1)) / rows
        return List(n) { i -> val r = i / cols; val col = i % cols
            RectF(col * (cw + gap), r * (ch + gap), col * (cw + gap) + cw, r * (ch + gap) + ch) }
    }

    override fun onDraw(c: Canvas) {
        if (width < 20 || height < 20 || pids.isEmpty()) return
        when (kind) {
            "gauges" -> drawGauges(c)
            "bars" -> drawBars(c)
            "digital" -> drawDigital(c)
            else -> drawLights(c)
        }
    }

    // ---- Quadranti ----

    private fun drawGauges(c: Canvas) {
        cells().forEachIndexed { i, r ->
            val p = pids[i]
            val labelSize = min(10.5f * d, r.height() * 0.13f)
            val area = r.height() - labelSize * 1.5f
            val size = min(r.width() * 0.92f, area * 1.12f)
            val sw = max(3 * d, size * 0.075f)
            val rad = size / 2 - sw
            val cx = r.centerX()
            val cy = r.top + area / 2 + rad * 0.12f
            rect.set(cx - rad, cy - rad, cx + rad, cy + rad)
            stroke.strokeWidth = sw
            stroke.color = 0x26FFFFFF
            c.drawArc(rect, 150f, 240f, false, stroke)
            stroke.color = warn(p) ?: ObdUi.ACCENT
            val f = frac(p)
            if (f > 0f) c.drawArc(rect, 150f, 240f * f, false, stroke)
            val big = rad * 0.62f
            line(c, valueText(p), cx, cy + big * 0.3f, big, rad * 1.5f, Color.WHITE, light)
            line(c, p.unit, cx, cy + big * 0.3f + big * 0.62f, big * 0.4f, rad * 1.3f, ObdUi.OFF)
            line(c, p.label, cx, r.bottom - labelSize * 0.25f, labelSize, r.width(), ObdUi.OFF)
        }
    }

    // ---- Barre ----

    private fun drawBars(c: Canvas) {
        val n = pids.size
        val rowH = min(height.toFloat() / n, 40 * d)
        val top = (height - rowH * n) / 2
        val labelW = width * 0.3f
        val valueW = width * 0.27f
        pids.forEachIndexed { i, p ->
            val cy = top + rowH * (i + 0.5f)
            val size = min(13 * d, rowH * 0.42f)
            line(c, p.label, 0f, cy + size * 0.35f, size, labelW - 6 * d, ObdUi.OFF, align = Paint.Align.LEFT)
            val bh = min(10 * d, rowH * 0.3f)
            val x0 = labelW
            val x1 = width - valueW
            rect.set(x0, cy - bh / 2, x1, cy + bh / 2)
            fill.color = 0x1FFFFFFF
            c.drawRoundRect(rect, bh / 2, bh / 2, fill)
            val f = frac(p)
            if (f > 0f) {
                rect.right = x0 + max(bh, (x1 - x0) * f)
                fill.color = warn(p) ?: ObdUi.ACCENT
                c.drawRoundRect(rect, bh / 2, bh / 2, fill)
            }
            // Numero e unita' insieme nella colonna di destra: se non ci stanno si rimpiccioliscono entrambi.
            var vs = min(20 * d, rowH * 0.62f)
            text.typeface = light; text.textSize = vs
            val vw = text.measureText(valueText(p))
            text.typeface = Typeface.DEFAULT; text.textSize = vs * 0.5f
            val uw = text.measureText(p.unit)
            val room = valueW - 6 * d
            if (vw + uw + 3 * d > room) vs *= room / (vw + uw + 3 * d)
            val unitW = uw * vs / min(20 * d, rowH * 0.62f)
            line(c, p.unit, width.toFloat(), cy + vs * 0.35f, vs * 0.5f, unitW + 2, ObdUi.OFF, align = Paint.Align.RIGHT, minSize = 1f)
            line(c, valueText(p), width - unitW - 3 * d, cy + vs * 0.35f, vs, room, Color.WHITE, light, Paint.Align.RIGHT, minSize = 1f)
        }
    }

    // ---- Digitale ----

    private fun drawDigital(c: Canvas) {
        cells().forEachIndexed { i, r ->
            val p = pids[i]
            fill.color = 0xFF0A1510.toInt()
            c.drawRoundRect(r, 8 * d, 8 * d, fill)
            stroke.strokeWidth = 1 * d
            stroke.color = 0x3346E08A
            c.drawRoundRect(r, 8 * d, 8 * d, stroke)
            val lcd = warn(p) ?: 0xFF5CFFA0.toInt()
            val labelSize = min(9.5f * d, r.height() * 0.14f)
            line(c, p.label.uppercase(), r.left + 7 * d, r.top + labelSize * 1.35f, labelSize, r.width() * 0.62f,
                (lcd and 0xFFFFFF) or 0xAA000000.toInt(), condensed, Paint.Align.LEFT)
            line(c, p.unit, r.right - 7 * d, r.top + labelSize * 1.35f, labelSize, r.width() * 0.34f,
                (lcd and 0xFFFFFF) or 0x88000000.toInt(), condensed, Paint.Align.RIGHT)
            // Cifre: le "8" spente dietro, come i segmenti di un display a cristalli liquidi.
            val v = valueText(p)
            val ghost = "8".repeat(max(v.length, if (p == ObdPid.RPM) 4 else 3)).let { g ->
                if (v.contains(',') || v.contains('.')) g.dropLast(2) + v.first { it == ',' || it == '.' } + "8" else g
            }
            val area = RectF(r.left + 6 * d, r.top + labelSize * 1.9f, r.right - 6 * d, r.bottom - 4 * d)
            text.typeface = mono
            var size = area.height() * 0.86f
            text.textSize = size
            val gw = text.measureText(ghost)
            if (gw > area.width()) { size *= area.width() / gw; text.textSize = size }
            val baseY = area.centerY() + size * 0.36f
            text.textAlign = Paint.Align.RIGHT
            text.color = (lcd and 0xFFFFFF) or 0x16000000
            c.drawText(ghost, area.right, baseY, text)
            text.color = lcd
            text.setShadowLayer(6 * d, 0f, 0f, (lcd and 0xFFFFFF) or 0x88000000.toInt())
            c.drawText(v.padStart(ghost.length, ' '), area.right, baseY, text)
            text.clearShadowLayer()
        }
    }

    // ---- Spie ----

    private fun drawLights(c: Canvas) {
        cells().forEachIndexed { i, r ->
            val p = pids[i]
            val w = warn(p)
            val tint = w ?: ObdUi.OK
            val inset = 2 * d
            rect.set(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset)
            // Fondo velato del colore dello stato, piu' marcato se c'e' un allarme.
            fill.color = (tint and 0xFFFFFF) or (if (w != null) 0x40000000 else 0x18000000)
            c.drawRoundRect(rect, 10 * d, 10 * d, fill)
            stroke.strokeWidth = 1.5f * d
            stroke.color = (tint and 0xFFFFFF) or (if (w != null) 0xCC000000.toInt() else 0x55000000)
            c.drawRoundRect(rect, 10 * d, 10 * d, stroke)
            // Spia: puntino acceso nell'angolo.
            val dot = min(4 * d, rect.height() * 0.06f)
            fill.color = tint
            c.drawCircle(rect.right - dot * 2.6f, rect.top + dot * 2.6f, dot, fill)
            val labelSize = min(10.5f * d, rect.height() * 0.15f)
            line(c, p.label, rect.centerX(), rect.bottom - labelSize * 0.6f, labelSize, rect.width() - 8 * d, 0xCCFFFFFF.toInt())
            val big = min(rect.height() * 0.42f, 34 * d)
            val vt = valueText(p)
            text.typeface = condensed; text.textSize = big
            val vw = text.measureText(vt)
            text.textSize = big * 0.42f
            val uw = text.measureText(" " + p.unit)
            val total = vw + uw
            val maxW = rect.width() - 10 * d
            val k = if (total > maxW) maxW / total else 1f
            val x = rect.centerX() - total * k / 2
            val y = rect.top + (rect.height() - labelSize * 1.4f) / 2 + big * k * 0.36f
            line(c, vt, x, y, big * k, vw * k + 2 * d, Color.WHITE, condensed, Paint.Align.LEFT, minSize = 1f)
            line(c, " " + p.unit, x + vw * k, y, big * 0.42f * k, uw * k + 2 * d, 0xCCFFFFFF.toInt(), condensed, Paint.Align.LEFT, minSize = 1f)
        }
    }
}
