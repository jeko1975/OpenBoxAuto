package dev.openboxauto

import android.app.Activity
import android.os.Bundle

/**
 * Solo build di debug: finge un messaggio per l'avviso sullo schermo dell'auto, senza farsi
 * scrivere da nessuno. Passa dagli stessi controlli di un messaggio vero (avvisi accesi, app
 * non esclusa, auto collegata).
 *
 * adb shell am start -n dev.openboxauto/.DebugMessageActivity --es sender "'Mario Rossi'" --es text "'Arrivo tra dieci minuti'"
 * --es pkg com.whatsapp      app del messaggio (di base WhatsApp)
 * --ez enabled true|false    accende o spegne gli avvisi
 * --ez clear_seen true       dimentica le app non note viste mandare messaggi (dopo le prove)
 */
class DebugMessageActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.hasExtra("enabled")) MessageAlerts.setEnabled(this, intent.getBooleanExtra("enabled", true))
        if (intent.getBooleanExtra("clear_seen", false)) {
            LauncherPrefs.prefs(this).edit().remove("msg_alert_seen").apply()
            Diag.log("Avvisi dei messaggi: app viste dimenticate")
        }
        if (intent.hasExtra("sender")) {
            val msg = MessageAlerts.Message(
                pkg = intent.getStringExtra("pkg") ?: "com.whatsapp",
                sender = intent.getStringExtra("sender").orEmpty(),
                text = intent.getStringExtra("text").orEmpty(),
            )
            Diag.log("Messaggio di prova")
            MessageAlerts.postForTest(this, msg)
        }
        finish()
    }
}
