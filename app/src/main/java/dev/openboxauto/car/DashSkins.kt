package dev.openboxauto.car

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import dev.openboxauto.TempUnit
import dev.openboxauto.obd.ObdPid
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Disegna i cruscotti descritti in `cruscotti.json`, scritto da `tools/stili.py` di OpenCarScan: li' si cambiano, qui no.
 * Lo stesso disegno, riga per riga, sta in `windows/web/cluster.js` di OpenCarScan. Questo file e' uguale in OpenCarScan e
 * OpenBoxAuto, tranne il nome del pacchetto.
 *
 * Ogni cruscotto ha due disegni, largo (200 x 100) e quadrato (100 x 100), ingranditi per stare nella vista; il fondo la riempie.
 */
class DashSkins(private val s: Values) {

    /** Da dove vengono i valori: [ObdClusterView]. I nomi sono quelli di ObdPid. */
    interface Values {
        /** Il valore da mostrare (animato, se ha una lancetta), null se l'auto non lo da'. */
        fun value(id: String): Float?
        /** Dove sta la lancetta anche senza valore: a riposo, o nel giro di prova. */
        fun needle(id: String): Float?
        /** Il valore scritto, senza unita'. */
        fun number(id: String): String
        fun unit(id: String): String
        fun label(id: String): String
        /** Un testo dell'app dal nome della risorsa. */
        fun text(key: String): String
        /** Una temperatura in gradi Celsius nell'unita' scelta, per i numeri sulle scale. */
        fun degrees(celsius: Float): Int
        val degreeSymbol: String
        val clock: String
        /** Spie accese: nome dell'icona e colore. */
        fun lamps(): List<Pair<String, Int>>
        /** Colore di allarme del valore, null se va bene. */
        fun warn(id: String): Int?
        fun icon(c: Canvas, name: String, x: Float, y: Float, size: Float, color: Int)
        val now: Long
    }

    private class El(o: JSONObject) {
        val t: String = o.getString("t")
        val g: String = o.optString("g")
        private fun f(o: JSONObject, k: String, d: Float) = (o.opt(k) as? Number)?.toFloat() ?: d // "s" e' anche un testo
        val x = f(o, "x", 0f); val y = f(o, "y", 0f); val x2 = f(o, "x2", 0f); val y2 = f(o, "y2", 0f)
        val r = f(o, "r", 0f); val w = f(o, "w", 0f); val h = f(o, "h", 0f); val lw = f(o, "lw", 0f); val rr = f(o, "rr", 0f)
        val a = f(o, "a", 135f); val s = f(o, "s", 270f)
        val min = f(o, "min", 0f); val max = f(o, "max", 0f); val step = f(o, "step", 1f); val div = f(o, "div", 1f)
        val minor = o.optInt("minor", if (t == "scale") 2 else 1); val every = o.optInt("every", 1); val red = f(o, "red", 0f)
        val lo = f(o, "lo", Float.NaN); val hi = f(o, "hi", Float.NaN)
        val n = o.optInt("n"); val d = o.optInt("d"); val cols = o.optInt("cols"); val rows = o.optInt("rows"); val skip = o.optInt("skip")
        val h0 = f(o, "h0", 0f); val span = f(o, "span", 1f); val mx = f(o, "mx", 0f)
        val dot = o.has("dot"); val mix = o.has("mix"); val glow = o.has("glow"); val round = o.has("round"); val v = o.has("v")
        val only = o.has("only"); val up = o.has("up"); val blink = o.has("blink")
        val text: String = o.optString("s"); val u: String = o.optString("u"); val i: String = o.optString("i")
        val font: String = o.optString("font"); val al: String = o.optString("al")
        val c = color(o, "c"); val c2 = o.optJSONArray("c")?.let { intArrayOf(parse(it.getString(0)), parse(it.getString(1))) }
        val line = color(o, "line"); val off = color(o, "off"); val muted = color(o, "muted")
        val tick = color(o, "tick"); val num = color(o, "num"); val redc = color(o, "redc"); val nc = color(o, "nc"); val hubc = color(o, "hubc") ?: 0xFF222222.toInt()
        val unitc = color(o, "unitc"); val rc = color(o, "rc"); val rimc = color(o, "rimc") ?: 0; val glowc = color(o, "glow")
        val face = o.optJSONArray("face")?.let { intArrayOf(parse(it.getString(0)), parse(it.getString(1))) }
        val rim: String = o.optString("rim", "none"); val rimw = f(o, "rimw", 0.05f)
        val tr = f(o, "tr", 0.92f); val tl = f(o, "tl", 0.12f); val tw = f(o, "tw", 0.022f)
        val ns = f(o, "ns", if (t == "dial") 0.15f else 0f); val nr = f(o, "nr", 0.64f)
        val nk: String = o.optString("nk", "line"); val nl = f(o, "nl", 0.85f); val nt = f(o, "nt", 0.16f); val nw = f(o, "nw", 0.035f); val hub = f(o, "hub", 0.09f)
        val unit: String = o.optString("unit"); val uy = f(o, "uy", -0.28f); val us = f(o, "us", if (ns > 0.2f) 0.15f else 0.09f)
        val rg: String = o.optString("rg"); val ry = f(o, "ry", 0f); val rs = f(o, "rs", 0f); val rf: String = o.optString("rf"); val ru: String = o.optString("ru")
        val marks = o.optJSONArray("marks")?.let { m -> List(m.length()) { m.getString(it) } }
        /** Da, a, colore. */
        val bands = o.optJSONArray("bands")?.let { b -> List(b.length()) { k -> b.getJSONArray(k).let { Triple(it.getDouble(0).toFloat(), it.getDouble(1).toFloat(), parse(it.getString(2))) } } }
        /** I colori lungo una scala: da che punto (0-1) e quale. */
        val stops = o.optJSONArray("cols")?.let { b -> List(b.length()) { k -> b.getJSONArray(k).let { it.getDouble(0).toFloat() to parse(it.getString(1)) } } } ?: emptyList()

        private fun color(o: JSONObject, k: String): Int? = (o.opt(k) as? String)?.takeIf { it.startsWith("#") }?.let(::parse)
    }

    private class Skin(val bg: IntArray, val wide: List<El>, val square: List<El>)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.LINEAR_TEXT_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val path = Path()
    private val box = RectF()
    private val turn = Matrix()
    private lateinit var c: Canvas
    private var free: List<String> = emptyList()

    /** False se [id] non e' un cruscotto di questi. */
    fun draw(canvas: Canvas, w: Float, h: Float, id: String): Boolean {
        val skin = skins[id] ?: return false
        c = canvas
        val wide = w / h > 1.42f
        val dw = if (wide) 200f else 100f
        val k = min(w / dw, h / 100f)
        fill.color = Color.WHITE // un fondo sfumato prende la trasparenza dal colore
        fill.shader = vertical(0f, h, skin.bg)
        c.drawRect(0f, 0f, w, h, fill)
        fill.shader = null
        val list = if (wide) skin.wide else skin.square
        val used = list.flatMapTo(mutableSetOf()) { listOf(it.g, it.rg) }
        free = EXTRAS.filter { it !in used && s.value(it) != null }
        c.save()
        c.translate((w - dw * k) / 2, (h - 100 * k) / 2)
        c.scale(k, k)
        for (e in list) element(e)
        c.restore()
        return true
    }

    private fun element(e: El) = when (e.t) {
        "rect" -> rect(e.x, e.y, e.w, e.h, e.rr, e.c, e.line, e.lw, e.c2)
        "line" -> seg(e.x, e.y, e.x2, e.y2, e.lw, e.c!!)
        "circle" -> {
            e.c2?.let { fill.color = Color.WHITE; fill.shader = vertical(e.y - e.r, 2 * e.r, it); c.drawCircle(e.x, e.y, e.r, fill); fill.shader = null }
            e.line?.let { circle(e.x, e.y, e.r, it, e.lw) }
        }
        "text" -> if (!e.blink || s.now / 600 % 2 == 0L) {
            var t = named(e.text)
            if (e.up) t = t.uppercase()
            write(t, e.x, e.y, e.h, e.c!!, e.font, e.al, e.mx)
        } else Unit
        "clock" -> write(s.clock, e.x, e.y, e.h, e.c!!, e.font, e.al)
        "icon" -> s.icon(c, e.i, e.x, e.y, e.h, s.warn(e.g) ?: e.c!!)
        "lamps" -> s.lamps().let { l -> l.forEachIndexed { k, (i, color) -> s.icon(c, i, e.x + (k - (l.size - 1) / 2f) * e.h * 1.35f, e.y, e.h, color) } }
        "extras" -> extras(e)
        "num" -> number(e)
        "bar" -> bar(e)
        "arc" -> arc(e)
        "scale" -> scale(e)
        "tape" -> tape(e)
        "dial" -> dial(e)
        "screw" -> {
            disc(e.x, e.y, e.r, 0xFF8C9188.toInt())
            circle(e.x, e.y, e.r, 0x99000000.toInt(), e.r * 0.25f)
            seg(e.x - e.r * 0.6f, e.y - e.r * 0.35f, e.x + e.r * 0.6f, e.y + e.r * 0.35f, e.r * 0.3f, 0xFF2A2D28.toInt())
        }
        "weave" -> { // fibra di carbonio, anche oltre il disegno
            var k = -260f
            while (k < 260) { seg(k, -50f, k + 200, 150f, e.step * 0.4f, e.c!!); seg(k + 200, -50f, k, 150f, e.step * 0.4f, e.c); k += e.step }
        }
        "wood" -> wood(e)
        else -> Unit
    }

    // ---- valori ----

    private fun frac(g: String, lo: Float, hi: Float) = s.value(g)?.let { ((it - lo) / (hi - lo)).coerceIn(0f, 1f) } ?: 0f
    private fun lo(g: String) = RANGE[g]?.first ?: 0f
    private fun hi(g: String) = RANGE[g]?.second ?: 100f
    private fun named(t: String) = if (t.startsWith("@")) s.text(t.substring(1)) else t.replace(TempUnit.CELSIUS.symbol, s.degreeSymbol)

    // ---- tratti ----

    private fun vertical(y: Float, h: Float, colors: IntArray) = LinearGradient(0f, y, 0f, y + h, colors[0], colors[1], Shader.TileMode.CLAMP)

    /** Il testo col centro delle maiuscole in [y]; [most] lo rimpicciolisce per farcelo stare. */
    private fun write(t: String, x: Float, y: Float, size: Float, color: Int, font: String, al: String = "", most: Float = 0f, glow: Int? = null) {
        ink.typeface = FONTS[font] ?: Typeface.DEFAULT
        ink.textAlign = when (al) { "l" -> Paint.Align.LEFT; "r" -> Paint.Align.RIGHT; else -> Paint.Align.CENTER }
        var h = size
        ink.textSize = h
        if (most > 0) ink.measureText(t).let { if (it > most) { h *= most / it; ink.textSize = h } }
        if (glow != null) {
            ink.style = Paint.Style.STROKE
            ink.strokeJoin = Paint.Join.ROUND
            ink.color = fade(glow, 0.22f)
            for (k in floatArrayOf(0.16f, 0.08f)) { ink.strokeWidth = h * k; c.drawText(t, x, y + h * 0.36f, ink) }
            ink.style = Paint.Style.FILL
        }
        ink.color = color
        c.drawText(t, x, y + h * 0.36f, ink)
    }

    private fun disc(x: Float, y: Float, r: Float, color: Int) { fill.color = color; c.drawCircle(x, y, r, fill) }

    private fun circle(x: Float, y: Float, r: Float, color: Int, lw: Float) { pen.color = color; pen.strokeWidth = lw; c.drawCircle(x, y, r, pen) }

    private fun sweep(x: Float, y: Float, r: Float, a: Float, s: Float, lw: Float, color: Int) {
        pen.color = color
        pen.strokeWidth = lw
        pen.strokeCap = Paint.Cap.BUTT
        box.set(x - r, y - r, x + r, y + r)
        c.drawArc(box, a, s, false, pen)
    }

    private fun seg(x: Float, y: Float, x2: Float, y2: Float, lw: Float, color: Int, round: Boolean = false) {
        pen.color = color
        pen.strokeWidth = lw
        pen.strokeCap = if (round) Paint.Cap.ROUND else Paint.Cap.BUTT
        c.drawLine(x, y, x2, y2, pen)
    }

    private fun rect(x: Float, y: Float, w: Float, h: Float, r: Float, color: Int?, line: Int? = null, lw: Float = 0f, shade: IntArray? = null) {
        if (w <= 0 || h <= 0) return
        box.set(x, y, x + w, y + h)
        val q = min(r, min(w, h) / 2)
        if (color != null || shade != null) {
            fill.color = color ?: Color.WHITE
            if (shade != null) fill.shader = vertical(y, h, shade)
            if (q > 0) c.drawRoundRect(box, q, q, fill) else c.drawRect(box, fill)
            fill.shader = null
        }
        if (line != null) { pen.color = line; pen.strokeWidth = lw; if (q > 0) c.drawRoundRect(box, q, q, pen) else c.drawRect(box, pen) }
    }

    private fun poly(color: Int, vararg p: Float) {
        path.rewind()
        path.moveTo(p[0], p[1])
        for (i in 2 until p.size step 2) path.lineTo(p[i], p[i + 1])
        path.close()
        fill.color = color
        c.drawPath(path, fill)
    }

    // ---- elementi ----

    private fun extras(e: El) {
        val cw = e.w / e.cols
        val ch = e.h / e.rows
        free.drop(e.skip).take(e.cols * e.rows).forEachIndexed { k, id ->
            val x = e.x + cw * (k % e.cols + 0.5f)
            val y = e.y + ch * (k / e.cols)
            val h = min(ch, 16f)
            write(s.label(id), x, y + h * 0.24f, h * 0.27f, e.muted!!, e.font, "", cw * 0.92f)
            write("${s.number(id)} ${s.unit(id)}", x, y + h * 0.66f, h * 0.44f, e.c!!, e.font, "", cw * 0.92f)
        }
    }

    private fun number(e: El) {
        val has = s.value(e.g) != null
        val t = if (has) s.number(e.g) else "--"
        val color = s.warn(e.g) ?: e.c!!
        if (e.font != "seg" && e.font != "nixie") {
            write(if (has) t + e.u.replace(TempUnit.CELSIUS.symbol, s.degreeSymbol) else t, e.x, e.y, e.h, color, e.font, e.al, e.mx, e.glowc)
            return
        }
        val dw = e.h * 0.56f
        val step = if (e.font == "seg") dw * 1.3f else e.h * 0.72f
        var x = e.x - step * e.d / 2
        for (ch in if (has) t.takeLast(e.d).padStart(e.d) else "-".repeat(e.d)) {
            if (e.font == "seg") segments(ch, x + (step - dw) / 2, e.y - e.h / 2, e.h, color) else tube(ch, x + step / 2, e.y, e.h, color)
            x += step
        }
    }

    private fun segments(ch: Char, x: Float, y: Float, h: Float, color: Int) {
        val w = h * 0.56f
        val t = h * 0.11f
        val half = h / 2
        val g = t * 0.25f
        val on = SEGMENTS[ch].orEmpty()
        fun one(id: Char, x0: Float, y0: Float, x1: Float, y1: Float) = rect(x + x0, y + y0, x1 - x0, y1 - y0, t / 2, if (id in on) color else 0x0DFFFFFF)
        one('a', t, 0f, w - t, t); one('b', w - t, t + g, w, half - g); one('c', w - t, half + g, w, h - t - g); one('d', t, h - t, w - t, h)
        one('e', 0f, half + g, t, h - t - g); one('f', 0f, t + g, t, half - g); one('g', t, half - t / 2, w - t, half + t / 2)
    }

    private fun tube(ch: Char, x: Float, y: Float, h: Float, color: Int) {
        val w = h * 0.64f
        rect(x - w / 2, y - h / 2, w, h, w * 0.45f, 0xFF120A05.toInt(), 0x2EFFFFFF, h * 0.012f)
        write("8", x, y, h * 0.66f, 0x0CFFFFFF, "light")
        if (ch != ' ') write(ch.toString(), x, y, h * 0.66f, 0xFFFFD9A8.toInt(), "light", glow = color)
        seg(x - w * 0.3f, y - h * 0.3f, x - w * 0.3f, y + h * 0.18f, h * 0.02f, 0x26FFFFFF, true)
    }

    private fun bar(e: El) {
        val f = frac(e.g, if (e.lo.isNaN()) lo(e.g) else e.lo, if (e.hi.isNaN()) hi(e.g) else e.hi)
        val warn = s.warn(e.g).takeIf { e.stops.size == 1 }
        val first = e.stops[0].second
        if (e.n == 0) {
            val thick = if (e.v) e.w else e.h
            val r = if (e.round) thick / 2 else 0f
            rect(e.x, e.y, e.w, e.h, r, e.off ?: fade(first, 0.16f))
            if (f <= 0f) return
            val y = if (e.v) e.y + e.h * (1 - f) else e.y
            val w = if (e.v) e.w else e.w * f
            val h = if (e.v) e.h * f else e.h
            if (e.glow) rect(e.x - thick / 2, y - thick / 2, w + thick, h + thick, r + thick / 2, fade(first, 0.3f))
            rect(e.x, y, w, h, r, warn ?: at(e.stops, f, e.mix))
            return
        }
        val lit = (f * e.n).roundToInt()
        val cw = e.w / e.n
        for (k in 0 until e.n) {
            val color = (warn ?: at(e.stops, k.toFloat() / e.n, e.mix)).let { if (k < lit) it else fade(it, 0.14f) }
            val h = if (e.h0 > 0) e.h * (e.h0 + (1 - e.h0) * (k / (e.n - 1f)).pow(1.4f)) else e.h
            if (e.dot) disc(e.x + cw * (k + 0.5f), e.y + e.h / 2, min(cw * 0.4f, e.h / 2), color)
            else rect(e.x + cw * (k + 0.12f), e.y + e.h - h, cw * 0.76f, h, 0f, color)
        }
    }

    private fun arc(e: El) {
        val f = frac(e.g, lo(e.g), hi(e.g))
        val first = e.stops[0].second
        if (e.n == 0) {
            sweep(e.x, e.y, e.r, e.a, e.s, e.w, e.off ?: fade(first, 0.16f))
            if (f <= 0f || e.only) return
            if (e.glow) for (k in floatArrayOf(4f, 2.4f)) sweep(e.x, e.y, e.r, e.a, e.s * f, e.w * k, fade(first, 0.16f))
            sweep(e.x, e.y, e.r, e.a, e.s * f, e.w, at(e.stops, f, e.mix))
            return
        }
        val lit = (f * e.n).roundToInt()
        val step = e.s / e.n
        val gap = if (e.mix) 0f else 0.14f
        for (k in 0 until if (e.mix) lit else e.n) { // lo sfumato ha gia' il suo fondo
            val color = at(e.stops, k.toFloat() / e.n, e.mix)
            sweep(e.x, e.y, e.r, e.a + step * (k + gap), step * (1 - 2 * gap) + (if (e.mix) 0.3f else 0f), e.w, if (k < lit) color else fade(color, 0.14f))
        }
    }

    private fun scale(e: El) {
        val lo = lo(e.g)
        val hi = hi(e.g)
        for (k in 0..((hi - lo) / e.step * e.minor).roundToInt()) {
            val v = lo + k * e.step / e.minor
            val x = e.x + e.w * (v - lo) / (hi - lo)
            val major = k % e.minor == 0
            val red = e.red > 0 && v >= e.red
            seg(x, e.y, x, e.y + e.h * (if (major) 1f else 0.55f), if (major) 0.6f else 0.35f, if (red) e.redc!! else e.tick!!)
            if (major && e.ns > 0) write((v / e.div).roundToInt().toString(), x, e.y + e.h + e.ns * 0.75f, e.ns, if (red) e.redc!! else e.num!!, e.font)
        }
        if (s.value(e.g) != null) rect(e.x + e.w * frac(e.g, lo, hi) - 0.6f, e.y - e.h * 0.35f, 1.2f, e.h * 1.6f, 0.4f, s.warn(e.g) ?: e.nc)
    }

    /** Il nastro della velocita' che scorre dietro una finestra. */
    private fun tape(e: El) {
        val v = s.value(e.g) ?: 0f
        val px = e.w / e.span
        val mid = e.x + e.w / 2
        c.save()
        path.rewind()
        path.addRoundRect(e.x, e.y, e.x + e.w, e.y + e.h, e.rr, e.rr, Path.Direction.CW)
        c.clipPath(path)
        rect(e.x, e.y, e.w, e.h, 0f, e.c)
        var k = ceil((v - e.span / 2) / 5).toInt() - 2
        while (k * 5 <= v + e.span / 2 + 10) {
            val m = k++ * 5
            if (m !in 0..300) continue
            val x = mid + (m - v) * px
            val ten = m % 10 == 0
            seg(x, e.y + e.h, x, e.y + e.h * (if (ten) 0.7f else 0.84f), if (ten) 0.8f else 0.4f, e.tick!!)
            if (m % 20 == 0) write(m.toString(), x, e.y + e.h * 0.37f, e.h * e.ns, e.num!!, e.font)
        }
        // Il nastro gira su un rullo: ai lati va in ombra.
        val dark = 0xBF000000.toInt()
        fill.shader = LinearGradient(e.x, 0f, e.x + e.w, 0f, intArrayOf(dark, 0, 0, dark), floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
        fill.color = Color.WHITE
        c.drawRect(e.x, e.y, e.x + e.w, e.y + e.h, fill)
        fill.shader = null
        seg(mid, e.y, mid, e.y + e.h, 1.1f, e.nc!!)
        c.restore()
    }

    private fun dial(e: El) {
        val x = e.x
        val y = e.y
        val r = e.r
        fun deg(v: Float) = e.a + e.s * (v - e.min) / (e.max - e.min)
        fun px(v: Float, k: Float) = x + cos(deg(v) * PI / 180).toFloat() * r * k
        fun py(v: Float, k: Float) = y + sin(deg(v) * PI / 180).toFloat() * r * k
        e.face?.let {
            fill.shader = RadialGradient(x, y - r * 0.2f, r * 1.2f, it[0], it[1], Shader.TileMode.CLAMP)
            fill.color = Color.WHITE
            c.drawCircle(x, y, r, fill)
            fill.shader = null
        }
        if (e.rim != "none") {
            val w = r * e.rimw
            val metal = METALS[e.rim]
            if (metal != null) pen.shader = SweepGradient(x, y, metal, null)
            circle(x, y, r - w / 2, if (metal != null) Color.WHITE else e.rimc, w)
            pen.shader = null
            if (metal != null) { circle(x, y, r - w, 0x80000000.toInt(), r * 0.012f); circle(x, y, r, 0x80000000.toInt(), r * 0.012f) }
        }
        val tr = e.tr - (if (e.rim != "none" && e.rimw > 0.05f) e.rimw - 0.04f else 0f)
        val per = e.s / (e.max - e.min)
        e.bands?.forEach { (from, to, color) -> sweep(x, y, r * (tr - e.tl * 0.25f), deg(from), per * (to - from), r * e.tl * 0.5f, color) }
        if (e.red > 0 && e.bands == null && e.face != null) sweep(x, y, r * (tr - 0.02f), deg(e.red), per * (e.max - e.red), r * 0.04f, e.redc!!)
        val hot = e.g == "COOLANT" || e.g == "OIL"
        for (k in 0..((e.max - e.min) / e.step * e.minor).roundToInt()) {
            val v = e.min + k * e.step / e.minor
            val major = k % e.minor == 0
            val red = e.red > 0 && v >= e.red
            val inner = tr - (if (major) e.tl else e.tl * 0.55f)
            seg(px(v, tr), py(v, tr), px(v, inner), py(v, inner), r * (if (major) e.tw else e.tw * 0.5f), if (red) e.redc!! else e.tick!!)
            val i = k / e.minor
            if (!major || i % e.every != 0) continue
            val mark = e.marks?.getOrNull(i) ?: if (hot) s.degrees(v).toString() else (v / e.div).roundToInt().toString()
            if (mark.isNotEmpty()) write(mark, px(v, e.nr), py(v, e.nr), r * e.ns, if (red) e.redc!! else e.num!!, e.font, glow = if (e.glow) e.num else null)
        }
        if (e.unit.isNotEmpty()) write(named(e.unit), x, y + r * e.uy, r * e.us, e.unitc!!, e.font)
        if (e.ry != 0f) {
            val of = e.rg.ifEmpty { e.g }
            write(if (s.value(of) != null) s.number(of) else "--", x, y + r * e.ry, r * e.rs, e.rc!!, e.rf)
            if (e.ru.isNotEmpty()) write(named(e.ru), x, y + r * (e.ry + e.rs * 0.72f), r * 0.075f, e.unitc!!, e.rf)
        }
        if (e.nk == "none") return
        val color = (if (e.g == "RPM" || e.g == "SPEED") null else s.warn(e.g)) ?: e.nc!!
        c.save()
        c.translate(x, y)
        c.rotate(e.a + e.s * (((s.needle(e.g) ?: e.min) - e.min) / (e.max - e.min)).coerceIn(0f, 1f))
        c.translate(r * 0.015f, r * 0.02f)
        needle(e, r, 0x45000000)
        c.translate(-r * 0.015f, -r * 0.02f)
        needle(e, r, color)
        c.restore()
        if (e.hub > 0) { disc(x, y, r * e.hub, e.hubc); disc(x, y, r * e.hub * 0.45f, 0x40000000) }
    }

    private fun needle(e: El, r: Float, color: Int) {
        val l = r * e.nl
        val t = r * e.nt
        val w = r * e.nw
        when (e.nk) {
            "taper", "dart" -> poly(color, l, 0f, -t, -w, -t, w)
            "sword" -> poly(color, l, 0f, l * 0.62f, -w, 0f, -w * 0.45f, -t, -w * 0.6f, -t, w * 0.6f, 0f, w * 0.45f, l * 0.62f, w)
            else -> seg(-t, 0f, l, 0f, w * 2, color, true)
        }
    }

    /** Le vene della radica: onde vicine, mai parallele. */
    private fun wood(e: El) {
        pen.strokeCap = Paint.Cap.BUTT
        for (k in -24 until 64) {
            path.rewind()
            var x = -60f
            while (x <= 260f) {
                val y = k * 2.6f + 5 * sin(x / 31 + k * 0.21f) + 2.4f * sin(x / 11 + k * 0.6f) + 1.2f * sin(x / 5.3f - k)
                if (x == -60f) path.moveTo(x, y) else path.lineTo(x, y)
                x += 5
            }
            pen.strokeWidth = 0.35f + 0.55f * abs(sin(k * 1.7f))
            pen.color = fade(e.c!!, 0.25f + 0.35f * abs(sin(k * 2.3f)))
            c.drawPath(path, pen)
        }
    }

    companion object {
        /** Minimo e massimo delle scale senza numeri. */
        private val RANGE = mapOf("SPEED" to (0f to 240f), "RPM" to (0f to 8000f), "COOLANT" to (40f to 130f), "FUEL" to (0f to 100f), "LOAD" to (0f to 100f),
            "VOLTAGE" to (10f to 16f), "OIL" to (30f to 150f))
        private val EXTRAS = listOf("LOAD", "THROTTLE", "OIL", "INTAKE", "VOLTAGE", "MAP", "AMBIENT")
        private val SEGMENTS = mapOf('0' to "abcdef", '1' to "bc", '2' to "abdeg", '3' to "abcdg", '4' to "bcfg", '5' to "acdfg", '6' to "acdefg", '7' to "abc",
            '8' to "abcdefg", '9' to "abcdfg", '-' to "g")
        private val METALS = mapOf(
            "chrome" to intArrayOf(0xFFF8F9FA.toInt(), 0xFF83898E.toInt(), 0xFFE2E5E7.toInt(), 0xFF5F6569.toInt(), 0xFFF8F9FA.toInt()),
            "gold" to intArrayOf(0xFFF6E3A8.toInt(), 0xFF9C7430.toInt(), 0xFFEBCB7E.toInt(), 0xFF7C5A22.toInt(), 0xFFF6E3A8.toInt()))
        private val FONTS by lazy {
            fun f(name: String, style: Int = Typeface.NORMAL) = Typeface.create(name, style)
            mapOf("cond" to f("sans-serif-condensed"), "condb" to f("sans-serif-condensed", Typeface.BOLD), "condi" to f("sans-serif-condensed", Typeface.BOLD_ITALIC),
                "sans" to f("sans-serif"), "sansb" to f("sans-serif-medium"), "wide" to f("sans-serif-medium"), "round" to f("sans-serif"), "light" to f("sans-serif-light"),
                "thin" to f("sans-serif-thin"), "serif" to f("serif"), "mono" to f("monospace"), "monob" to f("monospace", Typeface.BOLD))
        }

        private val skins: Map<String, Skin> by lazy {
            val o = JSONObject(ObdPid::class.java.getResourceAsStream("cruscotti.json")!!.bufferedReader().readText())
            fun list(a: JSONArray) = List(a.length()) { El(a.getJSONObject(it)) }
            o.keys().asSequence().associateWith { id ->
                val k = o.getJSONObject(id)
                val bg = k.getJSONArray("bg")
                Skin(intArrayOf(parse(bg.getString(0)), parse(bg.getString(1))), list(k.getJSONArray("wide")), list(k.getJSONArray("square")))
            }
        }

        /** "#RRGGBB" o "#RRGGBBAA". */
        private fun parse(t: String): Int {
            val v = t.substring(1).toLong(16)
            return if (t.length == 7) (0xFF000000 or v).toInt() else ((v and 0xFF shl 24) or (v shr 8)).toInt()
        }

        private fun fade(color: Int, k: Float) = (color and 0xFFFFFF) or (((color ushr 24) * k).roundToInt() shl 24)

        /** Il colore di una scala, a gradini o sfumata, nel punto [x] (0-1). */
        private fun at(stops: List<Pair<Float, Int>>, x: Float, mix: Boolean): Int {
            val i = max(0, stops.indexOfLast { x >= it.first })
            if (!mix || i == stops.size - 1) return stops[i].second
            val (p, a) = stops[i]
            val (q, b) = stops[i + 1]
            val t = (x - p) / (q - p)
            fun ch(shift: Int) = ((a ushr shift and 0xFF) * (1 - t) + (b ushr shift and 0xFF) * t).roundToInt() shl shift
            return ch(24) or ch(16) or ch(8) or ch(0)
        }
    }
}
