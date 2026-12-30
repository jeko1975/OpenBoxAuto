package dev.openboxauto

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/**
 * Pezzi grafici delle schermate sul telefono, negli stessi colori dello schermo dell'auto:
 * schede arrotondate raggruppate per argomento, righe con icona colorata, titolo, spiegazione
 * e a destra una freccia, un interruttore o un valore.
 */
object PhoneUi {

    /** Il sistema disegna sotto le barre (Android 15 e successivi): [content] sta fra le barre, la fotocamera e la tastiera. */
    fun betweenBars(content: android.view.View) = android.widget.FrameLayout(content.context).apply {
        background = content.background?.constantState?.newDrawable()
        addView(content, android.widget.FrameLayout.LayoutParams(-1, -1))
        setOnApplyWindowInsetsListener { v, i ->
            if (android.os.Build.VERSION.SDK_INT >= 30)
                i.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout() or android.view.WindowInsets.Type.ime())
                    .let { v.setPadding(it.left, it.top, it.right, it.bottom) }
            else @Suppress("DEPRECATION") v.setPadding(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom)
            i
        }
    }

    const val BG = 0xFF0B0E12.toInt()
    const val SURFACE = 0xFF161B22.toInt()
    const val SURFACE_2 = 0xFF1E242D.toInt()
    const val TEXT = Color.WHITE
    const val MUTED = 0xFF8C96A3.toInt()
    const val DIVIDER = 0x14FFFFFF
    const val ACCENT = 0xFF4FA3FF.toInt()

    // Colori delle icone, come i titoli delle schede dell'auto.
    const val BLUE = 0xFF4FA3FF.toInt()
    const val GREEN = 0xFF3DDCB0.toInt()
    const val AMBER = 0xFFFFB547.toInt()
    const val CORAL = 0xFFFF6F61.toInt()
    const val LAVENDER = 0xFFB59CFF.toInt()
    const val PINK = 0xFFFF8FC7.toInt()
    const val GREY = 0xFF6F7883.toInt()

    fun dp(context: Context, v: Int) = (v * context.resources.displayMetrics.density).toInt()

    fun rounded(color: Int, radius: Float) = GradientDrawable().apply { setColor(color); cornerRadius = radius }

    /** Scheda di un gruppo: titolo piccolo sopra e un riquadro arrotondato con le righe. */
    fun section(context: Context, title: String?): LinearLayout {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(SURFACE, dp(context, 20).toFloat())
            clipToOutline = true
        }
        return box.also { it.tag = title }
    }

    /** Aggiunge alla pagina [page] il titolo del gruppo e la scheda. */
    fun addSection(page: LinearLayout, card: LinearLayout) {
        val c = page.context
        (card.tag as? String)?.let { title ->
            page.addView(TextView(c).apply {
                text = title.uppercase()
                setTextColor(MUTED)
                textSize = 12f
                letterSpacing = 0.1f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(c, 8), dp(c, 22), 0, dp(c, 8))
            })
        }
        page.addView(card)
    }

    /** Icona bianca su un quadrato arrotondato colorato. */
    fun icon(context: Context, res: Int, color: Int, sizeDp: Int = 38): View = FrameLayout(context).apply {
        background = rounded(color, dp(context, 12).toFloat())
        addView(ImageView(context).apply { setImageResource(res) },
            FrameLayout.LayoutParams(dp(context, sizeDp * 6 / 10), dp(context, sizeDp * 6 / 10), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(context, sizeDp), dp(context, sizeDp))
    }

    class Row(val view: LinearLayout, val title: TextView, val subtitle: TextView)

    /**
     * Riga di una scheda: icona, titolo, spiegazione (facoltativa) e a destra [trailing]
     * (null = freccia se c'e' [onClick]). Le righe dopo la prima hanno una linea sopra.
     */
    fun row(
        card: LinearLayout,
        iconRes: Int,
        color: Int,
        title: String,
        subtitle: String? = null,
        trailing: View? = null,
        onClick: (() -> Unit)? = null,
    ): Row {
        val c = card.context
        if (card.childCount > 0) card.addView(View(c).apply { setBackgroundColor(DIVIDER) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply { marginStart = dp(c, 68) })
        val titleView = TextView(c).apply {
            text = title
            setTextColor(TEXT)
            textSize = 16f
        }
        val sub = TextView(c).apply {
            text = subtitle
            setTextColor(MUTED)
            textSize = 13f
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            visibility = if (subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
        val line = LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12))
            minimumHeight = dp(c, 64)
            addView(icon(c, iconRes, color))
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(c, 14), 0, dp(c, 8), 0)
                addView(titleView)
                addView(sub)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val end = trailing ?: if (onClick != null) ImageView(c).apply {
                setImageResource(R.drawable.ic_chevron)
                imageTintList = ColorStateList.valueOf(MUTED)
            } else null
            end?.let {
                if (it is ImageView) addView(it, LinearLayout.LayoutParams(dp(c, 22), dp(c, 22)))
                else addView(it)
            }
            if (onClick != null) {
                isClickable = true
                background = RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, null)
                setOnClickListener { onClick() }
            }
        }
        card.addView(line)
        return Row(line, titleView, sub)
    }

    /** Riga con interruttore: tutta la riga lo cambia. */
    fun switchRow(
        card: LinearLayout, iconRes: Int, color: Int, title: String, subtitle: String?,
        checked: Boolean, subtitleOn: String? = null, lines: Int = 3, onChange: (Boolean) -> Unit,
    ): Switch {
        // Con [subtitleOn] la spiegazione segue l'interruttore: [subtitle] spento, [subtitleOn] acceso.
        fun sub(on: Boolean) = if (subtitleOn != null && on) subtitleOn else subtitle
        lateinit var r: Row
        val sw = Switch(card.context).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, on ->
                if (subtitleOn != null) r.subtitle.text = sub(on)
                onChange(on)
            }
        }
        r = row(card, iconRes, color, title, sub(checked), sw) { sw.toggle() }
        r.subtitle.maxLines = lines
        return sw
    }

    /** Pulsante arrotondato: pieno (azzurro) o tenue. */
    fun button(context: Context, text: String, primary: Boolean = true, onClick: () -> Unit): TextView =
        TextView(context).apply {
            this.text = text
            setTextColor(if (primary) 0xFF0B0E12.toInt() else TEXT)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12))
            background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF),
                rounded(if (primary) ACCENT else SURFACE_2, dp(context, 22).toFloat()), null)
            setOnClickListener { onClick() }
        }

    /** Pulsantino tondo (frecce dell'ordine). */
    fun roundButton(context: Context, text: String, enabled: Boolean, onClick: () -> Unit): TextView =
        TextView(context).apply {
            this.text = text
            setTextColor(if (enabled) TEXT else 0x40FFFFFF)
            textSize = 16f
            gravity = Gravity.CENTER
            background = rounded(SURFACE_2, dp(context, 18).toFloat())
            isEnabled = enabled
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(context, 36), dp(context, 36)).apply { marginStart = dp(context, 6) }
        }

    /** Pastiglia di stato: puntino colorato e testo. */
    fun pill(context: Context, text: String, ok: Boolean): TextView = TextView(context).apply {
        this.text = "●  $text"
        setTextColor(if (ok) 0xFF7DF0C8.toInt() else 0xFFFFC27A.toInt())
        textSize = 13f
        maxLines = 1
        setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6))
        background = rounded(0x26FFFFFF, dp(context, 14).toFloat())
    }

    fun setPill(pill: TextView, text: String, ok: Boolean) {
        pill.text = "●  $text"
        pill.setTextColor(if (ok) 0xFF7DF0C8.toInt() else 0xFFFFC27A.toInt())
    }
}
