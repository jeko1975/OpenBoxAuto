package dev.openboxauto

import android.content.Context
import android.location.Geocoder
import android.location.Location
import dev.openboxauto.obd.FuelCalc
import dev.openboxauto.obd.FuelPrefs
import dev.openboxauto.obd.FuelPrices
import dev.openboxauto.obd.FuelTrip
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdPrefs
import dev.openboxauto.obd.ObdSource
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Currency
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Diario dei viaggi: ogni sessione dell'auto ([Trip]) diventa una riga con ore, chilometri,
 * velocita', auto del garage e, se l'auto li da', litri e costo stimati. Un viaggio va dalla prima
 * partenza all'ultimo arresto; soste brevi unite e manovre scartate come dice [TripRules].
 *
 * Resta sul telefono. Nel diario non entrano mai coordinate: con i luoghi accesi ([placesOn],
 * spento di base) si chiede al Geocoder di sistema il comune di partenza e di arrivo, dando la
 * posizione arrotondata a circa un chilometro, e si salva solo quel nome.
 *
 * [Trip] chiama sul thread principale; database e Geocoder girano in un thread solo, in ordine.
 */
object TripLog {
    const val KEY_ON = "trip_log"
    const val KEY_PLACES = "trip_log_places"
    /** Solo prove: registra anche i viaggi del percorso finto e del simulatore OBD. */
    const val KEY_TEST = "trip_log_test"
    /** Solo prove: un diario a parte ([TEST_DB]), che quello vero non lo vede nessuno. */
    const val KEY_TEST_DB = "trip_log_testdb"
    private const val TEST_DB = "trips-test.db"

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "DiarioViaggi").apply { isDaemon = true } }
    @Volatile private var store: TripStore? = null
    private var journal: TripJournal? = null

    /** Cambia a ogni scrittura: le schede rileggono i totali solo allora. */
    @Volatile var version = 0
        private set
    /** Riga del viaggio in corso, 0 se l'auto non e' collegata. */
    @Volatile var currentId = 0L
        private set

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ON, true)

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ON, on).apply()
        Diag.log("Diario dei viaggi ${if (on) "acceso" else "spento"}")
    }

    fun placesOn(context: Context): Boolean = prefs(context).getBoolean(KEY_PLACES, false)

    fun setPlaces(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_PLACES, on).apply()
        if (!on) { first = null; latest = null }
        // Accesi a viaggio gia' partito: di qui in poi c'e' l'arrivo, la partenza non si sa piu'.
        else if (Trip.departed) fromFound = true
        Diag.log("Diario dei viaggi: luoghi ${if (on) "accesi" else "spenti"}")
    }

    fun store(context: Context): TripStore = store ?: synchronized(this) {
        store ?: (if (prefs(context).getBoolean(KEY_TEST_DB, false)) TripStore(context.applicationContext, TEST_DB) else TripStore(context.applicationContext)).also { store = it }
    }

    /** Solo prove: passa al diario di prova o torna a quello vero, e allora quello di prova si cancella. */
    fun useTestStore(context: Context, on: Boolean) {
        prefs(context).edit().apply { if (on) putBoolean(KEY_TEST_DB, true) else remove(KEY_TEST_DB) }.commit()
        run("diario di prova") {
            synchronized(this) { store?.close(); store = null; journal = null; currentId = 0L }
            if (!on) context.applicationContext.deleteDatabase(TEST_DB)
            version++
        }
        Diag.log("Diario dei viaggi: ${if (on) "di prova" else "vero"}")
    }

    // ---- registrazione (da Trip e MotionMonitor) ----

    /** Nella sessione c'e' stata una guida finta: i suoi numeri non sono un viaggio vero. */
    private var simulated = false
    private var price: FuelPrefs.Price? = null
    /** Posizioni arrotondate, solo in memoria e solo con i luoghi accesi. */
    private var first: Pair<Double, Double>? = null
    private var latest: Pair<Double, Double>? = null
    /** Partenza gia' trovata: finche' manca (senza rete) si richiede a ogni salvataggio. */
    @Volatile private var fromFound = false

    fun begin(context: Context) {
        simulated = false; price = null; first = null; latest = null; fromFound = false; chosenNow = null
        val app = context.applicationContext
        run("inizio") { (journal ?: TripJournal(store(app)).also { journal = it }).begin(); currentId = 0L }
    }

    fun markSimulated() { simulated = true }

    fun onPosition(context: Context, loc: Location) {
        if (!placesOn(context)) return
        val p = (loc.latitude * 100).roundToInt() / 100.0 to (loc.longitude * 100).roundToInt() / 100.0
        if (first == null) first = p
        latest = p
    }

    /**
     * Il viaggio di adesso, ogni minuto e alla fine ([ended]). [firstMove] e [lastMove] sono la
     * prima partenza e l'ultimo arresto (0 = mai partiti: niente da scrivere).
     */
    fun onTrip(context: Context, s: Trip.Snapshot, firstMove: Long, lastMove: Long, ended: Boolean) {
        val app = context.applicationContext
        if (ObdPrefs.source(app).kind == ObdSource.Kind.SIMULATOR) simulated = true
        val record = firstMove != 0L && enabled(app) && (!simulated || prefs(app).getBoolean(KEY_TEST, false))
        if (record) {
            val fuel = FuelTrip.session()
            // A sessione finita l'adattatore e' gia' lasciato: il carburante detto dall'auto non c'e' piu'.
            if (fuel != null && (!ended || price == null)) {
                FuelPrices.refreshIfDue(app)
                FuelPrefs.price(app, FuelCalc.car(app, Obd.state).type)?.let { price = it }
            }
            val car = Garage.current(app)
            val p = price
            val live = TripRecord(start = firstMove, end = lastMove, drivingMs = s.drivingMs, meters = s.meters, maxKmh = s.maxKmh,
                carId = car?.id, carName = car?.let(::carName), liters = fuel?.first, fuelMeters = fuel?.second ?: 0.0,
                pricePerLiter = p?.perLiter,
                currency = p?.let { if (it.day != null) "EUR" else runCatching { Currency.getInstance(Locale.getDefault()).currencyCode }.getOrNull() })
            val askFrom = first.takeIf { !fromFound && placesOn(app) }
            val askTo = latest.takeIf { ended && placesOn(app) }
            run("salvataggio") {
                val j = journal ?: return@run
                j.update(live)
                currentId = j.currentId
                version++
                if (askFrom != null) placeName(app, askFrom)?.let { fromFound = true; j.places(from = it); version++ }
                if (askTo != null) placeName(app, askTo)?.let { j.places(to = it); version++ }
            }
        }
        if (ended) {
            first = null; latest = null
            run("fine") {
                currentId = 0L
                version++
                GarageReminder.check(app) // i chilometri di questo viaggio possono aver fatto arrivare una scadenza
            }
        }
    }

    private fun run(what: String, block: () -> Unit) = worker.execute {
        try { block() } catch (e: Exception) { Diag.error("diario dei viaggi ($what)", e) }
    }

    /** Nome dell'auto senza mai ripiegare sulla targa, come fa [Garage.Car.title]: il diario si esporta. */
    fun carName(car: Garage.Car): String? = car.name.ifBlank {
        listOf(car.effectiveMake, car.model).filter { it.isNotBlank() }.joinToString(" ")
    }.ifBlank { null }

    /** Il comune, mai la via; null senza rete o senza risposta. Bloccante. */
    private fun placeName(context: Context, p: Pair<Double, Double>): String? {
        if (!Geocoder.isPresent()) return null
        return try {
            @Suppress("DEPRECATION")
            Geocoder(context, Locale.getDefault()).getFromLocation(p.first, p.second, 1)?.firstOrNull()?.let { it.locality ?: it.subAdminArea }
        } catch (e: Exception) {
            Diag.log("Diario dei viaggi: localita' non trovata (${e.javaClass.simpleName})")
            null
        }
    }

    // ---- lettura e modifiche dell'utente ----

    fun month(context: Context, m: YearMonth, zone: ZoneId = ZoneId.systemDefault()): List<TripRecord> =
        store(context).trips(startOf(m, zone), startOf(m.plusMonths(1), zone))

    fun year(context: Context, year: Int, zone: ZoneId = ZoneId.systemDefault()): List<TripRecord> =
        store(context).trips(startOf(YearMonth.of(year, 1), zone), startOf(YearMonth.of(year + 1, 1), zone))

    private fun startOf(m: YearMonth, zone: ZoneId) = m.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

    private var totalsKey: Any? = null
    private var totals: TripTotals? = null

    /** Totali del mese in corso per la scheda dell'auto, che li chiede ogni secondo. */
    @Synchronized
    fun currentMonth(context: Context): TripTotals {
        val key = YearMonth.now() to version
        totals?.takeIf { key == totalsKey }?.let { return it }
        return TripTotals.of(month(context, key.first)).also { totals = it; totalsKey = key }
    }

    /** Viaggi partiti dal giorno [from] al giorno [to] compresi. */
    fun days(context: Context, from: LocalDate, to: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<TripRecord> =
        store(context).trips(from.atStartOfDay(zone).toInstant().toEpochMilli(), to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())

    fun setTag(context: Context, id: Long, tag: TripTag) = setTags(context, listOf(id), tag)

    fun setTags(context: Context, ids: Collection<Long>, tag: TripTag) {
        store(context).setTags(ids, tag)
        version++
        if (currentId != 0L && currentId in ids) setCurrentTag(tag)
    }

    fun setNote(context: Context, id: Long, note: String?) { store(context).setNote(id, note); version++ }

    /** Etichetta scelta in questa sessione per il viaggio in corso, anche prima di partire. */
    @Volatile private var chosenNow: TripTag? = null

    /** Etichetta il viaggio in corso (scheda Viaggio dell'auto). */
    fun setCurrentTag(tag: TripTag) {
        chosenNow = tag
        run("etichetta") { journal?.tag(tag); version++ }
    }

    private var tagKey: Any? = null
    private var tagNow = TripTag.NONE

    /** Etichetta del viaggio in corso; la scheda la chiede ogni secondo, il database solo se e' cambiato. */
    @Synchronized
    fun currentTag(context: Context): TripTag {
        chosenNow?.let { return it }
        val key = currentId to version
        if (key != tagKey) { tagNow = if (key.first == 0L) TripTag.NONE else store(context).get(key.first)?.tag ?: TripTag.NONE; tagKey = key }
        return tagNow
    }

    fun delete(context: Context, id: Long) {
        store(context).delete(id)
        version++
        Diag.log("Diario dei viaggi: un viaggio eliminato")
    }

    fun clearPlaces(context: Context) { store(context).clearPlaces(); version++ }

    fun restore(context: Context, trips: List<TripRecord>): Int = store(context).addAll(trips).also { version++ }
}
