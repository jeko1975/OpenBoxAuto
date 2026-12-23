package dev.openboxauto

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle

/**
 * Solo build di debug: registro dei rifornimenti con un'auto di prova.
 *
 * adb shell am start -n dev.openboxauto/.DebugRefuelActivity --ez seed true
 * --ez seed true|false    aggiunge al garage "Auto di prova" con rifornimenti e viaggi inventati; false toglie tutto
 * --ez open true          apre il registro dell'auto in uso (con seed, dell'auto di prova)
 * --ez ask true           come dalla notifica: apre anche il rifornimento da scrivere
 * --ez test true|false    il promemoria e la correzione valgono anche col simulatore
 * --es level 20,88        due viaggi finti dell'auto di prova con questi livelli, come se l'auto si scollegasse
 * --ez dump true          scrive nel registro della diagnosi conti, confronto, livello e domanda in sospeso
 * --es csv <uri>          esporta il registro come fa la pagina (es. un file nella cartella dell'app)
 */
class DebugRefuelActivity : Activity() {
    private val testCar = "prova-rifornimenti"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val i = intent
        if (i.hasExtra("test")) LauncherPrefs.prefs(this).edit().apply {
            if (i.getBooleanExtra("test", false)) putBoolean(RefuelReminder.KEY_TEST, true) else remove(RefuelReminder.KEY_TEST)
        }.apply()
        if (i.hasExtra("seed")) { if (i.getBooleanExtra("seed", false)) seed() else clear() }
        val id = if (Garage.get(this, testCar) != null) testCar else Garage.current(this)?.id
        if (id != null) {
            i.getStringExtra("level")?.split(",")?.mapNotNull { it.toDoubleOrNull() }?.let { levels(id, it) }
            i.getStringExtra("csv")?.let { RefuelUi.export(this, Uri.parse(it), Garage.get(this, id)!!) }
            if (i.getBooleanExtra("dump", false)) dump(id)
            if (i.getBooleanExtra("open", false)) startActivity(RefuelActivity.intent(this, id, i.getBooleanExtra("ask", false)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }

    private fun levels(id: String, levels: List<Double>) {
        val was = Garage.current(this)?.id
        Garage.switchTo(this, id)
        for (pct in levels) {
            RefuelReminder.onSessionStart()
            for (n in 1..16) RefuelReminder.onLevel(this, pct, n * 100_000L)
            RefuelReminder.onSessionStop(this)
        }
        if (was != null) Garage.switchTo(this, was)
    }

    private fun dump(id: String) {
        val s = Refuels.summary(this, id)
        val c = Refuels.check(this, id, s)
        Diag.log("Rifornimenti di prova: ${s.refuels.size}, tratti ${s.stretches.map { it.l100 to it.problem }}, media ${s.avgL100}, al km ${s.perKm}, " +
            "stima ${c.estimate} su ${c.used} (${c.skipped} senza dati), fattore ${c.factor} -> ${Refuels.factor(this, id)}, " +
            "livello ${LauncherPrefs.prefs(this).getString(RefuelReminder.LEVEL_PREFIX + id, null)}, domanda ${RefuelReminder.pending(this, id)}")
    }

    /** Un pieno ogni 16 giorni, piu' vecchi di un anno compresi; uno parziale, uno mancante, uno coi chilometri sbagliati. */
    private fun seed() {
        clear()
        Garage.put(this, Garage.Car(id = testCar, name = "Auto di prova", tankL = 50, fuel = "petrol"))
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        var km = 20_000.0
        val trips = ArrayList<TripRecord>()
        for (n in 0..24) {
            val at = now - (24 - n) * 16 * day - 3_600_000L
            val road = if (n == 0) 0.0 else 520.0 + n * 37 % 110
            val l100 = 6.4 + 0.7 * Math.sin(n * 0.9)
            if (n == 12) Refuels.put(this, testCar, Refuel(at = at - 8 * day, liters = 15.0, pricePerLiter = 1.799, total = 26.99, currency = "EUR", km = km + 250, full = false, fuel = "petrol"))
            km += road
            val liters = if (n == 0) 40.0 else PumpValues.rounded(road * l100 / 100 - (if (n == 12) 15.0 else 0.0), 2)
            val price = PumpValues.rounded(1.75 + 0.05 * Math.cos(n * 0.5), 3)
            Refuels.put(this, testCar, Refuel(at = at, liters = liters, pricePerLiter = price.takeIf { n != 5 }, total = PumpValues.rounded(liters * price, 2).takeIf { n != 5 },
                currency = "EUR".takeIf { n != 5 }, km = if (n == 17) km - 900 else km, missedBefore = n == 8, fuel = "petrol"))
            // La stima dell'auto di prova e' alta del 20 %; senza dati i tratti dei primi mesi.
            if (n > 10) for (k in 0 until 4) (at - (4 * k + 2) * day).let { t ->
                trips += TripRecord(start = t, end = t + 5_400_000L, drivingMs = 5_000_000L, meters = road * 250, maxKmh = 110f, carId = testCar,
                    carName = "Auto di prova", liters = road / 4 * l100 * 1.2 / 100, fuelMeters = road * 240)
            }
        }
        Diag.log("Rifornimenti di prova: ${Refuels.load(this, testCar).size} rifornimenti e ${TripLog.restore(this, trips)} viaggi inventati")
        Refuels.refreshFactor(this, testCar)
    }

    private fun clear() {
        val trips = TripLog.store(this).trips().filter { it.carId == testCar }
        trips.forEach { TripLog.delete(this, it.id) }
        if (Garage.get(this, testCar) != null) Garage.remove(this, testCar)
        Diag.log("Rifornimenti di prova: tolti l'auto di prova e ${trips.size} viaggi")
    }
}
