package dev.openboxauto.car

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import dev.openboxauto.R
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdPid
import dev.openboxauto.tr
import java.text.DateFormat
import java.util.Date
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Cruscotto OBD a tutto schermo ([CarObdActivity]), disegnato a mano nello stile scelto
 * ([dev.openboxauto.obd.ObdDashStyle]): classico, sportivo, digitale, retro', anni '80, notte.
 *
 * Velocita', giri, liquido di raffreddamento, carburante e carico hanno le lancette (o le barre)
 * animate: il valore letto arriva ogni 150-300 ms e in mezzo l'indice lo insegue morbido. Gli
 * altri valori che l'auto da' si leggono in cifre. Le spie si accendono come quelle vere: motore
 * (codici memorizzati), batteria sotto 11,8 V, liquido oltre 112 °C, carburante sotto il 10%.
 * All'apertura le lancette fanno il giro di prova, come sulle auto.
 */
class ObdClusterView(context: Context) : View(context) {

    var style: String = "classic"
        set(v) {
            if (field != v) { field = v; invalidate() }
        }

    private var st = Obd.State()
    /** Testo al posto dei dati quando l'adattatore non e' collegato. */
    private var message: String? = null

    private val target = FloatArray(5)
    private val shown = floatArrayOf(0f, 0f, MIN[IC], 0f, 0f)
    private val has = BooleanArray(5)
    private var last = 0L
    private var testStart = -10_000L
    private var flashText: String? = null
    private var flashUntil = 0L

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    fun update(s: Obd.State, msg: String?) {
        st = s
        message = msg
        for (i in 0..4) {
            val v = s.values[PIDS[i].pid]
            has[i] = v != null && s.status == Obd.Status.CONNECTED
            if (v != null) target[i] = v.toFloat().coerceIn(MIN[i], MAX[i])
        }
        invalidate()
    }

    /** Giro di prova delle lancette, come all'accensione. */
    fun selfTest() {
        testStart = SystemClock.uptimeMillis()
        last = testStart
        invalidate()
    }

    /** Scritta breve in alto (lo stile appena scelto). */
    fun flash(t: String) {
        flashText = t
        flashUntil = SystemClock.uptimeMillis() + 1600
        invalidate()
    }

    // ---- animazione ----

    /** Avvicina gli indici ai valori letti; true se qualcosa si muove ancora. */
    private fun step(now: Long): Boolean {
        val dt = (now - last).coerceIn(0, 80)
        last = now
        val k = 1f - exp(-dt / 140f)
        var moving = now - testStart < 1600
        for (i in 0..4) {
            val goal = when {
                now - testStart < 650 -> MAX[i]
                has[i] -> target[i]
                else -> MIN[i]
            }
            shown[i] += (goal - shown[i]) * k
            if (abs(goal - shown[i]) > (MAX[i] - MIN[i]) * 0.002f) moving = true
        }
        return moving
    }

    private fun frac(i: Int) = ((shown[i] - MIN[i]) / (MAX[i] - MIN[i])).coerceIn(0f, 1f)

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val moving = step(now)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        when (style) {
            "sport" -> drawSport(c, w, h)
            "digital" -> drawDigital(c, w, h)
            "retro" -> drawDials(c, w, h, RETRO)
            "eighties" -> drawEighties(c, w, h, now)
            "night" -> drawNight(c, w, h)
            else -> drawDials(c, w, h, CLASSIC)
        }
        message?.let { drawMessage(c, w, h, it) }
        val flashing = now < flashUntil
        if (flashing) flashText?.let { drawFlash(c, w, h, it) }
        when {
            moving -> postInvalidateOnAnimation()
            style == "eighties" -> postInvalidateDelayed(40)
            flashing -> postInvalidateDelayed(flashUntil - now)
        }
    }

    // ---- quadranti con lancette: classico e retro' ----

    private class Pal(
        val bg0: Int, val bg1: Int, val face0: Int, val face1: Int, val rim: IntArray,
        val tick: Int, val num: Int, val needle: Int, val red: Int, val text: Int, val muted: Int,
        val font: Typeface,
        /** Testi della striscia centrale, sul fondo e non sui quadranti. */
        val stripText: Int = text, val stripMuted: Int = muted,
    )

    private fun drawDials(c: Canvas, w: Float, h: Float, p: Pal) {
        fill.shader = LinearGradient(0f, 0f, 0f, h, p.bg0, p.bg1, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, fill)
        fill.shader = null
        val r = min(h * 0.45f, w * 0.19f)
        val pad = r * 0.12f
        val cy = h * 0.52f
        val cxL = pad + r
        val cxR = w - pad - r
        dial(c, cxL, cy, r, p, 8000f, 1000f, 1000f, 6500f, frac(IR), tr(R.string.obd_dash_rpm_scale),
            null, IC, p)
        val speed = if (has[IS]) shown[IS].roundToInt().toString() else "--"
        dial(c, cxR, cy, r, p, 240f, 20f, 1f, Float.MAX_VALUE, frac(IS), tr(R.string.obd_unit_kmh), speed, IF, p)
        // Striscia centrale: spie, altri valori, ora.
        val x0 = cxL + r + pad * 0.5f
        val x1 = cxR - r - pad * 0.5f
        centerStrip(c, x0, x1, h * 0.08f, h * 0.94f, p.stripText, p.stripMuted, p.font)
    }

    private fun dial(
        c: Canvas, cx: Float, cy: Float, r: Float, p: Pal, maxV: Float, major: Float, div: Float,
        redFrom: Float, f: Float, unit: String, digital: String?, sub: Int, pal: Pal,
    ) {
        // Fondo e cornice.
        fill.shader = RadialGradient(cx, cy - r * 0.2f, r * 1.1f, p.face0, p.face1, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill)
        fill.shader = null
        line.strokeWidth = r * 0.05f
        line.shader = if (p.rim.size > 1) SweepGradient(cx, cy, p.rim, null) else null
        line.color = p.rim[0]
        c.drawCircle(cx, cy, r, line)
        line.shader = null
        // Zona rossa.
        if (redFrom < maxV) {
            line.color = p.red
            line.strokeWidth = r * 0.06f
            line.strokeCap = Paint.Cap.BUTT
            rect.set(cx - r * 0.88f, cy - r * 0.88f, cx + r * 0.88f, cy + r * 0.88f)
            c.drawArc(rect, 135f + 270f * redFrom / maxV, 270f * (1 - redFrom / maxV), false, line)
            line.strokeCap = Paint.Cap.ROUND
        }
        // Tacche e numeri.
        val minor = major / 2
        var v = 0f
        text.typeface = p.font
        text.textAlign = Paint.Align.CENTER
        text.textSize = r * 0.15f
        while (v <= maxV + 0.1f) {
            val a = Math.toRadians((135.0 + 270.0 * v / maxV))
            val isMajor = (v / major) == (v / major).roundToInt().toFloat()
            val r0 = if (isMajor) r * 0.78f else r * 0.84f
            line.color = if (v >= redFrom) p.red else p.tick
            line.strokeWidth = if (isMajor) r * 0.025f else r * 0.012f
            c.drawLine(cx + cos(a).toFloat() * r0, cy + sin(a).toFloat() * r0,
                cx + cos(a).toFloat() * r * 0.92f, cy + sin(a).toFloat() * r * 0.92f, line)
            // Numeri a ogni tacca grande (sul tachimetro uno si' e uno no se sono fitti).
            val labelEvery = if (maxV / major > 10) 2 else 1
            if (isMajor && (v / major).roundToInt() % labelEvery == 0) {
                text.color = if (v >= redFrom) p.red else p.num
                val lx = cx + cos(a).toFloat() * r * 0.63f
                val ly = cy + sin(a).toFloat() * r * 0.63f - (text.ascent() + text.descent()) / 2
                c.drawText((v / div).roundToInt().toString(), lx, ly, text)
            }
            v += minor
        }
        // Unita', cifre, barretta del liquido o del carburante.
        text.textSize = r * 0.09f
        text.color = p.muted
        c.drawText(unit, cx, cy - r * 0.3f, text)
        if (digital != null) {
            text.textSize = r * 0.2f
            text.color = p.text
            c.drawText(digital, cx, cy + r * 0.42f, text)
        }
        subBar(c, cx - r * 0.26f, cx + r * 0.36f, cy + r * 0.7f, r * 0.05f, sub, pal.text, pal.muted, r * 0.15f)
        // Lancetta.
        val ang = 135f + 270f * f
        c.save()
        c.rotate(ang, cx, cy)
        path.reset()
        path.moveTo(cx + r * 0.9f, cy)
        path.lineTo(cx - r * 0.16f, cy - r * 0.035f)
        path.lineTo(cx - r * 0.16f, cy + r * 0.035f)
        path.close()
        fill.color = p.needle
        fill.setShadowLayer(r * 0.04f, 0f, 0f, p.needle and 0x88FFFFFF.toInt())
        c.drawPath(path, fill)
        fill.clearShadowLayer()
        c.restore()
        fill.color = p.rim[0]
        c.drawCircle(cx, cy, r * 0.08f, fill)
        fill.color = p.face1
        c.drawCircle(cx, cy, r * 0.04f, fill)
    }

    /** Barretta orizzontale con l'icona del liquido (IC) o del carburante (IF). */
    private fun subBar(c: Canvas, x0: Float, x1: Float, y: Float, th: Float, i: Int, fg: Int, muted: Int, icon: Float) {
        val warn = warnColor(i)
        drawIcon(c, if (i == IC) R.drawable.ic_thermo else R.drawable.ic_fuel, x0 - icon * 0.9f, y, icon, warn ?: muted)
        line.strokeWidth = th
        line.color = (muted and 0x00FFFFFF) or 0x55000000
        c.drawLine(x0, y, x1, y, line)
        if (has[i]) {
            line.color = warn ?: fg
            c.drawLine(x0, y, x0 + (x1 - x0) * frac(i), y, line)
        }
    }

    /** Colore di allarme di liquido o carburante, null se va bene. */
    private fun warnColor(i: Int): Int? = when {
        !has[i] -> null
        i == IC && target[IC] >= 112f -> RED
        i == IF && target[IF] <= 10f -> AMBER
        else -> null
    }

    private fun drawIcon(c: Canvas, res: Int, cx: Float, cy: Float, size: Float, color: Int) {
        val d = context.getDrawable(res)?.mutate() ?: return
        d.setTint(color)
        val half = size / 2
        d.setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())
        d.draw(c)
    }

    /** Spie accese: icona e colore. */
    private fun lamps(): List<Pair<Int, Int>> {
        val out = mutableListOf<Pair<Int, Int>>()
        if (st.mil == true) out += R.drawable.ic_obd to AMBER
        val volts = st.values[ObdPid.VOLTAGE.pid]
        if (st.status == Obd.Status.CONNECTED && volts != null && volts < 11.8) out += R.drawable.ic_battery to RED
        warnColor(IC)?.let { out += R.drawable.ic_thermo to it }
        warnColor(IF)?.let { out += R.drawable.ic_fuel to it }
        return out
    }

    private fun drawLamps(c: Canvas, cx: Float, cy: Float, size: Float) {
        val l = lamps()
        if (l.isEmpty()) return
        val gap = size * 1.3f
        var x = cx - gap * (l.size - 1) / 2
        for ((res, color) in l) {
            drawIcon(c, res, x, cy, size, color)
            x += gap
        }
    }

    /** Valori in cifre oltre a quelli con l'indice: quelli che l'auto da'. */
    private fun extras(): List<ObdPid> {
        val sup = st.supported ?: return emptyList()
        return EXTRAS.filter { it.pid in sup && st.values[it.pid] != null }
    }

    private fun value(p: ObdPid): String = st.values[p.pid]?.let { p.format(it) } ?: "--"

    private fun clock(): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())

    private fun centerStrip(c: Canvas, x0: Float, x1: Float, top: Float, bottom: Float, fg: Int, muted: Int, font: Typeface) {
        val cw = x1 - x0
        if (cw < 20) return
        val cx = (x0 + x1) / 2
        val size = min(cw / 9f, (bottom - top) * 0.05f)
        drawLamps(c, cx, top + size * 1.2f, size * 1.6f)
        text.typeface = font
        text.textAlign = Paint.Align.CENTER
        var y = top + size * 4f
        for (p in extras()) {
            if (y + size * 2.6f > bottom - size * 3f) break
            text.textSize = size * 0.8f
            text.color = muted
            c.drawText(fit(p.label, cw, text), cx, y, text)
            text.textSize = size * 1.3f
            text.color = fg
            c.drawText("${value(p)} ${p.unit}", cx, y + size * 1.4f, text)
            y += size * 2.9f
        }
        text.textSize = size * 1.5f
        text.color = fg
        c.drawText(clock(), cx, bottom - size * 0.5f, text)
    }

    /** Accorcia il testo con "…" finche' sta in [maxW]. */
    private fun fit(s: String, maxW: Float, p: Paint): String {
        if (p.measureText(s) <= maxW) return s
        var t = s
        while (t.length > 1 && p.measureText("$t…") > maxW) t = t.dropLast(1)
        return "$t…"
    }

    // ---- sportivo: contagiri al centro con la velocita' in cifre ----

    private fun drawSport(c: Canvas, w: Float, h: Float) {
        fill.shader = RadialGradient(w / 2, h * 0.45f, max(w, h) * 0.7f, 0xFF1C1C1F.toInt(), 0xFF050505.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, fill)
        fill.shader = null
        val r = min(h * 0.46f, w * 0.27f)
        val cx = w / 2
        val cy = h * 0.52f
        val f = frac(IR)
        val shift = has[IR] && target[IR] >= 6200f
        // Anello: fondo, tacche, riempimento dei giri.
        rect.set(cx - r * 0.86f, cy - r * 0.86f, cx + r * 0.86f, cy + r * 0.86f)
        line.strokeCap = Paint.Cap.BUTT
        line.strokeWidth = r * 0.12f
        line.color = 0xFF26262A.toInt()
        c.drawArc(rect, 135f, 270f, false, line)
        line.color = SPORT_RED
        c.drawArc(rect, 135f + 270f * 6500f / 8000f, 270f * 1500f / 8000f, false, line)
        line.shader = SweepGradient(cx, cy, intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), SPORT_RED, 0xFFFFFFFF.toInt()),
            floatArrayOf(0f, 0.55f, 0.62f, 1f)).also { sh ->
            val m = android.graphics.Matrix(); m.setRotate(135f, cx, cy); sh.setLocalMatrix(m)
        }
        line.color = Color.WHITE
        if (f > 0.002f) c.drawArc(rect, 135f, 270f * f, false, line)
        line.shader = null
        line.strokeCap = Paint.Cap.ROUND
        if (shift) {
            line.color = SPORT_RED
            line.strokeWidth = r * 0.03f
            c.drawCircle(cx, cy, r * 0.99f, line)
        }
        text.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
        text.textAlign = Paint.Align.CENTER
        for (k in 0..8) {
            val a = Math.toRadians(135.0 + 270.0 * k / 8)
            text.textSize = r * 0.13f
            text.color = if (k >= 7) SPORT_RED else 0xFFBDBDBD.toInt()
            c.drawText(k.toString(), cx + cos(a).toFloat() * r * 0.62f,
                cy + sin(a).toFloat() * r * 0.62f - (text.ascent() + text.descent()) / 2, text)
        }
        // Velocita'.
        text.textSize = r * 0.46f
        text.color = Color.WHITE
        c.drawText(if (has[IS]) shown[IS].roundToInt().toString() else "--", cx, cy + r * 0.14f, text)
        text.typeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        text.textSize = r * 0.1f
        text.color = 0xFF9E9E9E.toInt()
        c.drawText(tr(R.string.obd_unit_kmh), cx, cy + r * 0.32f, text)
        c.drawText(if (has[IR]) "${(shown[IR] / 10).roundToInt() * 10} ${tr(R.string.obd_unit_rpm)}" else tr(R.string.obd_dash_rpm_scale), cx, cy + r * 0.72f, text)
        // Fianchi: a sinistra liquido e olio, a destra carburante, tensione e carico.
        val sideW = (w - 2 * r) / 2 - r * 0.2f
        drawLamps(c, cx, cy - r * 0.42f, r * 0.13f)
        sideTiles(c, r * 0.1f, h * 0.12f, sideW, h * 0.8f, listOf(ObdPid.COOLANT, ObdPid.OIL, ObdPid.INTAKE), SPORT_RED)
        sideTiles(c, w - r * 0.1f - sideW, h * 0.12f, sideW, h * 0.8f, listOf(ObdPid.FUEL, ObdPid.VOLTAGE, ObdPid.LOAD, ObdPid.THROTTLE), SPORT_RED)
    }

    /** Riquadri dei fianchi: nome, valore, e una barretta per liquido, carburante e carico. */
    private fun sideTiles(c: Canvas, x: Float, top: Float, tw: Float, th: Float, pids: List<ObdPid>, accent: Int) {
        if (tw < 40) return
        val sup = st.supported
        val list = pids.filter { sup == null || it.pid in sup }.take(4)
        if (list.isEmpty()) return
        val rowH = min(th / list.size, tw * 0.55f)
        var y = top + (th - rowH * list.size) / 2
        text.textAlign = Paint.Align.LEFT
        for (p in list) {
            text.typeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
            text.textSize = rowH * 0.18f
            text.color = 0xFF9E9E9E.toInt()
            c.drawText(fit(p.label.uppercase(), tw, text), x, y + rowH * 0.22f, text)
            text.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            text.textSize = rowH * 0.36f
            text.color = Color.WHITE
            val v = value(p)
            c.drawText(v, x, y + rowH * 0.6f, text)
            val vw = text.measureText("$v ")
            text.textSize = rowH * 0.18f
            text.color = 0xFF9E9E9E.toInt()
            c.drawText(p.unit, x + vw, y + rowH * 0.6f, text)
            val gi = when (p) { ObdPid.COOLANT -> IC; ObdPid.FUEL -> IF; ObdPid.LOAD -> IL; else -> -1 }
            if (gi >= 0) {
                line.strokeWidth = rowH * 0.06f
                line.color = 0xFF333338.toInt()
                c.drawLine(x, y + rowH * 0.75f, x + tw, y + rowH * 0.75f, line)
                if (has[gi]) {
                    line.color = warnColor(gi) ?: accent
                    c.drawLine(x, y + rowH * 0.75f, x + tw * frac(gi), y + rowH * 0.75f, line)
                }
            }
            y += rowH
        }
    }

    // ---- digitale: velocita' grande e arco di LED per i giri ----

    private fun drawDigital(c: Canvas, w: Float, h: Float) {
        fill.shader = LinearGradient(0f, 0f, 0f, h, 0xFF071226.toInt(), 0xFF02060E.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, fill)
        fill.shader = null
        val cx = w / 2
        val bottomBand = h * 0.2f
        val dotsRoom = h * 0.05f // i pallini delle pagine, sotto
        val cy = (h - bottomBand) * 0.62f
        val r = min(w * 0.3f, (h - bottomBand) * 0.55f)
        // Arco di 44 segmenti per i giri.
        val n = 44
        val lit = (frac(IR) * n).roundToInt()
        line.strokeCap = Paint.Cap.BUTT
        line.strokeWidth = r * 0.12f
        rect.set(cx - r, cy - r, cx + r, cy + r)
        val sweep = 220f
        val start = 160f
        val seg = sweep / n
        for (k in 0 until n) {
            val at = k.toFloat() / n
            val col = when { at >= 0.81f -> RED; at >= 0.65f -> AMBER; else -> CYAN }
            line.color = if (k < lit) col else (col and 0x00FFFFFF) or 0x22000000
            c.drawArc(rect, start + k * seg + seg * 0.12f, seg * 0.76f, false, line)
        }
        line.strokeCap = Paint.Cap.ROUND
        text.textAlign = Paint.Align.CENTER
        text.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        text.textSize = r * 0.62f
        text.color = Color.WHITE
        c.drawText(if (has[IS]) shown[IS].roundToInt().toString() else "--", cx, cy + r * 0.12f, text)
        text.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        text.textSize = r * 0.11f
        text.color = CYAN
        c.drawText(tr(R.string.obd_unit_kmh), cx, cy + r * 0.32f, text)
        text.color = 0xFF8FA3BF.toInt()
        c.drawText(if (has[IR]) "${(shown[IR] / 10).roundToInt() * 10} ${tr(R.string.obd_unit_rpm)}" else "", cx, cy + r * 0.5f, text)
        drawLamps(c, cx, cy - r * 0.55f, r * 0.13f)
        // Barre verticali: liquido a sinistra, carburante a destra.
        val barH = (h - bottomBand) * 0.6f
        val barTop = (h - bottomBand) * 0.2f
        vBar(c, w * 0.06f, barTop, barH, IC, R.drawable.ic_thermo, CYAN)
        vBar(c, w * 0.94f, barTop, barH, IF, R.drawable.ic_fuel, CYAN)
        // Riga in basso: gli altri valori e l'ora.
        val items = extras().take(if (w / h > 1.5f) 6 else 4)
        val cells = items.size + 1
        val cellW = w / cells
        val y0 = h - bottomBand
        line.strokeWidth = 1f
        line.color = 0x3333D6FF
        c.drawLine(w * 0.04f, y0, w * 0.96f, y0, line)
        for ((k, p) in items.withIndex()) {
            val x = cellW * (k + 0.5f)
            text.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            text.textSize = bottomBand * 0.2f
            text.color = 0xFF8FA3BF.toInt()
            c.drawText(fit(p.label, cellW * 0.92f, text), x, y0 + bottomBand * 0.3f, text)
            text.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            text.textSize = bottomBand * 0.34f
            text.color = Color.WHITE
            c.drawText("${value(p)} ${p.unit}", x, y0 + bottomBand * 0.72f - dotsRoom * 0.4f, text)
        }
        text.textSize = bottomBand * 0.4f
        text.color = CYAN
        c.drawText(clock(), cellW * (cells - 0.5f), y0 + bottomBand * 0.62f, text)
    }

    private fun vBar(c: Canvas, cx: Float, top: Float, bh: Float, i: Int, icon: Int, color: Int) {
        val bw = bh * 0.08f
        rect.set(cx - bw / 2, top, cx + bw / 2, top + bh)
        fill.color = 0x2233D6FF
        c.drawRoundRect(rect, bw / 2, bw / 2, fill)
        if (has[i]) {
            rect.set(cx - bw / 2, top + bh * (1 - frac(i)), cx + bw / 2, top + bh)
            fill.color = warnColor(i) ?: color
            c.drawRoundRect(rect, bw / 2, bw / 2, fill)
        }
        drawIcon(c, icon, cx, top + bh + bw * 2.2f, bw * 2.4f, warnColor(i) ?: 0xFF8FA3BF.toInt())
    }

    // ---- anni '80: barre a LED, cifre a segmenti, fascia che scorre ----

    private fun drawEighties(c: Canvas, w: Float, h: Float, now: Long) {
        c.drawColor(0xFF000000.toInt())
        val pad = h * 0.04f
        val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        // In alto: giri, barra orizzontale di LED.
        val rpmTop = pad
        val rpmH = h * 0.13f
        text.typeface = mono
        text.textAlign = Paint.Align.LEFT
        text.textSize = h * 0.035f
        text.color = E_AMBER
        c.drawText(tr(R.string.obd_dash_rpm_scale).uppercase(), pad, rpmTop + text.textSize, text)
        ledRow(c, pad, rpmTop + h * 0.05f, w - 2 * pad, rpmH * 0.6f, 40, frac(IR), floatArrayOf(0.62f, 0.8f))
        // Al centro: velocita' a segmenti.
        val midTop = rpmTop + rpmH + pad
        val midH = h * 0.36f
        frame(c, w * 0.2f, midTop, w * 0.8f, midTop + midH)
        val digitH = midH * 0.72f
        val speed = if (has[IS]) shown[IS].roundToInt().coerceIn(0, 999).toString().padStart(3, ' ') else "---"
        val dw = digitH * 0.56f
        val totalW = dw * 3 + dw * 0.3f * 2
        var x = w / 2 - totalW / 2 - h * 0.04f
        for (ch in speed) {
            segDigit(c, ch, x, midTop + (midH - digitH) / 2, digitH, E_AMBER)
            x += dw * 1.3f
        }
        text.textSize = h * 0.04f
        text.color = E_AMBER
        text.textAlign = Paint.Align.LEFT
        c.drawText(tr(R.string.obd_unit_kmh).uppercase(), x - dw * 0.2f, midTop + midH * 0.85f, text)
        // Ai lati: liquido e carburante, colonne di LED.
        val colW = w * 0.2f - 2 * pad
        ledColumn(c, pad, midTop, colW * 0.5f, midH, 12, frac(IC), true, "TEMP")
        ledColumn(c, w - pad - colW * 0.5f, midTop, colW * 0.5f, midH, 12, frac(IF), false, "FUEL")
        // Sotto: riquadri con gli altri valori e le spie.
        val tilesTop = midTop + midH + pad * 1.4f
        val tilesH = h * 0.16f
        val items = extras().take(if (w / h > 1.5f) 5 else 4)
        val lit = lamps()
        val cells = items.size + 1
        val cellW = (w - 2 * pad) / cells
        for ((k, p) in items.withIndex()) {
            val x0 = pad + cellW * k + cellW * 0.05f
            frame(c, x0, tilesTop, x0 + cellW * 0.9f, tilesTop + tilesH)
            text.textAlign = Paint.Align.CENTER
            text.textSize = tilesH * 0.2f
            text.color = E_DIM_TEXT
            c.drawText(fit(p.label.uppercase(), cellW * 0.82f, text), x0 + cellW * 0.45f, tilesTop + tilesH * 0.35f, text)
            text.textSize = tilesH * 0.36f
            text.color = E_GREEN
            c.drawText("${value(p)}${p.unit}", x0 + cellW * 0.45f, tilesTop + tilesH * 0.8f, text)
        }
        // Ultimo riquadro: le spie (o OK).
        val lx = pad + cellW * items.size + cellW * 0.05f
        frame(c, lx, tilesTop, lx + cellW * 0.9f, tilesTop + tilesH)
        if (lit.isEmpty()) {
            text.textAlign = Paint.Align.CENTER
            text.textSize = tilesH * 0.36f
            text.color = E_GREEN
            c.drawText(if (st.status == Obd.Status.CONNECTED) "OK" else "--", lx + cellW * 0.45f, tilesTop + tilesH * 0.65f, text)
        } else {
            val size = min(tilesH * 0.6f, cellW * 0.8f / lit.size)
            var ix = lx + cellW * 0.45f - size * (lit.size - 1) / 2
            for ((res, col) in lit) {
                drawIcon(c, res, ix, tilesTop + tilesH / 2, size * 0.85f, col)
                ix += size
            }
        }
        // In fondo: fascia di luce che scorre, piu' veloce con i giri.
        val stripTop = tilesTop + tilesH + pad
        val stripH = min(h - stripTop - pad * 0.5f, h * 0.06f)
        if (stripH > 4) {
            val n = 24
            val cw = (w * 0.6f) / n
            val sx = w * 0.2f
            val speedUp = 1f + 2f * frac(IR)
            val pos = (sin(now / 1000.0 * 1.6 * speedUp) * 0.5 + 0.5) * (n - 1)
            for (k in 0 until n) {
                val dist = abs(k - pos).toFloat()
                val glow = max(0f, 1f - dist / 3.5f)
                fill.color = blend(0xFF2A0F00.toInt(), E_AMBER, glow)
                rect.set(sx + k * cw + cw * 0.12f, stripTop, sx + (k + 1) * cw - cw * 0.12f, stripTop + stripH)
                c.drawRect(rect, fill)
            }
        }
    }

    /** Cornice sottile dei riquadri anni '80. */
    private fun frame(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float) {
        rect.set(x0, y0, x1, y1)
        fill.color = 0xFF0D0805.toInt()
        c.drawRoundRect(rect, 4f, 4f, fill)
        line.strokeWidth = 2f
        line.color = 0xFF5A3A12.toInt()
        c.drawRoundRect(rect, 4f, 4f, line)
    }

    /** Fila di [n] LED da sinistra: verde, poi ambra e rosso oltre le soglie [warn]. */
    private fun ledRow(c: Canvas, x: Float, y: Float, rw: Float, rh: Float, n: Int, f: Float, warn: FloatArray) {
        val cw = rw / n
        val lit = (f * n).roundToInt()
        for (k in 0 until n) {
            val at = k.toFloat() / n
            val col = when { at >= warn[1] -> E_RED; at >= warn[0] -> E_AMBER; else -> E_GREEN }
            fill.color = if (k < lit) col else blend(0xFF000000.toInt(), col, 0.14f)
            rect.set(x + k * cw + cw * 0.14f, y, x + (k + 1) * cw - cw * 0.14f, y + rh)
            c.drawRect(rect, fill)
        }
    }

    /** Colonna di LED dal basso; per il liquido il rosso e' in cima, per il carburante in fondo. */
    private fun ledColumn(c: Canvas, x: Float, top: Float, cw: Float, ch: Float, n: Int, f: Float, hotTop: Boolean, label: String) {
        val labelH = ch * 0.14f
        val rowH = (ch - labelH) / n
        val lit = (f * n).roundToInt()
        for (k in 0 until n) {
            val col = if (hotTop) (if (k >= n - 2) E_RED else E_GREEN) else (if (k < 2) E_RED else E_GREEN)
            val y1 = top + ch - labelH - k * rowH
            fill.color = if (k < lit) col else blend(0xFF000000.toInt(), col, 0.14f)
            rect.set(x, y1 - rowH + rowH * 0.18f, x + cw, y1 - rowH * 0.18f)
            c.drawRect(rect, fill)
        }
        text.textAlign = Paint.Align.CENTER
        text.textSize = labelH * 0.7f
        text.color = E_AMBER
        c.drawText(label, x + cw / 2, top + ch - labelH * 0.15f, text)
    }

    /** Cifra a sette segmenti (spazio = solo i segmenti spenti, '-' = segmento centrale). */
    private fun segDigit(c: Canvas, ch: Char, x: Float, y: Float, dh: Float, color: Int) {
        val dw = dh * 0.56f
        val t = dh * 0.11f
        val on = when (ch) {
            '0' -> "abcdef"; '1' -> "bc"; '2' -> "abdeg"; '3' -> "abcdg"; '4' -> "bcfg"
            '5' -> "acdfg"; '6' -> "acdefg"; '7' -> "abc"; '8' -> "abcdefg"; '9' -> "abcdfg"
            '-' -> "g"; else -> ""
        }
        val half = dh / 2
        fun seg(id: Char, x0: Float, y0: Float, x1: Float, y1: Float) {
            fill.color = if (id in on) color else blend(0xFF000000.toInt(), color, 0.1f)
            rect.set(x0, y0, x1, y1)
            c.drawRoundRect(rect, t / 2, t / 2, fill)
        }
        val g = t * 0.25f
        seg('a', x + t, y, x + dw - t, y + t)
        seg('b', x + dw - t, y + t + g, x + dw, y + half - g)
        seg('c', x + dw - t, y + half + g, x + dw, y + dh - t - g)
        seg('d', x + t, y + dh - t, x + dw - t, y + dh)
        seg('e', x, y + half + g, x + t, y + dh - t - g)
        seg('f', x, y + t + g, x + t, y + half - g)
        seg('g', x + t, y + half - t / 2, x + dw - t, y + half + t / 2)
    }

    // ---- notte: solo l'essenziale ----

    private fun drawNight(c: Canvas, w: Float, h: Float) {
        c.drawColor(Color.BLACK)
        val cx = w / 2
        text.textAlign = Paint.Align.CENTER
        text.typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
        text.textSize = min(h * 0.42f, w * 0.4f)
        text.color = NIGHT
        c.drawText(if (has[IS]) shown[IS].roundToInt().toString() else "--", cx, h * 0.55f, text)
        text.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        text.textSize = h * 0.05f
        text.color = NIGHT_DIM
        c.drawText(tr(R.string.obd_unit_kmh), cx, h * 0.64f, text)
        val bw = min(w * 0.5f, h * 1.2f)
        line.strokeWidth = h * 0.012f
        line.color = NIGHT_DIM
        c.drawLine(cx - bw / 2, h * 0.72f, cx + bw / 2, h * 0.72f, line)
        if (has[IR]) {
            line.color = if (target[IR] >= 6200f) RED else NIGHT
            c.drawLine(cx - bw / 2, h * 0.72f, cx - bw / 2 + bw * frac(IR), h * 0.72f, line)
        }
        val bits = listOfNotNull(
            st.values[ObdPid.COOLANT.pid]?.let { "${ObdPid.COOLANT.format(it)} ${ObdPid.COOLANT.unit}" },
            st.values[ObdPid.FUEL.pid]?.let { "${ObdPid.FUEL.format(it)} ${ObdPid.FUEL.unit}" },
            clock(),
        )
        val line = bits.joinToString("   ·   ")
        text.textSize = h * 0.055f
        // Schermo stretto (riquadro diviso): la riga si rimpicciolisce fino a starci.
        val room = w * 0.9f
        if (text.measureText(line) > room) text.textSize *= room / text.measureText(line)
        text.color = NIGHT_DIM
        c.drawText(line, cx, h * 0.84f, text)
        drawLamps(c, cx, h * 0.1f, h * 0.07f)
    }

    // ---- scritte sopra ----

    private fun drawMessage(c: Canvas, w: Float, h: Float, msg: String) {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = h * 0.045f }
        val maxW = (w * 0.6f).toInt()
        val layout = StaticLayout.Builder.obtain(msg, 0, msg.length, tp, maxW).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        val bw = maxW + h * 0.06f
        val bh = layout.height + h * 0.05f
        rect.set(w / 2 - bw / 2, h * 0.86f - bh, w / 2 + bw / 2, h * 0.86f)
        fill.color = 0xCC101418.toInt()
        c.drawRoundRect(rect, h * 0.03f, h * 0.03f, fill)
        c.save()
        c.translate(w / 2 - maxW / 2f, rect.top + h * 0.025f)
        layout.draw(c)
        c.restore()
    }

    private fun drawFlash(c: Canvas, w: Float, h: Float, t: String) {
        text.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        text.textAlign = Paint.Align.CENTER
        text.textSize = h * 0.05f
        val tw = text.measureText(t)
        rect.set(w / 2 - tw / 2 - h * 0.04f, h * 0.04f, w / 2 + tw / 2 + h * 0.04f, h * 0.14f)
        fill.color = 0xDD101418.toInt()
        c.drawRoundRect(rect, h * 0.05f, h * 0.05f, fill)
        text.color = Color.WHITE
        c.drawText(t, w / 2, h * 0.09f - (text.ascent() + text.descent()) / 2, text)
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1 - t) + ((b shr shift) and 0xFF) * t).roundToInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    companion object {
        private const val IS = 0
        private const val IR = 1
        private const val IC = 2
        private const val IF = 3
        private const val IL = 4
        private val PIDS = arrayOf(ObdPid.SPEED, ObdPid.RPM, ObdPid.COOLANT, ObdPid.FUEL, ObdPid.LOAD)
        private val MIN = floatArrayOf(0f, 0f, 40f, 0f, 0f)
        private val MAX = floatArrayOf(240f, 8000f, 130f, 100f, 100f)
        /** Valori in cifre, nell'ordine in cui si mostrano. */
        private val EXTRAS = listOf(ObdPid.LOAD, ObdPid.THROTTLE, ObdPid.OIL, ObdPid.INTAKE, ObdPid.VOLTAGE, ObdPid.MAP, ObdPid.AMBIENT)

        private const val RED = 0xFFFF4D4D.toInt()
        private const val AMBER = 0xFFFFB547.toInt()
        private const val CYAN = 0xFF33D6FF.toInt()
        private const val SPORT_RED = 0xFFFF2D2D.toInt()
        private const val NIGHT = 0xFF79B489.toInt()
        private const val NIGHT_DIM = 0xFF3C5C45.toInt()
        private const val E_AMBER = 0xFFFFA726.toInt()
        private const val E_GREEN = 0xFF7CFF6B.toInt()
        private const val E_RED = 0xFFFF3B30.toInt()
        private const val E_DIM_TEXT = 0xFFB07A2A.toInt()

        private val CLASSIC = Pal(
            bg0 = 0xFF0B0D10.toInt(), bg1 = 0xFF000000.toInt(), face0 = 0xFF1A1E24.toInt(), face1 = 0xFF07090C.toInt(),
            rim = intArrayOf(0xFF3A4048.toInt()), tick = 0xFFEDEDED.toInt(), num = 0xFFFFFFFF.toInt(),
            needle = 0xFFFF6A1A.toInt(), red = 0xFFE53935.toInt(), text = 0xFFFFFFFF.toInt(), muted = 0xFF8C96A3.toInt(),
            font = Typeface.create("sans-serif-condensed", Typeface.NORMAL),
        )
        private val RETRO = Pal(
            bg0 = 0xFF2A1C12.toInt(), bg1 = 0xFF140C07.toInt(), face0 = 0xFFF4ECD8.toInt(), face1 = 0xFFD6C6A2.toInt(),
            rim = intArrayOf(0xFFF5F5F5.toInt(), 0xFF8A8A8A.toInt(), 0xFFE0E0E0.toInt(), 0xFF6E6E6E.toInt(), 0xFFF5F5F5.toInt()),
            tick = 0xFF1A1A1A.toInt(), num = 0xFF111111.toInt(), needle = 0xFFC62828.toInt(), red = 0xFFB71C1C.toInt(),
            text = 0xFF2B2118.toInt(), muted = 0xFF6D5D45.toInt(), font = Typeface.create(Typeface.SERIF, Typeface.NORMAL),
            stripText = 0xFFF1E7D0.toInt(), stripMuted = 0xFFB09A78.toInt(),
        )
    }
}
