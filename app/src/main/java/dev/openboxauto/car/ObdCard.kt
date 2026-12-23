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
 * del collegamento; il tocco apre il cruscotto a tutto schermo: sull'auto [CarObdActivity] nel
 * riquadro, sulla dashboard del telefono [PhoneObdActivity] (anche senza Android Auto).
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
    /** Grandezza massima dei valori: 38 sp in una riga, 28 in due righe. */
    private var maxSp = 38f
    private val tag = "scheda@${System.identityHashCode(this)}"
    private val update: () -> Unit = { show() }
    /** Stili disegnati ([ObdCardStyle]): i valori li disegna questa vista al posto della griglia. */
    private val drawn: ObdValuesView? = ObdCardStyle.get(activity).takeIf { it != "classic" }?.let { ObdValuesView(activity, it) }

    init {
        view.addView(status, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(2)
        })
        view.addView(drawn ?: grid, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(4) })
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
        view.setOnClickListener { open() }
        show()
    }

    private var active = false

    /**
     * Il cruscotto OBD a tutto schermo: sull'auto nel riquadro di questa scheda, sul telefono a
     * schermo intero; senza il servizio dell'auto i dettagli in una finestra.
     */
    private fun open() {
        if (phone) {
            dev.openboxauto.Diag.log("Scheda OBD: cruscotto a tutto schermo sul telefono")
            runCatching { activity.startActivity(android.content.Intent(activity, PhoneObdActivity::class.java)) }
                .onFailure { dev.openboxauto.Diag.error("cruscotto OBD sul telefono", it); ObdUi.showDetails(activity) }
            return
        }
        val service = dev.openboxauto.ServiceBridge.service
        val displayId = activity.display?.displayId
        if (service == null || displayId == null) return ObdUi.showDetails(activity)
        val component = CarObdActivity.component(if (activity is CarDashboardActivity2) 1 else 0)
        dev.openboxauto.Diag.log("Scheda OBD: cruscotto a tutto schermo")
        Thread { runCatching { service.launch(displayId, component) }.onFailure { dev.openboxauto.Diag.error("cruscotto OBD", it) } }.start()
    }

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
            drawn?.visibility = View.GONE
            hint.visibility = View.VISIBLE
            hint.text = advice
            return
        }
        hint.visibility = View.GONE
        val pids = ObdUi.cardValues(activity, s)
        if (drawn != null) {
            drawn.visibility = View.VISIBLE
            drawn.set(pids, s.values)
            return
        }
        grid.visibility = View.VISIBLE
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
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) // poi [fit] la porta alla misura giusta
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
        maxSp = if (rows.size == 1) 38f else 28f
        grid.post { fit() }
    }

    init {
        grid.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) grid.post { fit() }
        }
    }

    /**
     * Una sola grandezza per tutti i valori, la piu' grande che sta in ogni cella col valore
     * piu' lungo possibile: l'adattamento automatico di ogni TextView dava numeri di grandezze
     * diverse nella stessa riga, e cambiava a ogni lettura.
     */
    private fun fit() {
        if (cells.isEmpty()) return
        val dm = activity.resources.displayMetrics
        fun px(spSize: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, spSize, dm)
        val paint = android.text.TextPaint(cells[0].second.paint)
        var best = maxSp
        for ((pid, tv) in cells) {
            val w = tv.width - tv.paddingLeft - tv.paddingRight
            val h = tv.height - tv.paddingTop - tv.paddingBottom
            if (w <= 0 || h <= 0) return
            val sample = when (pid) {
                dev.openboxauto.obd.ObdPid.RPM -> "8888"
                dev.openboxauto.obd.ObdPid.VOLTAGE -> "88,8"
                // Il catalizzatore in marcia passa i 1000 °F.
                dev.openboxauto.obd.ObdPid.CATALYST -> if (dev.openboxauto.Temperature.unit == dev.openboxauto.TempUnit.FAHRENHEIT) "8888" else "888"
                else -> "888"
            }
            var size = best
            while (size > 14f) {
                paint.textSize = px(size)
                val textW = paint.measureText("$sample ") + paint.measureText(pid.unit) * 0.45f
                val fm = paint.fontMetrics
                if (textW <= w && fm.descent - fm.ascent <= h) break
                size -= 1f
            }
            best = size
        }
        for ((_, tv) in cells) if (tv.textSize != px(best)) tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, best)
    }
}
