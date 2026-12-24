package dev.openboxauto.car

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import androidx.annotation.StringRes
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.tr
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Stili della scheda "Navigazione" (la prossima manovra di Maps o Waze), scelti nelle
 * impostazioni sul telefono (valgono per l'auto e per la dashboard del telefono), come quelli
 * delle altre schede. Il classico e' la freccia animata coi testi di sempre; gli altri li
 * disegna [NavStyleView].
 */
object NavStyle {
    const val KEY = "navinfo_style"

    /** [id] e' il valore salvato nelle preferenze; nome e descrizione sono tradotti. */
    class Style(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Style("classic", R.string.info_navs_classic, R.string.info_navs_classic_hint),
        Style("banner", R.string.info_navs_banner, R.string.info_navs_banner_hint),
        Style("ring", R.string.info_navs_ring, R.string.info_navs_ring_hint),
        Style("road", R.string.info_navs_road, R.string.info_navs_road_hint),
        Style("hud", R.string.info_navs_hud, R.string.info_navs_hud_hint),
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
 * Prossima manovra disegnata negli stili non classici:
 * - Insegna: una fascia piena del colore della scheda con la freccia bianca e la distanza
 *   grande, l'arrivo in una striscia piu' scura sotto (come l'insegna dei navigatori);
 * - Avvicinamento: la freccia in un anello che si riempie man mano che la svolta si avvicina;
 * - Strada: una strada in prospettiva con la linea di mezzeria che scorre e la freccia in fondo;
 * - Display: la distanza grande e luminosa come un head-up display, con una barra a tacche
 *   che si riempie avvicinandosi alla svolta.
 * L'avvicinamento si misura dalla distanza piu' lunga vista per la stessa via (ricordata fuori
 * dalla vista: il cruscotto si ricostruisce, la manovra no). Senza navigazione la scena e' la
 * stessa ma in attesa ([NavIdle]): l'insegna prova le svolte, l'anello gira attorno al puntatore,
 * la strada curva verso un segnaposto, la luce del display va e torna; con i due testi di [set].
 */
class NavStyleView(context: Context, private val kind: String, private val accent: Int) : View(context) {

    private val d = resources.displayMetrics.density
    private val clock = IconClock(this).apply { fps = IconClock.CALM_FPS }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()
    private val path = Path()

    private var active = false
    private var still = false
    private var distance = ""
    private var street = ""
    private var arrival = ""
    private var arrow: Drawable? = null
    private var near = false
    private var progress = 0f

    /**
     * Manovra in corso ([active]) con distanza, via, arrivo e freccia (gia' colorata), oppure,
     * senza navigazione, [distance] e [street] sono il titolo e la spiegazione da mostrare
     * ([still]: manca il permesso, la scena resta ferma).
     */
    fun set(active: Boolean, distance: String, street: String, arrival: String, arrow: Drawable?, still: Boolean = false) {
        this.active = active
        this.still = still
        this.distance = distance
        this.street = street
        this.arrival = arrival
        this.arrow = arrow
        val m = if (active) NavArrowView.meters(distance) else null
        near = m != null && m <= NavArrowView.NEAR_M
        if (m == null) progress = 0f else {
            if (street != startStreet || m > startM) { startStreet = street; startM = max(m, 50.0) }
            progress = (1 - m / startM).toFloat().coerceIn(0f, 1f)
        }
        sync()
        invalidate()
    }

    private fun sync() {
        clock.fps = if (active) IconClock.TRIP_FPS else IconClock.CALM_FPS
        clock.update(if (active) kind != "banner" else !still)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); sync() }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); sync() }
    override fun onDetachedFromWindow() { clock.stop(); super.onDetachedFromWindow() }

    // ---- aiuti ----

    private fun line(c: Canvas, s: String, x: Float, y: Float, size: Float, maxW: Float, color: Int,
                     face: Typeface = Typeface.DEFAULT, align: Paint.Align = Paint.Align.LEFT, minSize: Float = 10 * d, p: TextPaint = text) {
        if (maxW <= 0 || s.isEmpty()) return
        p.typeface = face; p.textAlign = align; p.color = color; p.textSize = size
        val w = p.measureText(s)
        if (w > maxW && w > 0) p.textSize = max(minSize, size * maxW / w)
        c.drawText(TextUtils.ellipsize(s, p, maxW, TextUtils.TruncateAt.END).toString(), x, y, p)
    }

    private fun drawArrow(c: Canvas, cx: Float, cy: Float, side: Float, alpha: Int = 255) {
        val a = arrow ?: return
        val iw = a.intrinsicWidth.takeIf { it > 0 } ?: 1
        val ih = a.intrinsicHeight.takeIf { it > 0 } ?: 1
        val k = side / max(iw, ih)
        val w = iw * k / 2; val h = ih * k / 2
        a.setBounds((cx - w).toInt(), (cy - h).toInt(), (cx + w).toInt(), (cy + h).toInt())
        a.alpha = alpha
        a.draw(c)
        a.alpha = 255
    }

    private fun dark(c: Int, f: Float) = Color.rgb((Color.red(c) * f).toInt(), (Color.green(c) * f).toInt(), (Color.blue(c) * f).toInt())

    /** Ritmo dell'animazione: 0..1, doppio a manovra vicina. */
    private fun phase(): Float = (clock.t / if (near) 0.8f else 1.6f) % 1f

    override fun onDraw(c: Canvas) {
        if (width < 20 || height < 20) return
        if (!active) {
            when (kind) {
                "banner" -> idleBanner(c)
                "ring" -> idleRing(c)
                "road" -> idleRoad(c)
                else -> idleHud(c)
            }
            return
        }
        when (kind) {
            "banner" -> drawBanner(c)
            "ring" -> drawRing(c)
            "road" -> drawRoad(c)
            else -> drawHud(c)
        }
    }

    // ---- Senza navigazione: le stesse scene, in attesa ----

    /**
     * Titolo (al massimo due righe) e spiegazione (quante ce ne stanno) che vanno a capo da soli,
     * centrati in altezza fra [top] e [bottom]. Si impaginano solo quando cambia qualcosa.
     */
    private fun idleTexts(c: Canvas, tx: Float, w: Float, top: Float, bottom: Float, color: Int = MUTED) {
        val wi = w.toInt()
        val h = bottom - top
        if (wi < 20 * d) return
        val key = "$wi $h $distance $street"
        if (key != idleKey) {
            idleKey = key
            var size = min(22 * d, h * 0.26f)
            titlePaint.textSize = size
            // Finche' la parola piu' lunga non sta nella riga e il titolo in due righe.
            while (size > 11 * d && (distance.split(' ').maxOf { titlePaint.measureText(it) } > w ||
                    layout(distance, titlePaint, wi, 9).lineCount > 2)) { size -= d; titlePaint.textSize = size }
            idleTitle = layout(distance, titlePaint, wi, 2)
            hintPaint.textSize = max(10.5f * d, size * 0.62f)
            val room = h - idleTitle!!.height - 3 * d
            idleHint = layout(street, hintPaint, wi, (room / (hintPaint.textSize * 1.2f)).toInt().coerceIn(1, 4))
        }
        val title = idleTitle ?: return
        val hint = idleHint ?: return
        hintPaint.color = color
        c.save()
        c.translate(tx, top + (h - title.height - hint.height - 3 * d) / 2)
        title.draw(c)
        c.translate(0f, title.height + 3 * d)
        hint.draw(c)
        c.restore()
    }

    private fun layout(s: String, p: TextPaint, w: Int, lines: Int) = StaticLayout.Builder.obtain(s, 0, s.length, p, w)
        .setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build()

    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD }
    private val hintPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var idleKey = ""
    private var idleTitle: StaticLayout? = null
    private var idleHint: StaticLayout? = null

    private fun idleBanner(c: Canvas) {
        val t = clock.t
        val stripH = min(22 * d, height * 0.22f)
        val r = 12 * d
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        path.reset(); path.addRoundRect(rect, r, r, Path.Direction.CW)
        c.save()
        c.clipPath(path)
        c.drawColor(dark(accent, 0.46f))
        // Riflesso che ogni tanto attraversa l'insegna.
        val p = (t % 6f) / 2f
        if (p < 1f) {
            val bw = width * 0.3f
            val sheen = sheen?.takeIf { sheenW == bw } ?: LinearGradient(0f, 0f, bw, 0f,
                intArrayOf(0x00FFFFFF, 0x2EFFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP).also { sheen = it; sheenW = bw }
            c.save()
            c.translate(-bw * 1.5f + (width + bw * 2.5f) * p, 0f)
            c.skew(-0.35f, 0f)
            fill.shader = sheen
            c.drawRect(0f, 0f, bw, height.toFloat() * 1.5f, fill)
            fill.shader = null
            c.restore()
        }
        // Striscia in fondo, dove in viaggio sta l'arrivo: frecce che corrono.
        val top = height - stripH
        fill.color = dark(accent, 0.24f)
        c.drawRect(0f, top, width.toFloat(), height.toFloat(), fill)
        c.restore()
        val step = 13 * d
        val ch = stripH * 0.2f
        stroke.color = Color.WHITE
        stroke.strokeWidth = 2 * d
        val n = ((width - 24 * d) / step).toInt()
        for (i in 0..n) {
            val wave = (i / 9f - t * 0.5f).let { it - kotlin.math.floor(it) }
            stroke.alpha = (28 + 170 * wave * wave * wave).toInt()
            val x = 12 * d + i * step
            c.drawLine(x, top + stripH / 2 - ch, x + ch, top + stripH / 2, stroke)
            c.drawLine(x + ch, top + stripH / 2, x, top + stripH / 2 + ch, stroke)
        }
        // Al posto della freccia le svolte possibili, una per volta.
        val side = min(top * 0.6f, 50 * d)
        val (kind, seen) = NavIdle.turn(t, NavIdle.TURNS)
        stroke.color = Color.WHITE
        stroke.alpha = if (still) 90 else (225 * seen).toInt()
        NavIdle.drawTurn(c, kind, 12 * d + side / 2, top / 2 + (1 - seen) * 5 * d, side, path, stroke)
        stroke.alpha = 255
        val tx = 24 * d + side
        idleTexts(c, tx, width - tx - 10 * d, 0f, top, 0xDDFFFFFF.toInt())
    }

    private fun idleRing(c: Canvas) {
        val t = clock.t
        val size = min(height * 0.92f, 84 * d)
        val cx = size / 2 + 2 * d
        val cy = height / 2f
        val sw = max(4 * d, size * 0.07f)
        val rr = size / 2 - sw / 2
        rect.set(cx - rr, cy - rr, cx + rr, cy + rr)
        stroke.strokeWidth = sw
        stroke.color = 0x26FFFFFF
        c.drawArc(rect, 0f, 360f, false, stroke)
        // Onda che parte dal puntatore, e una scia che gira nell'anello.
        if (!still) {
            val p = (t / 3f) % 1f
            fill.color = ((46 * (1 - p)).toInt() shl 24) or (accent and 0xFFFFFF)
            c.drawCircle(cx, cy, rr * (0.3f + 0.6f * p), fill)
            stroke.strokeCap = Paint.Cap.BUTT
            val head = t * 100f % 360f
            for (i in 0 until TAIL) {
                stroke.color = accent
                stroke.alpha = 255 * (i + 1) * (i + 1) / (TAIL * TAIL)
                c.drawArc(rect, head - 130f + i * 130f / TAIL, 130f / TAIL + 0.8f, false, stroke)
            }
            stroke.strokeCap = Paint.Cap.ROUND
            stroke.alpha = 255
        }
        c.save()
        c.rotate(if (still) 0f else NavIdle.heading(t), cx, cy)
        NavIdle.pointer(path, cx, cy, size * 0.42f)
        fill.color = if (still) 0x66FFFFFF else Color.WHITE
        c.drawPath(path, fill)
        c.restore()
        val tx = size + 14 * d
        idleTexts(c, tx, width - tx, 0f, height.toFloat())
    }

    private fun idleRoad(c: Canvas) {
        val t = clock.t
        val roadW = min(width * 0.42f, height * 1.4f)
        val bottom = height.toFloat()
        val horizon = height * 0.36f
        val near0 = roadW * 0.5f
        val far0 = roadW * 0.05f
        val bend = NavIdle.bend(t) * roadW * 0.3f
        // Centro e mezza larghezza della strada: [a] va da 0 (orizzonte) a 1 (in basso).
        fun mid(a: Float) = roadW / 2 + bend * (1 - a) * (1 - a)
        fun half(a: Float) = far0 + (near0 - far0) * a
        fun y(a: Float) = horizon + (bottom - horizon) * a
        path.reset()
        for (i in 0..SLICES) { val a = i / SLICES.toFloat(); if (i == 0) path.moveTo(mid(a) - half(a), y(a)) else path.lineTo(mid(a) - half(a), y(a)) }
        for (i in SLICES downTo 0) { val a = i / SLICES.toFloat(); path.lineTo(mid(a) + half(a), y(a)) }
        path.close()
        fill.shader = asphalt?.takeIf { asphaltH == height } ?: LinearGradient(0f, horizon, 0f, bottom, 0xFF22282F.toInt(), 0xFF3A424C.toInt(),
            Shader.TileMode.CLAMP).also { asphalt = it; asphaltH = height }
        c.drawPath(path, fill)
        fill.shader = null
        stroke.color = accent
        stroke.strokeWidth = 2 * d
        for (side in intArrayOf(-1, 1)) for (i in 0 until SLICES) {
            val a = i / SLICES.toFloat(); val b = (i + 1) / SLICES.toFloat()
            c.drawLine(mid(a) + side * half(a), y(a), mid(b) + side * half(b), y(b), stroke)
        }
        // Mezzeria che scorre piano, e segue la curva.
        val shift = (t * 0.45f) % 1f
        fill.color = 0xDDFFFFFF.toInt()
        for (i in 0 until 6) {
            val a = (i + shift) / 6f
            val b = a + 0.08f
            if (b > 1f) continue
            val aa = a * a; val bb = b * b
            val wa = 0.6f * d + 2.4f * d * a
            val wb = 0.6f * d + 2.4f * d * b
            path.reset()
            path.moveTo(mid(aa) - wa, y(aa)); path.lineTo(mid(aa) + wa, y(aa)); path.lineTo(mid(bb) + wb, y(bb)); path.lineTo(mid(bb) - wb, y(bb)); path.close()
            c.drawPath(path, fill)
        }
        // In fondo, il posto dove andare: un segnaposto che saltella e la sua onda per terra.
        val hop = if (still) 0f else kotlin.math.abs(sin(t * PI / 1.1)).toFloat()
        val size = min(horizon * 0.86f, 34 * d)
        val p = (t / 1.1f) % 1f
        stroke.strokeWidth = 1.5f * d
        stroke.color = accent
        stroke.alpha = if (still) 0 else (190 * (1 - p)).toInt()
        val rx = size * (0.15f + 0.4f * p)
        rect.set(mid(0f) - rx, horizon - rx * 0.35f, mid(0f) + rx, horizon + rx * 0.35f)
        c.drawOval(rect, stroke)
        stroke.alpha = 255
        NavIdle.drawPin(c, mid(0f), horizon - hop * horizon * 0.12f, size, if (still) MUTED else accent, path, fill)
        val tx = roadW + 12 * d
        idleTexts(c, tx, width - tx, 0f, height.toFloat())
    }

    private fun idleHud(c: Canvas) {
        val t = clock.t
        val barH = min(8 * d, height * 0.09f)
        val bottom = height - barH - 6 * d
        val side = min(height * 0.44f, 40 * d)
        val cx = side / 2 + 2 * d
        val cy = bottom / 2
        // Puntatore luminoso che respira, come i numeri del display in viaggio.
        val glow = if (still) 0 else (120 + 80 * sin(t * 2 * PI / 2.8)).toInt()
        c.save()
        c.rotate(if (still) 0f else NavIdle.heading(t) * 0.6f, cx, cy)
        NavIdle.pointer(path, cx, cy, side * 0.86f)
        glowPaint.color = (glow shl 24) or (accent and 0xFFFFFF)
        c.drawPath(path, glowPaint)
        fill.color = if (still) 0x66FFFFFF else Color.WHITE
        c.drawPath(path, fill)
        c.restore()
        val tx = side + 14 * d
        idleTexts(c, tx, width - tx, 0f, bottom)
        // Tacche: una luce va e torna finche' non c'e' una svolta da contare.
        val n = 12
        val gap = 3 * d
        val segW = (width - gap * (n - 1)) / n
        for (i in 0 until n) {
            val x = i * (segW + gap)
            rect.set(x, height - barH, x + segW, height.toFloat())
            fill.color = 0x22FFFFFF
            c.drawRoundRect(rect, barH / 2, barH / 2, fill)
            val on = if (still) 0f else NavIdle.scan(t, i, n)
            if (on > 0) {
                fill.color = ((235 * on).toInt() shl 24) or (accent and 0xFFFFFF)
                c.drawRoundRect(rect, barH / 2, barH / 2, fill)
            }
        }
    }

    private var sheen: LinearGradient? = null
    private var sheenW = 0f
    private var asphalt: LinearGradient? = null
    private var asphaltH = 0

    // ---- Insegna ----

    private fun drawBanner(c: Canvas) {
        val stripH = if (arrival.isNotEmpty()) min(22 * d, height * 0.26f) else 0f
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        val r = 12 * d
        fill.color = dark(accent, 0.62f)
        c.drawRoundRect(rect, r, r, fill)
        if (stripH > 0) {
            // Striscia dell'arrivo: piu' scura, in fondo all'insegna.
            c.save()
            c.clipRect(0f, height - stripH, width.toFloat(), height.toFloat())
            fill.color = dark(accent, 0.32f)
            c.drawRoundRect(rect, r, r, fill)
            c.restore()
            line(c, arrival, 12 * d, height - stripH * 0.3f, stripH * 0.56f, width - 24 * d, 0xDDFFFFFF.toInt())
        }
        val top = height - stripH
        val side = min(top * 0.66f, 56 * d)
        drawArrow(c, 10 * d + side / 2, top / 2, side)
        val tx = 22 * d + side
        val w = width - tx - 10 * d
        val big = min(28 * d, top * 0.4f)
        line(c, distance, tx, top / 2 + big * 0.05f, big, w, Color.WHITE, Typeface.DEFAULT_BOLD, minSize = 14 * d)
        line(c, street, tx, top / 2 + big * 0.95f, big * 0.55f, w, 0xEEFFFFFF.toInt(), minSize = 10 * d)
    }

    // ---- Avvicinamento ----

    private fun drawRing(c: Canvas) {
        val size = min(height * 0.92f, 84 * d)
        val cx = size / 2 + 2 * d
        val cy = height / 2f
        val sw = max(4 * d, size * 0.07f)
        val rr = size / 2 - sw / 2
        rect.set(cx - rr, cy - rr, cx + rr, cy + rr)
        stroke.strokeWidth = sw
        stroke.color = 0x26FFFFFF
        c.drawArc(rect, 0f, 360f, false, stroke)
        // Arco dell'avvicinamento; vicino alla svolta pulsa.
        val pulse = if (near) 0.55f + 0.45f * sin(phase() * 2 * PI).toFloat().let { (it + 1) / 2 } else 1f
        stroke.color = accent
        stroke.alpha = (255 * pulse).toInt()
        c.drawArc(rect, -90f, 360f * max(progress, 0.02f), false, stroke)
        stroke.alpha = 255
        drawArrow(c, cx, cy, size * 0.48f)
        val tx = size + 14 * d
        val w = width - tx
        val big = min(26 * d, height * 0.32f)
        line(c, distance, tx, height / 2f - big * 0.25f, big, w, Color.WHITE, Typeface.DEFAULT_BOLD, minSize = 14 * d)
        line(c, street, tx, height / 2f + big * 0.6f, big * 0.56f, w, Color.WHITE)
        line(c, arrival, tx, height / 2f + big * 1.35f, big * 0.46f, w, MUTED)
    }

    // ---- Strada ----

    private fun drawRoad(c: Canvas) {
        val roadW = min(width * 0.42f, height * 1.4f)
        val bottom = height.toFloat()
        val horizon = height * 0.3f
        val cx = roadW / 2
        val near0 = roadW * 0.5f
        val far0 = roadW * 0.08f
        // Asfalto: trapezio che si stringe verso l'orizzonte.
        path.reset()
        path.moveTo(cx - near0, bottom); path.lineTo(cx - far0, horizon)
        path.lineTo(cx + far0, horizon); path.lineTo(cx + near0, bottom); path.close()
        fill.shader = LinearGradient(0f, horizon, 0f, bottom, 0xFF22282F.toInt(), 0xFF3A424C.toInt(), Shader.TileMode.CLAMP)
        c.drawPath(path, fill)
        fill.shader = null
        // Bordi della strada nel colore della scheda.
        stroke.color = accent
        stroke.strokeWidth = 2 * d
        c.drawLine(cx - near0, bottom, cx - far0, horizon, stroke)
        c.drawLine(cx + near0, bottom, cx + far0, horizon, stroke)
        // Mezzeria: trattini che scendono verso chi guida, piu' grandi da vicino.
        val shift = (clock.t * if (near) 1.4f else 0.8f) % 1f
        fill.color = 0xDDFFFFFF.toInt()
        for (i in 0 until 6) {
            val a = ((i + shift) / 6f)
            val b = a + 0.08f
            if (b > 1f) continue
            val ya = horizon + (bottom - horizon) * a * a
            val yb = horizon + (bottom - horizon) * b * b
            val wa = 0.6f * d + 2.4f * d * a
            val wb = 0.6f * d + 2.4f * d * b
            path.reset()
            path.moveTo(cx - wa, ya); path.lineTo(cx + wa, ya); path.lineTo(cx + wb, yb); path.lineTo(cx - wb, yb); path.close()
            c.drawPath(path, fill)
        }
        // Freccia in fondo alla strada, in un tondo, che si avvicina un po' insieme alla svolta.
        val side = min(roadW * 0.5f, height * 0.42f) * (0.85f + 0.25f * progress)
        fill.color = dark(accent, 0.55f)
        c.drawCircle(cx, horizon, side * 0.62f, fill)
        drawArrow(c, cx, horizon, side * 0.8f)
        val tx = roadW + 12 * d
        val w = width - tx
        val big = min(26 * d, height * 0.32f)
        line(c, distance, tx, height / 2f - big * 0.25f, big, w, Color.WHITE, Typeface.DEFAULT_BOLD, minSize = 14 * d)
        line(c, street, tx, height / 2f + big * 0.6f, big * 0.56f, w, Color.WHITE)
        line(c, arrival, tx, height / 2f + big * 1.35f, big * 0.46f, w, MUTED)
    }

    // ---- Display ----

    private fun drawHud(c: Canvas) {
        val barH = min(8 * d, height * 0.09f)
        val side = min(height * 0.44f, 40 * d)
        val big = min(40 * d, height * 0.46f)
        val baseY = height * 0.5f
        drawArrow(c, side / 2 + 2 * d, baseY - big * 0.32f, side)
        val tx = side + 12 * d
        val w = width - tx
        // Distanza luminosa: alone sfocato del colore della scheda sotto il testo bianco.
        val glowAlpha = if (near) (150 + 90 * sin(phase() * 2 * PI).toFloat()).toInt() else 150
        line(c, distance, tx, baseY, big, w, (glowAlpha.coerceIn(0, 255) shl 24) or (accent and 0xFFFFFF),
            Typeface.create("sans-serif-condensed", Typeface.BOLD), minSize = 16 * d, p = glowPaint)
        line(c, distance, tx, baseY, big, w, Color.WHITE, Typeface.create("sans-serif-condensed", Typeface.BOLD), minSize = 16 * d)
        val sub = listOf(street, arrival).filter { it.isNotEmpty() }.joinToString("  ·  ")
        line(c, sub, tx, baseY + big * 0.5f, big * 0.36f, w, MUTED)
        // Barra a tacche dell'avvicinamento.
        val n = 12
        val gap = 3 * d
        val y = height - barH
        val segW = (width - gap * (n - 1)) / n
        val lit = (progress * n).toInt()
        for (i in 0 until n) {
            val x = i * (segW + gap)
            rect.set(x, y, x + segW, y + barH)
            fill.color = when {
                i < lit -> if (near) 0xFFFFB74D.toInt() else accent
                else -> 0x22FFFFFF
            }
            c.drawRoundRect(rect, barH / 2, barH / 2, fill)
        }
    }

    private val glowPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        maskFilter = BlurMaskFilter(7 * resources.displayMetrics.density, BlurMaskFilter.Blur.NORMAL)
    }

    private companion object {
        const val MUTED = 0xFF9AA3AD.toInt()
        const val TAIL = 14
        const val SLICES = 14
        var startM = 0.0
        var startStreet = ""
    }
}
