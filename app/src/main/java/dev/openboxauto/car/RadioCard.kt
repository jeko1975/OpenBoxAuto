package dev.openboxauto.car

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.R
import dev.openboxauto.radio.Radio
import dev.openboxauto.radio.RadioPrefs
import dev.openboxauto.radio.Station

/**
 * Scheda «Radio» del cruscotto, nello stile scelto ([RadioStyle]): la stazione di adesso (o l'ultima), il brano in onda, i
 * comandi e le preferite che ci stanno ([RadioFace]). Un tocco sul resto apre la pagina [CarRadioActivity] ([onOpen]).
 * Finche' non si sceglie una radio non usa la rete.
 */
class RadioCard(private val activity: Activity, val view: LinearLayout, onOpen: () -> Unit) {

    private val density = activity.resources.displayMetrics.density
    private val style = RadioStyle.card(activity)
    private val face = RadioFace(activity, style, step = { Radio.step(it); update() }, toggle = { Radio.toggle(); update() },
        pick = { Radio.play(it, RadioPrefs.favorites(activity)); update() }, back = { Radio.rewind(); update() }, live = { Radio.goLive(); update() })
    private var active = false
    private val changed: () -> Unit = { update() }

    init {
        if (style.id != "classic") view.background = RadioFace.back(activity, style)
        if (style.spreads) { view.clipChildren = false; view.clipToPadding = false }
        view.addView(face.view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        // Quante preferite ci stanno lo dice la misura vera.
        face.view.addOnLayoutChangeListener { v, l, t, r, b, ol, ot, or, ob -> if (r - l != or - ol || b - t != ob - ot) v.post { update() } }
        // Sonda invisibile: sa se la scheda e' davvero sullo schermo (anche la finestra).
        view.addView(object : View(activity) {
            override fun onVisibilityAggregated(isVisible: Boolean) {
                super.onVisibilityAggregated(isVisible)
                watch(isVisible)
            }
            override fun onDetachedFromWindow() {
                super.onDetachedFromWindow()
                watch(false)
            }
        }, LinearLayout.LayoutParams(0, 0))
        view.setOnClickListener { onOpen() }
    }

    private fun watch(on: Boolean) {
        if (on == active) return
        active = on
        if (on) { Radio.addListener(changed); update() } else Radio.removeListener(changed)
    }

    fun update() {
        val w = (face.view.width / density).toInt()
        val h = (face.view.height / density).toInt()
        if (!active || w == 0 || h == 0) return
        val favorites = RadioPrefs.favorites(activity)
        val s = Radio.station ?: RadioPrefs.last(activity) ?: favorites.firstOrNull()
        face.show(w, h, RadioFace.Now(s, s?.name ?: activity.getString(R.string.radio_widget),
            if (s == null) activity.getString(R.string.radio_pick) else RadioUi.status(activity),
            Radio.on, Radio.state == Radio.State.PLAYING, favorites, Radio.canRewind, Radio.lag() > 0))
    }

    companion object {
        /** Colore della scheda: rosa acceso. */
        const val ACCENT = 0xFFFF7FA8.toInt()
    }
}

/** I pezzi comuni alla scheda e alla pagina. Con «card» i colori sono quelli della scheda, sempre scura; se no quelli di [Skin]. */
internal object RadioUi {
    const val MUTED = 0xFF9AA4B1.toInt()

    fun line(t: TextView, size: Float, color: Int, bold: Boolean = false) {
        t.textSize = size
        t.setTextColor(color)
        t.maxLines = 1
        t.ellipsize = TextUtils.TruncateAt.END
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
    }

    /** Il brano in onda, o a che punto e' il collegamento. */
    fun status(context: Context): String = if (dev.openboxauto.radio.RadioResume.waiting) context.getString(R.string.radio_waiting_net) else when (Radio.state) {
        Radio.State.PLAYING -> Radio.text(context)
        Radio.State.CONNECTING -> context.getString(R.string.radio_connecting)
        Radio.State.PAUSED -> context.getString(if (Radio.held) R.string.radio_held else R.string.radio_paused)
        Radio.State.FAILED -> context.getString(Radio.problem ?: R.string.radio_not_answering)
        Radio.State.OFF -> ""
    }

    fun button(context: Context, icon: Int, label: Int, strong: Boolean = false, accent: Int = RadioCard.ACCENT, card: Boolean = false, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(icon)
        contentDescription = context.getString(label)
        scaleType = ImageView.ScaleType.CENTER
        val d = resources.displayMetrics.density
        val shape = GradientDrawable().apply { setColor(if (strong) accent else if (card) 0xFF2A313C.toInt() else Skin.chip); cornerRadius = 21 * d }
        if (card) { if (strong) setColorFilter(0xFF1A1016.toInt()) } else setColorFilter(if (strong) Skin.ink else Skin.text)
        background = RippleDrawable(android.content.res.ColorStateList.valueOf(if (card) 0x40FFFFFF else Skin.ripple), shape, null)
        setOnClickListener { onClick() }
    }

    /** «In diretta»: spento quando ci si e' gia'. */
    fun live(context: Context, text: String, size: Float, onClick: () -> Unit) = TextView(context).apply {
        line(this, size, Color.WHITE, true)
        this.text = text
        contentDescription = context.getString(R.string.radio_live)
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
    }

    fun live(t: TextView, on: Boolean, accent: Int, card: Boolean = false) {
        val shape = GradientDrawable().apply { setColor(if (on) accent else if (card) 0xFF1C222B.toInt() else Skin.panel); cornerRadius = 21 * t.resources.displayMetrics.density }
        t.background = RippleDrawable(android.content.res.ColorStateList.valueOf(0x40FFFFFF), shape, null)
        t.setTextColor(if (card) (if (on) 0xFF1A1016.toInt() else MUTED) else if (on) Skin.ink else Skin.muted)
        t.isEnabled = on
    }

    /** "IT" → 🇮🇹; "" se non e' una nazione. */
    fun flag(code: String): String = if (code.length != 2) "" else code.uppercase().map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")

    fun playing(b: ImageView, on: Boolean = Radio.on) {
        b.setImageResource(if (on) R.drawable.ic_radio_pause else R.drawable.ic_radio_play)
        b.contentDescription = b.context.getString(if (on) R.string.radio_pause else R.string.radio_play)
    }
}

/** Il logo di una radio; se non c'e', le iniziali su un colore suo, sempre lo stesso. [fake]: anteprima, non cerca loghi. */
@SuppressLint("ViewConstructor")
class StationArt(context: Context, private val fake: Boolean = false) : View(context) {
    private var station: Station? = null
    private var logo: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    var round = false
    /** Colore dell'anello attorno (quella che suona), 0 = nessuno. */
    var ring = 0
        set(v) { if (field != v) { field = v; invalidate() } }

    fun set(s: Station?) {
        if (s?.id == station?.id && (logo != null || s == null)) return
        station = s
        logo = if (fake) null else s?.let { Radio.art(it) { if (station?.id == it.id) { logo = Radio.art(it) {}; invalidate() } } }
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val side = minOf(width, height).toFloat()
        val m = if (ring != 0) side * 0.08f else 0f
        rect.set((width - side) / 2 + m, (height - side) / 2 + m, (width + side) / 2 - m, (height + side) / 2 - m)
        paint.style = Paint.Style.FILL
        paint(c, rect, if (round) side else minOf(side * 0.2f, 12 * resources.displayMetrics.density), logo, station, paint)
        if (station == null) {
            val i = (side * 0.24f).toInt()
            context.getDrawable(R.drawable.ic_radio)?.apply { setBounds(i, i, width - i, height - i); setTint(RadioCard.ACCENT); draw(c) }
        }
        if (ring == 0) return
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = side * 0.055f
        paint.color = ring
        if (round) c.drawCircle(width / 2f, height / 2f, side * 0.47f, paint) else c.drawRoundRect(rect, side * 0.2f, side * 0.2f, paint)
    }

    companion object {
        /** Logo o iniziali dentro [rect], con gli angoli tondi di [round]. Lo usa anche [RadioFxView]. */
        fun paint(c: Canvas, rect: RectF, round: Float, logo: Bitmap?, s: Station?, paint: Paint) {
            paint.shader = logo?.let {
                BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(Matrix().apply { setScale(rect.width() / it.width, rect.height() / it.height); postTranslate(rect.left, rect.top) })
                }
            }
            paint.color = if (logo != null) Color.WHITE else if (s == null) 0xFF2A313C.toInt()
                else Color.HSVToColor(floatArrayOf(Math.floorMod(s.name.hashCode(), 360).toFloat(), 0.45f, 0.5f))
            c.drawRoundRect(rect, round, round, paint)
            paint.shader = null
            if (logo != null || s == null) return
            paint.color = Color.WHITE
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textSize = rect.height() * 0.36f
            c.drawText(initials(s.name), rect.centerX(), rect.centerY() - (paint.ascent() + paint.descent()) / 2, paint)
        }

        /** "Radio Deejay" → "D", "Rai Radio 1" → "R1", "RTL 102.5" → "R1". */
        fun initials(name: String): String {
            val words = name.split(' ', '-', '|').filter { w -> w.any { it.isLetterOrDigit() } && !w.equals("radio", true) }
            return words.take(2).map { w -> w.first { it.isLetterOrDigit() } }.joinToString("").uppercase().ifEmpty { "R" }
        }
    }
}
