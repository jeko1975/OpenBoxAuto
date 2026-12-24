package dev.openboxauto

import android.app.Activity
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.openboxauto.smarthome.HomeNear
import dev.openboxauto.smarthome.SmartHome
import dev.openboxauto.smarthome.SmartNear

/**
 * Solo build di debug: arrivo a casa finto (in mezzo all'oceano, coordinate inventate) per la striscia della Domotica.
 * Serve la sessione dell'auto; niente viene salvato e mentre dura il GPS vero non conta. Il pulsante deve essere uno
 * finto di [DebugSmartActivity]: quelli dell'utente non si usano mai.
 *
 * adb shell am start -n dev.openboxauto/.DebugSmartActivity --ei fill 3
 * adb shell am start -n dev.openboxauto/.DebugHomeNearActivity --ei button 2 --ei radius 200 --es path "900,0"
 * --ei button 0..11   quale pulsante finto (0 Luce scale, 1 Presa garage, 2 Cancello)
 * --es path "900,0"   distanze da casa in metri: si va dall'una all'altra a [kmh], una posizione al secondo.
 *                     "0,150,0" = si parte da casa e si torna senza allontanarsi: non deve comparire niente
 * --ei kmh 50
 * --ez stop true      fine: tornano impostazioni e GPS veri
 */
class DebugHomeNearActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handler.removeCallbacksAndMessages(null)
        val app = applicationContext
        val id = "prova-${intent.getIntExtra("button", 2)}"
        if (intent.getBooleanExtra("stop", false)) {
            HomeNear.test(app, null)
            Diag.log("Arrivo a casa di prova: finito")
        } else if (SmartHome.actions(app).none { it.id == id }) Diag.log("Arrivo a casa di prova: manca il pulsante finto $id")
        else {
            HomeNear.test(app, SmartNear(true, id, intent.getIntExtra("radius", 200), LAT, LON))
            run(app, intent.getStringExtra("path").orEmpty().ifEmpty { "900,0" }.split(",").map { it.trim().toDouble() },
                intent.getIntExtra("kmh", 50) / 3.6)
        }
        finish()
    }

    private fun run(app: Context, path: List<Double>, step: Double) {
        Diag.log("Arrivo a casa di prova: percorso di ${path.size} punti")
        var m = path.first()
        var next = 1
        handler.post(object : Runnable {
            override fun run() {
                HomeNear.testFix(Location(LocationManager.GPS_PROVIDER).apply {
                    latitude = LAT + m / 111_320; longitude = LON
                    accuracy = 5f
                    time = System.currentTimeMillis(); elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                })
                val to = path.getOrNull(next) ?: return
                m = if (to > m) minOf(to, m + step) else maxOf(to, m - step)
                if (m == to) next++
                handler.postDelayed(this, 1000L)
            }
        })
    }

    private companion object {
        const val LAT = 0.5
        const val LON = -30.0
        val handler = Handler(Looper.getMainLooper())
    }
}
