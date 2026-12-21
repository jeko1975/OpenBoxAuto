package dev.openboxauto.car

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import dev.openboxauto.R
import dev.openboxauto.ShizukuBridge

/**
 * Schermata d'attesa sull'auto finche' il servizio Shizuku non e' pronto (all'avvio della
 * sessione e dopo un'installazione). Prima c'era una pagina di prova con sei quadrati colorati
 * e una pallina: si vedeva per un attimo a ogni avvio. Ora: lo sfondo scelto, il nome e lo stato,
 * con l'indicazione di cosa fare se Shizuku non e' attivo.
 */
class CarStartView(context: Context) : FrameLayout(context) {

    private val status = TextView(context)
    private val hint = TextView(context)
    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            postDelayed(this, 700)
        }
    }

    init {
        setBackgroundColor(0xFF0B0F14.toInt())
        CarTheme.applyBackground(this)
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        box.addView(ImageView(context).apply { setImageResource(R.drawable.ic_launcher_foreground) },
            LinearLayout.LayoutParams(dp(96), dp(96)))
        box.addView(TextView(context).apply {
            text = "OpenBoxAuto"
            setTextColor(Color.WHITE)
            textSize = 26f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), 0xCC000000.toInt())
        }, wrap())
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, 0)
        }
        row.addView(ProgressBar(context).apply { isIndeterminate = true }, LinearLayout.LayoutParams(dp(22), dp(22)))
        status.apply {
            setTextColor(0xFFDDE3EA.toInt())
            textSize = 16f
            setPadding(dp(10), 0, 0, 0)
            setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), 0xCC000000.toInt())
        }
        row.addView(status)
        box.addView(row, wrap())
        hint.apply {
            setTextColor(0xFFB8C2CC.toInt())
            textSize = 14f
            gravity = Gravity.CENTER
            // Shizuku fermo: perche' succede e cosa fare, con la guida nella notifica del telefono.
            maxWidth = dp(560)
            setPadding(dp(24), dp(8), dp(24), 0)
            setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), 0xCC000000.toInt())
        }
        box.addView(hint, wrap())
        addView(box, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        refresh()
    }

    private fun refresh() {
        status.text = when {
            !ShizukuBridge.isRunning() -> context.getString(R.string.car_start_waiting_shizuku)
            !ShizukuBridge.hasPermission() -> context.getString(R.string.car_start_waiting_permission)
            else -> context.getString(R.string.car_start_starting)
        }
        hint.text = when {
            !ShizukuBridge.isRunning() -> context.getString(R.string.car_start_hint_shizuku)
            !ShizukuBridge.hasPermission() -> context.getString(R.string.car_start_hint_permission)
            else -> ""
        }
    }

    /** Tiene il contenuto fuori dalle barre di pulsanti di Android Auto. */
    fun setVisibleArea(area: Rect, width: Int, height: Int) {
        setPadding(area.left, area.top, (width - area.right).coerceAtLeast(0),
            (height - area.bottom).coerceAtLeast(0))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post(ticker)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    // Larghezza esplicita: con quella predefinita del LinearLayout verticale (MATCH_PARENT dentro un
    // genitore WRAP_CONTENT) il riquadro prendeva la larghezza della sola icona (96 dp) e i testi
    // si stringevano in colonna ("OpenBo", il suggerimento una parola per riga).
    private fun wrap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
