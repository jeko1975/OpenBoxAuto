package dev.openboxauto.car

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.location.Location
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.annotation.StringRes
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.Parking
import dev.openboxauto.R
import dev.openboxauto.tr
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Stili della scheda "Parcheggio", scelti nelle impostazioni sul telefono (valgono per l'auto e
 * per la dashboard del telefono), come quelli delle altre schede. Il classico lo costruisce il
 * cruscotto com'era; gli altri li disegna [ParkingView].
 */
object ParkingStyle {
    const val KEY = "parking_style"

    /** [id] e' il valore salvato nelle preferenze; nome e descrizione sono tradotti. */
    class Style(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Style("classic", R.string.info_park_classic, R.string.info_park_classic_hint),
        Style("compass", R.string.info_park_compass, R.string.info_park_compass_hint),
        Style("radar", R.string.info_park_radar, R.string.info_park_radar_hint),
        Style("sign", R.string.info_park_sign, R.string.info_park_sign_hint),
        Style("walk", R.string.info_park_walk, R.string.info_park_walk_hint),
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
 * Parcheggio disegnato negli stili non classici: Bussola (freccia verso l'auto, col nord in alto:
 * la direzione e' quella della mappa, non del telefono), Radar (fascio che gira, l'auto e' un
 * punto alla sua distanza, in scala logaritmica fino a 5 km), Cartello (la P blu dei cartelli
 * stradali) e A piedi (minuti a passo d'uomo, con un puntino che va verso la P). Il cruscotto
 * chiama [set] ogni secondo con la posizione attuale (null se non si sa).
 */
class ParkingView(context: Context, private val kind: String, private val accent: Int) : View(context) {

    private val d = resources.displayMetrics.density
    private val clock = IconClock(this)
    private var spot: Parking.Spot? = null
    private var meters: Float? = null
    private var bearing: Float? = null
    private var shownBearing = 0f
    private var turn: ValueAnimator? = null
    private var address = ""
    private var since = ""

    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()
    private val path = Path()
    private val measure = PathMeasure()
    private val pos = FloatArray(2)

    fun set(spot: Parking.Spot, here: Location?, address: String, since: String) {
        this.spot = spot
        this.address = address
        this.since = since
        meters = here?.let { Parking.distanceFrom(spot, it) }
        val b = here?.let { h ->
            val to = Location("p").apply { latitude = spot.lat; longitude = spot.lng }
            (h.bearingTo(to) + 360f) % 360f
        }
        if (b != null && b != bearing) rotateTo(b)
        bearing = b
        clock.update(animated())
        invalidate()
    }

    /** Il radar gira sempre; A piedi solo se l'auto non e' qui; la bussola si anima solo quando gira. */
    private fun animated() = isAttachedToWindow && when (kind) {
        "radar" -> true
        "walk" -> (meters ?: 0f) >= HERE_M
        else -> false
    }

    /** La freccia gira dalla parte piu' corta verso la direzione nuova. */
    private fun rotateTo(b: Float) {
        if (bearing == null || !isAttachedToWindow || CarScreen.hides(this)) { turn?.cancel(); shownBearing = b; return }
        var delta = (b - shownBearing) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        val from = shownBearing
        turn?.cancel()
        turn = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 700
            interpolator = DecelerateInterpolator()
            addUpdateListener { shownBearing = (from + delta * (it.animatedValue as Float) + 360f) % 360f; invalidate() }
            start()
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); clock.update(animated()) }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); clock.update(animated()) }
    override fun onDetachedFromWindow() { turn?.cancel(); clock.stop(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        if (width < 20 || height < 20 || spot == null) return
        when (kind) {
            "compass" -> drawCompass(c)
            "radar" -> drawRadar(c)
            "sign" -> drawSign(c)
            else -> drawWalk(c)
        }
    }

    // ---- testi ----

    private fun line(c: Canvas, s: String, x: Float, y: Float, size: Float, maxW: Float, color: Int,
                     face: Typeface = Typeface.DEFAULT, align: Paint.Align = Paint.Align.LEFT, minSize: Float = 10 * d) {
        if (maxW <= 0) return
        text.typeface = face; text.textAlign = align; text.color = color; text.textSize = size
        val w = text.measureText(s)
        if (w > maxW && w > 0) text.textSize = max(minSize, size * maxW / w)
        c.drawText(TextUtils.ellipsize(s, text, maxW, TextUtils.TruncateAt.END).toString(), x, y, text)
    }

    private fun distanceLabel(): String {
        val m = meters ?: return "—"
        return if (m < HERE_M) context.getString(R.string.park_here) else Parking.distanceText(m)
    }

    /** Colonna di testo a destra: distanza grande, indirizzo, da quanto. */
    private fun texts(c: Canvas, left: Float, big: String = distanceLabel(), bigColor: Int = Color.WHITE) {
        val w = width - left
        if (w < 30 * d) return
        val bs = min(26 * d, height * 0.3f)
        val ss = min(13 * d, height * 0.16f)
        var y = height / 2f - (bs + ss * 2.4f) / 2 + bs * 0.85f
        line(c, big, left, y, bs, w, bigColor, Typeface.DEFAULT_BOLD, minSize = 14 * d)
        y += ss * 1.5f
        line(c, address, left, y, ss, w, Color.WHITE)
        y += ss * 1.3f
        line(c, since, left, y, ss * 0.9f, w, MUTED)
    }

    // ---- Bussola ----

    private fun drawCompass(c: Canvas) {
        val side = min(height.toFloat(), width * 0.36f)
        val r = side / 2 - 2 * d
        val cx = side / 2
        val cy = height / 2f
        fill.color = 0xFF151A20.toInt()
        c.drawCircle(cx, cy, r, fill)
        stroke.strokeWidth = 1.5f * d
        stroke.color = 0x33FFFFFF
        c.drawCircle(cx, cy, r, stroke)
        // Tacche ogni 30 gradi, nord in evidenza.
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0 - 90)
            val inner = if (i % 3 == 0) r * 0.78f else r * 0.86f
            stroke.color = if (i == 0) accent else 0x55FFFFFF
            stroke.strokeWidth = (if (i % 3 == 0) 2f else 1.2f) * d
            c.drawLine(cx + cos(a).toFloat() * inner, cy + sin(a).toFloat() * inner,
                cx + cos(a).toFloat() * r * 0.94f, cy + sin(a).toFloat() * r * 0.94f, stroke)
        }
        line(c, "N", cx, cy - r * 0.48f, r * 0.26f, r, MUTED, Typeface.DEFAULT_BOLD, Paint.Align.CENTER, 7 * d)
        val m = meters
        if (bearing != null && m != null && m >= HERE_M) {
            c.save()
            c.rotate(shownBearing, cx, cy)
            path.reset()
            path.moveTo(cx, cy - r * 0.72f)
            path.lineTo(cx + r * 0.3f, cy + r * 0.42f)
            path.lineTo(cx, cy + r * 0.22f)
            path.lineTo(cx - r * 0.3f, cy + r * 0.42f)
            path.close()
            fill.color = accent
            c.drawPath(path, fill)
            c.restore()
        } else {
            // Qui (o posizione sconosciuta): la P al centro al posto della freccia.
            line(c, "P", cx, cy + r * 0.24f, r * 0.7f, r * 1.2f, accent, Typeface.DEFAULT_BOLD, Paint.Align.CENTER)
        }
        texts(c, side + 12 * d)
    }

    // ---- Radar ----

    private fun drawRadar(c: Canvas) {
        val side = min(height.toFloat(), width * 0.36f)
        val r = side / 2 - 2 * d
        val cx = side / 2
        val cy = height / 2f
        fill.color = 0xFF0F1A14.toInt()
        c.drawCircle(cx, cy, r, fill)
        stroke.strokeWidth = 1 * d
        stroke.color = 0x3366FF99
        for (k in 1..3) c.drawCircle(cx, cy, r * k / 3f, stroke)
        c.drawLine(cx - r, cy, cx + r, cy, stroke)
        c.drawLine(cx, cy - r, cx, cy + r, stroke)
        // Fascio: un giro ogni 3 secondi, con la scia.
        val sweep = (clock.t * 120f) % 360f
        c.save()
        c.rotate(sweep - 90f, cx, cy)
        fill.shader = SweepGradient(cx, cy, intArrayOf(0x0066FF99, 0x0066FF99, 0x8066FF99.toInt()), floatArrayOf(0f, 0.75f, 1f))
        c.drawCircle(cx, cy, r, fill)
        fill.shader = null
        c.restore()
        fill.color = Color.WHITE
        c.drawCircle(cx, cy, 2.5f * d, fill)
        val m = meters
        val b = bearing
        if (m != null && b != null) {
            // Distanza in scala logaritmica: 10 m al centro, 5 km sul bordo.
            val f = ((ln(max(m, 10f) / 10f)) / ln(500f)).coerceIn(0.08f, 1f)
            val a = Math.toRadians(b - 90.0)
            val bx = cx + cos(a).toFloat() * r * f * 0.92f
            val by = cy + sin(a).toFloat() * r * f * 0.92f
            // Il punto si accende quando il fascio ci passa sopra e poi si spegne.
            val behind = ((sweep - b) % 360f + 360f) % 360f
            val glow = (1f - behind / 360f)
            fill.color = accent
            fill.alpha = (90 + 165 * glow).toInt()
            c.drawCircle(bx, by, (3.5f + 2.5f * glow) * d, fill)
            fill.alpha = 255
        }
        texts(c, side + 12 * d)
    }

    // ---- Cartello ----

    private fun drawSign(c: Canvas) {
        val side = min(height * 0.9f, width * 0.32f)
        val top = (height - side) / 2
        rect.set(0f, top, side, top + side)
        fill.color = 0xFF1E5BC6.toInt()
        c.drawRoundRect(rect, side * 0.14f, side * 0.14f, fill)
        stroke.color = Color.WHITE
        stroke.strokeWidth = max(2f * d, side * 0.035f)
        rect.inset(side * 0.06f, side * 0.06f)
        c.drawRoundRect(rect, side * 0.1f, side * 0.1f, stroke)
        line(c, "P", side / 2, top + side * 0.78f, side * 0.78f, side, Color.WHITE, Typeface.DEFAULT_BOLD, Paint.Align.CENTER)
        texts(c, side + 12 * d)
    }

    // ---- A piedi ----

    private fun drawWalk(c: Canvas) {
        val m = meters
        val pad = 8 * d
        val bs = min(22 * d, height * 0.26f)
        val ss = min(12 * d, height * 0.15f)
        // In alto: minuti a piedi (5 km/h), o "Sei qui".
        val title = when {
            m == null -> "—"
            m < HERE_M -> context.getString(R.string.park_here)
            else -> context.getString(R.string.park_walk_min, max(1, (m / WALK_M_PER_MIN).roundToInt()))
        }
        line(c, title, 0f, bs * 0.9f, bs, width * 0.62f, Color.WHITE, Typeface.DEFAULT_BOLD, minSize = 13 * d)
        line(c, distanceLabel().takeIf { m != null && m >= HERE_M } ?: "", width.toFloat(), bs * 0.9f, bs * 0.7f,
            width * 0.36f, accent, Typeface.DEFAULT_BOLD, Paint.Align.RIGHT)
        // In mezzo: il sentiero da te (pallino) alla P.
        val midTop = bs * 1.3f
        val midBottom = height - ss * 2.6f
        val my = (midTop + midBottom) / 2
        val amp = max(2f * d, (midBottom - midTop) * 0.28f)
        val pSide = min(midBottom - midTop, 26 * d).coerceAtLeast(14 * d)
        val x0 = pad
        val x1 = width - pSide - 6 * d
        path.reset()
        path.moveTo(x0, my)
        path.cubicTo(x0 + (x1 - x0) * 0.33f, my - amp, x0 + (x1 - x0) * 0.66f, my + amp, x1, my)
        stroke.color = 0x55FFFFFF
        stroke.strokeWidth = 2.5f * d
        stroke.pathEffect = DashPathEffect(floatArrayOf(1f, 7 * d), 0f)
        c.drawPath(path, stroke)
        stroke.pathEffect = null
        fill.color = Color.WHITE
        c.drawCircle(x0, my, 4 * d, fill)
        rect.set(x1 + 4 * d, my - pSide / 2, x1 + 4 * d + pSide, my + pSide / 2)
        fill.color = 0xFF1E5BC6.toInt()
        c.drawRoundRect(rect, pSide * 0.2f, pSide * 0.2f, fill)
        line(c, "P", rect.centerX(), rect.centerY() + pSide * 0.3f, pSide * 0.8f, pSide, Color.WHITE, Typeface.DEFAULT_BOLD, Paint.Align.CENTER, 8 * d)
        if (m != null && m >= HERE_M) {
            // Il puntino che cammina: un viaggio ogni 3 secondi.
            measure.setPath(path, false)
            measure.getPosTan(measure.length * ((clock.t / 3f) % 1f), pos, null)
            fill.color = accent
            c.drawCircle(pos[0], pos[1], 4.5f * d, fill)
        }
        // In basso: indirizzo e da quanto.
        line(c, address, 0f, height - ss * 1.35f, ss, width.toFloat(), Color.WHITE)
        line(c, since, 0f, height - ss * 0.1f, ss * 0.9f, width.toFloat(), MUTED)
    }

    private companion object {
        const val MUTED = 0xFF9AA3AD.toInt()
        /** Sotto questa distanza l'auto e' "qui" (come lo stile classico). */
        const val HERE_M = 30f
        /** Passo d'uomo: 5 km/h. */
        const val WALK_M_PER_MIN = 5000f / 60f
    }
}
