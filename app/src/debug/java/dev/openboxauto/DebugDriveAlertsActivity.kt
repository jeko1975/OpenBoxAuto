package dev.openboxauto

import android.app.Activity
import android.os.Bundle
import dev.openboxauto.drive.DriveAlerts
import dev.openboxauto.obd.Obd

/**
 * Solo build di debug: avvisi di viaggio ([DriveAlerts]) senza lo schermo dell'auto. Gli avvisi escono nel
 * registro («Avviso di viaggio: ...») e, se l'auto e' collegata, sulla striscia.
 *
 * adb shell am start -n dev.openboxauto/.DebugDriveAlertsActivity --ez session true --ez moving true
 * --ez session true|false   finge una sessione dell'auto; collega l'adattatore scelto (DebugObdActivity)
 * --ez moving true|false    l'auto finta si muove
 * --ei driven_min 119       come se si guidasse da 119 minuti senza una sosta lunga (dopo session)
 *
 * Telefono caldo: cmd thermalservice override-status 2 (3 = peggio), alla fine cmd thermalservice reset;
 * dumpsys battery set temp 460, alla fine dumpsys battery reset.
 * Temperatura: DebugObdActivity --es source sim --es force "46=2" (dall'auto), oppure --es pids "05,0C,0D"
 * (auto senza il sensore) e DebugWeatherActivity --ei code 71 --ef temp 1 (dal meteo).
 */
class DebugDriveAlertsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.hasExtra("moving")) moving = intent.getBooleanExtra("moving", false)
        if (intent.hasExtra("session")) {
            if (intent.getBooleanExtra("session", false)) {
                DriveAlerts.start(this, movingNow)
                WeatherKeeper.start(this, TAG)
                Obd.acquire(TAG, pids = DriveAlerts.pids(this))
            } else {
                DriveAlerts.stop(movingNow)
                WeatherKeeper.stop(TAG)
                Obd.release(TAG)
            }
        }
        if (intent.hasExtra("driven_min")) DriveAlerts.testDriven(intent.getIntExtra("driven_min", 0))
        Diag.log("Avvisi di viaggio di prova: auto finta ${if (moving) "in movimento" else "ferma"}")
        finish()
    }

    private companion object {
        const val TAG = "prova-avvisi"
        var moving = false
        val movingNow = { moving }
    }
}
