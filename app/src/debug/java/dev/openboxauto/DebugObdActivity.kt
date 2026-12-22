package dev.openboxauto

import android.app.Activity
import android.os.Bundle
import dev.openboxauto.obd.ObdPrefs
import dev.openboxauto.obd.ObdPid
import dev.openboxauto.obd.ObdSource
import dev.openboxauto.obd.SimulatorTransport

/**
 * Solo build di debug: prove della scheda OBD senza adattatore, con il simulatore ELM327.
 *
 * adb shell am start -n dev.openboxauto/.DebugObdActivity --es source sim
 * --es source sim|none           adattatore: simulatore o nessuno
 * --ez card true                 accende la scheda OBD su auto e telefono (false la spegne)
 * --es values "0D,0C,05,42"      valori della scheda (PID esadecimali, da 2 a 4)
 * --es pids "0C,0D,05"           PID che l'auto finta dice di avere (i mancanti spariscono)
 * --ez dtc false                 auto finta senza codici di errore e con la spia spenta
 * --ez parked true               auto finta ferma al minimo (prova della cancellazione dei codici)
 * --ez settings true             apre la configurazione OBD (non e' esportata)
 * --ez garage true               apre il garage (non e' esportato)
 */
class DebugObdActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val i = intent
        i.getStringExtra("pids")?.let { list ->
            SimulatorTransport.supported = list.split(",").mapNotNull { it.trim().toIntOrNull(16) }.toSet() + ObdPid.MONITOR_STATUS
            Diag.log("OBD di prova: PID dell'auto finta $list")
        }
        if (i.hasExtra("parked")) SimulatorTransport.parked = i.getBooleanExtra("parked", false)
        if (i.hasExtra("dtc")) SimulatorTransport.withDtcs = i.getBooleanExtra("dtc", true)
        i.getStringExtra("values")?.let { list ->
            ObdPrefs.setValues(this, list.split(",").mapNotNull { ObdPid.ofHex(it) })
        }
        if (i.hasExtra("card")) {
            val on = i.getBooleanExtra("card", true)
            for (phone in listOf(false, true)) {
                val items = WidgetPrefs.layout(this, phone)
                WidgetPrefs.setLayout(this, if (on) items.filter { it.first != "obd" } + ("obd" to true)
                    else items.map { if (it.first == "obd") it.first to false else it }, phone)
            }
            Diag.log("OBD di prova: scheda ${if (on) "accesa" else "spenta"}")
        }
        when (i.getStringExtra("source")) {
            "sim" -> ObdPrefs.setSource(this, ObdSource(ObdSource.Kind.SIMULATOR), "")
            "none" -> ObdPrefs.setSource(this, ObdSource.NONE, "")
            else -> if (i.hasExtra("pids") || i.hasExtra("dtc")) dev.openboxauto.obd.Obd.sourceChanged() // riparte col nuovo simulatore
        }
        if (i.getBooleanExtra("settings", false)) startActivity(android.content.Intent(this, ObdSettingsActivity::class.java))
        if (i.getBooleanExtra("garage", false)) startActivity(android.content.Intent(this, GarageActivity::class.java))
        finish()
    }
}
