package dev.openboxauto.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import androidx.annotation.StringRes
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.tr
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Stili della scheda "Musica", scelti nelle impostazioni sul telefono (valgono per l'auto e per
 * la dashboard del telefono), come quelli delle altre schede.
 */
object MediaStyle {
    const val KEY = "media_style"

    /** [id] e' il valore salvato nelle preferenze; nome e descrizione sono tradotti. */
    class Style(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Style("classic", R.string.info_media_classic, R.string.info_media_classic_hint),
        Style("cover", R.string.info_media_cover, R.string.info_media_cover_hint),
        Style("vinyl", R.string.info_media_vinyl, R.string.info_media_vinyl_hint),
        Style("bars", R.string.info_media_bars, R.string.info_media_bars_hint),
        Style("minimal", R.string.info_media_minimal, R.string.info_media_minimal_hint),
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

/** Bitmap disegnata a riempire [dst] tagliando i bordi (come CENTER_CROP), con [paint]. */
private fun drawCrop(c: Canvas, bmp: Bitmap, dst: RectF, paint: Paint, clip: Path? = null) {
    val shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    val scale = max(dst.width() / bmp.width, dst.height() / bmp.height)
    shader.setLocalMatrix(Matrix().apply {
        setScale(scale, scale)
        postTranslate(dst.centerX() - bmp.width * scale / 2, dst.centerY() - bmp.height * scale / 2)
    })
    paint.shader = shader
    if (clip != null) c.drawPath(clip, paint) else c.drawRect(dst, paint)
    paint.shader = null
}

/**
 * Sfondo dello stile "Copertina": la copertina riempie la scheda (angoli arrotondati) con una
 * sfumatura scura verso il basso, dove stanno titolo e comandi. Senza copertina, il fondo
 * delle altre schede.
 */
class CoverDrawable(private val art: Bitmap?, private val radius: Float, private val plain: IntArray) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()

    override fun draw(canvas: Canvas) {
        val b = bounds
        rect.set(b)
        path.reset()
        path.addRoundRect(rect, radius, radius, Path.Direction.CW)
        if (art == null || art.isRecycled) {
            paint.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, plain[0], plain[1], Shader.TileMode.CLAMP)
            canvas.drawPath(path, paint)
            paint.shader = null
            return
        }
        drawCrop(canvas, art, rect, paint, path)
        shade.shader = LinearGradient(0f, rect.top, 0f, rect.bottom,
            intArrayOf(0x40000000, 0x66000000, 0xE0000000.toInt()), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        canvas.drawPath(path, shade)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * Disco in vinile con la copertina come etichetta: gira mentre la musica suona (30 fotogrammi
 * al secondo, solo mentre la scheda si vede), si ferma dov'e' in pausa.
 */
class VinylView(context: Context) : View(context) {

    private val d = resources.displayMetrics.density
    private val clock = IconClock(this)
    private var art: Bitmap? = null
    private var playing = false

    private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF111317.toInt() }
    private val groove = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x1FFFFFFF }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val plainLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF5EE0A0.toInt() }
    private val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0B0E12.toInt() }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()
    private val path = Path()

    fun set(art: Bitmap?, playing: Boolean) {
        if (art !== this.art) { this.art = art; invalidate() }
        if (playing != this.playing) { this.playing = playing; clock.update(playing) }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); clock.update(playing) }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); clock.update(playing) }
    override fun onDetachedFromWindow() { clock.stop(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val r = min(width, height) / 2f - 1 * d
        if (r < 8 * d) return
        val cx = width / 2f
        val cy = height / 2f
        c.drawCircle(cx, cy, r, disc)
        groove.strokeWidth = max(0.6f * d, r * 0.012f)
        var gr = r * 0.95f
        while (gr > r * 0.5f) { c.drawCircle(cx, cy, gr, groove); gr -= r * 0.07f }
        // Etichetta: la copertina, che gira col disco (60 gradi al secondo).
        val lr = r * 0.42f
        c.save()
        c.rotate((clock.t * 60f) % 360f, cx, cy)
        rect.set(cx - lr, cy - lr, cx + lr, cy + lr)
        path.reset()
        path.addCircle(cx, cy, lr, Path.Direction.CW)
        val a = art
        if (a != null && !a.isRecycled) drawCrop(c, a, rect, label, path) else c.drawCircle(cx, cy, lr, plainLabel)
        c.restore()
        c.drawCircle(cx, cy, max(1.5f * d, r * 0.05f), hole)
        // Riflesso fermo: fa vedere che il disco gira.
        rect.set(cx - r * 0.8f, cy - r * 0.8f, cx + r * 0.8f, cy + r * 0.8f)
        shine.strokeWidth = r * 0.12f
        shine.color = 0x14FFFFFF
        c.drawArc(rect, 200f, 50f, false, shine)
        c.drawArc(rect, 20f, 50f, false, shine)
    }
}

/**
 * Equalizzatore finto: barre che saltano mentre la musica suona e si abbassano in pausa.
 * Non e' lo spettro vero (servirebbe il permesso del microfono): si muove a ritmo libero.
 */
class EqualizerView(context: Context) : View(context) {

    private val d = resources.displayMetrics.density
    private val clock = IconClock(this)
    private var playing = false
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    var color = 0xFF5EE0A0.toInt()
        set(v) { if (field != v) { field = v; invalidate() } }

    fun setPlaying(on: Boolean) {
        if (on == playing) return
        playing = on
        clock.update(on)
        invalidate()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); clock.update(playing) }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); clock.update(playing) }
    override fun onDetachedFromWindow() { clock.stop(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val n = 7
        if (width < 10 || height < 10) return
        val gap = max(2f * d, width * 0.04f)
        val bw = (width - gap * (n - 1)) / n
        val t = clock.t
        for (i in 0 until n) {
            // Somma di due onde con frequenze diverse per barra: sembra musica, non un'onda.
            // In pausa: ferme ad altezze diverse, attenuate (si vede che e' un equalizzatore).
            val level = if (!playing) PAUSED[i % PAUSED.size] else
                (0.2f + 0.8f * abs(sin(t * (2.1f + i * 0.37f) + i * 1.3f) * 0.65f + sin(t * (3.7f + i * 0.53f) + i) * 0.35f))
            val h = max(bw * 0.6f, height * level.coerceIn(0f, 1f))
            val x = i * (bw + gap)
            rect.set(x, height - h, x + bw, height.toFloat())
            bar.color = color
            bar.alpha = if (playing) 0xFF else 0x8C
            c.drawRoundRect(rect, bw / 2, bw / 2, bar)
        }
    }

    private companion object {
        val PAUSED = floatArrayOf(0.35f, 0.6f, 0.45f, 0.8f, 0.5f, 0.65f, 0.3f)
    }
}
