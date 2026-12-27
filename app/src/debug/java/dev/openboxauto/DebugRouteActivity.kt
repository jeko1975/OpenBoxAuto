package dev.openboxauto

import android.app.Activity
import android.os.Bundle
import dev.openboxauto.drive.RouteSky
import dev.openboxauto.drive.RouteWeather

/**
 * Solo build di debug: meteo lungo il percorso ([RouteWeather]) con un viaggio e previsioni finte, con la
 * sessione dell'auto aperta (o finta, DebugDriveAlertsActivity) e l'interruttore acceso. Il viaggio va da
 * Milano a Bologna, 215 km e 2 ore e 20: posti scelti a caso, non c'entrano con chi prova.
 *
 * adb shell am start -n dev.openboxauto/.DebugRouteActivity --es sky snow
 * --es sky rain|snow|storm|ice|clear|mountain|sea|offline|real   real = una richiesta vera a Open-Meteo
 * --ez again true     come se fosse gia' ora di aggiornare: stesso viaggio, altra previsione
 * --es to "Piazza Maggiore, Bologna"   destinazione scritta: si cerca col servizio di Android
 * --es street "'Harbour Road'"          nome della strada nella scheda Navigazione
 * --ez end true       fine: viaggio, posto e navigazione finti tolti
 */
class DebugRouteActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra("end", false)) {
            RouteWeather.testEnd()
            WeatherKeeper.testPlace(null, null)
            NavInfo.setForTest(null)
            Diag.log("Percorso di prova: tolto")
            return finish()
        }
        val sky = intent.getStringExtra("sky") ?: "real"
        val again = intent.getBooleanExtra("again", false)
        if (!again) {
            RouteWeather.testEnd()
            WeatherKeeper.testPlace(45.46, 9.19)
            RouteWeather.destination(intent.getStringExtra("to") ?: "44.49,11.34")
            NavInfo.setForTest(NavInfo.State("12 km", intent.getStringExtra("street") ?: "Via di prova", "2 h 20 min · 215 km", null, "prova"))
        }
        // Dopo la destinazione, che si registra col prossimo giro del thread principale.
        android.os.Handler(mainLooper).post { RouteWeather.test(if (sky == "real") null else { places -> fake(sky, places.size) }, again = true) }
        Diag.log("Percorso di prova: $sky")
        finish()
    }

    /** Da meta' strada in poi il tempo di [sky], prima sereno. */
    private fun fake(sky: String, points: Int): List<RouteSky> {
        if (sky == "offline") throw java.net.UnknownHostException("prova")
        val hour = System.currentTimeMillis() / 3_600_000L * 3_600_000L
        return List(points) { p ->
            val there = p >= points / 2
            RouteSky(if (sky == "mountain" && there) 200.0 + 900.0 * (p - points / 2 + 1) else if (sky == "sea" && p in 1..points - 2) 0.0 else 50.0, (-3..10).map { h ->
                fun v(on: Double, off: Double) = if (there) on else off
                val end = hour + h * 3_600_000L
                when (sky) {
                    "rain" -> RouteSky.Hour(end, 9.0, v(6.0, 0.0), 0.0, if (there) 63 else 3, 80)
                    "storm" -> RouteSky.Hour(end, 9.0, v(14.0, 0.0), 0.0, if (there) 96 else 3, 80)
                    "snow", "mountain" -> RouteSky.Hour(end, v(-1.0, 5.0), v(1.0, 0.0), v(0.7, 0.0), if (there) 73 else 3, 80)
                    "ice" -> RouteSky.Hour(end, v(-2.0, 5.0), if (there && h <= 1) 0.4 else 0.0, 0.0, if (there) 48 else 3, 20)
                    else -> RouteSky.Hour(end, 9.0, 0.0, 0.0, 0, 0)
                }
            })
        }
    }
}
