package dev.openboxauto.car

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.R
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdUi

/**
 * Scheda «OBD» del cruscotto: da 2 a 4 valori grandi letti dall'adattatore ELM327 e lo stato
 * del collegamento; il tocco apre i dettagli (tutti i valori e i codici di errore).
 *
 * Riceve la scheda gia' costruita dal cruscotto (titolo e colori come le altre), come
 * [StatusCard]. Chiede i dati a [Obd] solo mentre e' davvero visibile (finestra in primo piano):
 * con un'app aperta sopra il cruscotto l'adattatore si scollega da solo poco dopo.
 */
class ObdCard(private val activity: Activity, val view: LinearLayout, private val phone: Boolean) {

    private val density = activity.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val status = TextView(activity).apply {
        textSize = 12f
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val grid = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val hint = TextView(activity).apply {
        textSize = 13f
        setTextColor(ObdUi.OFF)
        maxLines = 3
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER
    }
    /** PID mostrati: la griglia si ricostruisce solo se cambiano. */
    private var shownKey = ""
    private val cells = mutableListOf<Pair<dev.openboxauto.obd.ObdPid, TextView>>()
    private val tag = "scheda@${System.identityHashCode(this)}"
    private val update: () -> Unit = { show() }

    init {
        view.addView(status, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(2)
        })
        view.addView(grid, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(4) })
        view.addView(hint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        // Sonda invisibile: sa se la scheda e' davvero sullo schermo (anche la finestra).
        view.addView(object : View(activity) {
            override fun onVisibilityAggregated(isVisible: Boolean) {
                super.onVisibilityAggregated(isVisible)
                setActive(isVisible)
            }
            override fun onDetachedFromWindow() {
                super.onDetachedFromWindow()
                setActive(false) // tolta dal cruscotto (ricostruito)
            }
        }, LinearLayout.LayoutParams(0, 0))
        view.setOnClickListener { ObdUi.showDetails(activity) }
        show()
    }

    private var active = false

    private fun setActive(on: Boolean) {
        if (on == active) return
        active = on
        if (on) { Obd.addListener(update); Obd.acquire(tag); show() }
        else { Obd.removeListener(update); Obd.release(tag) }
    }

    private fun show() {
        val s = Obd.state
        val (text, color) = ObdUi.status(s)
        status.text = "●  $text"
        status.setTextColor(color)
        // Senza adattatore o senza permesso: cosa fare, al posto dei valori.
        val advice = when (s.status) {
            Obd.Status.NOT_SET -> activity.getString(if (phone) R.string.obd_hint_choose_here else R.string.obd_hint_choose_phone)
            Obd.Status.NO_PERMISSION -> activity.getString(R.string.obd_hint_permission)
            else -> null
        }
        if (advice != null) {
            grid.visibility = View.GONE
            hint.visibility = View.VISIBLE
            hint.text = advice
            return
        }
        hint.visibility = View.GONE
        grid.visibility = View.VISIBLE
        val pids = ObdUi.cardValues(activity, s)
        val key = pids.joinToString(",") { it.hex }
        if (key != shownKey) build(pids)
        for ((pid, tv) in cells) {
            val value = ObdUi.valueText(s, pid)
            val unit = pid.unit
            tv.text = SpannableString("$value $unit").apply {
                val from = value.length + 1
                setSpan(RelativeSizeSpan(0.45f), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(ObdUi.OFF), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    /** 2 o 3 valori in una riga, 4 in due righe da due. */
    private fun build(pids: List<dev.openboxauto.obd.ObdPid>) {
        shownKey = pids.joinToString(",") { it.hex }
        grid.removeAllViews()
        cells.clear()
        val rows = if (pids.size == 4) pids.chunked(2) else listOf(pids)
        for (row in rows) {
            val line = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
            for (pid in row) {
                val value = TextView(activity).apply {
                    setTextColor(Color.WHITE)
                    typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                    maxLines = 1
                    gravity = Gravity.CENTER
                    // Piu' piccolo nelle celle strette invece di troncarsi.
                    setAutoSizeTextTypeUniformWithConfiguration(14, if (rows.size == 1) 38 else 28, 1, TypedValue.COMPLEX_UNIT_SP)
                }
                val label = TextView(activity).apply {
                    text = pid.label
                    setTextColor(ObdUi.OFF)
                    textSize = 11f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                }
                line.addView(LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    addView(value, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
                    addView(label)
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
                cells += pid to value
            }
            grid.addView(line, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }
}
