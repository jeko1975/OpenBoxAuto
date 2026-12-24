package dev.openboxauto.car

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.annotation.StringRes
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.tr
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Stili della scheda "Stato", scelti nelle impostazioni sul telefono (valgono per l'auto e per
 * la dashboard del telefono), come quelli delle altre schede. L'elenco e' [StatusCard] com'era;
 * gli altri li disegna [StatusView] con le stesse letture.
 */
object StatusStyle {
    const val KEY = "status_style"

    /** [id] e' il valore salvato nelle preferenze; nome e descrizione sono tradotti. */
    class Style(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Style("list", R.string.info_sstyle_list, R.string.info_sstyle_list_hint),
        Style("tiles", R.string.info_sstyle_tiles, R.string.info_sstyle_tiles_hint),
        Style("quick", R.string.info_sstyle_quick, R.string.info_sstyle_quick_hint),
        Style("gauges", R.string.info_sstyle_gauges, R.string.info_sstyle_gauges_hint),
        Style("lights", R.string.info_sstyle_lights, R.string.info_sstyle_lights_hint),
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
 * Scheda Stato disegnata: Riquadri (un riquadro per voce, tinto dallo stato), Pulsanti (tondi
 * come le impostazioni rapide, col nome sotto), Indicatori (anelli di RAM e spazio occupati,
 * tacche del segnale, pallini per Wi-Fi, Bluetooth e GPS) e Spie (le icone accese come le spie
 * del cruscotto dell'auto, spente in grigio). Anelli e tacche arrivano animati ai valori nuovi, se il
 * salto si vede ([StatusLook.jumps]).
 */
class StatusView(context: Context, private val kind: String) : View(context) {

    /** Una voce: icona, colore dello stato (acceso, a meta', spento), nome e valore. */
    data class Item(val icon: Int, val state: Int, val label: String, val value: String)

    /** Letture in piu' per gli indicatori: frazioni occupate (0-1), liberi, livello del segnale 0-4. */
    class Extra(val ramUsed: Float, val diskUsed: Float, val ramFree: String, val diskFree: String, val signal: Int?)

    private val d = resources.displayMetrics.density
    private var items: List<Item> = emptyList()
    private var extra: Extra? = null
    private var look: StatusLook? = null
    private val drawables = mutableMapOf<Int, Drawable>()
    private var ram = 0f
    private var disk = 0f
    private var bars = 0f
    private var anim: ValueAnimator? = null

    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()

    /** Chiamata ogni pochi secondi: la memoria usata cambia quasi sempre, ma si ridisegna solo se si vede. */
    fun set(list: List<Item>, more: Extra) {
        items = list
        extra = more
        val seen = StatusLook.of(list, more)
        if (seen == look) return
        look = seen
        val to = floatArrayOf(more.ramUsed, more.diskUsed, (more.signal ?: 0).toFloat())
        val from = floatArrayOf(ram, disk, bars)
        anim?.cancel()
        if (!StatusLook.jumps(kind, from, to) || !isAttachedToWindow || CarScreen.hides(this)) { ram = to[0]; disk = to[1]; bars = to[2]; invalidate(); return }
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 800
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val f = it.animatedValue as Float
                ram = from[0] + (to[0] - from[0]) * f
                disk = from[1] + (to[1] - from[1]) * f
                bars = from[2] + (to[2] - from[2]) * f
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() { anim?.cancel(); look = null; super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        if (width < 20 || height < 20 || items.isEmpty()) return
        when (kind) {
            "tiles" -> drawTiles(c)
            "quick" -> drawQuick(c)
            "gauges" -> drawGauges(c)
            else -> drawLights(c)
        }
    }

    // ---- aiuti ----

    private fun icon(c: Canvas, res: Int, cx: Float, cy: Float, size: Float, color: Int) {
        val dr = drawables.getOrPut(res) { context.getDrawable(res)!!.mutate() }
        dr.setTint(color)
        val h = (size / 2).toInt()
        dr.setBounds((cx - h).toInt(), (cy - h).toInt(), (cx + h).toInt(), (cy + h).toInt())
        dr.draw(c)
    }

    private fun line(c: Canvas, s: String, x: Float, y: Float, size: Float, maxW: Float, color: Int,
                     face: Typeface = Typeface.DEFAULT, align: Paint.Align = Paint.Align.LEFT, minSize: Float = 8 * d) {
        if (maxW <= 0) return
        text.typeface = face; text.textAlign = align; text.color = color; text.textSize = size
        val w = text.measureText(s)
        if (w > maxW && w > 0) text.textSize = max(minSize, size * maxW / w)
        c.drawText(TextUtils.ellipsize(s, text, maxW, TextUtils.TruncateAt.END).toString(), x, y, text)
    }

    private fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a shl 24)

    // ---- Riquadri ----

    private fun drawTiles(c: Canvas) {
        val gap = 5 * d
        val n = items.size
        // Due righe (3 + 2) se c'e' altezza, altrimenti una sola.
        val rows = if (height > 70 * d) 2 else 1
        val perRow = if (rows == 2) (n + 1) / 2 else n
        val th = (height - gap * (rows - 1)) / rows
        items.forEachIndexed { i, it ->
            val r = i / perRow
            val inRow = if (r == 0) perRow else n - perRow
            val tw = (width - gap * (inRow - 1)) / inRow
            val x = (i % perRow) * (tw + gap)
            val y = r * (th + gap)
            rect.set(x, y, x + tw, y + th)
            fill.color = alpha(it.state, 0x26)
            c.drawRoundRect(rect, 8 * d, 8 * d, fill)
            val pad = 6 * d
            val ic = min(16 * d, th * 0.34f)
            icon(c, it.icon, x + pad + ic / 2, y + pad + ic / 2, ic, it.state)
            line(c, it.label, x + pad * 1.6f + ic, y + pad + ic * 0.78f, min(11 * d, th * 0.24f), tw - pad * 2.6f - ic, Color.WHITE, Typeface.DEFAULT_BOLD)
            line(c, it.value, x + pad, y + th - pad, min(11 * d, th * 0.24f), tw - 2 * pad, 0xFFB8C0C8.toInt())
        }
    }

    // ---- Pulsanti tondi (impostazioni rapide) ----

    private fun drawQuick(c: Canvas) {
        val n = items.size
        val cw = width / n.toFloat()
        val valueSize = min(10.5f * d, height * 0.15f)
        val r = min(cw * 0.36f, (height - valueSize * 2.6f) / 2)
        val cy = (height - valueSize * 2.2f) / 2 + r * 0.05f
        items.forEachIndexed { i, it ->
            val cx = cw * (i + 0.5f)
            val on = it.state != OFF
            fill.color = if (on) it.state else 0xFF2A3038.toInt()
            c.drawCircle(cx, cy, r, fill)
            icon(c, it.icon, cx, cy, r * 1.05f, if (on) 0xFF0E1216.toInt() else 0xFF8A939E.toInt())
            // Sotto il nome (corto): lo stato lo dice gia' il colore, i valori non ci starebbero.
            line(c, it.label, cx, cy + r + valueSize * 1.35f, valueSize, cw - 4 * d, if (on) Color.WHITE else 0xFF8A939E.toInt(),
                align = Paint.Align.CENTER, minSize = 7 * d)
        }
    }

    // ---- Indicatori ----

    private fun drawGauges(c: Canvas) {
        val e = extra ?: return
        // A sinistra due anelli: RAM e spazio occupati.
        val ringSide = min(height.toFloat() * 0.92f, width * 0.24f)
        val thick = ringSide * 0.11f
        fun ring(x: Float, frac: Float, label: String, free: String) {
            val r = ringSide / 2 - thick / 2
            val cx = x + ringSide / 2
            val cy = height / 2f
            rect.set(cx - r, cy - r, cx + r, cy + r)
            stroke.strokeWidth = thick
            stroke.color = 0x24FFFFFF
            c.drawArc(rect, 135f, 270f, false, stroke)
            val color = when { frac > 0.9f -> CORAL; frac > 0.75f -> PARTIAL; else -> ON }
            stroke.color = color
            if (frac > 0.005f) c.drawArc(rect, 135f, 270f * frac.coerceIn(0f, 1f), false, stroke)
            line(c, "${(frac * 100).toInt()}%", cx, cy + ringSide * 0.06f, ringSide * 0.22f, r * 1.4f, Color.WHITE, Typeface.DEFAULT_BOLD, Paint.Align.CENTER)
            line(c, label, cx, cy + ringSide * 0.28f, ringSide * 0.13f, r * 1.5f, MUTED, align = Paint.Align.CENTER, minSize = 7 * d)
            line(c, free, cx, cy + r + thick * 0.4f, ringSide * 0.12f, ringSide, MUTED, align = Paint.Align.CENTER, minSize = 7 * d)
        }
        ring(0f, ram, "RAM", e.ramFree)
        ring(ringSide + 6 * d, disk, context.getString(R.string.info_status_storage).replaceFirstChar { it.uppercase() }, e.diskFree)
        // A destra: tacche del segnale e le altre voci a pallino.
        val left = ringSide * 2 + 18 * d
        val w = width - left
        if (w < 50 * d) return
        val rowH = height / 4f
        val size = min(12 * d, rowH * 0.5f)
        // Segnale: 4 tacche crescenti.
        val bw = min(5 * d, w * 0.03f)
        val bh = rowH * 0.75f
        for (k in 0 until 4) {
            val h = bh * (k + 1) / 4f
            val x = left + k * (bw + 2.5f * d)
            rect.set(x, rowH * 0.85f - h, x + bw, rowH * 0.85f)
            val lit = (bars - k).coerceIn(0f, 1f)
            fill.color = if (lit > 0.5f) ON else 0x33FFFFFF
            c.drawRoundRect(rect, bw / 3, bw / 3, fill)
        }
        val net = items.getOrNull(2)
        line(c, net?.value ?: "—", left + 4 * (bw + 2.5f * d) + 6 * d, rowH * 0.8f, size, w - 4 * (bw + 2.5f * d) - 6 * d, Color.WHITE)
        listOf(0, 1, 3).forEachIndexed { k, i ->
            val it = items.getOrNull(i) ?: return@forEachIndexed
            val y = rowH * (k + 1) + rowH * 0.62f
            fill.color = it.state
            c.drawCircle(left + 4 * d, y - size * 0.33f, 4 * d, fill)
            line(c, "${it.label}  ${it.value}", left + 14 * d, y, size, w - 14 * d, Color.WHITE)
        }
    }

    // ---- Spie del cruscotto ----

    private fun drawLights(c: Canvas) {
        val lamps = items.take(4)
        val n = lamps.size
        val bottom = min(12 * d, height * 0.2f)
        val cw = width / n.toFloat()
        val size = min(cw * 0.42f, (height - bottom * 2.2f) * 0.62f)
        val cy = (height - bottom * 2f) / 2
        lamps.forEachIndexed { i, it ->
            val cx = cw * (i + 0.5f)
            val on = it.state != OFF
            if (on) {
                // Alone: la spia "accesa" si illumina attorno.
                fill.shader = RadialGradient(cx, cy, size * 0.95f, alpha(it.state, 0x66), alpha(it.state, 0), Shader.TileMode.CLAMP)
                c.drawCircle(cx, cy, size * 0.95f, fill)
                fill.shader = null
            }
            icon(c, it.icon, cx, cy, size, if (on) it.state else 0xFF3A414A.toInt())
        }
        // Sotto: la rete in uso (il Wi-Fi se collegato) e la memoria libera, in breve.
        val net = items.getOrNull(0)?.takeIf { it.state == ON }?.value ?: items.getOrNull(2)?.value
        val e = extra
        val summary = listOfNotNull(net, e?.let { "RAM ${it.ramFree}" },
            e?.let { "${context.getString(R.string.info_status_storage)} ${it.diskFree}" }).joinToString(" · ")
        line(c, summary, width / 2f, height - bottom * 0.3f, bottom, width.toFloat(), MUTED, align = Paint.Align.CENTER)
    }

    companion object {
        const val ON = 0xFF5EE0A0.toInt()
        const val PARTIAL = 0xFFFFC857.toInt()
        const val OFF = 0xFF6A737E.toInt()
        private const val CORAL = 0xFFFF7A6B.toInt()
        private const val MUTED = 0xFF9AA3AD.toInt()
    }
}

/** Quello che della scheda Stato disegnata si vede: due letture con lo stesso [StatusLook] danno lo stesso disegno. */
internal data class StatusLook(
    val items: List<StatusView.Item>, val ram: Int, val disk: Int, val ramFree: String, val diskFree: String, val signal: Int?,
) {
    companion object {
        fun of(items: List<StatusView.Item>, e: StatusView.Extra) =
            StatusLook(items, (e.ramUsed * 100).toInt(), (e.diskUsed * 100).toInt(), e.ramFree, e.diskFree, e.signal)

        /**
         * C'e' un salto da animare, fra i valori mostrati e quelli nuovi (RAM, spazio, tacche)? Gli anelli ci
         * sono solo in Indicatori, e uno o due punti di memoria vanno e vengono di continuo: si scrivono e basta.
         */
        fun jumps(kind: String, from: FloatArray, to: FloatArray) = kind == "gauges" &&
            (abs(to[0] - from[0]) >= 0.03f || abs(to[1] - from[1]) >= 0.03f || abs(to[2] - from[2]) >= 2f)
    }
}
