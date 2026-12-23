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
 * --ez testdb true|false   un diario a parte per le prove, vuoto; false torna a quello vero e lo cancella
 * --ez work true           aggiunge due mesi di viaggi inventati con etichette, note e due auto (solo col diario di prova)
 * --es pdf 2026-12         riepilogo PDF del mese in files/viaggi.pdf; con --ez csv_places true anche i luoghi e gli altri viaggi
 * --ez park true           mostra la notifica del parcheggio di adesso (serve un parcheggio salvato); col diario di prova
 *                          aggiunge un viaggio inventato finito in quel momento
 * --ez seed true           aggiunge viaggi inventati a questo mese e a quello prima
 * --es csv file:///sdcard/Android/data/dev.openboxauto/files/v.csv   tutti i viaggi in CSV senza
 *                          selettore; con --ez csv_places true anche i luoghi
 * --ez end true            chiude il viaggio in corso come quando l'auto si scollega (poi riavviare l'app)
 * --ei delete 3             elimina il viaggio #3 (il numero lo dice dump), per togliere le prove
 * --ez dump true           scrive i viaggi nel registro (senza luoghi)
 * --ez open true           apre la pagina del diario (non e' esportata)
 * --es page totals|report  apre i totali o il riepilogo PDF di questo mese
 */
class DebugTripActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val i = intent
        if (i.hasExtra("test")) LauncherPrefs.prefs(this).edit().apply {
            if (i.getBooleanExtra("test", false)) putBoolean(TripLog.KEY_TEST, true) else remove(TripLog.KEY_TEST)
        }.apply()
        if (i.hasExtra("testdb")) {
            TripLog.useTestStore(this, i.getBooleanExtra("testdb", false))
            Thread.sleep(500) // il cambio lo fa il thread del diario
        }
        if (i.getBooleanExtra("work", false)) work()
        i.getStringExtra("pdf")?.let {
            val b = i.getBooleanExtra("csv_places", false)
            val n = TripReportActivity.write(this, TripReportActivity.data(this, TripPeriod.month(java.time.YearMonth.parse(it)), b, b), java.io.File(getExternalFilesDir(null), "viaggi.pdf"))
            Diag.log("Diario: PDF di prova, $n pagine")
        }
        if (i.getBooleanExtra("park", false)) {
            val at = LauncherPrefs.prefs(this).getLong("park_time", 0L)
            if (at > 0 && LauncherPrefs.prefs(this).getBoolean(TripLog.KEY_TEST_DB, false)) TripLog.restore(this, listOf(
                TripRecord(start = at - 1_800_000, end = at - 60_000, drivingMs = 1_600_000, meters = 21_340.0, maxKmh = 90f, carId = "prova-a", carName = "Auto di prova")))
            Parking.renotify(this)
        }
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
        when (i.getStringExtra("page")) {
            "totals" -> TripTotalsActivity.open(this, java.time.YearMonth.now())
            "report" -> TripReportActivity.open(this, TripPeriod.month(java.time.YearMonth.now()))
        }
        if (i.getBooleanExtra("open", false)) startActivity(Intent(this, TripLogActivity::class.java))
        finish()
    }

    private fun work() {
        if (!LauncherPrefs.prefs(this).getBoolean(TripLog.KEY_TEST_DB, false)) return Diag.log("Diario: serve prima --ez testdb true")
        val zone = java.time.ZoneId.systemDefault()
        val notes = listOf("Consegna a un cliente", null, "Sopralluogo in cantiere", null, "Riunione con i fornitori e ritiro dei campioni")
        val towns = listOf("Alfa", "Beta sul Fiume", "Gamma", null, "San Delta in Collina")
        val today = java.time.LocalDate.now()
        val trips = (0L until 45L).flatMap { d ->
            val day = today.minusDays(d)
            listOf(8 to 5, 17 to 40).mapIndexedNotNull { k, (h, m) ->
                val n = (d * 2 + k).toInt()
                val start = day.atTime(h, m).plusMinutes(n % 7L).atZone(zone).toInstant().toEpochMilli()
                if (start > System.currentTimeMillis() - 3_600_000L) return@mapIndexedNotNull null
                val km = 4.37 + n * 13 % 61 * 1.113
                val driving = (km * 75_000).toLong() + 60_000
                val weekend = day.dayOfWeek.value > 5
                TripRecord(start = start, end = start + driving + 90_000, drivingMs = driving, meters = km * 1000, maxKmh = 88f,
                    carId = if (n % 9 == 4) "prova-b" else "prova-a", carName = if (n % 9 == 4) "Furgone di prova" else "Auto di prova",
                    tag = if (weekend) TripTag.PERSONAL else if (n % 11 == 3) TripTag.NONE else TripTag.WORK,
                    from = towns[n % 5], to = towns[(n + 1) % 5], note = if (weekend) null else notes[n % 5])
            }
        }
        Diag.log("Diario di prova: ${TripLog.restore(this, trips)} viaggi inventati")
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
