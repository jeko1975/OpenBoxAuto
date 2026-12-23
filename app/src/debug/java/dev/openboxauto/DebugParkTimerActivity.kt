package dev.openboxauto

import android.app.Activity
import android.os.Bundle

/**
 * Solo build di debug: scadenza della sosta senza toccare lo schermo. Lo stato va nel registro (logcat OpenBoxAuto).
 *
 * adb shell am start -n dev.openboxauto/.DebugParkTimerActivity --ei minutes 4   (avviso a meta', poi scadenza)
 * --ei extend 2          prolunga di 2 minuti
 * --ei walk 25           come se l'auto fosse a 25 minuti a piedi
 * --ez connect true|false   come se l'auto si collegasse o si scollegasse
 * --ez open true         apre il dialogo, come dalla notifica
 * --ei ringer 0|1|2      suoneria del telefono: silenzioso, vibrazione, normale (rimettere quella di prima)
 * --ez stop true         toglie la sosta
 */
class DebugParkTimerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = LauncherPrefs.prefs(this)
        intent.getIntExtra("minutes", 0).takeIf { it > 0 }?.let { ParkTimer.start(this, System.currentTimeMillis() + it * ParkTimerPlan.MINUTE) }
        intent.getIntExtra("extend", 0).takeIf { it > 0 }?.let { ParkTimer.extend(this, it * ParkTimerPlan.MINUTE) }
        intent.getIntExtra("walk", -1).takeIf { it >= 0 }?.let { w ->
            ParkTimer.load(p)?.let { ParkTimer.save(p, it.copy(walkMin = w, walkAt = System.currentTimeMillis())) }
            ParkTimer.refresh(this)
        }
        if (intent.hasExtra("connect")) ParkTimer.onConnection(this, intent.getBooleanExtra("connect", false))
        if (intent.getBooleanExtra("stop", false)) ParkTimer.stop(this, "prova")
        intent.getIntExtra("ringer", -1).takeIf { it >= 0 }?.let { getSystemService(android.media.AudioManager::class.java).ringerMode = it }
        if (intent.getBooleanExtra("open", false)) startActivity(android.content.Intent(this, ParkTimerActivity::class.java))
        Diag.log("Sosta: ${ParkTimer.get(this)}, esatti ${ParkTimer.exactAllowed(this)}, notifiche ${ParkTimer.notificationsAllowed(this)}")
        finish()
    }
}
