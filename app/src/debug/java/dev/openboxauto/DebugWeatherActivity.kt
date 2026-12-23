package dev.openboxauto

import android.app.Activity
import android.hardware.display.DisplayManager
import android.os.Bundle
import dev.openboxauto.car.CarDashboardActivity2
import dev.openboxauto.car.CarPaneState
import dev.openboxauto.car.CarWeatherActivity

/**
 * Solo build di debug: apre la schermata Meteo dell'auto in un riquadro, come farebbe il tocco
 * sulla scheda Meteo, per provarla senza toccare lo schermo dell'auto.
 *
 * adb shell am start -n dev.openboxauto/.DebugWeatherActivity                 (riquadro 0)
 * adb shell am start -n dev.openboxauto/.DebugWeatherActivity --ei pane 1     (secondo riquadro)
 * --ei display <id>   display preciso (altrimenti quello del cruscotto del riquadro)
 * --ei code <WMO>     finge quel tempo (61 pioggia, 71 neve, 95 temporale, 45 nebbia, 0 sereno)
 * --ez night true     finge la notte (con --ei code)
 * --ef temp 2         finge quella temperatura nella scheda (con --ei code): avviso del ghiaccio «dal meteo»
 */
class DebugWeatherActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pane = intent.getIntExtra("pane", 0).coerceIn(0, 1)
        val displayId = intent.getIntExtra("display", -1).takeIf { it >= 0 } ?: findDisplay(pane)
        if (intent.hasExtra("code")) {
            Weather.overrideForTest(intent.getIntExtra("code", 0), !intent.getBooleanExtra("night", false),
                if (intent.hasExtra("temp")) intent.getFloatExtra("temp", 0f).toDouble() else null)
            Diag.log("Meteo di prova: tempo finto ${intent.getIntExtra("code", 0)}")
        }
        val service = ServiceBridge.service
        when {
            displayId == null -> Diag.log("Meteo di prova: nessun display dell'auto (sessione di Android Auto attiva?)")
            service == null -> Diag.log("Meteo di prova: servizio non collegato")
            else -> {
                val comp = CarWeatherActivity.component(pane)
                Diag.log("Meteo di prova: $comp sul display $displayId")
                Thread { runCatching { service.launch(displayId, comp) }.onFailure { Diag.error("meteo di prova", it) } }.start()
            }
        }
        finish()
    }

    /**
     * Display dei riquadri: quelli creati dal servizio ("OpenBoxAuto-car"). Si preferisce quello
     * col cruscotto del riquadro in primo piano, se no l'ordine dei numeri.
     */
    private fun findDisplay(pane: Int): Int? {
        val ids = getSystemService(DisplayManager::class.java)?.displays
            ?.filter { it.name == "OpenBoxAuto-car" }?.map { it.displayId }?.sorted().orEmpty()
        Diag.log("Meteo di prova: display dell'auto $ids")
        return ids.firstOrNull { id -> CarPaneState.dashboard(id)?.let { (it is CarDashboardActivity2) == (pane == 1) } == true }
            ?: ids.getOrNull(pane)
    }
}
