package dev.openboxauto.car

import android.app.Activity
import android.app.AlertDialog
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.openboxauto.R

/** I menu con le icone: righe raccolte per argomento, ognuno col suo colore. In auto righe piu' alte e scritte piu' grandi. */
internal object MenuUi {
    const val LOOK = RadioCard.ACCENT
    const val TIME = 0xFFB79CFF.toInt()
    const val STATIONS = 0xFF6FB8FF.toInt()
    const val MINE = 0xFFFFC65C.toInt()
    const val APP = 0xFF7FD6B0.toInt()

    class Row(val icon: Int, val title: String, val sub: String? = null, val go: () -> Unit)
    class Part(val color: Int, val title: String?, val rows: List<Row>)

    fun show(a: Activity, title: String, parts: List<Part>) {
        val d = a.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val car = Skin.car(a)
        Skin.look(a)
        val ripple = TypedValue().also { a.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, dp(6)) }
        val dialog = Skin.dialog(a).setTitle(title).setView(ScrollView(a).apply { addView(box); scrollIndicators = android.view.View.SCROLL_INDICATOR_TOP or android.view.View.SCROLL_INDICATOR_BOTTOM }).setNegativeButton(R.string.radio_close, null).create()
        for (p in parts) {
            if (p.title != null) box.addView(TextView(a).apply {
                RadioUi.line(this, if (car) 16f else 13f, Skin.tone(p.color), true)
                text = p.title
                setPadding(dp(22), dp(14), dp(22), dp(4))
                if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
            })
            for (r in p.rows) box.addView(LinearLayout(a).apply {
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(if (car) 72 else 56)
                setPadding(dp(22), dp(7), dp(22), dp(7))
                setBackgroundResource(ripple)
                addView(ImageView(a).apply {
                    setImageResource(r.icon)
                    setColorFilter(Skin.tone(p.color))
                    scaleType = ImageView.ScaleType.CENTER
                    background = GradientDrawable().apply { setColor(p.color and 0xFFFFFF or 0x2E000000); cornerRadius = 12 * d }
                }, LinearLayout.LayoutParams(dp(40), dp(40)))
                addView(LinearLayout(a).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(a).apply { RadioUi.line(this, if (car) 20f else 16f, Skin.text); maxLines = 2; text = r.title })
                    if (!r.sub.isNullOrEmpty()) addView(TextView(a).apply { RadioUi.line(this, if (car) 16f else 13f, Skin.muted); maxLines = 2; text = r.sub })
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(16) })
                setOnClickListener { dialog.dismiss(); r.go() }
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        dialog.show()
        Skin.place(a, dialog)
    }
}
