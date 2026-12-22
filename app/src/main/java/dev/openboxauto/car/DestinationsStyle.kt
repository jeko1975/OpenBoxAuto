package dev.openboxauto.car

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import androidx.annotation.StringRes
import dev.openboxauto.Destinations
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.tr
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Stili della scheda "Destinazioni", scelti nelle impostazioni sul telefono (valgono per l'auto
 * e per la dashboard del telefono), come quelli delle altre schede. I pulsanti sono quelli di
 * sempre (li costruisce il cruscotto); gli altri li disegna [DestinationsView].
 */
object DestinationsStyle {
    const val KEY = "destinations_style"

    /** [id] e' il valore salvato nelle preferenze; nome e descrizione sono tradotti. */
    class Style(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Style("buttons", R.string.info_dest_buttons, R.string.info_dest_buttons_hint),
        Style("list", R.string.info_dest_list, R.string.info_dest_list_hint),
        Style("round", R.string.info_dest_round, R.string.info_dest_round_hint),
        Style("signs", R.string.info_dest_signs, R.string.info_dest_signs_hint),
        Style("hero", R.string.info_dest_hero, R.string.info_dest_hero_hint),
    )

    /** Stile salvato; un valore sconosciuto torna ai pulsanti (lo stile di sempre). */
    fun get(context: Context): String {
        val id = LauncherPrefs.prefs(context).getString(KEY, null)
        return if (all.any { it.id == id }) id!! else "buttons"
    }

    fun set(context: Context, id: String) {
        LauncherPrefs.prefs(context).edit().putString(KEY, id).apply()
    }

    fun label(context: Context): String = all.first { it.id == get(context) }.label

    /** Icona della destinazione: casa, lavoro (l'auto, come i pulsanti), stella per l'altra. */
    fun iconOf(id: String) = when (id) {
        "home" -> R.drawable.ic_home
        "work" -> R.drawable.ic_car
        else -> R.drawable.ic_star
    }
}

/**
 * Destinazioni disegnate: Elenco (icona, nome e indirizzo su una riga, freccia a destra), Tondi
 * (grandi pulsanti rotondi col nome sotto), Cartelli (cartelli stradali verdi con la freccia che
 * accenna a muoversi) e In evidenza (la prima grande con l'indirizzo, le altre piccole accanto).
 * Il tocco su una destinazione la schiaccia un attimo e chiama [onPick].
 */
@SuppressLint("ViewConstructor")
class DestinationsView(
    context: Context,
    private val kind: String,
    private val accent: Int,
    private val places: List<Destinations.Place>,
    private val onPick: (Destinations.Place) -> Unit,
) : View(context) {

    private val d = resources.displayMetrics.density
    private val clock = IconClock(this)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val rect = RectF()
    private val path = Path()
    private val icons = mutableMapOf<Int, Drawable>()
    /** Zone toccabili, una per destinazione (si ricalcolano a ogni disegno). */
    private val hits = places.map { RectF() }
    private var pressed = -1
    private var press = 1f
    private var anim: ValueAnimator? = null

    init { isClickable = true }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); clock.update(kind == "signs") }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); clock.update(kind == "signs") }
    override fun onDetachedFromWindow() { anim?.cancel(); clock.stop(); super.onDetachedFromWindow() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = hits.indexOfFirst { it.contains(event.x, event.y) }
                if (pressed >= 0) squeeze(0.9f, 90)
            }
            MotionEvent.ACTION_UP -> {
                val i = pressed
                squeeze(1f, 300)
                if (i >= 0 && hits[i].contains(event.x, event.y)) { playSoundEffect(android.view.SoundEffectConstants.CLICK); onPick(places[i]) }
            }
            MotionEvent.ACTION_CANCEL -> squeeze(1f, 300)
        }
        return true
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

    /** Scala l'elemento [i] se e' quello premuto (attorno al centro della sua zona). */
    private inline fun item(c: Canvas, i: Int, body: () -> Unit) {
        c.save()
        if (i == pressed) c.scale(press, press, hits[i].centerX(), hits[i].centerY())
        body()
        c.restore()
    }

    override fun onDraw(c: Canvas) {
        if (width < 20 || height < 20 || places.isEmpty()) return
        when (kind) {
            "list" -> drawList(c)
            "round" -> drawRound(c)
            "signs" -> drawSigns(c)
            else -> drawHero(c)
        }
    }

    // ---- aiuti ----

    private fun icon(c: Canvas, res: Int, cx: Float, cy: Float, size: Float, color: Int) {
        val dr = icons.getOrPut(res) { context.getDrawable(res)!!.mutate() }
        dr.setTint(color)
        val h = (size / 2).toInt()
        dr.setBounds((cx - h).toInt(), (cy - h).toInt(), (cx + h).toInt(), (cy + h).toInt())
        dr.draw(c)
    }

    private fun line(c: Canvas, s: String, x: Float, y: Float, size: Float, maxW: Float, color: Int,
                     face: Typeface = Typeface.DEFAULT, align: Paint.Align = Paint.Align.LEFT, minSize: Float = 9 * d) {
        if (maxW <= 0) return
        text.typeface = face; text.textAlign = align; text.color = color; text.textSize = size
        val w = text.measureText(s)
        if (w > maxW && w > 0) text.textSize = max(minSize, size * maxW / w)
        c.drawText(TextUtils.ellipsize(s, text, maxW, TextUtils.TruncateAt.END).toString(), x, y, text)
    }

    private fun chevron(c: Canvas, x: Float, cy: Float, h: Float, color: Int) {
        stroke.color = color
        stroke.strokeWidth = max(2f * d, h * 0.16f)
        path.reset()
        path.moveTo(x - h * 0.25f, cy - h / 2)
        path.lineTo(x + h * 0.25f, cy)
        path.lineTo(x - h * 0.25f, cy + h / 2)
        c.drawPath(path, stroke)
    }

    // ---- Elenco ----

    private fun drawList(c: Canvas) {
        val n = places.size
        val rowH = min(height.toFloat() / n, 46 * d)
        val top = (height - rowH * n) / 2
        places.forEachIndexed { i, p ->
            val y = top + i * rowH
            hits[i].set(0f, y, width.toFloat(), y + rowH)
            item(c, i) {
                if (i > 0) { fill.color = 0x14FFFFFF; c.drawRect(0f, y, width.toFloat(), y + 1 * d, fill) }
                val ic = min(rowH * 0.62f, 30 * d)
                fill.color = (accent and 0x00FFFFFF) or 0x2E000000
                c.drawCircle(ic / 2 + 2 * d, y + rowH / 2, ic / 2, fill)
                icon(c, DestinationsStyle.iconOf(p.id), ic / 2 + 2 * d, y + rowH / 2, ic * 0.62f, accent)
                val tx = ic + 12 * d
                val w = width - tx - 20 * d
                val big = min(15 * d, rowH * 0.36f)
                val showAddr = rowH > 30 * d
                line(c, p.label, tx, y + rowH / 2 + (if (showAddr) -big * 0.15f else big * 0.35f), big, w, Color.WHITE, Typeface.DEFAULT_BOLD)
                if (showAddr) line(c, p.address, tx, y + rowH / 2 + big * 0.95f, big * 0.78f, w, MUTED)
                chevron(c, width - 8 * d, y + rowH / 2, min(12 * d, rowH * 0.3f), 0x88FFFFFF.toInt())
            }
        }
    }

    // ---- Tondi ----

    private fun drawRound(c: Canvas) {
        val n = places.size
        val cw = width / n.toFloat()
        val nameSize = min(12 * d, height * 0.17f)
        val r = min(cw * 0.36f, (height - nameSize * 2f) / 2).coerceAtMost(34 * d)
        val cy = (height - nameSize * 1.8f) / 2
        places.forEachIndexed { i, p ->
            val cx = cw * (i + 0.5f)
            hits[i].set(cw * i, 0f, cw * (i + 1), height.toFloat())
            item(c, i) {
                fill.color = accent
                c.drawCircle(cx, cy, r, fill)
                icon(c, DestinationsStyle.iconOf(p.id), cx, cy, r * 1.0f, 0xFF0E1A10.toInt())
                line(c, p.label, cx, cy + r + nameSize * 1.35f, nameSize, cw - 6 * d, Color.WHITE, Typeface.DEFAULT_BOLD, Paint.Align.CENTER)
            }
        }
    }

    // ---- Cartelli stradali ----

    private fun drawSigns(c: Canvas) {
        val n = places.size
        val gap = 6 * d
        // Uno sotto l'altro se l'altezza lo permette (come i cartelli sul palo), altrimenti affiancati.
        val stacked = height / n >= 26 * d && width > height
        val sw = if (stacked) width.toFloat() else (width - gap * (n - 1)) / n
        val sh = if (stacked) min((height - gap * (n - 1)) / n, 40 * d) else min(height.toFloat(), 56 * d)
        val top = if (stacked) (height - (sh * n + gap * (n - 1))) / 2 else (height - sh) / 2
        val nudge = (sin(clock.t * 3f) * 0.5f + 0.5f) * 3 * d
        places.forEachIndexed { i, p ->
            val x = if (stacked) 0f else i * (sw + gap)
            val y = if (stacked) top + i * (sh + gap) else top
            hits[i].set(x, y, x + sw, y + sh)
            item(c, i) {
                rect.set(x, y, x + sw, y + sh)
                fill.color = 0xFF0B7A3B.toInt()
                c.drawRoundRect(rect, 6 * d, 6 * d, fill)
                stroke.color = Color.WHITE
                stroke.strokeWidth = 1.5f * d
                rect.inset(3 * d, 3 * d)
                c.drawRoundRect(rect, 4 * d, 4 * d, stroke)
                val ic = min(sh * 0.5f, 22 * d)
                icon(c, DestinationsStyle.iconOf(p.id), x + 8 * d + ic / 2, y + sh / 2, ic, Color.WHITE)
                // Freccia a destra, che accenna ad andare avanti.
                val ah = min(sh * 0.42f, 16 * d)
                val ax = x + sw - 10 * d - ah * 0.6f + nudge
                stroke.strokeWidth = max(2.5f * d, ah * 0.2f)
                c.drawLine(ax - ah * 0.9f, y + sh / 2, ax + ah * 0.35f, y + sh / 2, stroke)
                path.reset()
                path.moveTo(ax - ah * 0.15f, y + sh / 2 - ah / 2)
                path.lineTo(ax + ah * 0.4f, y + sh / 2)
                path.lineTo(ax - ah * 0.15f, y + sh / 2 + ah / 2)
                c.drawPath(path, stroke)
                val tx = x + 14 * d + ic
                line(c, p.label.uppercase(), tx, y + sh / 2 + min(14 * d, sh * 0.34f) * 0.36f, min(14 * d, sh * 0.34f),
                    sw - (tx - x) - ah * 1.8f - 12 * d, Color.WHITE, Typeface.create("sans-serif-condensed", Typeface.BOLD))
            }
        }
    }

    // ---- In evidenza ----

    private fun drawHero(c: Canvas) {
        val first = places[0]
        val others = places.drop(1)
        val wide = others.isNotEmpty() && width > 220 * d
        val heroW = if (others.isEmpty()) width.toFloat() else if (wide) width * 0.62f else width.toFloat()
        val heroH = if (others.isEmpty() || wide) height.toFloat() else height * 0.62f
        hits[0].set(0f, 0f, heroW, heroH)
        item(c, 0) {
            rect.set(0f, 0f, heroW, heroH)
            fill.color = (accent and 0x00FFFFFF) or 0x2E000000
            c.drawRoundRect(rect, 12 * d, 12 * d, fill)
            val ic = min(heroH * 0.46f, 38 * d)
            icon(c, DestinationsStyle.iconOf(first.id), 10 * d + ic / 2, heroH / 2, ic, accent)
            val tx = 20 * d + ic
            val w = heroW - tx - 8 * d
            val big = min(20 * d, heroH * 0.3f)
            line(c, first.label, tx, heroH / 2 - big * 0.05f, big, w, Color.WHITE, Typeface.DEFAULT_BOLD, minSize = 12 * d)
            line(c, first.address, tx, heroH / 2 + big * 0.85f, big * 0.62f, w, MUTED)
        }
        if (others.isEmpty()) return
        val gap = 6 * d
        others.forEachIndexed { k, p ->
            val i = k + 1
            if (wide) {
                val h = (height - gap * (others.size - 1)) / others.size
                val x = heroW + gap
                val y = k * (h + gap)
                hits[i].set(x, y, width.toFloat(), y + h)
            } else {
                val w = (width - gap * (others.size - 1)) / others.size
                val x = k * (w + gap)
                hits[i].set(x, heroH + gap, x + w, height.toFloat())
            }
            item(c, i) {
                val r = hits[i]
                fill.color = 0x16FFFFFF
                c.drawRoundRect(r, 10 * d, 10 * d, fill)
                val ic = min(r.height() * 0.5f, 18 * d)
                icon(c, DestinationsStyle.iconOf(p.id), r.left + 8 * d + ic / 2, r.centerY(), ic, accent)
                line(c, p.label, r.left + 14 * d + ic, r.centerY() + min(13 * d, r.height() * 0.35f) * 0.36f,
                    min(13 * d, r.height() * 0.35f), r.width() - 20 * d - ic, Color.WHITE, Typeface.DEFAULT_BOLD)
            }
        }
    }

    private companion object {
        const val MUTED = 0xFF9AA3AD.toInt()
    }
}
