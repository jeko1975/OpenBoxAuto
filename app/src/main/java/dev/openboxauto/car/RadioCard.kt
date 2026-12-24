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
 * Scheda «Radio» del cruscotto: la stazione di adesso (o l'ultima), il brano in onda e i comandi; avanti e indietro girano
 * fra i preferiti. Un tocco apre la pagina [CarRadioActivity] ([onOpen]). Finche' non si sceglie una radio non usa la rete.
 */
class RadioCard(private val activity: Activity, val view: LinearLayout, onOpen: () -> Unit) {

    private val density = activity.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val art = StationArt(activity)
    private val name = TextView(activity).apply { RadioUi.line(this, 16f, Color.WHITE, true) }
    private val sub = TextView(activity).apply { RadioUi.line(this, 13f, RadioUi.MUTED) }
    private val play = RadioUi.button(activity, R.drawable.ic_radio_play, R.string.radio_play, true) { Radio.toggle(); update() }
    private val previous = RadioUi.button(activity, R.drawable.ic_radio_previous, R.string.radio_previous) { Radio.step(-1); update() }
    private val next = RadioUi.button(activity, R.drawable.ic_radio_next, R.string.radio_next) { Radio.step(1); update() }
    private val controls = LinearLayout(activity).apply { gravity = Gravity.CENTER }
    private var active = false
    private val changed: () -> Unit = { update() }

    init {
        val texts = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)
            addView(name)
            addView(sub)
        }
        view.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(art, LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(2) })
        for (b in listOf(previous, play, next)) controls.addView(b, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginStart = dp(3); marginEnd = dp(3) })
        view.addView(controls, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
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
        if (!active) return
        val s = Radio.station ?: RadioPrefs.last(activity) ?: RadioPrefs.favorites(activity).firstOrNull()
        art.set(s)
        controls.visibility = if (s == null) View.GONE else View.VISIBLE
        name.text = s?.name ?: activity.getString(R.string.radio_widget)
        sub.maxLines = if (s == null) 3 else 1
        sub.text = if (s == null) activity.getString(R.string.radio_pick) else RadioUi.status(activity)
        RadioUi.playing(play)
    }

    companion object {
        /** Colore della scheda: rosa acceso. */
        const val ACCENT = 0xFFFF7FA8.toInt()
    }
}

/** I pezzi comuni alla scheda e alla pagina. */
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
    fun status(context: Context): String = when (Radio.state) {
        Radio.State.PLAYING -> Radio.song.ifEmpty { context.getString(R.string.radio_on_air) }
        Radio.State.CONNECTING -> context.getString(R.string.radio_connecting)
        Radio.State.PAUSED -> context.getString(R.string.radio_paused)
        Radio.State.FAILED -> context.getString(Radio.problem ?: R.string.radio_not_answering)
        Radio.State.OFF -> ""
    }

    fun button(context: Context, icon: Int, label: Int, strong: Boolean = false, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(icon)
        contentDescription = context.getString(label)
        scaleType = ImageView.ScaleType.CENTER
        val d = resources.displayMetrics.density
        val shape = GradientDrawable().apply { setColor(if (strong) RadioCard.ACCENT else 0xFF2A313C.toInt()); cornerRadius = 21 * d }
        if (strong) setColorFilter(0xFF1A1016.toInt())
        background = RippleDrawable(android.content.res.ColorStateList.valueOf(0x40FFFFFF), shape, null)
        setOnClickListener { onClick() }
    }

    /** "IT" → 🇮🇹; "" se non e' una nazione. */
    fun flag(code: String): String = if (code.length != 2) "" else code.uppercase().map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")

    fun playing(b: ImageView) {
        b.setImageResource(if (Radio.on) R.drawable.ic_radio_pause else R.drawable.ic_radio_play)
        b.contentDescription = b.context.getString(if (Radio.on) R.string.radio_pause else R.string.radio_play)
    }
}

/** Il logo di una radio; se non c'e', le iniziali su un colore suo, sempre lo stesso. */
@SuppressLint("ViewConstructor")
class StationArt(context: Context) : View(context) {
    private var station: Station? = null
    private var logo: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD }
    private val rect = RectF()

    fun set(s: Station?) {
        if (s?.id == station?.id && (logo != null || s == null)) return
        station = s
        logo = s?.let { Radio.art(it) { if (station?.id == it.id) { logo = Radio.art(it) {}; invalidate() } } }
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = w * 0.2f
        rect.set(0f, 0f, w, h)
        val b = logo
        paint.shader = b?.let {
            BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(w / it.width, h / it.height) }) }
        }
        val s = station
        paint.color = if (b != null) Color.WHITE else if (s == null) 0xFF2A313C.toInt()
            else Color.HSVToColor(floatArrayOf(Math.floorMod(s.name.hashCode(), 360).toFloat(), 0.45f, 0.5f))
        c.drawRoundRect(rect, r, r, paint)
        if (b != null) return
        if (s == null) {
            val m = (w * 0.24f).toInt()
            context.getDrawable(R.drawable.ic_radio)?.apply { setBounds(m, m, width - m, height - m); setTint(RadioCard.ACCENT); draw(c) }
            return
        }
        text.textSize = h * 0.36f
        c.drawText(initials(s.name), w / 2, h / 2 - (text.ascent() + text.descent()) / 2, text)
    }

    companion object {
        /** "Radio Deejay" → "D", "Rai Radio 1" → "R1", "RTL 102.5" → "R1". */
        fun initials(name: String): String {
            val words = name.split(' ', '-', '|').filter { w -> w.any { it.isLetterOrDigit() } && !w.equals("radio", true) }
            return words.take(2).map { w -> w.first { it.isLetterOrDigit() } }.joinToString("").uppercase().ifEmpty { "R" }
        }
    }
}
