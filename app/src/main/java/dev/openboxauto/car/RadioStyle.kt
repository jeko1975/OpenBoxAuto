package dev.openboxauto.car

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import androidx.annotation.StringRes
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.radio.Beat
import dev.openboxauto.radio.Levels
import dev.openboxauto.radio.Radio
import dev.openboxauto.radio.RadioBeat
import dev.openboxauto.radio.Station
import dev.openboxauto.tr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Stili della radio: lo stesso catalogo per la scheda del cruscotto e per la pagina, scelti a parte. Il classico e' quello
 * di sempre; gli altri li disegna [RadioFxView], e si muovono col suono finche' la radio suona.
 */
object RadioStyle {
    const val KEY_CARD = "radio_card_style"
    private const val KEY_TUNER = "radio_tuner_style"

    /** [accent] colora pulsanti e schede scelte, [back] il fondo; [logo]: il disegno contiene gia' il logo. */
    class Style(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int, val accent: Int, val back: Int, val logo: Boolean = false) {
        /** Il disegno esce dal suo riquadro (i cerchi): chi lo contiene non lo taglia. */
        val spreads get() = id == "waves"
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Style("classic", R.string.radio_s_classic, R.string.radio_s_classic_hint, RadioCard.ACCENT, 0xFF161B22.toInt(), true),
        Style("bars", R.string.radio_s_bars, R.string.radio_s_bars_hint, 0xFF3DDC97.toInt(), 0xFF0F1A17.toInt()),
        Style("waves", R.string.radio_s_waves, R.string.radio_s_waves_hint, 0xFF5CB8FF.toInt(), 0xFF0E1826.toInt(), true),
        Style("dial", R.string.radio_s_dial, R.string.radio_s_dial_hint, 0xFFFFC45C.toInt(), 0xFF2B1A0E.toInt()),
        Style("eye", R.string.radio_s_eye, R.string.radio_s_eye_hint, 0xFF58F08A.toInt(), 0xFF101410.toInt()),
        Style("vu", R.string.radio_s_vu, R.string.radio_s_vu_hint, 0xFFFFD98A.toInt(), 0xFF231F18.toInt()),
        Style("vinyl", R.string.radio_s_vinyl, R.string.radio_s_vinyl_hint, 0xFFFF8A5C.toInt(), 0xFF1F1717.toInt(), true),
        Style("tape", R.string.radio_s_tape, R.string.radio_s_tape_hint, 0xFFFFB3C7.toInt(), 0xFF1D2230.toInt()),
        Style("eighties", R.string.radio_s_eighties, R.string.radio_s_eighties_hint, 0xFF4DFFD2.toInt(), 0xFF0A1512.toInt()),
        Style("neon", R.string.radio_s_neon, R.string.radio_s_neon_hint, 0xFFFF4FD8.toInt(), 0xFF130A1F.toInt(), true),
        Style("scope", R.string.radio_s_scope, R.string.radio_s_scope_hint, 0xFF9DFF57.toInt(), 0xFF0A120A.toInt()),
        Style("kitt", R.string.radio_s_kitt, R.string.radio_s_kitt_hint, 0xFFFF5A4F.toInt(), 0xFF120606.toInt()),
        Style("halo", R.string.radio_s_halo, R.string.radio_s_halo_hint, 0xFF8FA2FF.toInt(), 0xFF0E1224.toInt(), true),
        Style("led", R.string.radio_s_led, R.string.radio_s_led_hint, 0xFF5CFF6E.toInt(), 0xFF0C120D.toInt()),
        Style("flame", R.string.radio_s_flame, R.string.radio_s_flame_hint, 0xFFFF8A3D.toInt(), 0xFF1A0B06.toInt()),
        Style("sunset", R.string.radio_s_sunset, R.string.radio_s_sunset_hint, 0xFFFF5FA2.toInt(), 0xFF160A2E.toInt()),
        Style("city", R.string.radio_s_city, R.string.radio_s_city_hint, 0xFFFFD76A.toInt(), 0xFF0B1122.toInt()),
        Style("space", R.string.radio_s_space, R.string.radio_s_space_hint, 0xFF8FD3FF.toInt(), 0xFF05070F.toInt()),
        Style("speaker", R.string.radio_s_speaker, R.string.radio_s_speaker_hint, 0xFFFFB454.toInt(), 0xFF17150F.toInt()),
        Style("reel", R.string.radio_s_reel, R.string.radio_s_reel_hint, 0xFFF0C27A.toInt(), 0xFF1A1612.toInt()),
        Style("piano", R.string.radio_s_piano, R.string.radio_s_piano_hint, 0xFF5FE0BE.toInt(), 0xFF101615.toInt()),
        Style("lava", R.string.radio_s_lava, R.string.radio_s_lava_hint, 0xFFC58BFF.toInt(), 0xFF170C26.toInt()),
    )

    fun card(context: Context) = read(context, KEY_CARD)
    fun tuner(context: Context) = read(context, KEY_TUNER)
    private fun read(context: Context, key: String) = LauncherPrefs.prefs(context).getString(key, null).let { id -> all.firstOrNull { it.id == id } ?: all.first() }

    fun set(context: Context, tuner: Boolean, id: String) {
        LauncherPrefs.prefs(context).edit().putString(if (tuner) KEY_TUNER else KEY_CARD, id).apply()
        Radio.changed()
    }
}

/** Misura della scheda «Radio», come quelle dei widget Android: piu' e' grande, piu' preferite ci stanno. */
object RadioSize {
    private const val KEY = dev.openboxauto.WidgetPrefs.KEY_SIZE + "radio"
    val all = dev.openboxauto.WidgetPrefs.sizes - "auto"

    fun get(context: Context): String = LauncherPrefs.prefs(context).getString(KEY, null)?.takeIf { it in all } ?: "1x1"
    fun set(context: Context, size: String) = LauncherPrefs.prefs(context).edit().putString(KEY, size).apply()
    fun cols(context: Context) = get(context).substringBefore('x').toInt()
    fun rows(context: Context) = get(context).substringAfter('x').toInt()
}

/**
 * Il disegno animato di uno stile: si muove con [beat] finche' [set] dice che suona, poi si posa e si ferma. A radio spenta,
 * scheda nascosta o schermo dell'auto spento non lavora ([IconClock]).
 */
@SuppressLint("ViewConstructor")
internal class RadioFxView(context: Context, private val style: RadioStyle.Style, private val beat: Beat = RadioBeat) : View(context) {
    private val d = resources.displayMetrics.density
    private val clock = IconClock(this)
    private var playing = false
    private var station: Station? = null
    private var name = ""
    private var text = ""
    private var logo: Bitmap? = null
    private var watching = false
    /** Il classico e' solo il logo: fermo, non costa niente. */
    private val moves = style.id != "classic"

    private val now = Levels()
    private val shown = Levels()
    /** Quanto e' "acceso": sale e scende dolcemente fra pausa e musica. */
    private var lev = 0f
    /** Angolo di dischi e bobine, scorrimento delle scritte: avanza solo mentre suona. */
    private var turn = 0f
    private var last = 0f
    private val rest = Runnable { clock.update(playing && moves) }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val r = RectF()
    private val path = Path()
    private val icon by lazy { context.getDrawable(R.drawable.ic_radio)!!.mutate() }

    fun set(s: Station?, playing: Boolean, text: String) {
        if (s?.id != station?.id || logo == null) {
            station = s
            logo = if (beat !== RadioBeat) null else s?.let { Radio.art(it) { if (station?.id == it.id) { logo = Radio.art(it) {}; invalidate() } } }
        }
        name = s?.name.orEmpty()
        this.text = text
        if (playing != this.playing) {
            this.playing = playing
            removeCallbacks(rest)
            if (playing) clock.update(moves) else postDelayed(rest, 1500) // il tempo di posarsi
            sync()
        }
        invalidate()
    }

    private fun sync() {
        val on = playing && moves && isAttachedToWindow && windowVisibility == VISIBLE && beat === RadioBeat
        if (on != watching) { watching = on; RadioBeat.watch(on) }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); clock.update(playing && moves); sync() }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); clock.update(playing && moves); sync() }
    override fun onDetachedFromWindow() {
        removeCallbacks(rest)
        clock.stop()
        if (watching) { watching = false; RadioBeat.watch(false) }
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        if (width < 8 || height < 8) return
        val t = clock.t
        val dt = (t - last).let { if (it < 0 || it > 0.2f) 0.033f else it }
        last = t
        // Con le animazioni spente resta una figura accesa, ferma.
        val still = playing && dev.openboxauto.car.AnimationSaver.on
        lev = if (still) 1f else lev + ((if (playing) 1f else 0f) - lev) * min(1f, dt * 5)
        turn += dt * 1.9f * lev
        if (playing) beat.read(now, t) else now.clear()
        ease(now.bands, shown.bands, dt)
        shown.left += (now.left - shown.left) * min(1f, dt * if (now.left > shown.left) 18 else 5)
        shown.right += (now.right - shown.right) * min(1f, dt * if (now.right > shown.right) 18 else 5)
        for (i in shown.wave.indices) shown.wave[i] += (now.wave[i] - shown.wave[i]) * 0.6f
        c.save()
        c.scale(d, d)
        p.alpha = 255
        // In grande si disegna in scala, cosi' tratti e scritte crescono col resto; troppo alto, si sta in mezzo.
        val w = width / d
        val tall = min(height / d, w * (TALL[style.id] ?: 0.95f))
        val z = min(w / 340, tall / 200).coerceIn(1f, 5f)
        c.translate(0f, (height / d - tall) / 2)
        c.scale(z, z)
        draw(c, w / z, tall / z, t)
        c.restore()
    }

    private fun ease(from: FloatArray, to: FloatArray, dt: Float) {
        for (i in to.indices) to[i] += (from[i] - to[i]) * min(1f, dt * if (from[i] > to[i]) 22 else 7)
    }

    /** La forza della barra [i] di [n], fra le bande vicine. */
    private fun band(i: Int, n: Int): Float {
        val x = i * (Levels.BANDS - 1f) / max(1, n - 1)
        val a = x.toInt()
        return shown.bands[a] + (shown.bands[min(a + 1, Levels.BANDS - 1)] - shown.bands[a]) * (x - a)
    }

    private val bass get() = (shown.bands[0] + shown.bands[1] + shown.bands[2] + shown.bands[3]) / 4

    // ---- pennello ----

    private fun box(c: Canvas, x: Float, y: Float, w: Float, h: Float, round: Float, color: Int) {
        p.style = Paint.Style.FILL; p.color = color
        r.set(x, y, x + w, y + h)
        c.drawRoundRect(r, round, round, p)
    }

    private fun ring(c: Canvas, x: Float, y: Float, radius: Float, color: Int, width: Float) {
        p.style = Paint.Style.STROKE; p.strokeWidth = width; p.color = color
        c.drawCircle(x, y, radius, p)
    }

    private fun disc(c: Canvas, x: Float, y: Float, radius: Float, color: Int) {
        p.style = Paint.Style.FILL; p.color = color
        c.drawCircle(x, y, radius, p)
    }

    private fun line(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
        p.style = Paint.Style.STROKE; p.strokeWidth = width; p.strokeCap = Paint.Cap.ROUND; p.color = color
        c.drawLine(x1, y1, x2, y2, p)
    }

    private fun arc(c: Canvas, x: Float, y: Float, radius: Float, from: Float, sweep: Float, color: Int, width: Float) {
        p.style = Paint.Style.STROKE; p.strokeWidth = width; p.color = color
        r.set(x - radius, y - radius, x + radius, y + radius)
        c.drawArc(r, from, sweep, false, p)
    }

    private fun write(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align = Paint.Align.CENTER, face: Typeface = Typeface.DEFAULT_BOLD) {
        p.style = Paint.Style.FILL; p.color = color; p.textSize = size; p.textAlign = align; p.typeface = face
        c.drawText(s, x, y, p)
    }

    private fun fade(color: Int, a: Float) = (color and 0xFFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)

    /** Da qui a [Canvas.restore] si disegna solo dentro il riquadro, con gli angoli tondi. */
    private fun inside(c: Canvas, w: Float, h: Float) {
        c.save()
        r.set(0f, 0f, w, h)
        path.reset(); path.addRoundRect(r, 6f, 6f, Path.Direction.CW)
        c.clipPath(path)
    }

    /** Un numero fra 0 e 1 sempre uguale per lo stesso [i]: stelle e finestre stanno ferme al loro posto. */
    private fun rnd(i: Int): Float = (sin(i * 12.9898 + 4.1) * 43758.5453).let { (it - kotlin.math.floor(it)).toFloat() }

    private fun logo(c: Canvas, x: Float, y: Float, side: Float, round: Float) {
        r.set(x - side / 2, y - side / 2, x + side / 2, y + side / 2)
        p.style = Paint.Style.FILL
        StationArt.paint(c, r, round, logo, station, p)
        if (station == null) {
            val i = side * 0.26f
            icon.setBounds((x - i).toInt(), (y - i).toInt(), (x + i).toInt(), (y + i).toInt())
            icon.setTint(style.accent)
            icon.draw(c)
        }
    }

    // ---- disegni: x e y in dp, dentro w per h ----

    private fun draw(c: Canvas, w: Float, h: Float, t: Float) {
        val a = style.accent
        val m = w / 2
        val n = h / 2
        when (style.id) {
            "bars" -> {
                val k = (w / 11).toInt().coerceIn(6, 40)
                val step = w / k
                for (i in 0 until k) {
                    val b = max(3f, band(i, k) * h * 0.96f)
                    box(c, i * step + 1, h - b, step - 3, b, 2f, if (i > k * 0.75f) 0xFFFFD45C.toInt() else a)
                }
            }
            "waves" -> {
                val side = min(h * 0.62f, w * 0.5f)
                for (i in 0 until 4) {
                    val f = (turn * 0.24f + i / 4f) % 1f
                    ring(c, m, n, side * 0.5f + f * max(w * 0.42f, 40f), fade(a, (1 - f) * lev * (0.35f + 0.65f * bass)), 2f + 2f * bass)
                }
                logo(c, m, n, side * (1 + 0.06f * bass * lev), side)
            }
            "dial" -> {
                val top = max(4f, n - 44)
                val hh = min(h - 8, 88f)
                box(c, 0f, top, w, hh, 6f, 0xFFF2D9A0.toInt())
                val brown = 0xFF5A3712.toInt()
                val mid = top + hh / 2
                val every = if (w < 190) 8 else 4
                for (i in 0..24) {
                    val u = 12 + i * (w - 24) / 24
                    line(c, u, mid + 3, u, mid + if (i % 4 == 0) 16 else 9, brown, 1.2f)
                    if (i % every == 0) write(c, "${88 + i * 20 / 24}", u, mid - 5, 11f, brown)
                }
                // Ogni stazione ha il suo punto sulla scala; in pausa l'ago va a riposo.
                val spot = Math.floorMod(name.hashCode(), 1000) / 1000f * 0.8f + 0.1f
                val u = 12 + (w - 24) * (spot * lev) + sin(t * 9) * 1.2f * bass * lev
                line(c, u, top + 5, u, top + hh - 5, 0xFFD8232A.toInt(), 2.5f)
                box(c, 0f, top, w, 5f, 3f, fade(0xFFFFE9B8.toInt(), 0.35f + 0.6f * lev * (0.5f + 0.5f * bass)))
            }
            "eye" -> {
                val rad = min(w, h) * 0.47f
                disc(c, m, n, rad, 0xFF0C2A16.toInt())
                val open = (0.95f - 0.8f * bass * lev).coerceIn(0.05f, 1f) * 60
                p.style = Paint.Style.FILL; p.color = if (lev > 0.1f) a else 0xFF1F5C35.toInt()
                r.set(m - rad, n - rad, m + rad, n + rad)
                c.drawArc(r, 90 + open / 2, 360 - open, true, p)
                p.color = fade(Color.WHITE, 0.12f * lev)
                c.drawArc(r, 200f, 90f, true, p)
                disc(c, m, n, rad * 0.34f, 0xFF111111.toInt())
                ring(c, m, n, rad, 0xFF3A3A3A.toInt(), 3f)
                // I lati liberi: piccole spie col resto del suono.
                val free = m - rad - 14
                val dots = (free / 9).toInt().coerceAtMost(8)
                for (i in 0 until dots) for (s in intArrayOf(-1, 1))
                    disc(c, m + s * (rad + 12 + i * 9), n, 3.2f, fade(a, 0.12f + 0.88f * band(i * 2, 16) * lev))
            }
            "vu" -> {
                val z = w / 2 - 5
                for (i in 0..1) {
                    val x = i * (z + 10)
                    val hh = min(h - 4, z * 0.95f)
                    val top = n - hh / 2
                    c.save()
                    c.clipRect(x, top, x + z, top + hh)
                    box(c, x, top, z, hh, 6f, 0xFFF6E6C0.toInt())
                    if (lev > 0.05f) box(c, x, top, z, hh, 6f, fade(0xFFFFC04D.toInt(), 0.22f * lev))
                    val ox = x + z / 2
                    val oy = top + hh + 6
                    val rad = min(hh * 0.86f, z * 0.62f)
                    arc(c, ox, oy, rad, 230f, 50f, 0xFF4A3A1C.toInt(), 2f)
                    arc(c, ox, oy, rad, 280f, 30f, 0xFFD8232A.toInt(), 4f)
                    val v = (if (i == 0) shown.left else shown.right) * lev
                    val an = (230 + 80 * v.coerceIn(0f, 1f)) * PI / 180
                    line(c, ox, oy, ox + (cos(an) * (rad + 5)).toFloat(), oy + (sin(an) * (rad + 5)).toFloat(), 0xFF1A1A1A.toInt(), 2f)
                    write(c, if (i == 0) "L" else "R", x + 9, top + hh - 7, 11f, 0xFF4A3A1C.toInt())
                    if (z > 70) write(c, "VU", ox, top + hh - 7, 10f, 0xFF4A3A1C.toInt())
                    c.restore()
                }
            }
            "vinyl" -> {
                val rad = min(w * 0.42f, h * 0.48f)
                disc(c, m, n, rad, 0xFF0B0B0B.toInt())
                for (k in floatArrayOf(0.94f, 0.82f, 0.7f, 0.58f)) ring(c, m, n, rad * k, if (k == 0.82f) fade(a, 0.25f + 0.5f * bass * lev) else 0xFF333333.toInt(), 1f)
                c.save()
                c.rotate(turn * 57.3f % 360, m, n)
                line(c, m - rad * 0.95f, n, m - rad * 0.55f, n, 0x26FFFFFF, 2f)
                line(c, m + rad * 0.55f, n, m + rad * 0.95f, n, 0x26FFFFFF, 2f)
                logo(c, m, n, rad * 0.86f, rad)
                c.restore()
                disc(c, m, n, 2.5f, 0xFF0B0B0B.toInt())
                // Il braccio si alza in pausa.
                c.save()
                val ax = min(w - 6, m + rad + 14)
                c.rotate(24 * lev + 1.2f * sin(t * 4) * lev, ax, 6f)
                line(c, ax, 6f, ax, 6 + h * 0.62f, 0xFFC9C9C9.toInt(), 3f)
                box(c, ax - 4, 4 + h * 0.6f, 8f, 11f, 2f, a)
                c.restore()
                disc(c, ax, 7f, 5f, 0xFF8C8C8C.toInt())
            }
            "tape" -> {
                val bw = min(w * 0.94f, h * 1.6f)
                val bh = min(h - 4, bw * 0.66f)
                val x = m - bw / 2
                val y = n - bh / 2
                box(c, x, y, bw, bh, 7f, 0xFFE9E2D0.toInt())
                box(c, x + bw * 0.07f, y + bh * 0.08f, bw * 0.86f, bh * 0.24f, 3f, a)
                val label = name.take(18)
                val size = max(12f, bh * 0.1f)
                p.textSize = size; p.typeface = Typeface.DEFAULT_BOLD
                write(c, label, m, y + bh * 0.24f, min(size, size * bw * 0.8f / max(1f, p.measureText(label))), 0xFF5A2438.toInt())
                box(c, x + bw * 0.14f, y + bh * 0.4f, bw * 0.72f, bh * 0.42f, bh * 0.21f, 0xFF2A2A33.toInt())
                for (s in intArrayOf(-1, 1)) {
                    val ox = m + s * bw * 0.2f
                    val oy = y + bh * 0.61f
                    disc(c, ox, oy, bh * (0.185f + s * 0.012f), 0xFF5B4A3A.toInt()) // il nastro avvolto
                    c.save()
                    c.rotate(turn * 57.3f % 360, ox, oy)
                    disc(c, ox, oy, bh * 0.14f, 0xFFF4F4F4.toInt())
                    for (i in 0 until 6) { c.rotate(60f, ox, oy); box(c, ox - 1.5f, oy + bh * 0.06f, 3f, bh * 0.07f, 1f, 0xFF2A2A33.toInt()) }
                    disc(c, ox, oy, bh * 0.045f, 0xFF2A2A33.toInt())
                    c.restore()
                }
                for (i in 0 until 5) box(c, m - 12 + i * 5, y + bh * 0.88f, 3f, bh * 0.07f, 1f, fade(0xFFD8232A.toInt(), 0.15f + 0.85f * band(i * 3, 16) * lev))
            }
            "eighties" -> {
                box(c, 0f, 2f, w, h - 4, 5f, 0xFF06231D.toInt())
                c.save()
                c.clipRect(6f, 2f, w - 6, h - 2)
                val size = min(h * 0.32f, 34f)
                val s = (listOf(name, text).filter { it.isNotBlank() }.distinct().joinToString("   ·   ") + "   ·   ").uppercase()
                p.textSize = size; p.typeface = MONO
                val long = max(1f, p.measureText(s))
                val color = if (lev > 0.1f) a else 0xFF1F7A66.toInt()
                val y = h * 0.42f
                var x = 8 - (turn * 26) % long
                while (x < w) { write(c, s, x, y, size, color, Paint.Align.LEFT, MONO); x += long }
                c.restore()
                val k = (w / 10).toInt().coerceIn(6, 40)
                val step = (w - 16) / k
                for (i in 0 until k) for (q in 0 until 5)
                    box(c, 8 + i * step, h * 0.88f - q * h * 0.075f, step - 2, h * 0.052f, 1f,
                        if (band(i, k) * lev * 5 > q + 0.2f) (if (q > 3) 0xFFFF6B5C.toInt() else a) else 0xFF0F3A31.toInt())
            }
            "neon" -> {
                val side = min(h * 0.86f, w * 0.6f)
                val glow = 0.4f + 0.6f * bass
                p.style = Paint.Style.STROKE
                r.set(m - side / 2, n - side / 2, m + side / 2, n + side / 2)
                for ((width, alpha) in listOf(11f to 0.12f, 7f to 0.22f, 2.5f to 1f)) {
                    p.strokeWidth = width
                    p.color = fade(a, alpha * (0.3f + 0.7f * glow * lev))
                    c.drawRoundRect(r, 16f, 16f, p)
                }
                val count = ((m - side / 2) / 12).toInt().coerceIn(0, 6)
                for (s in intArrayOf(-1, 1)) for (i in 1..count) {
                    val v = band(i * 2, 16) * lev
                    arc(c, m + s * side * 0.36f, n, side * 0.2f + i * 12, if (s > 0) -38f else 142f, 76f, fade(0xFF3DDCFF.toInt(), 0.1f + 0.9f * v), 2.5f)
                }
                logo(c, m, n, side * 0.7f, 10f)
            }
            "scope" -> {
                box(c, 0f, 0f, w, h, 6f, 0xFF08140A.toInt())
                val grid = 0xFF17301A.toInt()
                for (i in 1..3) line(c, 0f, h * i / 4, w, h * i / 4, grid, 1f)
                for (i in 1..8) line(c, w * i / 9, 0f, w * i / 9, h, grid, 1f)
                path.reset()
                for (i in shown.wave.indices) {
                    val u = i / (shown.wave.size - 1f)
                    val y = n + sin(u * PI).toFloat() * h * 0.45f * lev * shown.wave[i]
                    if (i == 0) path.moveTo(0f, y) else path.lineTo(u * w, y)
                }
                p.style = Paint.Style.STROKE; p.strokeJoin = Paint.Join.ROUND
                p.strokeWidth = 6f; p.color = fade(a, 0.2f)
                c.drawPath(path, p)
                p.strokeWidth = 2f; p.color = a
                c.drawPath(path, p)
            }
            "kitt" -> {
                val rows = 9
                val cw = min(30f, w * 0.13f)
                val hh = (h - 6) / rows
                // Cinque colonne: quella in mezzo e' sempre la piu' alta, ai lati calano.
                val loud = (max(shown.left, shown.right) * 0.4f + shown.bands.max() * 0.3f + bass * 0.5f).coerceAtMost(1f)
                for (q in -2..2) {
                    val v = loud * (1f - 0.27f * abs(q)) * lev
                    for (i in 0 until rows) {
                        val far = abs(i - rows / 2) / (rows / 2f + 0.5f)
                        box(c, m - cw / 2 + q * (cw + min(7f, cw * 0.22f)), 3 + i * hh, cw, hh - 3, 1.5f, if (far < v * 1.05f || (i == rows / 2 && lev > 0.1f)) a else 0xFF3A0F0C.toInt())
                    }
                }
            }
            "halo" -> {
                val s = min(w, h)
                val k = if (s > 90) 48 else 24
                val r1 = s * 0.29f
                for (i in 0 until k) {
                    val an = i * 2 * PI.toFloat() / k + turn * 0.15f
                    val v = band(if (i < k / 2) i else k - 1 - i, k / 2) * lev
                    val r2 = r1 + s * (0.015f + 0.165f * v)
                    line(c, m + cos(an) * r1, n + sin(an) * r1, m + cos(an) * r2, n + sin(an) * r2, fade(a, 0.35f + 0.65f * v), max(1.5f, s * 0.018f))
                }
                logo(c, m, n, s * 0.5f * (1 + 0.05f * bass * lev), s)
            }
            "led" -> {
                box(c, 0f, 0f, w, h, 5f, 0xFF0A0D0B.toInt())
                val k = (w / 9).toInt().coerceIn(5, 24)
                val rows = (h / 8).toInt().coerceIn(4, 14)
                val sw = (w - 6) / k
                val sh = (h - 6) / rows
                val rad = min(sw, sh) * 0.38f
                for (i in 0 until k) {
                    val on = band(i, k) * lev * rows
                    for (q in 0 until rows) disc(c, 3 + (i + 0.5f) * sw, h - 3 - (q + 0.5f) * sh, rad, when {
                        on <= q + 0.3f -> 0xFF1B2620.toInt()
                        q >= rows * 0.8f -> 0xFFFF5A4F.toInt()
                        q >= rows * 0.6f -> 0xFFFFD45C.toInt()
                        else -> a
                    })
                }
            }
            "flame" -> {
                val k = (w / 18).toInt().coerceIn(5, 20)
                val step = w / k
                for ((size, color) in FLAME) for (i in 0 until k) {
                    val x = (i + 0.5f) * step
                    val tall = h * size * (0.07f + 0.88f * band(i, k) * lev * (0.86f + 0.14f * sin(t * 9 + i * 2.1f)))
                    val g = step * (0.45f + 0.5f * size)
                    val lean = sin(t * 5 + i * 1.3f) * step * 0.35f * lev
                    p.style = Paint.Style.FILL; p.color = color
                    path.reset()
                    path.moveTo(x - g, h)
                    path.quadTo(x - g * 0.8f, h - tall * 0.5f, x + lean, h - tall)
                    path.quadTo(x + g * 0.8f, h - tall * 0.5f, x + g, h)
                    c.drawPath(path, p)
                }
            }
            "sunset" -> {
                val hor = h * 0.62f
                val rad = min(w * 0.3f, h * 0.42f) * (1 + 0.05f * bass * lev)
                val k = (w / 12).toInt().coerceIn(6, 32)
                val step = w / k
                val sky = 0xFF24104A.toInt()
                inside(c, w, h)
                box(c, 0f, 0f, w, hor, 0f, sky)
                for (i in 0 until k) { val b = 2 + h * 0.4f * band(i, k) * lev; box(c, i * step + 1, hor - b, step - 2, b, 0f, 0xFF4A2B8C.toInt()) }
                c.save()
                c.clipRect(0f, 0f, w, hor)
                path.reset(); path.addCircle(m, hor - rad * 0.15f, rad, Path.Direction.CW)
                c.clipPath(path)
                box(c, m - rad, hor - rad * 1.2f, rad * 2, rad * 1.2f, 0f, 0xFFFFB347.toInt())
                box(c, m - rad, hor - rad * 0.55f, rad * 2, rad, 0f, fade(a, 0.75f)) // sotto e' piu' rosa
                for (i in 0 until 5) box(c, m - rad, hor - rad * (0.68f - i * 0.15f), rad * 2, rad * (0.025f + 0.014f * i), 0f, sky)
                c.restore()
                box(c, 0f, hor, w, h - hor, 0f, 0xFF120626.toInt())
                for (i in -9..9) line(c, m + i * w * 0.06f, hor, m + i * w * 0.24f, h, fade(a, 0.55f), 1f)
                for (i in 0 until 6) {
                    val f = (i + turn * 0.6f) % 6 / 6
                    val y = hor + (h - hor) * f * f
                    line(c, 0f, y, w, y, fade(a, 0.2f + 0.8f * f), 1f)
                }
                line(c, 0f, hor, w, hor, fade(a, 0.6f + 0.4f * bass * lev), 1.6f)
                c.restore()
            }
            "city" -> {
                val sky = 0xFF0A1230.toInt()
                inside(c, w, h)
                box(c, 0f, 0f, w, h, 0f, sky)
                for (i in 0 until 18) disc(c, w * rnd(i), h * 0.6f * rnd(i + 50), 0.8f, fade(Color.WHITE, 0.3f + 0.5f * rnd(i + 90)))
                disc(c, w * 0.84f, h * 0.17f, h * 0.08f, 0xFFF3EBCB.toInt())
                disc(c, w * 0.84f - h * 0.035f, h * 0.155f, h * 0.07f, sky)
                val k = (w / 26).toInt().coerceIn(4, 13)
                val step = w / k
                val ww = (step - 3) / 5
                val gap = max(5f, h * 0.045f)
                for (i in 0 until k) {
                    val v = band(i, k) * lev
                    val tall = h * (0.2f + 0.22f * rnd(i + 7) + 0.42f * v)
                    val x = i * step + 1
                    box(c, x, h - tall, step - 2, tall + 2, 1.5f, if (i % 2 == 1) 0xFF1D2A50.toInt() else 0xFF263663.toInt())
                    var q = 0
                    while ((q + 1.4f) * gap < tall) {
                        for (j in 0..1) box(c, x + ww * (0.9f + j * 2), h - (q + 1) * gap, ww * 1.3f, gap * 0.5f, 0.5f, if (rnd(i * 31 + q * 7 + j) < 0.2f + 0.65f * v) a else 0xFF111A38.toInt())
                        q++
                    }
                }
                c.restore()
            }
            "space" -> {
                inside(c, w, h)
                box(c, 0f, 0f, w, h, 0f, 0xFF04060F.toInt())
                for ((k, much) in GLOW) disc(c, m, n, min(w, h) * k * (1 + 0.5f * bass * lev), fade(a, much * (0.4f + 0.6f * lev)))
                val far = kotlin.math.hypot(w, h) * 0.55f
                for (i in 0 until if (w > 120) 80 else 30) {
                    val an = rnd(i) * 2 * PI.toFloat()
                    val f = (rnd(i + 100) + turn * (0.1f + 0.12f * rnd(i + 200))) % 1f
                    val r1 = far * f * f
                    val r0 = r1 * (0.94f - 0.2f * bass * lev)
                    line(c, m + cos(an) * r0, n + sin(an) * r0, m + cos(an) * r1, n + sin(an) * r1, fade(if (i % 3 != 0) Color.WHITE else a, 0.15f + 0.85f * f), 0.7f + 2 * f * f)
                }
                c.restore()
            }
            "speaker" -> {
                val rad = min(w, h) * 0.47f
                val push = bass * lev
                disc(c, m, n, rad, 0xFF30353D.toInt())
                ring(c, m, n, rad - 1, 0xFF5A616C.toInt(), 2f)
                for (i in 0 until 8) { val an = i * PI.toFloat() / 4 + 0.39f; disc(c, m + cos(an) * rad * 0.91f, n + sin(an) * rad * 0.91f, rad * 0.035f, 0xFF0E1013.toInt()) }
                disc(c, m, n, rad * 0.82f, 0xFF0D0F12.toInt())
                disc(c, m, n, rad * (0.7f + 0.05f * push), 0xFF262B32.toInt())
                for (i in 4..6) ring(c, m, n, rad * i / 10 * (1 + 0.09f * push), 0xFF3A414B.toInt(), 1.2f)
                ring(c, m, n, rad * (0.76f + 0.03f * push), fade(a, 0.2f + 0.8f * push), max(1.5f, rad * 0.03f))
                disc(c, m, n, rad * 0.27f * (1 + 0.22f * push), 0xFF111418.toInt())
                arc(c, m, n, rad * 0.19f * (1 + 0.22f * push), 200f, 70f, 0x59FFFFFF, max(1f, rad * 0.03f))
                val count = ((m - rad - 4) / 12).toInt().coerceIn(0, 6)
                for (i in 1..count) for (from in floatArrayOf(-26f, 154f)) arc(c, m, n, rad + i * 12, from, 52f, fade(a, (0.08f + 0.92f * band(i * 2, 16)) * lev), 2.5f)
            }
            "reel" -> {
                val steel = 0xFFD3D8DE.toInt()
                val dark = 0xFF2C2F35.toInt()
                box(c, 0f, 0f, w, h, 7f, dark)
                box(c, 3f, 3f, w - 6, h - 6, 5f, 0xFF3A3E46.toInt())
                val rad = min(w * 0.225f, h * 0.35f)
                val y = h * 0.42f
                for (s in intArrayOf(-1, 1)) line(c, m + s * (w * 0.25f + rad * 0.55f), y + rad * 0.5f, m + s * w * 0.06f, h * 0.88f, 0xFF8A5A3C.toInt(), 1.5f)
                for (s in intArrayOf(-1, 1)) {
                    val x = m + s * w * 0.25f
                    disc(c, x, y, rad, 0xFF5B626D.toInt())
                    disc(c, x, y, rad * (0.86f - s * 0.05f), 0xFF6B4530.toInt()) // il nastro avvolto
                    c.save()
                    c.rotate(turn * 57.3f % 360, x, y)
                    for (i in 0 until 3) { box(c, x - rad * 0.13f, y - rad * 0.97f, rad * 0.26f, rad * 0.97f, rad * 0.1f, steel); c.rotate(120f, x, y) }
                    disc(c, x, y, rad * 0.32f, steel)
                    disc(c, x, y, rad * 0.1f, dark)
                    c.rotate(60f, x, y)
                    for (i in 0 until 3) { disc(c, x, y - rad * 0.2f, rad * 0.045f, dark); c.rotate(120f, x, y) }
                    c.restore()
                    ring(c, x, y, rad, steel, max(1.2f, rad * 0.05f))
                    val v = (if (s < 0) shown.left else shown.right) * lev * 6
                    for (i in 0 until 6) box(c, m + s * (w * 0.13f + i * w * 0.05f) - w * 0.018f, h * 0.86f, w * 0.036f, h * 0.05f, 1f,
                        if (v <= i + 0.3f) 0xFF22252A.toInt() else if (i > 4) 0xFFFF5A4F.toInt() else a)
                }
                box(c, m - w * 0.07f, h * 0.8f, w * 0.14f, h * 0.13f, 3f, 0xFF17191D.toInt())
            }
            "piano" -> {
                val k = (w / 24).toInt().coerceIn(5, 14)
                val step = w / k
                val top = if (h > 70) h * 0.42f else 0f
                val mean = shown.bands.average().toFloat() * lev
                for (i in 0 until k) {
                    val b = band(i, k) * lev
                    val v = ((b - mean) * 6 - 0.2f).coerceIn(0f, 1f) // premuto se spicca sugli altri
                    if (top > 0) for (q in 0 until 5) box(c, i * step + 3, top - 4 - (q + 1) * top * 0.18f, step - 6, top * 0.13f, 2f, fade(a, if (b * 5 > q + 0.4f) 0.95f - q * 0.13f else 0.07f))
                    box(c, i * step + 0.7f, top, step - 1.4f, h - top - 3 + 2 * v, 3f, 0xFFF3F0E7.toInt())
                    if (v > 0.02f) box(c, i * step + 0.7f, top, step - 1.4f, h - top - 3 + 2 * v, 3f, fade(a, v * 0.85f))
                }
                for (i in 0 until k - 1) if (i % 7 != 2 && i % 7 != 6) box(c, (i + 1) * step - step * 0.29f, top, step * 0.58f, (h - top) * 0.58f, 2f, 0xFF17181C.toInt())
                box(c, 0f, top, w, 2.5f, 0f, 0xFF8C2F39.toInt())
            }
            "lava" -> {
                val wax = 0xFFFF5C8A.toInt()
                val metal = 0xFFC3C8D0.toInt()
                val count = (w / (h * 0.62f)).toInt().coerceIn(1, 3)
                for (q in 0 until count) {
                    val x = w * (q + 0.5f) / count
                    val bw = min(h * 0.34f, w / count * 0.7f)
                    val y0 = h * 0.12f
                    val gh = h * 0.68f
                    val s0 = turn * (0.5f + 0.13f * q) + q * 2
                    for (g in 4..6) disc(c, x, y0 + gh / 2, min(h * 0.42f, w / count / 2) * g / 6, fade(a, (0.02f + 0.05f * bass) * lev))
                    c.save()
                    r.set(x - bw / 2, y0, x + bw / 2, y0 + gh)
                    path.reset(); path.addRoundRect(r, bw * 0.4f, bw * 0.4f, Path.Direction.CW)
                    c.clipPath(path)
                    box(c, x - bw / 2, y0, bw, gh, 0f, 0xFF3A1A66.toInt())
                    disc(c, x, y0 + gh + bw * 0.12f, bw * 0.55f, wax)
                    disc(c, x, y0 - bw * 0.3f, bw * 0.45f, wax)
                    for (i in 0 until 6) disc(c, x + sin(s0 * 0.7f + i * 2.4f) * bw * 0.22f, y0 + gh * (0.5f + 0.44f * sin(s0 * (0.6f + 0.09f * i) + i * 1.9f)),
                        bw * (0.1f + 0.07f * rnd(i + q)) * (1 + 0.6f * band(i * 3, 16) * lev), if (i % 2 == 1) wax else 0xFFFF7D6E.toInt())
                    box(c, x - bw * 0.36f, y0 + gh * 0.08f, bw * 0.09f, gh * 0.8f, bw * 0.045f, 0x2EFFFFFF)
                    c.restore()
                    box(c, x - bw * 0.3f, h * 0.02f, bw * 0.6f, h * 0.12f, 3f, metal)
                    box(c, x - bw * 0.42f, h * 0.78f, bw * 0.84f, h * 0.1f, 3f, metal)
                    box(c, x - bw * 0.58f, h * 0.87f, bw * 1.16f, h * 0.11f, 4f, 0xFF9AA1AC.toInt())
                }
            }
            else -> logo(c, m, n, min(w, h), min(w, h) * 0.2f)
        }
    }

    private companion object {
        val MONO: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        /** Quanto puo' essere alto un disegno rispetto alla larghezza, dove quasi quadrato starebbe male. */
        val TALL = mapOf("eighties" to 0.6f, "scope" to 0.75f, "bars" to 0.8f, "led" to 0.65f, "flame" to 0.75f, "sunset" to 0.68f, "city" to 0.75f, "space" to 0.75f, "reel" to 0.66f, "piano" to 0.62f)
        /** Le fiamme, da fuori a dentro: grandezza e colore. */
        val FLAME = listOf(1f to 0xFFE8431A.toInt(), 0.68f to 0xFFFF9A2B.toInt(), 0.36f to 0xFFFFE98A.toInt())
        /** Il chiarore in fondo allo spazio: raggio e forza. */
        val GLOW = listOf(0.26f to 0.04f, 0.17f to 0.06f, 0.1f to 0.09f, 0.05f to 0.3f)
    }
}
