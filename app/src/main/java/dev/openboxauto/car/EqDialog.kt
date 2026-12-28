package dev.openboxauto.car

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.R
import dev.openboxauto.radio.RadioEq

/** L'equalizzatore della radio: si sente mentre si sposta. */
internal object EqDialog {
    /** [shift]: di quanti pixel spostarla dal centro, per la parte dello schermo che si vede. */
    fun show(a: Activity, shift: Int = 0, onChanged: () -> Unit = {}) {
        val d = a.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val accent = RadioStyle.tuner(a).accent
        val chips = LinkedHashMap<RadioEq.Preset, TextView>()
        fun lit() {
            val now = RadioEq.gains(a)
            for ((p, v) in chips) p.gains.contentEquals(now).let {
                v.background = GradientDrawable().apply { setColor(if (it) accent else 0xFF2A313C.toInt()); cornerRadius = 19 * d }
                v.setTextColor(if (it) 0xFF1A1016.toInt() else Color.WHITE)
            }
            onChanged()
        }
        val view = EqView(a, accent, RadioEq.gains(a)) { RadioEq.set(a, it); lit() }
        val row = LinearLayout(a).apply { setPadding(dp(20), 0, dp(20), 0) }
        for (p in RadioEq.PRESETS) row.addView(TextView(a).apply {
            RadioUi.line(this, 14f, Color.WHITE)
            setText(p.label)
            gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(14), 0)
            setOnClickListener { RadioEq.set(a, p.gains); view.show(p.gains); lit() }
            chips[p] = this
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)).apply { marginEnd = dp(6) })
        lit()
        val high = minOf(240, (a.resources.displayMetrics.heightPixels / d).toInt() - 210).coerceAtLeast(120)
        AlertDialog.Builder(a).setTitle(R.string.radio_eq).setView(LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, 0)
            addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(row) })
            addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(high)).apply { setMargins(dp(12), dp(14), dp(12), 0) })
        }).setPositiveButton(R.string.radio_close, null).show().window?.let { w -> if (shift != 0) w.attributes = w.attributes.apply { x = shift } }
    }
}
