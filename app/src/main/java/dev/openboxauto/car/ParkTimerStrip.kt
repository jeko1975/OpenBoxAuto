package dev.openboxauto.car

import android.app.Activity
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.text.TextUtils
import android.view.Gravity
import android.view.TouchDelegate
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.ParkTimer
import dev.openboxauto.ParkTimerDialog
import dev.openboxauto.R
import dev.openboxauto.WidgetCenterActivity

/**
 * Scadenza della sosta nella scheda Parcheggio, uguale in tutti gli stili: senza sosta un pulsante
 * piccolo nella riga del titolo, che non toglie posto al disegno; con una sosta in corso la
 * striscia col conto alla rovescia in fondo. Toccati aprono [ParkTimerDialog].
 */
class ParkTimerStrip(private val a: Activity, private val phone: Boolean) {

    private val stay = ParkTimer.get(a)
    /** C'e' una sosta in corso (se cambia, il cruscotto si ricostruisce). */
    val running: Boolean get() = stay != null
    private var line: TextView? = null
    private var bg: GradientDrawable? = null

    private fun dp(v: Int) = (v * a.resources.displayMetrics.density).toInt()

    /** Aggiunge pulsante o striscia alla scheda [card]; la prima vista della scheda e' il titolo. */
    fun addTo(card: LinearLayout) {
        if (running) addCountdown(card) else addButton(card)
    }

    private fun addButton(card: LinearLayout) {
        val title = card.getChildAt(0) ?: return
        card.removeViewAt(0)
        val button = TextView(a).apply {
            text = a.getString(R.string.parkt_chip)
            setTextColor(WidgetCenterActivity.PARK_COLOR)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            gravity = Gravity.CENTER
            setPadding(dp(9), 0, dp(9), 0)
            background = GradientDrawable().apply { setColor(0x26FFA94D); cornerRadius = dp(11).toFloat() }
            contentDescription = a.getString(R.string.parkt_set)
            setOnClickListener { open() }
        }
        val row = LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(button, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(22)))
        }
        (title as? TextView)?.apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        card.addView(row, 0, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        // Il pulsante e' basso per non stringere la scheda: il tocco vale in tutto l'angolo.
        card.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val r = Rect(0, 0, button.width, button.height)
            if (button.isAttachedToWindow) card.offsetDescendantRectToMyCoords(button, r)
            card.touchDelegate = TouchDelegate(Rect(r.left - dp(16), 0, card.width, maxOf(r.bottom + dp(12), dp(48))), button)
        }
    }

    private fun addCountdown(card: LinearLayout) {
        val shape = GradientDrawable().apply { cornerRadius = dp(10).toFloat() }
        bg = shape
        val t = TextView(a).apply {
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), 0)
            background = shape
            setAutoSizeTextTypeUniformWithConfiguration(10, if (phone) 15 else 17, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            setOnClickListener { open() }
        }
        line = t
        card.addView(t, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(if (phone) 32 else 36)).apply { topMargin = dp(4) })
    }

    private fun open() = ParkTimerDialog(a, car = !phone).show()

    /** Ogni secondo; [here] = posizione che il cruscotto conosce gia', per la stima del ritorno a piedi. */
    fun update(here: Location?) {
        val v = line ?: return
        val s = stay ?: return
        // In auto la distanza e' zero e non dice niente.
        if (phone && here != null) ParkTimer.seen(a, here)
        val now = System.currentTimeMillis()
        val count = ParkTimer.countdown(s, now)
        val text = if (now < s.end) a.getString(R.string.parkt_strip, count, ParkTimer.clock(a, s.end)) else count
        if (v.text.toString() == text) return
        v.text = text
        val color = ParkTimer.color(a, s, now)
        v.setTextColor(color)
        bg?.setColor((color and 0x00FFFFFF) or 0x24000000)
    }
}
