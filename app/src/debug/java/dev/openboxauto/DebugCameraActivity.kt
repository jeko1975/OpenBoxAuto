package dev.openboxauto

import android.app.Activity
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.openboxauto.cams.CamDirection
import dev.openboxauto.cams.SpeedCam
import dev.openboxauto.cams.SpeedCamList
import dev.openboxauto.cams.SpeedCams
import dev.openboxauto.cams.SpeedLimit
import java.time.Instant

/**
 * Solo build di debug: percorso e autovelox finti (in mezzo all'oceano, coordinate inventate) per gli
 * avvisi autovelox. Serve la sessione dell'auto; l'impostazione e i dati veri non si toccano, e
 * mentre dura il GPS vero non conta.
 *
 * adb shell am start -n dev.openboxauto/.DebugCameraActivity --ei kmh 70
 *   verso nord, una posizione al secondo; lungo la strada:
 *     600 m  limite 50, nel nostro senso       avviso
 *    1400 m  limite 70, nel senso opposto      niente
 *    1900 m  strada che incrocia (est)         niente
 *    2600 m  senza limite, strada nei due sensi  avviso «limite non segnato»
 *    3600 m  velocita' media, limite 90        avviso
 *    3700 m  secondo palo dello stesso posto   niente
 * --ez back true    arrivati in fondo si torna indietro: il punto di 1400 m avvisa, gli altri no
 *                   tranne quello di 2600 m se sono passati tre minuti
 * --es iso CH       come se la rete fosse di quel paese (sospesi)
 * --ez on true|false   accende o spegne l'impostazione, senza percorso (telefono bloccato); accendendo
 *                   scarica l'elenco del paese scelto
 * --ez stop true    fine: tornano elenco e GPS veri
 */
class DebugCameraActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handler.removeCallbacksAndMessages(null)
        val app = applicationContext
        if (intent.hasExtra("on")) {
            SpeedCams.setEnabled(app, intent.getBooleanExtra("on", false))
            if (SpeedCams.enabled(app)) SpeedCams.download(app) { ok -> Diag.log("Autovelox: elenco ${if (ok) "scaricato" else "NON scaricato"}, ${SpeedCams.dataDay(app)}") }
        } else if (intent.getBooleanExtra("stop", false)) {
            SpeedCams.test(app, null)
            Diag.log("Autovelox di prova: finito")
        } else run(app, intent.getIntExtra("kmh", 70), intent.getBooleanExtra("back", false), intent.getStringExtra("iso"))
        finish()
    }

    private fun run(app: android.content.Context, kmh: Int, back: Boolean, iso: String?) {
        fun cam(m: Double, limit: Int?, dir: Double, both: Boolean = false, average: Boolean = false) =
            SpeedCam(LAT + m / 111_320, LON + 0.00005, limit?.let { SpeedLimit(it, false) }, listOf(CamDirection(dir, both)), average)
        SpeedCams.test(app, SpeedCamList("XX", Instant.now(), listOf(
            cam(600.0, 50, 0.0), cam(1400.0, 70, 180.0), cam(1900.0, 50, 90.0, both = true),
            cam(2600.0, null, 0.0, both = true), cam(3600.0, 90, 0.0, average = true), cam(3700.0, 90, 0.0),
        )), iso)
        Diag.log("Autovelox di prova: $kmh km/h${if (back) ", andata e ritorno" else ""}${iso?.let { ", rete $it" } ?: ""}")
        var m = 0.0
        var north = true
        handler.post(object : Runnable {
            override fun run() {
                SpeedCams.testFix(app, Location(LocationManager.GPS_PROVIDER).apply {
                    latitude = LAT + m / 111_320; longitude = LON
                    accuracy = 5f; speed = kmh / 3.6f; bearing = if (north) 0f else 180f
                    time = System.currentTimeMillis(); elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                })
                m += (if (north) 1 else -1) * kmh / 3.6
                if (m > 4_200) if (back) north = false else return
                if (m >= 0) handler.postDelayed(this, 1000L)
            }
        })
    }

    private companion object {
        const val LAT = 0.5
        const val LON = -30.0
        val handler = Handler(Looper.getMainLooper())
    }
}
