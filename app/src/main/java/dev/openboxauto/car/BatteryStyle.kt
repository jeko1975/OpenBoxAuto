package dev.openboxauto.car

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import androidx.annotation.StringRes
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.tr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Stili della batteria nella scheda "Telefono", scelti nelle impostazioni sul telefono (valgono
 * per l'auto e per la dashboard del telefono), come gli stili dell'orologio ([ClockStyle]).
 */
object BatteryStyle {
    const val KEY = "battery_style"

    /** [id] e' il valore salvato nelle preferenze; nome e descrizione sono tradotti. */
    class Style(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Style("ring", R.string.info_battery_ring, R.string.info_battery_ring_hint),
        Style("liquid", R.string.info_battery_liquid, R.string.info_battery_liquid_hint),
        Style("cell", R.string.info_battery_cell, R.string.info_battery_cell_hint),
        Style("bar", R.string.info_battery_bar, R.string.info_battery_bar_hint),
        Style("segments", R.string.info_battery_segments, R.string.info_battery_segments_hint),
        Style("number", R.string.info_battery_number, R.string.info_battery_number_hint),
    )

    /** Stile salvato; un valore sconosciuto (versione piu' nuova, prova) torna all'anello. */
    fun get(context: Context): String {
        val id = LauncherPrefs.prefs(context).getString(KEY, null)
        return if (all.any { it.id == id }) id!! else "ring"
    }

    fun set(context: Context, id: String) {
        LauncherPrefs.prefs(context).edit().putString(KEY, id).apply()
    }

    fun label(context: Context): String = all.first { it.id == get(context) }.label

    const val GREEN = 0xFF5EE0A0.toInt()
    const val AMBER = 0xFFFFC857.toInt()
    const val CORAL = 0xFFFF7A6B.toInt()
    const val CHARGE = 0xFF4FD8FF.toInt()

    /** Azzurro attaccata alla corrente, altrimenti verde, ambra sotto il 50%, corallo sotto il 20%. */
    fun color(pct: Int, plugged: Boolean) = when {
        plugged -> CHARGE
        pct < 0 || pct >= 50 -> GREEN
        pct >= 20 -> AMBER
        else -> CORAL
    }
}

/**
 * Batteria del telefono disegnata nello stile [kind] ([BatteryStyle]). Sempre animata mentre
 * si vede: in carica il movimento va verso il pieno (cometa, strisce, bolle, frecce in su,
 * tacca che corre), in scarica scivola lento verso il vuoto; sotto il 20% il colore pulsa.
 * Attaccata ma piena sta ferma. Il livello nuovo ci arriva con un'animazione breve.
 */
class BatteryView(context: Context, private val kind: String, private val unit: String) : View(context) {

    private val d = resources.displayMetrics.density
    private val clock = IconClock(this)

    private var pct = -1
    private var plugged = false
    private var charging = false
    private var shown = 0f
    private var animator: ValueAnimator? = null

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x26FFFFFF }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x8CFFFFFF.toInt() }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    // Ombra scura: il fulmine giallo si legge anche sopra il riempimento azzurro.
    private val bolt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD54F.toInt()
        setShadowLayer(2.5f * resources.displayMetrics.density, 0f, 0f, 0xCC000000.toInt())
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.LEFT
        typeface = Typeface.create(if (kind == "number") "sans-serif-condensed" else "sans-serif-light", Typeface.NORMAL)
        setShadowLayer(3f * resources.displayMetrics.density, 0f, resources.displayMetrics.density, 0x88000000.toInt())
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8C96A3.toInt(); textAlign = Paint.Align.CENTER }
    private val rect = RectF()
    private val rect2 = RectF()
    private val path = Path()

    /** Livello (0..100, -1 = sconosciuto), attaccata alla corrente, in carica (non ancora piena). */
    fun set(pct: Int, plugged: Boolean, charging: Boolean) {
        if (pct == this.pct && plugged == this.plugged && charging == this.charging) return
        this.pct = pct; this.plugged = plugged; this.charging = charging
        animator?.cancel()
        animator = ValueAnimator.ofFloat(shown, pct.coerceIn(0, 100) / 100f).apply {
            duration = 700
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
        clock.update(moving())
        invalidate()
    }

    /** In carica o in scarica; attaccata e piena resta ferma. */
    private fun moving() = pct >= 0 && (charging || !plugged)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        clock.update(moving())
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        clock.update(moving())
    }

    override fun onDetachedFromWindow() {
        clock.stop()
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        if (width < 8 || height < 8) return
        val t = clock.t
        val col = BatteryStyle.color(pct, plugged)
        // Sotto il 20% (non in carica) il riempimento pulsa piano.
        val a = if (!plugged && pct in 0..19) (150 + 105 * (0.5f + 0.5f * cos(t * 2 * PI / 1.4))).toInt() else 255
        val value = if (pct < 0) "--" else "$pct%"
        when (kind) {
            "liquid" -> drawLiquid(c, t, col, a, value)
            "cell" -> drawCell(c, t, col, a, value)
            "bar" -> drawBar(c, t, col, a, value)
            "segments" -> drawSegments(c, t, col, a, value)
            "number" -> drawNumber(c, t, col, a, value)
            else -> drawRing(c, t, col, a, value)
        }
    }

    // ---- pezzi comuni ----

    /** Larghezza di valore e fulmine (in carica) col corpo attuale di [text]. */
    private fun valueWidth(value: String): Float {
        val b = if (charging) text.textSize * 0.72f * 0.6f + text.textSize * 0.1f else 0f
        return b + text.measureText(value)
    }

    /** Rimpicciolisce il testo perche' "100%" (col fulmine) stia in [maxW]. */
    private fun fitText(size: Float, maxW: Float) {
        text.textSize = size
        val w = valueWidth("100%")
        if (w > maxW && w > 0) text.textSize = size * maxW / w
    }

    /** Valore centrato in [cx], col fulmine che pulsa davanti quando e' in carica. */
    private fun drawValue(c: Canvas, cx: Float, baseline: Float, value: String, t: Float) {
        var x = cx - valueWidth(value) / 2f
        if (charging) {
            val h = text.textSize * 0.72f
            val w = h * 0.6f
            bolt.alpha = (170 + 85 * sin(t * 2 * PI / 1.2)).toInt().coerceIn(0, 255)
            drawBolt(c, x, baseline - h, w, h)
            x += w + text.textSize * 0.1f
        }
        c.drawText(value, x, baseline, text)
    }

    private fun drawBolt(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        val pts = floatArrayOf(0.55f, 0f, 0.05f, 0.56f, 0.42f, 0.56f, 0.3f, 1f, 0.95f, 0.4f, 0.56f, 0.4f, 0.75f, 0f)
        path.reset()
        for (i in pts.indices step 2) {
            val px = x + pts[i] * w
            val py = y + pts[i + 1] * h
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        c.drawPath(path, bolt)
    }

    /**
     * Riflesso che scorre dentro [r] (gia' ritagliato): in carica verso destra o in su ([vertical]),
     * veloce; in scarica all'indietro, lento.
     */
    private fun drawShimmer(c: Canvas, r: RectF, t: Float, vertical: Boolean) {
        val len = if (vertical) r.height() else r.width()
        if (len < 2) return
        val band = max(len * 0.35f, 18 * d)
        val period = if (charging) 1.3f else 3.6f
        val f = (t % period) / period
        // Posizione lungo il riempimento, dal vuoto (0) al pieno (len).
        val p = if (charging) -band + f * (len + 2 * band) else len + band - f * (len + 2 * band)
        val alpha = if (charging) 0x55 else 0x30
        glow.shader = if (vertical)
            LinearGradient(0f, r.bottom - p + band, 0f, r.bottom - p - band,
                intArrayOf(0, Color.argb(alpha, 255, 255, 255), 0), null, Shader.TileMode.CLAMP)
        else
            LinearGradient(r.left + p - band, 0f, r.left + p + band, 0f,
                intArrayOf(0, Color.argb(alpha, 255, 255, 255), 0), null, Shader.TileMode.CLAMP)
        c.drawRect(r, glow)
        glow.shader = null
    }

    // ---- anello ----

    private fun drawRing(c: Canvas, t: Float, col: Int, a: Int, value: String) {
        val side = min(width, height).toFloat()
        val sw = max(5f * d, side * 0.07f)
        if (side <= sw * 3) return
        val cx = width / 2f
        val cy = height / 2f
        val r = side / 2f - sw
        rect.set(cx - r, cy - r, cx + r, cy + r)
        line.shader = null
        line.strokeCap = Paint.Cap.ROUND
        line.strokeWidth = sw
        line.color = 0x26FFFFFF
        c.drawCircle(cx, cy, r, line)
        val sweep = 360f * shown
        if (sweep > 1f) {
            line.color = col; line.alpha = a
            c.drawArc(rect, -90f, sweep, false, line)
            if (moving()) {
                // Cometa: in carica corre dall'inizio alla fine dell'arco, in scarica torna indietro piano.
                val period = if (charging) 1.6f else 4f
                val f = (t % period) / period
                val head = if (charging) f * sweep else sweep * (1 - f)
                val tail = min(50f, sweep)
                val dir = if (charging) 1f else -1f
                line.strokeCap = Paint.Cap.BUTT
                val steps = 10
                for (i in 0 until steps) {
                    val a0 = (head - dir * tail * i / steps).coerceIn(0f, sweep)
                    val a1 = (head - dir * tail * (i + 1) / steps).coerceIn(0f, sweep)
                    if (abs(a1 - a0) < 0.1f) continue
                    line.color = Color.argb(((if (charging) 0x90 else 0x50) * (1f - i.toFloat() / steps)).toInt(), 255, 255, 255)
                    c.drawArc(rect, -90f + min(a0, a1), abs(a1 - a0), false, line)
                }
                line.strokeCap = Paint.Cap.ROUND
            }
        }
        fitText(r * 0.55f, r * 1.45f)
        drawValue(c, cx, cy + text.textSize * 0.3f, value, t)
        unitPaint.textSize = r * 0.22f
        if (unit.isNotEmpty()) c.drawText(unit, cx, cy + text.textSize * 0.3f + unitPaint.textSize * 1.4f, unitPaint)
    }

    // ---- bolla di liquido ----

    private fun drawLiquid(c: Canvas, t: Float, col: Int, a: Int, value: String) {
        val r = min(width, height) / 2f - 2 * d
        if (r < 10 * d) return
        val cx = width / 2f
        val cy = height / 2f
        c.save()
        path.reset()
        path.addCircle(cx, cy, r, Path.Direction.CW)
        c.clipPath(path)
        track.alpha = 0x1A
        c.drawCircle(cx, cy, r, track)
        track.alpha = 0x26
        if (shown > 0.005f) {
            val level = cy + r - 2 * r * shown
            val amp = r * if (charging) 0.07f else 0.045f
            val speed = if (charging) 2.6f else 0.9f
            fun wave(phase: Float, color: Int) {
                path.reset()
                path.moveTo(cx - r, cy + r)
                val step = max(2f, r / 24f)
                var x = cx - r
                while (x <= cx + r + step) {
                    path.lineTo(x, level + amp * sin(2 * PI * (x - cx) / (r * 1.6f) + phase).toFloat())
                    x += step
                }
                path.lineTo(cx + r, cy + r)
                path.close()
                fill.color = color
                c.drawPath(path, fill)
            }
            val base = Color.argb(a, Color.red(col), Color.green(col), Color.blue(col))
            wave(-t * speed * 0.8f + 1.7f, Color.argb(a * 0x60 / 255, Color.red(col), Color.green(col), Color.blue(col)))
            wave(t * speed, Color.argb(a * 0xD0 / 255, Color.red(base), Color.green(base), Color.blue(base)))
            if (charging) {
                // Bollicine che salgono dal fondo fino alla superficie.
                for (i in 0 until 7) {
                    val period = 1.8f + (i * 0.37f) % 1.1f
                    val ph = ((t + i * 0.61f) / period) % 1f
                    val bx = cx + r * 0.62f * (((i * 0.383f) % 1f) * 2 - 1) + sin(t * 2 + i) * r * 0.03f
                    val by = cy + r - ph * (cy + r - level)
                    glow.color = Color.argb((0x90 * (1 - ph)).toInt(), 255, 255, 255)
                    c.drawCircle(bx, by, r * (0.025f + 0.02f * ((i * 0.57f) % 1f)), glow)
                }
            }
        }
        c.restore()
        outline.strokeWidth = 1.5f * d
        outline.alpha = 0x40
        c.drawCircle(cx, cy, r, outline)
        outline.alpha = 0x8C
        fitText(r * 0.5f, r * 1.5f)
        drawValue(c, cx, cy + text.textSize * 0.25f, value, t)
        unitPaint.textSize = r * 0.2f
        // Sotto la superficie il grigio non si leggerebbe: bianco velato con l'ombra del valore.
        unitPaint.color = 0xDDFFFFFF.toInt()
        unitPaint.setShadowLayer(2f * d, 0f, 0f, 0x99000000.toInt())
        if (unit.isNotEmpty()) c.drawText(unit, cx, cy + text.textSize * 0.25f + unitPaint.textSize * 1.4f, unitPaint)
        unitPaint.color = 0xFF8C96A3.toInt()
        unitPaint.clearShadowLayer()
    }

    // ---- pila orizzontale ----

    private fun drawCell(c: Canvas, t: Float, col: Int, a: Int, value: String) {
        val bw = min(width * 0.86f, height * 0.72f * 2.1f)
        val bh = bw / 2.1f
        val nubW = bh * 0.1f
        val nubH = bh * 0.38f
        val left = (width - bw - nubW - 1.5f * d) / 2f
        val top = (height - bh) / 2f
        val sw = max(2f * d, bh * 0.05f)
        outline.strokeWidth = sw
        rect.set(left + sw / 2, top + sw / 2, left + bw - sw / 2, top + bh - sw / 2)
        c.drawRoundRect(rect, bh * 0.2f, bh * 0.2f, outline)
        fill.color = 0x8CFFFFFF.toInt()
        rect2.set(left + bw + 1.5f * d, height / 2f - nubH / 2, left + bw + 1.5f * d + nubW, height / 2f + nubH / 2)
        c.drawRoundRect(rect2, nubW * 0.5f, nubW * 0.5f, fill)
        val inset = sw + 2.5f * d
        val innerW = bw - 2 * inset
        val innerH = bh - 2 * inset
        if (innerW > 2 && shown > 0.005f) {
            rect2.set(left + inset, top + inset, left + inset + innerW * shown, top + inset + innerH)
            fill.color = col; fill.alpha = a
            c.drawRoundRect(rect2, innerH * 0.16f, innerH * 0.16f, fill)
            if (moving()) {
                c.save()
                c.clipRect(rect2)
                if (charging) {
                    // Strisce oblique che avanzano verso il pieno.
                    val s = innerH * 0.8f
                    val off = (t * innerH * 1.4f) % s
                    line.shader = null
                    line.strokeCap = Paint.Cap.BUTT
                    line.strokeWidth = s * 0.32f
                    line.color = 0x2EFFFFFF
                    var x = rect2.left - innerH - s + off
                    while (x < rect2.right + s) {
                        c.drawLine(x, rect2.bottom, x + innerH, rect2.top, line)
                        x += s
                    }
                    line.strokeCap = Paint.Cap.ROUND
                } else drawShimmer(c, rect2, t, false)
                c.restore()
            }
        }
        fitText(innerH * 0.58f, innerW * 0.7f)
        drawValue(c, left + bw / 2f, height / 2f + text.textSize * 0.35f, value, t)
    }

    // ---- barra verticale ----

    private fun drawBar(c: Canvas, t: Float, col: Int, a: Int, value: String) {
        val bh = height * 0.92f
        val bw = min(bh * 0.46f, width * 0.28f)
        val nubH = bh * 0.06f
        val gap = 12 * d
        fitText(min(height * 0.34f, 40 * d * 1.6f), width - bw - gap - 4 * d)
        unitPaint.textSize = text.textSize * 0.36f
        val tw = max(valueWidth(value), if (unit.isNotEmpty()) unitPaint.measureText(unit) else 0f)
        val left = (width - (bw + gap + tw)) / 2f
        val top = (height - bh) / 2f
        val sw = max(2f * d, bw * 0.06f)
        outline.strokeWidth = sw
        rect.set(left + sw / 2, top + nubH + 1.5f * d + sw / 2, left + bw - sw / 2, top + bh - sw / 2)
        c.drawRoundRect(rect, bw * 0.18f, bw * 0.18f, outline)
        fill.color = 0x8CFFFFFF.toInt()
        rect2.set(left + bw * 0.3f, top, left + bw * 0.7f, top + nubH)
        c.drawRoundRect(rect2, nubH * 0.4f, nubH * 0.4f, fill)
        val inset = sw + 2.5f * d
        val innerTop = rect.top - sw / 2 + inset
        val innerBottom = rect.bottom + sw / 2 - inset
        val innerH = innerBottom - innerTop
        val innerW = bw - 2 * inset
        if (innerH > 2 && innerW > 2 && shown > 0.005f) {
            rect2.set(left + inset, innerBottom - innerH * shown, left + inset + innerW, innerBottom)
            fill.color = col; fill.alpha = a
            c.drawRoundRect(rect2, innerW * 0.16f, innerW * 0.16f, fill)
            if (moving()) {
                c.save()
                c.clipRect(rect2)
                // Frecce: in su in carica, in giu' piano in scarica.
                val cw = innerW * 0.5f
                val ch = cw * 0.38f
                val s = ch * 3.2f
                val speed = if (charging) innerW * 0.9f else innerW * 0.25f
                val off = (t * speed) % s
                line.shader = null
                line.strokeCap = Paint.Cap.ROUND
                line.strokeWidth = max(1.5f * d, innerW * 0.07f)
                line.color = if (charging) 0x55FFFFFF else 0x30FFFFFF
                val mx = rect2.centerX()
                var y = if (charging) rect2.bottom + s - off else rect2.top - s + off
                val dir = if (charging) -1f else 1f
                for (k in 0 until (rect2.height() / s).toInt() + 3) {
                    // Punta verso dove va il movimento.
                    c.drawLine(mx - cw / 2, y - dir * ch / 2, mx, y + dir * ch / 2, line)
                    c.drawLine(mx, y + dir * ch / 2, mx + cw / 2, y - dir * ch / 2, line)
                    y += dir * s
                }
                c.restore()
            }
        }
        val tx = left + bw + gap + tw / 2f
        val baseline = height / 2f + text.textSize * 0.2f
        drawValue(c, tx, baseline, value, t)
        if (unit.isNotEmpty()) c.drawText(unit, tx, baseline + unitPaint.textSize * 1.5f, unitPaint)
    }

    // ---- tacche ----

    private fun drawSegments(c: Canvas, t: Float, col: Int, a: Int, value: String) {
        val n = 10
        val rowW = width * 0.92f
        val gap = max(2f * d, rowW * 0.012f)
        val segW = (rowW - gap * (n - 1)) / n
        val segH = min(height * 0.3f, 28 * d)
        fitText(height * 0.38f, rowW * 0.8f)
        val ts = text.textSize
        val total = ts * 0.75f + 8 * d + segH
        val top = (height - total) / 2f
        val baseline = top + ts * 0.75f
        drawValue(c, width / 2f, baseline, value, t)
        val segTop = baseline + 8 * d
        val left = (width - rowW) / 2f
        val lit = if (pct <= 0) 0 else ceil(shown * n - 0.001f).toInt().coerceIn(1, n)
        // In carica una tacca corre dalle accese verso il pieno.
        val run = if (charging && lit < n) lit + ((t / 0.22f).toInt() % (n - lit + 1)) else -1
        val corner = max(2f * d, segW * 0.2f)
        for (i in 0 until n) {
            val x = left + i * (segW + gap)
            rect.set(x, segTop, x + segW, segTop + segH)
            when {
                i < lit -> {
                    fill.color = col
                    // In scarica l'ultima accesa respira.
                    fill.alpha = if (i == lit - 1 && !plugged)
                        (a * (0.45f + 0.55f * (0.5f + 0.5f * cos(t * 2 * PI / 2.6)))).toInt() else a
                    c.drawRoundRect(rect, corner, corner, fill)
                }
                i == run -> {
                    fill.color = col; fill.alpha = 0x70
                    c.drawRoundRect(rect, corner, corner, fill)
                }
                else -> c.drawRoundRect(rect, corner, corner, track)
            }
        }
    }

    // ---- numero grande ----

    private fun drawNumber(c: Canvas, t: Float, col: Int, a: Int, value: String) {
        val barH = max(4f * d, height * 0.07f)
        fitText(height * 0.62f, width * 0.86f)
        val ts = text.textSize
        val total = ts * 0.74f + 10 * d + barH
        val top = (height - total) / 2f
        val baseline = top + ts * 0.74f
        text.color = col; text.alpha = a
        drawValue(c, width / 2f, baseline, value, t)
        text.color = Color.WHITE
        val bw = width * 0.8f
        rect.set((width - bw) / 2f, baseline + 10 * d, (width + bw) / 2f, baseline + 10 * d + barH)
        c.drawRoundRect(rect, barH / 2, barH / 2, track)
        if (shown > 0.005f) {
            rect2.set(rect.left, rect.top, rect.left + bw * shown, rect.bottom)
            fill.color = col; fill.alpha = a
            c.drawRoundRect(rect2, barH / 2, barH / 2, fill)
            if (moving()) {
                c.save()
                c.clipRect(rect2)
                drawShimmer(c, rect2, t, false)
                c.restore()
            }
        }
    }
}
