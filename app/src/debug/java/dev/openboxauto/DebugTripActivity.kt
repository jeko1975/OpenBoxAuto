package dev.openboxauto

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Solo build di debug: prove del diario dei viaggi. I viaggi finti (percorso finto, simulatore OBD) non
 * entrano nel diario finche' non si accende `test`; prima delle prove copiare databases/trips.db e
 * alla fine rimetterlo.
 *
 * adb shell am start -n dev.openboxauto/.DebugTripActivity --ez open true
 * --ez test true|false     registra anche i viaggi finti
 * --ez places true|false   luoghi di partenza e arrivo
 * --ez seed true           aggiunge viaggi inventati a questo mese e a quello prima
 * --es csv file:///sdcard/Android/data/dev.openboxauto/files/v.csv   tutti i viaggi in CSV senza
 *                          selettore; con --ez csv_places true anche i luoghi
 * --ez end true            chiude il viaggio in corso come quando l'auto si scollega (poi riavviare l'app)
 * --ei delete 3             elimina il viaggio #3 (il numero lo dice dump), per togliere le prove
 * --ez dump true           scrive i viaggi nel registro (senza luoghi)
 * --ez open true           apre la pagina del diario (non e' esportata)
 */
class DebugTripActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val i = intent
        if (i.hasExtra("test")) LauncherPrefs.prefs(this).edit().apply {
            if (i.getBooleanExtra("test", false)) putBoolean(TripLog.KEY_TEST, true) else remove(TripLog.KEY_TEST)
        }.apply()
        if (i.hasExtra("places")) TripLog.setPlaces(this, i.getBooleanExtra("places", false))
        if (i.getBooleanExtra("seed", false)) seed()
        i.getStringExtra("csv")?.let {
            TripLogUi.export(this, android.net.Uri.parse(it), TripLog.store(this).trips(), i.getBooleanExtra("csv_places", false))
        }
        if (i.getBooleanExtra("end", false)) Trip.stop(this)
        if (i.hasExtra("delete")) TripLog.delete(this, i.getIntExtra("delete", 0).toLong())
        if (i.getBooleanExtra("dump", false)) TripLog.store(this).trips().forEach {
            Diag.log("Diario: #${it.id} ${TripLogUi.at(it.start)} - ${TripLogUi.at(it.end)}, ${it.meters.toInt()} m, guida ${it.drivingMs / 1000} s, " +
                "max ${it.maxKmh}, litri ${it.liters} su ${it.fuelMeters.toInt()} m, costo ${it.cost} ${it.currency}, etichetta ${it.tag}, " +
                "luoghi ${it.from != null}/${it.to != null}")
        }
        if (i.getBooleanExtra("open", false)) startActivity(Intent(this, TripLogActivity::class.java))
        finish()
    }

    private fun seed() {
        val now = System.currentTimeMillis()
        val h = 3_600_000L
        val trips = listOf(5L, 12L, 29L, 54L, 78L, 102L, 200L, 800L, 830L, 900L).mapIndexed { n, ago ->
            val km = 6.0 + n * 7.3
            val start = now - ago * h
            val driving = (km * 80_000).toLong()
            TripRecord(start = start, end = start + driving + n * 60_000L, drivingMs = driving, meters = km * 1000, maxKmh = 70f + n * 6,
                carId = "prova", carName = "Auto di prova", liters = if (n % 4 == 3) null else km * 0.058,
                fuelMeters = if (n % 4 == 3) 0.0 else if (n == 2) km * 600 else km * 1000,
                pricePerLiter = if (n % 4 == 3) null else 1.7, currency = if (n % 4 == 3) null else "EUR",
                tag = TripTag.entries[n % 3], from = if (n % 2 == 0) "Forlì" else null, to = if (n % 2 == 0) "Città, prova" else null)
        }
        Diag.log("Diario di prova: ${TripLog.restore(this, trips)} viaggi inventati")
    }
}
