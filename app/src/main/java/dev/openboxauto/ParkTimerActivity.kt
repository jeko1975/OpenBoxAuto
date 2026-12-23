package dev.openboxauto

import android.app.Activity
import android.os.Bundle

/** Il dialogo della scadenza sopra quello che c'e' sullo schermo: lo aprono le notifiche ([ParkTimer]). */
class ParkTimerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ParkTimerDialog(this, onClosed = { if (!isChangingConfigurations) finish() }).show()
    }
}
