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
 * --es source wifi:127.0.0.1:35000  adattatore Wi-Fi (tools/elm327_finto.py sul PC, con adb reverse o stessa rete)
 * --ez card true                 accende la scheda OBD su auto e telefono (false la spegne)
 * --es values "0D,0C,05,42"      valori della scheda (PID esadecimali, da 2 a 4)
 * --es pids "0C,0D,05"           PID che l'auto finta dice di avere (i mancanti spariscono)
 * --es force "05=113,42=11.5"    avvisi: valori fissi di liquido (05), aria esterna (46), tensione (42),
 *                                carburante (2F) e giri (0C); "" li toglie. Vale subito, senza ricollegarsi
 * --es codes "P0300,P0420"       codici memorizzati dell'auto finta (al massimo due, "" nessuno)
 * --ez mil true|false            spia motore, a prescindere dai codici
 * --es tap "400,60"              tocco sullo schermo dell'auto (pixel), come se lo mandasse Android Auto
 * --ez dtc false                 auto finta senza codici di errore e con la spia spenta
 * --es diag <nome>              come risponde l'auto finta alla diagnosi: faults, clean, unsupported,
 *                                diesel, multi, mixed, clone, can29, kline, iso (obd/SimulatedDiag.kt); riparte il collegamento
 * --es temp auto|c|f             unita' delle temperature
 * --ez parked true               auto finta ferma al minimo (prova della cancellazione dei codici)
 * --ez start true                auto finta a motore spento che si avvia dopo 25 s (storico della batteria); riparte il collegamento
 * --ez psa true                  auto finta PSA diesel, coi dati propri di obd/Psa.kt; riparte il collegamento
 * --ez km_test true             i chilometri del simulatore valgono per l'auto in uso del garage (false: stanno a parte)
 * --es psacodes "P1435,U0118"   codici che l'auto finta PSA da' solo alla richiesta diretta ("" nessuno)
 * --es rest 12.1                 tensione a riposo dell'auto finta
 * --ei battery_days 40           riempie lo storico del simulatore con giorni finti, gli ultimi in calo
 * --ez history true              apre la batteria nel tempo
 * --ez faults true              apre lo storico dei guasti; --ez report true il rapporto per il meccanico
 * --ez recordings true           apre le registrazioni OBD; --es rec start|stop le avvia e le ferma
 * --es rec_import nome.ocs       importa un file dalla cache dell'app, come dal selettore
 * --ez rec_last true             apre l'ultima registrazione
 * --ez settings true             apre la configurazione OBD (non e' esportata)
 * --ez dash true                 apre il cruscotto a tutto schermo del telefono (non e' esportato)
 * --ez garage true               apre il garage (non e' esportato)
 * --ez fuel_card true            accende la scheda Consumi su auto e telefono (false la spegne)
 * --ei tank 50 --ei cc 1500      serbatoio (litri) e cilindrata dell'auto in uso (0 = non detti)
 * --es fuel petrol|diesel|lpg|"" carburante dell'auto in uso ("" = quello detto dall'auto)
 * --es fuel_price 1.85           prezzo al litro della scheda Consumi ("" lo toglie)
 * --es fuel_style numbers|bar|chart   stile della scheda Consumi
 * --es mimit_at 45.46,9.19       scarica i prezzi MIMIT vicino a un punto e li scrive nel registro
 * --es at 45.46,9.19             posizione inventata per i distributori ("" torna a quella vera)
 * --ez stations_card true        accende la scheda Distributori su auto e telefono (false la spegne)
 * --es car_cards stations,fuel    solo queste schede sull'auto (per le prove: poi si rimettono le preferenze)
 * --es stations_order price|distance --ei stations_radius 5|10|20|50
 * --ez fuel_reset true           azzera il viaggio dei consumi
 * --ez car_screens true|false    schermata diversa per ogni auto (CarScreens), senza conferma
 * --es units auto|metric|imperial distanze e pressioni
 * --es tools CHART|LIMITS|TERMINAL  apre il grafico dal vivo, i limiti o il terminale; --ez hud true lo specchio
 * --es limits "BOOST=:110,OIL=90:" limiti minimo:massimo sugli altri valori ("" li toglie)
 * --es use_car <id>              auto in uso, come dal garage
 */
class DebugObdActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val i = intent
        i.getStringExtra("pids")?.let { list ->
            SimulatorTransport.supported = list.split(",").mapNotNull { it.trim().toIntOrNull(16) }.toSet() + ObdPid.MONITOR_STATUS
            Diag.log("OBD di prova: PID dell'auto finta $list")
        }
        i.getStringExtra("units")?.let { k -> Units.Choice.entries.firstOrNull { it.key == k }?.let { LauncherPrefs.prefs(this).edit().putString(Units.KEY, k).apply() } }
        i.getStringExtra("limits")?.let { list ->
            val new = list.split(",").filter { '=' in it }.associate { e -> val (k, v) = e.split("="); ObdPid.valueOf(k) to v.split(":").map(String::toDoubleOrNull) }
            for (p in dev.openboxauto.obd.ValueAlerts.limits(this).keys + new.keys) dev.openboxauto.obd.ValueAlerts.set(this, p, new[p]?.let { dev.openboxauto.obd.AlertGate.Limits(it[0], it[1]) })
        }
        i.getStringExtra("tools")?.let { ObdToolsActivity.open(this, ObdToolsActivity.Page.valueOf(it)) }
        if (i.getBooleanExtra("hud", false)) startActivity(android.content.Intent(this, dev.openboxauto.car.PhoneObdActivity::class.java).putExtra("hud", true))
        i.getStringExtra("temp")?.let { k -> Temperature.Choice.entries.firstOrNull { it.key == k }?.let { Temperature.setChoice(this, it) } }
        if (i.hasExtra("parked")) SimulatorTransport.parked = i.getBooleanExtra("parked", false)
        i.getStringExtra("force")?.let { list ->
            SimulatorTransport.forced = list.split(",").mapNotNull { e ->
                val (k, v) = e.split("=").takeIf { it.size == 2 } ?: return@mapNotNull null
                (k.trim().toIntOrNull(16) ?: return@mapNotNull null) to (v.trim().toDoubleOrNull() ?: return@mapNotNull null)
            }.toMap()
            Diag.log("OBD di prova: valori fissi $list")
        }
        i.getStringExtra("codes")?.let { list ->
            SimulatorTransport.codes = list.split(",").map { it.trim().uppercase() }.filter { Regex("[PCBU][0-3][0-9A-F]{3}").matches(it) }.take(2)
            Diag.log("OBD di prova: codici ${SimulatorTransport.codes}")
        }
        i.getStringExtra("tap")?.split(",")?.mapNotNull { it.trim().toFloatOrNull() }?.takeIf { it.size == 2 }?.let { (x, y) ->
            dev.openboxauto.car.SurfaceRenderer.current?.onClick(x, y)
        }
        if (i.hasExtra("start")) SimulatorTransport.startup = i.getBooleanExtra("start", false)
        if (i.hasExtra("km_test")) LauncherPrefs.prefs(this).edit().putBoolean(CarKm.KEY_TEST, i.getBooleanExtra("km_test", false)).apply()
        // "Nissan:Leaf": la batteria di trazione di quell'auto; vuoto = quella del garage.
        i.getStringExtra("ev")?.let { SimulatorTransport.evTest = if (it.isBlank()) null else dev.openboxauto.obd.Ev.of(it.substringBefore(':'), it.substringAfter(':', "")) }
        if (i.getBooleanExtra("scan", false)) dev.openboxauto.obd.Obd.requestScan()
        if (i.hasExtra("psa")) SimulatorTransport.psa = i.getBooleanExtra("psa", false)
        i.getStringExtra("psacodes")?.let { list ->
            SimulatorTransport.psaCodes = list.split(",").map { it.trim().uppercase() }.filter { Regex("[PCBU][0-3][0-9A-F]{3}").matches(it) }
        }
        i.getStringExtra("rest")?.toDoubleOrNull()?.let { SimulatorTransport.restVolts = it }
        if (i.hasExtra("battery_days")) seedBattery(i.getIntExtra("battery_days", 40))
        if (i.hasExtra("mil")) SimulatorTransport.milOn = i.getBooleanExtra("mil", false)
        if (i.hasExtra("dtc")) SimulatorTransport.withDtcs = i.getBooleanExtra("dtc", true)
        i.getStringExtra("codes")?.let { SimulatorTransport.codes = it.split(",").map(String::trim) }
        i.getStringExtra("diag")?.let { name ->
            dev.openboxauto.obd.SimScenario.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?.let { SimulatorTransport.scenario = it } ?: Diag.log("OBD di prova: diagnosi \"$name\" sconosciuta")
        }
        i.getStringExtra("values")?.let { list ->
            ObdPrefs.setValues(this, list.split(",").mapNotNull { ObdPid.ofHex(it) })
        }
        if (i.hasExtra("fuel_card")) {
            val on = i.getBooleanExtra("fuel_card", true)
            for (phone in listOf(false, true)) {
                val items = WidgetPrefs.layout(this, phone)
                WidgetPrefs.setLayout(this, if (on) items.filter { it.first != "fuel" } + ("fuel" to true)
                    else items.map { if (it.first == "fuel") it.first to false else it }, phone)
            }
            Diag.log("Consumi di prova: scheda ${if (on) "accesa" else "spenta"}")
        }
        if (i.hasExtra("tank") || i.hasExtra("cc") || i.hasExtra("fuel")) {
            Garage.updateCurrent(this) { c ->
                c.copy(tankL = if (i.hasExtra("tank")) i.getIntExtra("tank", 0) else c.tankL,
                    engineCc = if (i.hasExtra("cc")) i.getIntExtra("cc", 0) else c.engineCc,
                    fuel = i.getStringExtra("fuel") ?: c.fuel)
            }
            Diag.log("Consumi di prova: garage cambiato")
        }
        i.getStringExtra("fuel_price")?.let { dev.openboxauto.obd.FuelPrefs.setPricePerLiter(this, it.toDoubleOrNull()) }
        i.getStringExtra("fuel_style")?.let { dev.openboxauto.car.FuelStyle.set(this, it) }
        i.getStringExtra("mimit_at")?.split(",")?.mapNotNull { it.trim().toDoubleOrNull() }?.takeIf { it.size == 2 }?.let { (lat, lon) ->
            val app = applicationContext
            Thread { runCatching { dev.openboxauto.obd.FuelPrices.update(app, lat, lon) }
                .onFailure { Diag.error("prezzi MIMIT di prova", it) } }.start()
        }
        i.getStringExtra("at")?.let { s ->
            dev.openboxauto.obd.FuelPrices.testPosition = s.split(",").mapNotNull { it.trim().toDoubleOrNull() }.takeIf { it.size == 2 }?.let { (la, lo) -> la to lo }
        }
        // Il paese che direbbe la rete, per la posizione inventata ("" = nessuno); "petrol": 95, 95e5, 98.
        i.getStringExtra("iso")?.let { dev.openboxauto.obd.FuelCountries.testIso = it.uppercase().ifEmpty { null } }
        i.getStringExtra("petrol")?.let { k -> dev.openboxauto.obd.PetrolChoice.entries.firstOrNull { it.key == k } }
            ?.let { dev.openboxauto.obd.FuelCountries.setPetrol(this, it) }
        if (i.hasExtra("at") || i.hasExtra("iso") || i.hasExtra("petrol")) dev.openboxauto.obd.FuelPrices.recheck()
        if (i.hasExtra("stations_card")) {
            val on = i.getBooleanExtra("stations_card", true)
            for (phone in listOf(false, true)) {
                val items = WidgetPrefs.layout(this, phone)
                WidgetPrefs.setLayout(this, if (on) items.filter { it.first != "stations" } + ("stations" to true)
                    else items.map { if (it.first == "stations") it.first to false else it }, phone)
            }
            Diag.log("Distributori di prova: scheda ${if (on) "accesa" else "spenta"}")
        }
        i.getStringExtra("car_cards")?.let { WidgetPrefs.setEnabled(this, it.split(",")) }
        i.getStringExtra("stations_order")?.let { dev.openboxauto.obd.FuelStops.setByPrice(this, it != "distance") }
        if (i.hasExtra("stations_radius")) dev.openboxauto.obd.FuelStops.setRadius(this, i.getIntExtra("stations_radius", 10))
        if (i.hasExtra("car_screens")) if (i.getBooleanExtra("car_screens", false)) CarScreens.turnOn(this) else CarScreens.turnOff(this)
        i.getStringExtra("use_car")?.let { Garage.switchTo(this, it) }
        if (i.getBooleanExtra("fuel_reset", false)) dev.openboxauto.obd.FuelTrip.reset(this)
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
            else -> if (i.getStringExtra("source")?.startsWith("wifi:") == true) {
                ObdPrefs.setSource(this, ObdSource.parse(i.getStringExtra("source")), "Wi-Fi")
            } else if (i.hasExtra("pids") || i.hasExtra("dtc") || i.hasExtra("diag") || i.hasExtra("start") || i.hasExtra("psa")) dev.openboxauto.obd.Obd.sourceChanged() // riparte col nuovo simulatore
        }
        if (i.getBooleanExtra("settings", false)) startActivity(android.content.Intent(this, ObdSettingsActivity::class.java))
        if (i.getBooleanExtra("dash", false)) startActivity(android.content.Intent(this, dev.openboxauto.car.PhoneObdActivity::class.java))
        if (i.getBooleanExtra("garage", false)) startActivity(android.content.Intent(this, GarageActivity::class.java))
        if (i.getBooleanExtra("history", false)) startActivity(android.content.Intent(this, BatteryHistoryActivity::class.java))
        if (i.getBooleanExtra("faults", false)) FaultHistoryActivity.open(this)
        if (i.getBooleanExtra("report", false)) dev.openboxauto.obd.ObdHistory.simulated(this).let { ReportActivity.open(this, dev.openboxauto.obd.ObdHistory.carKey(this, it), it) }
        when (i.getStringExtra("rec")) {
            "start" -> dev.openboxauto.obd.ObdRecorder.start(this, manual = true)
            "stop" -> dev.openboxauto.obd.ObdRecorder.stop()
        }
        i.getStringExtra("rec_import")?.let { n ->
            dev.openboxauto.obd.ObdRecorder.import(this, dev.openboxauto.obd.ObdHistory.simulated(this), listOf(runCatching { java.io.File(cacheDir, n).readBytes() }.getOrNull())) { Diag.log("Importazione di prova: $it") }
        }
        if (i.getBooleanExtra("recordings", false)) startActivity(android.content.Intent(this, ObdRecordingsActivity::class.java))
        if (i.getBooleanExtra("rec_last", false)) openLastRecording()
        finish()
    }

    /** Un'accensione al giorno (qualche giorno manca), stabile e poi in calo nell'ultimo terzo. */
    private fun seedBattery(days: Int) {
        val hour = 3_600_000L
        val today = java.time.LocalDate.now().atTime(8, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val list = (days downTo 1).filter { it % 6 != 2 }.map { d ->
            val at = today - d * 24 * hour
            val down = (days / 3 - d).coerceAtLeast(0) * 0.025
            val wave = 0.03 * Math.sin(d * 1.7)
            dev.openboxauto.obd.Ignition(at, at + hour / 2, at + 9000, at + hour / 2, 14 * 60 + d % 50, false, mapOf(
                dev.openboxauto.obd.VoltSource.ECU to dev.openboxauto.obd.VoltStats(
                    rest = (12.58 - down + wave).takeIf { d % 5 != 0 }, restN = 4, low = 10.4.takeIf { d % 9 == 0 }, charge = 14.2 + 2 * wave, chargeN = 200)))
        }
        dev.openboxauto.obd.BatteryHistory.seedSimulator(this, list)
        Diag.log("Batteria di prova: ${list.size} accensioni finte nello storico del simulatore")
    }

    private fun openLastRecording() {
        val app = applicationContext
        val sim = dev.openboxauto.obd.ObdHistory.simulated(app)
        dev.openboxauto.obd.ObdRecorder.list(app, sim) { list ->
            val e = list.firstOrNull { !it.open } ?: return@list
            app.startActivity(android.content.Intent(app, ObdRecordingActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(ObdRecordingActivity.EXTRA_NAME, e.name).putExtra(ObdRecordingActivity.EXTRA_SIM, sim)
                .putExtra(ObdRecordingActivity.EXTRA_KEEP, e.keep))
        }
    }
}
