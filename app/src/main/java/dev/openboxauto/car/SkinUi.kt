package dev.openboxauto.car

import android.app.Activity
import android.app.AlertDialog
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.openboxauto.R

/** Tema e colore dei comandi. Vale con OK: la pagina si rifa'. */
internal object SkinUi {
    fun choose(a: Activity, onChanged: () -> Unit) {
        val d = a.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        Skin.look(a)
        var theme = Skin.theme(a)
        var tint = Skin.tint(a)
        val own = RadioStyle.tuner(a).accent
        lateinit var draw: () -> Unit
        val themes = listOf(Skin.DARK to R.string.radio_theme_dark, Skin.LIGHT to R.string.radio_theme_light, Skin.AUTO to R.string.radio_theme_auto).map { (id, label) ->
            id to TextView(a).apply {
                RadioUi.line(this, 15f, Skin.text)
                setText(label)
                gravity = Gravity.CENTER
                setOnClickListener { theme = id; draw() }
            }
        }
        val dots = (listOf<Skin.Tint?>(null) + Skin.TINTS).map { t ->
            t to ImageView(a).apply {
                scaleType = ImageView.ScaleType.CENTER
                setColorFilter(0xFF1A1016.toInt())
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(t?.color ?: own) }
                contentDescription = a.getString(t?.label ?: R.string.radio_color_style)
                setOnClickListener { tint = t; draw() }
            }
        }
        val name = TextView(a).apply { RadioUi.line(this, 13f, Skin.muted) }
        draw = {
            for ((id, v) in themes) {
                v.background = GradientDrawable().apply { setColor(if (id == theme) Skin.accent(a) else Skin.chip); cornerRadius = 21 * d }
                v.setTextColor(if (id == theme) Skin.ink else Skin.text)
                v.isSelected = id == theme
            }
            for ((t, v) in dots) { v.setImageResource(if (t?.id == tint?.id) R.drawable.ic_done else 0); v.isSelected = t?.id == tint?.id }
            name.text = a.getString(R.string.radio_color) + ": " + a.getString(tint?.label ?: R.string.radio_color_style)
        }
        draw()
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(14), dp(22), dp(4))
            for ((_, v) in themes) addView(v, LinearLayout.LayoutParams(MATCH_PARENT, dp(42)).apply { bottomMargin = dp(8) })
            addView(name, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10); bottomMargin = dp(8) })
            for (line in dots.chunked(5)) addView(LinearLayout(a).apply {
                for ((_, v) in line) addView(v, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(10) })
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(10) })
        }
        Skin.dialog(a).setTitle(R.string.radio_look).setView(ScrollView(a).apply { addView(box) })
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> if (theme != Skin.theme(a) || tint?.id != Skin.tint(a)?.id) { Skin.set(a, theme, tint); onChanged() } }.open(a)
    }
}
