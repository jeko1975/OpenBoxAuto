package dev.openboxauto.car

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import androidx.annotation.StringRes
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.tr
import kotlin.math.max
import kotlin.math.min

/**
 * Stili delle app nella scheda "Preferiti", scelti nelle impostazioni sul telefono (valgono per
 * l'auto e per la dashboard del telefono), come quelli delle altre schede. Lo stile decide come
 * e' fatta ogni app; quante ne stanno e dove le decide la misura ([FavoritesSize]).
 * Il classico e' la cella di sempre; gli altri li disegna [FavoriteCellView].
 */
object FavoritesStyle {
    const val KEY = "favorites_style"

    /** [id] e' il valore salvato nelle preferenze; nome e descrizione sono tradotti. */
    class Style(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Style("classic", R.string.info_fav_classic, R.string.info_fav_classic_hint),
        Style("icons", R.string.info_fav_icons, R.string.info_fav_icons_hint),
        Style("bubbles", R.string.info_fav_bubbles, R.string.info_fav_bubbles_hint),
        Style("tiles", R.string.info_fav_tiles, R.string.info_fav_tiles_hint),
        Style("dock", R.string.info_fav_dock, R.string.info_fav_dock_hint),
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

    private val colors = mutableMapOf<String, Int>()

    /**
     * Colore dell'icona: media dei pixel non trasparenti su una miniatura 12x12, ritenuta per
     * [key] (il componente) finche' il processo vive. Bianco-grigio se l'icona non ha colore.
     */
    fun colorOf(key: String, icon: Drawable?): Int = colors.getOrPut(key) {
        icon ?: return@getOrPut GREY
        runCatching {
            val side = 12
            val bmp = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            val old = icon.copyBounds()
            icon.setBounds(0, 0, side, side)
            icon.draw(Canvas(bmp))
            icon.bounds = old
            var r = 0L; var g = 0L; var b = 0L; var n = 0L
            // Si pesano di piu' i pixel saturi: il bianco dello sfondo delle icone non conta.
            for (y in 0 until side) for (x in 0 until side) {
                val p = bmp.getPixel(x, y)
                if (Color.alpha(p) < 128) continue
                val hsv = FloatArray(3)
                Color.colorToHSV(p, hsv)
                val w = 1 + (hsv[1] * 8).toLong()
                r += Color.red(p) * w; g += Color.green(p) * w; b += Color.blue(p) * w; n += w
            }
            bmp.recycle()
            if (n == 0L) GREY else Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
        }.getOrDefault(GREY)
    }

    const val GREY = 0xFF8A939E.toInt()
}

/**
 * Un'app della scheda Preferiti negli stili non classici: Solo icone (piu' grandi, senza nome),
 * Bolle (icona in un tondo del suo colore), Riquadri (riquadro sfumato nel colore dell'icona,
 * nome sotto) e Dock (icone su una mensola, col riflesso e un puntino sotto le app aperte di
 * recente). Si adatta al posto che le da' la scheda (celle, barre verticali o orizzontali).
 * Al tocco si schiaccia e rimbalza. [icon] null con [plus] = il «＋» per scegliere le app.
 */
@SuppressLint("ViewConstructor")
class FavoriteCellView(
    context: Context,
    private val kind: String,
    private val icon: Drawable?,
    private val label: CharSequence,
    private val color: Int,
    private val muted: Boolean,
    private val plus: Boolean = false,
) : View(context) {

    private val d = resources.displayMetrics.density
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()
    private var press = 1f
    private var anim: ValueAnimator? = null

    init {
        contentDescription = label
        isClickable = true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> squeeze(0.86f, 90)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> squeeze(1f, 320)
        }
        return super.onTouchEvent(event)
    }

    private fun squeeze(to: Float, ms: Long) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(press, to).apply {
            duration = ms
            if (to == 1f) interpolator = OvershootInterpolator(3f)
            addUpdateListener { press = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() { anim?.cancel(); super.onDetachedFromWindow() }

    private fun name(c: Canvas, y: Float, size: Float, maxW: Float, color: Int) {
        text.textSize = size
        text.color = color
        text.typeface = Typeface.DEFAULT
        val s = if (plus) context.getString(R.string.dash_choose) else label.toString()
        c.drawText(TextUtils.ellipsize(s, text, maxW, TextUtils.TruncateAt.END).toString(), width / 2f, y, text)
    }

    private fun drawIcon(c: Canvas, cx: Float, cy: Float, side: Float) {
        if (plus) {
            text.textSize = side * 0.7f
            text.color = Color.WHITE
            text.typeface = Typeface.DEFAULT
            c.drawText("＋", cx, cy + side * 0.25f, text)
            return
        }
        val ic = icon ?: return
        val h = (side / 2).toInt()
        ic.setBounds((cx - h).toInt(), (cy - h).toInt(), (cx + h).toInt(), (cy + h).toInt())
        ic.alpha = if (muted) 190 else 255
        ic.draw(c)
        ic.alpha = 255
    }

    private fun dark(c: Int, f: Float) = Color.rgb((Color.red(c) * f).toInt(), (Color.green(c) * f).toInt(), (Color.blue(c) * f).toInt())

    override fun onDraw(c: Canvas) {
        if (width < 8 || height < 8) return
        c.save()
        c.scale(press, press, width / 2f, height / 2f)
        when (kind) {
            "icons" -> drawIcons(c)
            "bubbles" -> drawBubbles(c)
            "tiles" -> drawTiles(c)
            else -> drawDock(c)
        }
        c.restore()
    }

    // ---- Solo icone ----

    private fun drawIcons(c: Canvas) {
        val side = min(width * 0.86f, height * 0.86f).coerceAtMost(64 * d)
        if (plus) {
            fill.color = 0x1FFFFFFF
            c.drawCircle(width / 2f, height / 2f, side * 0.42f, fill)
        }
        drawIcon(c, width / 2f, height / 2f, side)
    }

    // ---- Bolle ----

    private fun drawBubbles(c: Canvas) {
        val nameSize = min(11 * d, height * 0.16f)
        val showName = height > 52 * d
        val area = height - if (showName) nameSize * 1.6f else 0f
        val r = min(width * 0.44f, area * 0.46f).coerceAtMost(30 * d)
        val cx = width / 2f
        val cy = area / 2f
        fill.color = if (plus) 0x1FFFFFFF else dark(color, 0.45f)
        c.drawCircle(cx, cy, r, fill)
        stroke.strokeWidth = 1.5f * d
        stroke.color = if (plus) 0x40FFFFFF else color
        stroke.alpha = if (muted) 110 else 220
        c.drawCircle(cx, cy, r - stroke.strokeWidth / 2, stroke)
        drawIcon(c, cx, cy, r * 1.15f)
        if (showName) name(c, height - nameSize * 0.45f, nameSize, width - 4 * d, if (muted) MUTED else Color.WHITE)
    }

    // ---- Riquadri ----

    private fun drawTiles(c: Canvas) {
        val pad = 2.5f * d
        rect.set(pad, pad, width - pad, height - pad)
        val top = if (plus) 0xFF2A3038.toInt() else dark(color, if (muted) 0.38f else 0.62f)
        val bottom = if (plus) 0xFF1C2127.toInt() else dark(color, if (muted) 0.2f else 0.32f)
        fill.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, top, bottom, Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, 10 * d, 10 * d, fill)
        fill.shader = null
        val nameSize = min(11 * d, rect.height() * 0.17f)
        val showName = rect.height() > 46 * d
        val area = rect.height() - if (showName) nameSize * 1.7f else 0f
        val side = min(rect.width() * 0.62f, area * 0.66f).coerceAtMost(46 * d)
        drawIcon(c, width / 2f, rect.top + area / 2f + if (showName) 2 * d else 0f, side)
        if (showName) name(c, rect.bottom - nameSize * 0.7f, nameSize, rect.width() - 6 * d, Color.WHITE)
    }

    // ---- Dock ----

    private fun drawDock(c: Canvas) {
        val side = min(width * 0.74f, height * 0.56f).coerceAtMost(48 * d)
        val shelf = height * 0.72f
        val cx = width / 2f
        val cy = shelf - side / 2 - 2 * d
        // Mensola: una fascia chiara che attraversa tutta la cella (le celle vicine la continuano).
        fill.shader = LinearGradient(0f, shelf - side * 0.18f, 0f, shelf + 2 * d, 0x00FFFFFF, 0x2EFFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(0f, shelf - side * 0.18f, width.toFloat(), shelf + 2 * d, fill)
        fill.shader = null
        if (plus) {
            fill.color = 0x1FFFFFFF
            c.drawCircle(cx, cy, side * 0.42f, fill)
        }
        drawIcon(c, cx, cy, side)
        // Riflesso: l'icona capovolta e sfumata sotto la mensola.
        if (!plus && icon != null && height - shelf > 6 * d) {
            c.save()
            c.clipRect(0f, shelf + 2 * d, width.toFloat(), height.toFloat())
            c.scale(1f, -1f, cx, shelf + 2 * d)
            icon.alpha = 50
            val h = (side / 2).toInt()
            icon.setBounds((cx - h).toInt(), (cy - h).toInt(), (cx + h).toInt(), (cy + h).toInt())
            icon.draw(c)
            icon.alpha = 255
            c.restore()
            fill.shader = LinearGradient(0f, shelf, 0f, height.toFloat(), 0x00000000, 0xFF161B22.toInt(), Shader.TileMode.CLAMP)
            c.drawRect(0f, shelf + 2 * d, width.toFloat(), height.toFloat(), fill)
            fill.shader = null
        }
        // Puntino sotto le app recenti, come i dock delle app aperte.
        if (muted) {
            fill.color = 0xCCFFFFFF.toInt()
            c.drawCircle(cx, shelf + 5 * d, 2 * d, fill)
        }
    }

    private companion object {
        const val MUTED = 0xFF9AA3AD.toInt()
    }
}
