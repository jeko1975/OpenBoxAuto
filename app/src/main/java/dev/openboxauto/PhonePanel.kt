package dev.openboxauto

import android.content.Context

/**
 * Pannello del telefono spento mentre l'auto usa il telefono: Android resta "acceso" (le app
 * sullo schermo dell'auto continuano a girare), si spegne solo la retroilluminazione/pannello.
 * Si riaccende col tasto di accensione (due pressioni: spegne e riaccende lo schermo), dall'app,
 * o da solo quando la sessione dell'auto finisce.
 */
object PhonePanel {

    private const val PREFS = "openbox"
    private const val KEY_AUTO = "panel_off_in_car"

    @Volatile
    var isOff = false
        private set

    /** Spegnimento automatico all'avvio della sessione dell'auto. */
    fun autoOff(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO, false)

    fun setAutoOff(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO, on).apply()
        Diag.log("Spegnimento automatico del pannello in auto: ${if (on) "si'" else "no"}")
    }

    /** Fuori dal thread principale: e' una chiamata al servizio. */
    fun set(on: Boolean) {
        val service = ShizukuBridge.service
        if (service == null) {
            Diag.log("Servizio Shizuku non pronto: non posso ${if (on) "accendere" else "spegnere"} il pannello")
            return
        }
        Thread {
            val ok = runCatching { service.setPhonePanel(on) }.getOrDefault(false)
            if (ok) isOff = !on
            Diag.log(
                if (!ok) "Pannello del telefono: comando non riuscito"
                else if (on) "Pannello del telefono acceso"
                else "Pannello del telefono spento (tasto di accensione due volte per riaccenderlo)"
            )
        }.start()
    }
}
