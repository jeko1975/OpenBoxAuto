package dev.openboxauto.smarthome

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import dev.openboxauto.R

/** La pressione di un pulsante, uguale sulla scheda e nella prova dal telefono: conferma, telefono bloccato, attesa. */
object SmartHomeUi {
    /** Colore della scheda: verde menta. */
    const val ACCENT = 0xFF6EE7A8.toInt()

    /** Una conferma dimenticata aperta si chiude da sola: un tocco piu' tardi non deve aprire il cancello. Vale anche per la striscia. */
    const val CONFIRM_MS = 10_000L

    fun press(a: Activity, action: SmartAction, askAlways: Boolean = false) {
        if (askAlways && !action.sensitive) return confirm(a, action)
        when (SmartHome.run(a, action.id)) {
            SmartHome.Start.NEEDS_CONFIRM -> confirm(a, action)
            SmartHome.Start.LOCKED -> toast(a, a.getString(R.string.smart_locked))
            SmartHome.Start.BUSY -> toast(a, a.getString(R.string.smart_busy))
            SmartHome.Start.STARTED, SmartHome.Start.MISSING -> {}
        }
    }

    private fun confirm(a: Activity, action: SmartAction) {
        val main = Handler(Looper.getMainLooper())
        val dialog = AlertDialog.Builder(a)
            .setTitle(action.name)
            .setMessage(R.string.smart_confirm)
            .setPositiveButton(R.string.smart_confirm_yes) { _, _ ->
                // Le regole si ricontrollano: nel frattempo il telefono puo' essersi bloccato.
                when (SmartHome.run(a, action.id, confirmed = true)) {
                    SmartHome.Start.LOCKED -> toast(a, a.getString(R.string.smart_locked))
                    SmartHome.Start.BUSY -> toast(a, a.getString(R.string.smart_busy))
                    else -> {}
                }
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
        val close = Runnable { if (!a.isDestroyed && dialog.isShowing) dialog.dismiss() }
        dialog.setOnDismissListener { main.removeCallbacks(close) }
        main.postDelayed(close, CONFIRM_MS)
    }

    private fun toast(a: Activity, text: String) = Toast.makeText(a, text, Toast.LENGTH_SHORT).show()
}
