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
import dev.openboxauto.Temperature
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdLimits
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
 * ([dev.openboxauto.obd.ObdDashStyle]): classico, sportivo, digitale, retro', K.I.T.T. (anni '80), notte.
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
        kitt?.update(s)
        for (i in 0..4) {
            val v = s.values[PIDS[i].pid]
            has[i] = v != null && s.status == Obd.Status.CONNECTED
            if (v != null) target[i] = PIDS[i].let { if (it == ObdPid.SPEED) it.shown(v) else v }.toFloat().coerceIn(MIN[i], MAX[i])
        }
        if (!CarScreen.hides(this)) invalidate()
    }

    private val onScreen: () -> Unit = { invalidate() }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        CarScreen.listen(onScreen)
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
            "classic" -> drawDials(c, w, h, CLASSIC)
            else -> if (!skins.draw(c, w, h, style)) drawDials(c, w, h, CLASSIC)
        }
        if (style != "eighties") message?.let { drawMessage(c, w, h, it) }
        val flashing = now < flashUntil
        if (flashing) flashText?.let { drawFlash(c, w, h, it) }
        when {
            CarScreen.hides(this) -> Unit // riparte da onScreen
            moving -> postInvalidateOnAnimation()
            style == "eighties" -> postInvalidateDelayed(if (AnimationSaver.on) 120 else 40)
            flashing -> postInvalidateDelayed(flashUntil - now)
        }
    }

    // ---- cruscotti descritti in cruscotti.json ----

    private val skins = DashSkins(object : DashSkins.Values {
        private fun gauge(id: String) = PIDS.indexOfFirst { it.name == id }
        private fun read(id: String): Double? = if (st.status == Obd.Status.CONNECTED) st.values[ObdPid.valueOf(id).pid] else null
        override fun value(id: String): Float? = gauge(id).let { if (it >= 0) shown[it].takeIf { _ -> has[it] } else read(id)?.toFloat() }
        override fun needle(id: String): Float? = gauge(id).let { if (it >= 0) shown[it] else read(id)?.toFloat() }
        /** Velocita' e giri scorrono con la lancetta; gli altri come letti, anche fuori dalla scala. */
        override fun number(id: String): String = when (id) {
            "SPEED" -> value(id)?.roundToInt()?.toString()
            "RPM" -> value(id)?.let { ((it / 10).roundToInt() * 10).toString() }
            else -> read(id)?.let { ObdPid.valueOf(id).format(it) }
        } ?: "--"
        override fun unit(id: String): String = ObdPid.valueOf(id).unit
        override fun label(id: String): String = ObdPid.valueOf(id).label
        override fun text(key: String): String = tr(when (key) {
            "obd_unit_kmh" -> if (dev.openboxauto.Units.imperial) R.string.val_unit_mph else R.string.obd_unit_kmh
            "obd_unit_rpm" -> R.string.obd_unit_rpm
            "obd_dash_rpm_scale" -> R.string.obd_dash_rpm_scale
            "obd_pid_coolant" -> R.string.obd_pid_coolant
            "obd_pid_fuel" -> R.string.obd_pid_fuel
            "obd_pid_load" -> R.string.obd_pid_load
            else -> error(key)
        })
        override fun degrees(celsius: Float): Int = Temperature.unit.whole(celsius.toDouble())
        override val degreeSymbol: String get() = Temperature.unit.symbol
        override val clock: String get() = clock()
        override fun lamps(): List<Pair<String, Int>> = this@ObdClusterView.lamps().map { (res, color) -> ICONS.entries.first { it.value == res }.key to color }
        override fun warn(id: String): Int? = if (id in WARN) read(id)?.let { levelColor(ObdPid.valueOf(id), it) } else null
        override fun icon(c: Canvas, name: String, x: Float, y: Float, size: Float, color: Int) {
            // Il disegno e' in unita' piccole: l'icona si mette in una scala dove gli interi bastano.
            c.save()
            c.translate(x, y)
            c.scale(size / 96, size / 96)
            drawIcon(c, ICONS.getValue(name), 0f, 0f, 96f, color)
            c.restore()
        }
        override val now: Long get() = SystemClock.uptimeMillis()
    })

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
        dial(c, cxR, cy, r, p, 240f, 20f, 1f, Float.MAX_VALUE, frac(IS), ObdPid.SPEED.unit, speed, IF, p)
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
        i == IC -> levelColor(ObdPid.COOLANT, target[IC].toDouble())
        i == IF -> levelColor(ObdPid.FUEL, target[IF].toDouble())
        else -> null
    }

    /** Colori alle stesse soglie degli avvisi alla guida ([dev.openboxauto.obd.ObdAlerts]). */
    private fun levelColor(p: ObdPid, v: Double): Int? =
        when (dev.openboxauto.obd.ObdAlerts.limits(context).level(p, v, st.values[ObdPid.RPM.pid])) {
            ObdLimits.Level.ALARM -> RED
            ObdLimits.Level.ATTENTION -> AMBER
            ObdLimits.Level.NORMAL -> null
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
        if (st.status == Obd.Status.CONNECTED && volts != null && levelColor(ObdPid.VOLTAGE, volts) == RED) out += R.drawable.ic_battery to RED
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
        c.drawText(ObdPid.SPEED.unit, cx, cy + r * 0.32f, text)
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
        c.drawText(ObdPid.SPEED.unit, cx, cy + r * 0.32f, text)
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

    // ---- K.I.T.T. (anni '80): scanner, voce a barre, tasti luminosi con i suoni ----

    /** Tasto luminoso; [on] = acceso nelle anteprime, dove non c'e' [kitt] a dire lo stato vero. */
    private class KBtn(val label: String, val color: Int, val on: Boolean = false) {
        val rect = RectF()
        val lines = label.split('\n')
    }

    /**
     * Nell'ordine di [KittKey]: 0-5 colonna a sinistra della voce, 6-11 a destra, 12-14 i modi sotto,
     * 15-17 sotto la velocita'.
     */
    private val kButtons = listOf(
        KBtn("ALT", K_LIME, on = true), KBtn("OIL\nPRESS", K_YELLOW), KBtn("OIL\nTEMP", K_RED),
        KBtn("EGT", K_RED), KBtn("FUEL", K_RED), KBtn("P1", K_ORANGE),
        KBtn("AUX", K_LIME, on = true), KBtn("SAT\nCOMM", K_YELLOW), KBtn("SCAN", K_RED, on = true),
        KBtn("RADAR", K_RED), KBtn("TURBO\nBOOST", K_ORANGE), KBtn("EJECT", K_RED),
        KBtn("AUTO\nCRUISE", K_LIME), KBtn("NORMAL\nCRUISE", K_YELLOW, on = true), KBtn("PURSUIT", K_RED),
        KBtn("AM", K_ORANGE), KBtn("FM", K_LIME, on = true), KBtn("CB", K_ORANGE),
    )
    private val kVoiceRect = RectF()
    private val kScanRect = RectF()
    private var kPressed = -1
    private var kPressedUntil = 0L
    private var kTurboUntil = 0L
    private var kEjectUntil = 0L
    private var kScanPhase = 0.0
    private var kScanLast = 0L
    private var sfx: KittSfx? = null

    /** Cosa fanno i tasti e lo stato delle loro luci; null nelle anteprime (solo disegno). */
    var kitt: KittPanel? = null
        set(v) {
            field = v
            v?.onChange = { if (style == "eighties") invalidate() }
            v?.sfx = { sfx }
        }

    private val kMode: KittKey get() = kitt?.mode ?: KittKey.NORMAL

    /**
     * Tocco sul cruscotto (coordinate della vista): true se ha preso un tasto finto dello stile
     * K.I.T.T. (o la voce, che allora parla), con il suo suono.
     */
    fun tap(x: Float, y: Float): Boolean {
        if (style != "eighties") return false
        val now = SystemClock.uptimeMillis()
        val s = sfx ?: KittSfx(context).also { sfx = it }
        if (kScanRect.contains(x, y)) {
            playScanner(s, now, 6)
            invalidate()
            return true
        }
        if (kVoiceRect.contains(x, y)) {
            s.say(kittPhrase())
            invalidate()
            return true
        }
        val i = kButtons.indexOfFirst { it.rect.contains(x, y) }
        if (i < 0) return false
        val k = KittKey.entries[i]
        when (k) {
            KittKey.TURBO -> { kTurboUntil = now + 1500; s.play(KittSfx.Fx.TURBO); flash("TURBO BOOST") }
            KittKey.EJECT -> {
                kEjectUntil = now + 1500; s.play(KittSfx.Fx.EJECT); flash("EJECT")
                if (!s.custom(KittSfx.Slot.EJECT)) s.say(tr(R.string.kitt_say_eject))
            }
            KittKey.AUTO, KittKey.NORMAL, KittKey.PURSUIT -> {
                s.play(KittSfx.Fx.CHIRP)
                if (!s.custom(KittSfx.Slot.MODE)) s.say(tr(when (k) {
                    KittKey.AUTO -> R.string.kitt_say_auto
                    KittKey.PURSUIT -> R.string.kitt_say_pursuit
                    else -> R.string.kitt_say_normal
                }))
            }
            KittKey.SCAN -> playScanner(s, now, 4)
            else -> s.play(KittSfx.Fx.BLIP, i)
        }
        kitt?.press(k)
        kPressed = i
        kPressedUntil = now + 180
        invalidate()
        return true
    }

    /** Il suono dello scanner, con la luce che riparte da sinistra. */
    private fun playScanner(s: KittSfx, now: Long, passes: Int) {
        s.playScanner((1000 / (kScanSpeed(now) * SCAN_RATE)).toLong(), passes) {
            kScanPhase = 0.0
            kScanLast = SystemClock.uptimeMillis()
        }
    }

    override fun onDetachedFromWindow() {
        CarScreen.unlisten(onScreen)
        sfx?.release()
        sfx = null
        super.onDetachedFromWindow()
    }

    /** Cosa dice la voce: i valori principali e lo stato delle spie, o che l'auto non risponde. */
    private fun kittPhrase(): String {
        if (st.status != Obd.Status.CONNECTED) return tr(R.string.kitt_say_no_obd)
        val parts = ArrayList<String>()
        if (has[IS]) parts += tr(if (dev.openboxauto.Units.imperial) R.string.kitt_say_speed_mph else R.string.kitt_say_speed, target[IS].roundToInt())
        if (has[IR]) parts += tr(R.string.kitt_say_rpm, target[IR].roundToInt())
        if (has[IC]) parts += tr(R.string.kitt_say_coolant, dev.openboxauto.Temperature.unit.spoken(target[IC].toDouble()))
        parts += tr(if (lamps().isEmpty()) R.string.kitt_say_ok else R.string.kitt_say_warning)
        return parts.joinToString(" ")
    }

    private fun drawEighties(c: Canvas, w: Float, h: Float, now: Long) {
        c.drawColor(0xFF050607.toInt())
        val pad = min(w, h) * 0.025f
        text.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

        // In alto: ora, scanner, spie.
        val sh = h * 0.075f
        text.textAlign = Paint.Align.LEFT
        text.textSize = sh * 0.7f
        text.color = K_RED
        c.drawText(clock(), pad, pad + sh * 0.78f, text)
        drawScanner(c, w * 0.3f, pad, w * 0.7f, pad + sh, now)
        val lit = lamps()
        if (lit.isEmpty()) {
            text.textAlign = Paint.Align.RIGHT
            text.textSize = sh * 0.55f
            val ok = st.status == Obd.Status.CONNECTED
            text.color = if (ok) K_LIME else K_DIM
            c.drawText(if (ok) "SYSTEM OK" else "OBD --", w - pad, pad + sh * 0.72f, text)
        } else {
            var ix = w - pad - sh / 2
            for ((res, col) in lit.reversed()) {
                drawIcon(c, res, ix, pad + sh / 2, sh * 0.85f, col)
                ix -= sh * 1.1f
            }
        }

        // In fondo: gli altri valori in cifre (se l'auto li da').
        val wide = w / h > 1.3f
        val pursuit = kMode == KittKey.PURSUIT
        val items = if (pursuit) emptyList() else extras().take(if (wide) 6 else 3)
        val tilesH = if (items.isEmpty()) 0f else h * 0.13f
        // In fondo restano i pallini delle pagine e, se c'e', l'avviso come riga di terminale.
        val foot = h * 0.045f
        // Coi tasti veri la riga c'e' sempre: cio' che dice un tasto non sposta gli altri.
        val note = kitt?.note(now)
        val row = note ?: message ?: kitt?.modeText()
        val msgH = if (row != null) h * 0.06f else 0f
        val bt = pad + sh + pad
        val bottom = h - foot - msgH
        val bb = bottom - (if (tilesH > 0) tilesH + pad else 0f)
        row?.let {
            text.textAlign = Paint.Align.CENTER
            text.textSize = msgH * 0.6f
            text.color = when {
                note != null -> K_ORANGE
                message == null -> K_DIM
                (now / 600) % 2 == 0L -> K_ORANGE
                else -> blend(0xFF000000.toInt(), K_ORANGE, 0.55f)
            }
            // Un po' piu' piccolo prima di tagliare: nello schermo diviso la riga e' corta.
            val full = text.measureText("> " + it.uppercase())
            if (full > w - 2 * pad) text.textSize *= max(0.75f, (w - 2 * pad) / full * 0.98f)
            c.drawText(fit("> " + it.uppercase(), w - 2 * pad, text), w / 2, bottom + msgH * 0.72f, text)
        }
        if (items.isNotEmpty()) {
            val cellW = (w - pad) / items.size
            for ((k, p) in items.withIndex()) {
                val x0 = pad + cellW * k
                val x1 = x0 + cellW - pad
                gridPanel(c, x0, bb + pad, x1, bottom)
                text.textAlign = Paint.Align.CENTER
                text.textSize = tilesH * 0.24f
                text.color = K_TEAL
                c.drawText(fit(p.label.uppercase(), (x1 - x0) * 0.9f, text), (x0 + x1) / 2, bb + pad + tilesH * 0.34f, text)
                text.textSize = tilesH * 0.42f
                text.color = K_RED
                c.drawText(fit("${value(p)}${p.unit}", (x1 - x0) * 0.9f, text), (x0 + x1) / 2, bb + pad + tilesH * 0.84f, text)
            }
        }

        if (pursuit) {
            pursuitBlocks(c, pad, bt, w - pad, bb, pad, wide, now)
        } else if (wide) {
            // Tre blocchi: velocita' | voce con i tasti | giri e barre.
            val zw = (w - 4 * pad) / 3
            val x1 = pad + zw * 1.02f
            val x2 = x1 + pad
            val x3 = x2 + zw * 0.96f
            speedBlock(c, pad, bt, x1, bb)
            voiceModule(c, x2, bt, x3, bb, now)
            gaugeBlock(c, x3 + pad, bt, w - pad, bb)
        } else {
            // Schermo diviso o stretto: velocita' sopra, voce sotto.
            val mid = bt + (bb - bt) * 0.38f
            speedBlock(c, pad, bt, w - pad, mid)
            voiceModule(c, pad, mid + pad, w - pad, bb, now)
        }
    }

    /** Inseguimento: solo velocita' e giri, grandi, e i modi sotto per uscirne. */
    private fun pursuitBlocks(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, pad: Float, wide: Boolean, now: Long) {
        for (b in kButtons) b.rect.setEmpty()
        kVoiceRect.setEmpty()
        val modeH = (y1 - y0) * 0.14f
        val bottom = y1 - modeH - pad
        if (wide) {
            val mid = (x0 + x1) / 2
            speedBlock(c, x0, y0, mid - pad / 2, bottom, radio = false)
            gaugeBlock(c, mid + pad / 2, y0, x1, bottom, bars = false)
        } else {
            val mid = (y0 + bottom) / 2
            speedBlock(c, x0, y0, x1, mid - pad / 2, radio = false)
            gaugeBlock(c, x0, mid + pad / 2, x1, bottom, bars = false)
        }
        modeButtons(c, x0, y1 - modeH, x1, y1, now)
    }

    /** I tre modi in fila. */
    private fun modeButtons(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, now: Long) {
        val cw = (x1 - x0) / 3
        for (k in 0 until 3) {
            kButtons[12 + k].rect.set(x0 + k * cw + cw * 0.04f, y0, x0 + (k + 1) * cw - cw * 0.04f, y1)
            kButton(c, kButtons[12 + k], 12 + k, now)
        }
    }

    /** La velocita': cifre rosse in una finestra scura, dentro un arco di LED, giri sotto. */
    private fun speedBlock(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, radio: Boolean = true) {
        gridPanel(c, x0, y0, x1, y1)
        val bw = x1 - x0
        val bh = y1 - y0
        // Largo e basso (schermo diviso): la radio sta a destra dell'arco, con tasti da poter premere.
        val side = radio && bw > bh * 1.8f
        val sideW = if (side) bw * 0.26f else 0f
        val cx = (x0 + x1 - sideW) / 2
        // Senza la radio sotto, l'arco prende tutta l'altezza (scende di un terzo del raggio sotto il centro).
        val r = min((bw - sideW) * 0.44f, bh * (if (radio && !side) 0.5f else 0.64f))
        val cy = y0 + bh * 0.06f + r
        val len = r * 0.16f
        arcLeds(c, cx, cy, r, len, 32, frac(IS), 160.0, 220.0, null)
        // Cifre piccole abbastanza da stare dentro l'arco senza coprirlo.
        val digitH = r * (if (radio && !side) 0.44f else 0.54f)
        val dw = digitH * 0.56f
        val unitW = digitH * 0.8f
        val winW = dw * 3.6f + unitW
        val top = cy - digitH * 0.55f
        rect.set(cx - winW / 2 - dw * 0.25f, top - digitH * 0.12f, cx + winW / 2 + dw * 0.1f, top + digitH * 1.12f)
        fill.color = 0xFF050202.toInt()
        c.drawRect(rect, fill)
        line.strokeWidth = max(1f, height * 0.003f)
        line.color = 0xFF3A1410.toInt()
        c.drawRect(rect, line)
        val turbo = SystemClock.uptimeMillis() < kTurboUntil && (SystemClock.uptimeMillis() / 120) % 2 == 0L
        val speed = if (has[IS]) shown[IS].roundToInt().coerceIn(0, 999).toString().padStart(3, ' ') else "---"
        var x = cx - winW / 2
        for (ch in speed) {
            segDigit(c, ch, x, top, digitH, if (turbo) K_ORANGE else K_RED)
            x += dw * 1.3f
        }
        text.textAlign = Paint.Align.LEFT
        text.textSize = digitH * 0.22f
        text.color = K_TEAL
        c.drawText(ObdPid.SPEED.unit.uppercase(), x - dw * 0.05f, top + digitH, text)
        if (!radio) return
        if (side) {
            val gap = bh * 0.06f
            val ch = (bh - gap * 4) / 3
            for (k in 0..2) {
                val by = y0 + gap + k * (ch + gap)
                kButtons[15 + k].rect.set(x1 - gap - sideW, by, x1 - gap, by + ch)
                kButton(c, kButtons[15 + k], 15 + k, SystemClock.uptimeMillis())
            }
            return
        }
        // Sotto l'arco: i tasti della radio.
        val rowTop = max(cy + r * 0.34f + len, top + digitH * 1.2f) + bh * 0.03f
        val rowH = min(bh * 0.13f, y1 - rowTop - bh * 0.04f)
        if (rowH > 8) {
            val cw = min(bw * 0.2f, rowH * 2.2f)
            val gap = cw * 0.25f
            var bx = cx - (cw * 3 + gap * 2) / 2
            for (k in 15..17) {
                kButtons[k].rect.set(bx, rowTop, bx + cw, rowTop + rowH)
                kButton(c, kButtons[k], k, SystemClock.uptimeMillis())
                bx += cw + gap
            }
        } else {
            for (k in 15..17) kButtons[k].rect.setEmpty()
        }
    }

    /** La voce al centro: tasti a sinistra e a destra, tre colonne di barre, i modi sotto. */
    private fun voiceModule(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, now: Long) {
        gridPanel(c, x0, y0, x1, y1)
        val mw = x1 - x0
        val mh = y1 - y0
        val inset = min(mw, mh) * 0.03f
        // Largo e basso (schermo diviso): i tasti di ogni lato su due colonne da tre, e i modi piu' alti.
        val cols = if (mw / mh > 1.4f) 2 else 1
        val modeH = mh * (if (cols == 2) 0.21f else 0.15f)
        val rows = 6 / cols
        val colW = mw * (if (cols == 2) 0.34f else 0.25f)
        val top = y0 + inset
        val bottom = y1 - inset - modeH - inset
        val cellH = (bottom - top) / rows
        val cellW = colW / cols
        for (k in 0 until 6) {
            val cx = k / rows
            val ry = k % rows
            val ty = top + ry * cellH
            kButtons[k].rect.set(x0 + inset + cx * cellW + cellW * 0.04f, ty + cellH * 0.08f,
                x0 + inset + (cx + 1) * cellW - cellW * 0.04f, ty + cellH - cellH * 0.08f)
            kButtons[6 + k].rect.set(x1 - inset - colW + cx * cellW + cellW * 0.04f, ty + cellH * 0.08f,
                x1 - inset - colW + (cx + 1) * cellW - cellW * 0.04f, ty + cellH - cellH * 0.08f)
        }
        modeButtons(c, x0 + inset, y1 - inset - modeH, x1 - inset, y1 - inset, now)
        for (i in 0..11) kButton(c, kButtons[i], i, now)
        kVoiceRect.set(x0 + inset * 2 + colW, top, x1 - inset * 2 - colW, bottom)
        drawVoice(c, kVoiceRect, now)
    }

    /** A destra: arco verde dei giri con le cifre, barre del liquido, del carburante e del carico. */
    private fun gaugeBlock(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, bars: Boolean = true) {
        gridPanel(c, x0, y0, x1, y1)
        val bw = x1 - x0
        val bh = y1 - y0
        val r = min(bw * (if (bars) 0.4f else 0.44f), bh * (if (bars) 0.36f else 0.78f))
        val cx = (x0 + x1) / 2
        val cy = y0 + bh * 0.06f + r
        arcLeds(c, cx, cy, r, r * 0.17f, 26, frac(IR), 180.0, 180.0, K_LIME)
        text.textAlign = Paint.Align.CENTER
        text.textSize = r * 0.34f
        text.color = K_LIME
        val rpm = if (has[IR]) shown[IR].roundToInt().toString() else "----"
        c.drawText(rpm, cx, cy - r * 0.12f, text)
        text.textSize = r * 0.13f
        text.color = K_TEAL
        c.drawText(tr(R.string.obd_dash_rpm_scale).uppercase().replace("×1000 ", ""), cx, cy + r * 0.08f, text)
        if (!bars) return
        // Barre orizzontali.
        val rows = listOf(Triple("TEMP", IC, true), Triple("FUEL", IF, false), Triple("LOAD", IL, true))
        val top = cy + r * 0.25f
        val rowH = (y1 - top - bh * 0.04f) / rows.size
        for ((k, bar) in rows.withIndex()) {
            val y = top + k * rowH
            text.textAlign = Paint.Align.LEFT
            text.textSize = rowH * 0.28f
            text.color = K_TEAL
            c.drawText(bar.first, x0 + bw * 0.06f, y + rowH * 0.36f, text)
            val f = if (has[bar.second]) frac(bar.second) else 0f
            val warn = when {
                bar.second == IC -> dev.openboxauto.obd.ObdAlerts.limits(context).coolant.toFloat().let { t ->
                    // Ambra e rosso alle soglie degli avvisi alla guida (l'ultimo LED acceso, 1 su 20).
                    fun at(v: Float) = (v - MIN[IC]) / (MAX[IC] - MIN[IC]) - 1f / 20
                    floatArrayOf(at(t - ObdLimits.COOLANT_NEAR.toFloat()), at(t))
                }
                bar.third -> floatArrayOf(0.7f, 0.86f)
                else -> floatArrayOf(2f, 2f)
            }
            ledRow(c, x0 + bw * 0.06f, y + rowH * 0.46f, bw * 0.88f, rowH * 0.32f, 20, f, warn)
        }
    }

    /** Pannello nero con la quadrettatura fine della plancia. */
    private fun gridPanel(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float) {
        rect.set(x0, y0, x1, y1)
        fill.color = 0xFF0E1013.toInt()
        c.drawRect(rect, fill)
        val step = max(6f, height * 0.022f)
        line.strokeWidth = 1f
        line.color = 0xFF1B1F24.toInt()
        var gx = x0 + step
        while (gx < x1) { c.drawLine(gx, y0, gx, y1, line); gx += step }
        var gy = y0 + step
        while (gy < y1) { c.drawLine(x0, gy, x1, gy, line); gy += step }
        line.strokeWidth = max(1f, height * 0.003f)
        line.color = 0xFF34393F.toInt()
        c.drawRect(rect, line)
    }

    /** Arco di [n] LED da [start] gradi per [sweep] gradi: verde, ambra, rosso, o tutto [color]. */
    private fun arcLeds(c: Canvas, cx: Float, cy: Float, r: Float, len: Float, n: Int, f: Float, start: Double, sweep: Double, color: Int?) {
        val lit = (f * n).roundToInt()
        // Una luce che percorre l'arco avanti e indietro, con la scia, sopra i LED accesi.
        val ph = (SystemClock.uptimeMillis() % 2400L) / 1200.0
        val head = (if (ph < 1) ph else 2 - ph) * (n - 1)
        val dir = if (ph < 1) 1 else -1
        line.strokeCap = Paint.Cap.BUTT
        line.strokeWidth = (PI * r * sweep / 180 / n * 0.6).toFloat()
        for (k in 0 until n) {
            val at = k.toFloat() / n
            val a = Math.toRadians(start + sweep * (k + 0.5) / n)
            val col = color ?: when { at >= 0.75f -> E_RED; at >= 0.5f -> E_AMBER; else -> E_GREEN }
            val behind = (head - k) * dir
            val glow = if (behind >= -0.5) (exp(-max(0.0, behind) * 0.6) * (if (behind < 0) 1 + behind * 2 else 1.0)).toFloat() else 0f
            val base = if (k < lit) col else blend(0xFF000000.toInt(), col, 0.14f)
            line.color = if (k < lit) blend(base, 0xFFFFFFFF.toInt(), glow * 0.35f) else blend(base, col, glow * 0.7f)
            val r0 = r - len / 2
            val r1 = r + len / 2
            c.drawLine(cx + (cos(a) * r0).toFloat(), cy + (sin(a) * r0).toFloat(),
                cx + (cos(a) * r1).toFloat(), cy + (sin(a) * r1).toFloat(), line)
        }
        line.strokeCap = Paint.Cap.ROUND
    }

    /** Passaggi al secondo della luce dello scanner, secondo il modo e il turbo. */
    private fun kScanSpeed(now: Long): Double = when {
        now < kTurboUntil || now < kEjectUntil -> 3.2
        kMode == KittKey.PURSUIT -> 1.9
        kMode == KittKey.AUTO -> 1.3
        else -> 1.0
    }

    /** Luce rossa che corre avanti e indietro, con la scia; piu' veloce in inseguimento e col turbo. */
    private fun drawScanner(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, now: Long) {
        gridPanel(c, x0, y0, x1, y1)
        kScanRect.set(x0, y0, x1, y1)
        val n = 8
        val inset = (y1 - y0) * 0.16f
        val cw = (x1 - x0 - 2 * inset) / n
        val dt = if (kScanLast == 0L) 0L else (now - kScanLast).coerceIn(0, 100)
        kScanLast = now
        kScanPhase = (kScanPhase + dt / 1000.0 * kScanSpeed(now) * SCAN_RATE) % 2.0
        val tri = if (kScanPhase < 1) kScanPhase else 2 - kScanPhase
        val head = tri * (n - 1)
        val dir = if (kScanPhase < 1) 1 else -1
        for (k in 0 until n) {
            val behind = (head - k) * dir
            val glow = when {
                behind >= -0.5 -> exp(-max(0.0, behind) * 0.9).toFloat() * (if (behind < 0) (1 + behind * 2).toFloat() else 1f)
                else -> 0f
            }.coerceIn(0f, 1f)
            fill.color = blend(0xFF200402.toInt(), K_RED, glow)
            rect.set(x0 + inset + k * cw + cw * 0.06f, y0 + inset, x0 + inset + (k + 1) * cw - cw * 0.06f, y1 - inset)
            c.drawRect(rect, fill)
        }
    }

    /** La voce: tre colonne di sottili barre rosse (quella in mezzo piu' alta), accese dal centro mentre parla. */
    private fun drawVoice(c: Canvas, r: RectF, now: Long) {
        fill.color = 0xFF060303.toInt()
        c.drawRect(r, fill)
        val level = sfx?.voiceLevel(now) ?: 0f
        val rows = 21
        val rowH = r.height() / rows
        val mid = rows / 2
        val colW = r.width() / 3
        for (col in 0..2) {
            val side = col != 1
            val span = if (side) mid * 0.7f else mid + 0.5f
            val wobble = if (level > 0) 0.82f + 0.18f * sin(now / 37.0 + col * 2.1).toFloat() else 1f
            val reach = level * wobble * (if (side) 0.75f else 1f) * (mid + 0.5f)
            for (row in 0 until rows) {
                val d = abs(row - mid)
                if (d > span) continue
                fill.color = if (d < reach) K_RED else 0xFF2A0604.toInt()
                val bx = r.left + col * colW + colW * 0.2f
                val by = r.top + row * rowH + rowH * 0.22f
                rect.set(bx, by, bx + colW * 0.6f, by + rowH * 0.56f)
                c.drawRect(rect, fill)
            }
        }
    }

    /** Un tasto luminoso: acceso pieno, spento scuro ma col suo colore; EJECT con le strisce. */
    private fun kButton(c: Canvas, b: KBtn, i: Int, now: Long) {
        val pressed = i == kPressed && now < kPressedUntil
        val lamp = kitt?.lamp(KittKey.entries[i])
        val on = when (lamp) {
            null -> b.on
            KittPanel.Lamp.BLINK -> (now / 450) % 2 == 0L
            else -> lamp == KittPanel.Lamp.ON
        }
        val active = on || (b.label.startsWith("TURBO") && now < kTurboUntil) ||
            (b.label == "EJECT" && now < kEjectUntil && (now / 150) % 2 == 0L)
        val rr = b.rect.height() * 0.06f
        if (b.label == "EJECT") {
            // Bordo a strisce gialle e nere, come un comando da non toccare per sbaglio.
            c.save()
            c.clipRect(b.rect)
            fill.color = 0xFFFFC800.toInt()
            c.drawRect(b.rect, fill)
            fill.color = 0xFF111111.toInt()
            val step = b.rect.height() * 0.3f
            var sx = b.rect.left - b.rect.height()
            while (sx < b.rect.right) {
                path.reset()
                path.moveTo(sx, b.rect.bottom); path.lineTo(sx + step / 2, b.rect.bottom)
                path.lineTo(sx + step / 2 + b.rect.height(), b.rect.top); path.lineTo(sx + b.rect.height(), b.rect.top)
                path.close()
                c.drawPath(path, fill)
                sx += step
            }
            c.restore()
        } else {
            fill.color = 0xFF16181B.toInt()
            c.drawRoundRect(b.rect, rr, rr, fill)
        }
        rect.set(b.rect)
        val ins = min(b.rect.height(), b.rect.width()) * (if (b.label == "EJECT") 0.16f else 0.07f)
        rect.inset(ins, ins)
        fill.color = when {
            pressed -> blend(b.color, 0xFFFFFFFF.toInt(), 0.45f)
            active -> b.color
            else -> blend(0xFF101214.toInt(), b.color, 0.28f)
        }
        c.drawRoundRect(rect, rr, rr, fill)
        line.strokeWidth = max(1f, rect.height() * 0.05f)
        line.color = if (active || pressed) 0x66FFFFFF else 0x22FFFFFF
        c.drawLine(rect.left + rr, rect.top + line.strokeWidth, rect.right - rr, rect.top + line.strokeWidth, line)
        text.textAlign = Paint.Align.CENTER
        val n = b.lines.size
        text.textSize = rect.height() * (if (n == 1) 0.4f else 0.3f)
        val widest = b.lines.maxOf { text.measureText(it) }
        if (widest > rect.width() * 0.88f) text.textSize *= rect.width() * 0.88f / widest
        text.color = if (active || pressed) 0xFF140C04.toInt() else blend(0xFF000000.toInt(), b.color, 0.8f)
        val lh = text.textSize * 1.05f
        var y = rect.centerY() - lh * (n - 1) / 2 - (text.ascent() + text.descent()) / 2
        for (l in b.lines) { c.drawText(l, rect.centerX(), y, text); y += lh }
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
        c.drawText(ObdPid.SPEED.unit, cx, h * 0.64f, text)
        val bw = min(w * 0.5f, h * 1.2f)
        line.strokeWidth = h * 0.012f
        line.color = NIGHT_DIM
        c.drawLine(cx - bw / 2, h * 0.72f, cx + bw / 2, h * 0.72f, line)
        if (has[IR]) {
            line.color = if (target[IR] >= 6200f) RED else NIGHT
            c.drawLine(cx - bw / 2, h * 0.72f, cx - bw / 2 + bw * frac(IR), h * 0.72f, line)
        }
        val bits = listOfNotNull(
            st.values[ObdPid.COOLANT.pid]?.let { ObdPid.COOLANT.text(it) },
            st.values[ObdPid.FUEL.pid]?.let { ObdPid.FUEL.text(it) },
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
        private val ICONS = mapOf("obd" to R.drawable.ic_obd, "thermo" to R.drawable.ic_thermo, "fuel" to R.drawable.ic_fuel, "battery" to R.drawable.ic_battery)
        private val WARN = setOf("COOLANT", "FUEL", "VOLTAGE")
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
        /** Passaggi al secondo dello scanner a velocita' normale: andata e ritorno come il suo suono. */
        private const val SCAN_RATE = 2 / KittSfx.SCAN_CYCLE
        private const val K_RED = 0xFFFF2B1C.toInt()
        private const val K_ORANGE = 0xFFFF8A1A.toInt()
        private const val K_YELLOW = 0xFFF2E27A.toInt()
        private const val K_LIME = 0xFFB4EC6A.toInt()
        private const val K_DIM = 0xFF9A3A26.toInt()
        private const val K_TEAL = 0xFF3FD8B8.toInt()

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
