package dev.openboxauto.obd

import android.content.Context
import android.os.SystemClock
import androidx.annotation.StringRes
import dev.openboxauto.Diag
import dev.openboxauto.Garage
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.RefuelReminder
import dev.openboxauto.Refuels
import dev.openboxauto.Trip
import dev.openboxauto.WidgetPrefs
import dev.openboxauto.tr
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

/**
 * Carburante per la scheda Consumi: rapporto stechiometrico aria/carburante (massa) e densita'
 * (g/l). Il GPL si conta in litri di liquido, come alla pompa.
 */
enum class FuelType(val key: String, val afr: Double, val density: Double, @StringRes val labelRes: Int) {
    PETROL("petrol", 14.7, 745.0, R.string.fuel_type_petrol),
    DIESEL("diesel", 14.5, 832.0, R.string.fuel_type_diesel),
    LPG("lpg", 15.5, 540.0, R.string.fuel_type_lpg),
    ETHANOL("ethanol", 9.0, 789.0, R.string.fuel_type_ethanol);

    val label: String get() = tr(labelRes)

    companion object {
        /** Quelli che si scelgono nel garage (l'etanolo solo se lo dice l'auto). */
        val choosable = listOf(PETROL, DIESEL, LPG)

        /** Anche di una doppia alimentazione ([DualFuel]): quello che si conta in litri. */
        fun of(key: String?): FuelType? = entries.firstOrNull { it.key == key } ?: DualFuel.of(key)?.type

        /**
         * Codice del PID 51 (SAE J1979): 1 benzina, 4 gasolio, 5 GPL, 3 etanolo, 9-14 bifuel
         * (quello in uso adesso), 17-19 ibride. Metano (6, 13) ed elettrico non si contano in litri.
         */
        fun ofSae(code: Int?): FuelType? = when (code) {
            1, 9, 17 -> PETROL
            4, 19, 23 -> DIESEL
            5, 7, 12, 14 -> LPG
            3, 11, 18 -> ETHANOL
            else -> null
        }
    }
}

/**
 * Auto con due alimentazioni, in [Garage.Car.fuel] come una sola chiave. [type] e' il carburante dei consumi, dei prezzi e
 * dei distributori: a gas quello che si usa quasi sempre (a benzina si parte e basta), nelle plug-in l'unico in litri.
 */
enum class DualFuel(val key: String, val type: FuelType, @StringRes val labelRes: Int) {
    PETROL_ELECTRIC("petrol+electric", FuelType.PETROL, R.string.fuel_type_petrol_electric),
    DIESEL_ELECTRIC("diesel+electric", FuelType.DIESEL, R.string.fuel_type_diesel_electric),
    PETROL_LPG("petrol+lpg", FuelType.LPG, R.string.fuel_type_petrol_lpg);

    /** Si ricarica dalla presa. */
    val plugIn: Boolean get() = this != PETROL_LPG
    /** Due serbatoi: il livello che da' l'auto e' quello della benzina, non quello del gas. */
    val twoTanks: Boolean get() = this == PETROL_LPG

    companion object {
        fun of(key: String?): DualFuel? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Consumo dai dati dell'adattatore, in litri all'ora, dalla fonte migliore che l'auto da':
 * 1. consumo dichiarato dalla centralina (PID 5E), il piu' preciso, ma poche auto lo danno;
 * 2. flusso d'aria (MAF, PID 10): aria / (rapporto stechiometrico × lambda) / densita';
 * 3. pressione nel collettore, giri e temperatura dell'aria (MAP, PID 0B, 0C, 0F) con la
 *    cilindrata del garage: aria = densita' dell'aria × cilindrata × giri/2 × riempimento.
 * Lambda (PID 44) se l'auto la da', se no 1: per il gasolio, che brucia con aria in eccesso,
 * senza lambda il consumo dal flusso d'aria risulta piu' alto del vero.
 */
object FuelCalc {

    enum class Method { RATE, MASS, MAF, MAP, NONE }

    /** Riempimento dei cilindri stimato per il metodo MAP (motore aspirato medio). */
    private const val VE = 0.85
    /** Costante dei gas per l'aria secca, J/(kg·K). */
    private const val R_AIR = 287.05
    /** Sotto questa velocita' (km/h) il consumo istantaneo e' in litri all'ora. */
    const val MOVING_KMH = 3.0

    private val MAP_PIDS = setOf(ObdPid.MAP.pid, ObdPid.RPM.pid, ObdPid.INTAKE.pid)

    fun method(supported: Set<Int>?, cc: Int): Method = when {
        supported == null -> Method.NONE
        ObdPid.FUEL_RATE.pid in supported -> Method.RATE
        ObdPid.FUEL_MASS.pid in supported -> Method.MASS
        ObdPid.MAF.pid in supported -> Method.MAF
        supported.containsAll(MAP_PIDS) && cc > 0 -> Method.MAP
        else -> Method.NONE
    }

    /** L'auto da' pressione, giri e temperatura ma nel garage manca la cilindrata. */
    fun needsDisplacement(supported: Set<Int>?, cc: Int): Boolean =
        supported != null && ObdPid.FUEL_RATE.pid !in supported && ObdPid.FUEL_MASS.pid !in supported && ObdPid.MAF.pid !in supported &&
            supported.containsAll(MAP_PIDS) && cc <= 0

    /**
     * Valori da leggere per la scheda: velocita', livello del carburante e quelli del metodo.
     * Prima di sapere cosa da' l'auto, tutti i candidati (quelli che mancano non si leggono).
     */
    fun wantedPids(context: Context, supported: Set<Int>?): Set<ObdPid> {
        val base = setOf(ObdPid.SPEED, ObdPid.FUEL, ObdPid.RPM)
        if (supported == null) return base + setOf(ObdPid.FUEL_RATE, ObdPid.FUEL_MASS, ObdPid.MAF, ObdPid.MAP, ObdPid.INTAKE, ObdPid.LAMBDA)
        return base + when (method(supported, Garage.current(context)?.engineCc ?: 0)) {
            Method.RATE -> emptySet()
            Method.MASS -> setOf(ObdPid.FUEL_MASS)
            Method.MAF -> setOf(ObdPid.MAF, ObdPid.LAMBDA)
            Method.MAP -> setOf(ObdPid.MAP, ObdPid.INTAKE, ObdPid.LAMBDA)
            Method.NONE -> emptySet()
        }
    }

    /** Carburante e misure dell'auto in uso; [guessed] = nessuno l'ha detto, si suppone benzina. */
    data class Car(val type: FuelType, val guessed: Boolean, val cc: Int, val tankL: Int, val twoTanks: Boolean = false)

    fun car(context: Context, s: Obd.State): Car {
        val g = Garage.current(context)
        val chosen = FuelType.of(g?.fuel)
        val fromCar = FuelType.ofSae(s.fuelType)
        return Car(chosen ?: fromCar ?: FuelType.PETROL, chosen == null && fromCar == null, g?.engineCc ?: 0, g?.tankL ?: 0,
            DualFuel.of(g?.fuel)?.twoTanks == true)
    }

    /** Litri all'ora adesso; 0 a motore spento, null se mancano i dati. */
    fun litersPerHour(values: Map<Int, Double>, method: Method, car: Car): Double? {
        val rpm = values[ObdPid.RPM.pid]
        if (rpm != null && rpm < 1) return 0.0
        val lambda = values[ObdPid.LAMBDA.pid]?.takeIf { it in 0.5..4.0 } ?: 1.0
        return when (method) {
            Method.RATE -> values[ObdPid.FUEL_RATE.pid]
            Method.MASS -> values[ObdPid.FUEL_MASS.pid]?.let { it / car.type.density * 3600 }
            Method.MAF -> values[ObdPid.MAF.pid]?.let { air(it, lambda, car.type) }
            Method.MAP -> {
                val map = values[ObdPid.MAP.pid]
                val iat = values[ObdPid.INTAKE.pid]
                if (map == null || rpm == null || iat == null || car.cc <= 0) null
                else air(map * 1000 * (car.cc / 1e6) * VE * rpm / 120 / (R_AIR * (iat + 273.15)) * 1000, lambda, car.type)
            }
            Method.NONE -> null
        }
    }

    /** Grammi d'aria al secondo -> litri di carburante all'ora. */
    private fun air(gramsPerSecond: Double, lambda: Double, type: FuelType): Double =
        gramsPerSecond / (type.afr * lambda) / type.density * 3600

    /** Litri all'ora con lo stato dell'adattatore adesso; null se non collegato o senza dati. */
    fun litersPerHour(context: Context, s: Obd.State): Double? {
        if (s.status != Obd.Status.CONNECTED) return null
        val car = car(context, s)
        return litersPerHour(s.values, method(s.supported, car.cc), car)
    }
}

/** Unita' del consumo: litri per 100 km, km per litro o miglia per gallone (USA o imperiale). */
enum class FuelUnit(val litersPerVolume: Double, val miles: Boolean) {
    L100(1.0, false), KML(1.0, false), MPG_US(3.785411784, true), MPG_UK(4.54609, true);

    /** Consumo nell'unita' da quello in l/100 km. */
    fun economy(l100: Double): Double = when (this) {
        L100 -> l100
        KML -> perVolume(100 / l100)
        MPG_US, MPG_UK -> perVolume(100 / l100 / Trip.KM_PER_MILE * litersPerVolume)
    }

    /** In rilascio il consumo e' zero e la strada per litro infinita: si mostra il massimo, non 0. */
    private fun perVolume(v: Double): Double = if (v in 0.0..MAX_PER_VOLUME) v else MAX_PER_VOLUME

    val economyLabel: String get() = when (this) {
        L100 -> tr(R.string.fuel_unit_l100)
        KML -> tr(R.string.fuel_unit_kml)
        else -> tr(R.string.fuel_unit_mpg)
    }

    val volumeLabel: String get() = if (miles) tr(R.string.fuel_unit_gal) else tr(R.string.fuel_unit_l)
    val distanceLabel: String get() = if (miles) "mi" else "km"
    val perHourLabel: String get() = if (miles) tr(R.string.fuel_unit_galh) else tr(R.string.fuel_unit_lh)

    fun volume(liters: Double): Double = liters / litersPerVolume
    fun distance(km: Double): Double = if (miles) km / Trip.KM_PER_MILE else km

    companion object { private const val MAX_PER_VOLUME = 999.0 }
}

/** Scelte della scheda Consumi; prezzo sempre salvato per litro. */
object FuelPrefs {
    const val KEY_PRICE = "fuel_price"
    const val KEY_UNIT = "fuel_unit"
    const val KEY_RESET = "fuel_reset"
    const val UNIT_AUTO = "auto"
    val units = listOf(UNIT_AUTO, "l100", "kml", "mpg")

    /** Paesi dove si dice "km al litro" (Giappone, India, America Latina, sud-est asiatico). */
    private val KML_COUNTRIES = setOf("JP", "IN", "BR", "AR", "MX", "CO", "CL", "PE", "VE", "EC", "BO", "PY", "UY",
        "PH", "ID", "TH", "BD", "PK", "NP", "LK", "CR", "GT", "HN", "NI", "SV", "PA", "DO")

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    fun isKey(key: String?) = key == KEY_PRICE || key == KEY_UNIT || key == KEY_RESET || key == FuelPrices.KEY_ON || key == FuelCountries.KEY_PETROL

    /** Prezzo al litro da usare; [day] = giorno dei dati aperti e [source] chi li pubblica, null se scritto a mano. */
    data class Price(val perLiter: Double, val day: java.time.LocalDate?, val source: String? = null)

    /** Quello scritto a mano vince sempre; se no l'ultimo trovato nei dati aperti per il carburante. */
    fun price(context: Context, type: FuelType): Price? =
        manualPerLiter(context)?.let { Price(it, null) }
            ?: FuelPrices.get(context, type)?.let { Price(it.perLiter, it.day, it.country.source) }

    /** Prezzo al litro scritto a mano, null se non impostato. */
    fun manualPerLiter(context: Context): Double? =
        prefs(context).getFloat(KEY_PRICE, 0f).toDouble().takeIf { it > 0 }

    fun setPricePerLiter(context: Context, price: Double?) {
        prefs(context).edit().apply { if (price == null || price <= 0) remove(KEY_PRICE) else putFloat(KEY_PRICE, price.toFloat()) }.apply()
    }

    fun unitChoice(context: Context): String = prefs(context).getString(KEY_UNIT, null)?.takeIf { it in units } ?: UNIT_AUTO

    fun setUnitChoice(context: Context, choice: String) {
        prefs(context).edit().putString(KEY_UNIT, choice).apply()
    }

    /** Unita' da usare: quella scelta, se no secondo il paese (miglia -> mpg, km/l dove si usa). */
    fun unit(context: Context): FuelUnit = unit(context, unitChoice(context))

    private fun unit(context: Context, choice: String): FuelUnit {
        val country = Locale.getDefault().country.uppercase(Locale.ROOT)
        val mpg = if (country == "GB") FuelUnit.MPG_UK else FuelUnit.MPG_US
        return when (choice) {
            "l100" -> FuelUnit.L100
            "kml" -> FuelUnit.KML
            "mpg" -> mpg
            else -> when {
                Trip.miles(context) -> mpg
                country in KML_COUNTRIES -> FuelUnit.KML
                else -> FuelUnit.L100
            }
        }
    }

    fun unitLabel(context: Context, choice: String): String = when (choice) {
        "l100" -> tr(R.string.fuel_unit_l100)
        "kml" -> tr(R.string.fuel_unit_kml)
        "mpg" -> tr(R.string.fuel_unit_mpg)
        else -> tr(R.string.fuel_unit_auto, unit(context, UNIT_AUTO).economyLabel)
    }

    /** Il viaggio dei consumi riparte a ogni collegamento dell'auto (true) o solo a mano. */
    fun autoReset(context: Context): Boolean = prefs(context).getString(KEY_RESET, null) != "manual"

    fun setAutoReset(context: Context, on: Boolean) {
        prefs(context).edit().putString(KEY_RESET, if (on) "auto" else "manual").apply()
    }

    /** Scheda accesa sull'auto o sul telefono: solo allora si leggono i valori del consumo. */
    fun cardEnabled(context: Context): Boolean =
        "fuel" in WidgetPrefs.enabledIds(context, false) || "fuel" in WidgetPrefs.enabledIds(context, true)

    /** "1,85 €" nella valuta del paese; [euro]: i prezzi del MIMIT, qualunque sia la lingua. */
    fun money(amount: Double, euro: Boolean = false, decimals: Int = 2): String = runCatching {
        NumberFormat.getCurrencyInstance().apply {
            if (euro) currency = java.util.Currency.getInstance("EUR")
            minimumFractionDigits = decimals
            maximumFractionDigits = decimals
        }.format(amount)
    }.getOrDefault(String.format(Locale.getDefault(), "%.${decimals}f", amount))

    /** Giorno breve nel formato della lingua ("21/12"). */
    fun shortDay(day: java.time.LocalDate): String = day.format(java.time.format.DateTimeFormatter.ofPattern(
        android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "dM"), Locale.getDefault()))
}

/**
 * Viaggio dei consumi: litri usati e chilometri (gli stessi della scheda Viaggio, [Trip]), con
 * la storia a intervalli per il grafico. Lo alimenta [dev.openboxauto.car.MotionMonitor] a ogni
 * lettura dell'adattatore, per tutta la sessione dell'auto. Riparte a ogni sessione o solo a
 * mano ([FuelPrefs.autoReset]); si salva ogni [SAVE_EVERY_MS] e alla fine della sessione.
 *
 * Il grafico ha al piu' [MAX_BUCKETS] intervalli: il primo di un minuto; quando sono troppi si
 * uniscono a due a due e l'intervallo raddoppia, cosi' c'e' sempre tutto il viaggio.
 * Tutto sul thread principale.
 */
object FuelTrip {
    private const val KEY = "fuel_trip"
    /** Media degli ultimi viaggi lunghi (l/100 km): l'autonomia la usa finche' il viaggio e' corto. */
    private const val KEY_AVG = "fuel_avg"
    const val MAX_BUCKETS = 48
    private const val FIRST_BUCKET_MS = 60_000L
    private const val SAVE_EVERY_MS = 30_000L
    /** Due letture piu' distanti di cosi': il tratto in mezzo non si conta. */
    private const val GAP_MS = 3_000L
    /** Media del viaggio solo da questa distanza (prima e' troppo ballerina). */
    const val MIN_AVG_M = 300.0
    /** Autonomia con la media del viaggio solo da qui, se no con quella dei viaggi prima. */
    private const val RANGE_AVG_M = 3_000.0
    private const val LONG_AVG_M = 5_000.0

    data class Snapshot(
        val active: Boolean,
        val startWall: Long,
        val liters: Double,
        val meters: Double,
        /** Litri e metri di ogni intervallo, dal primo; l'ultimo e' quello in corso. */
        val buckets: List<Pair<Double, Double>>,
        val bucketMs: Long,
    ) {
        val avgL100: Double? get() = if (meters >= MIN_AVG_M) liters / (meters / 1000) * 100 else null
    }

    private var loaded = false
    private var active = false
    private var startWall = 0L
    private var liters = 0.0
    private var meters = 0.0
    private val buckets = ArrayList<DoubleArray>()
    private var bucketMs = FIRST_BUCKET_MS
    private var bucketStart = 0L
    private var lastAt = 0L
    private var lastTripM = -1.0
    private var lastLph = 0.0
    private var lastSave = 0L
    /** Litri e metri di questa sessione dell'auto, che l'azzeramento a mano non tocca (diario, [dev.openboxauto.TripLog]). */
    private var session: Pair<Double, Double>? = null

    /** Null se in questa sessione l'auto non ha mai dato il consumo. */
    @Synchronized
    fun session(): Pair<Double, Double>? = session

    @Synchronized
    fun snapshot(context: Context): Snapshot {
        load(context)
        return Snapshot(active, startWall, liters, meters, buckets.map { it[0] to it[1] }, bucketMs)
    }

    /** Media per l'autonomia: quella del viaggio se e' abbastanza lungo, se no quella dei viaggi prima. */
    fun rangeAvgL100(context: Context, s: Snapshot): Double? =
        s.avgL100?.takeIf { s.meters >= RANGE_AVG_M }
            ?: LauncherPrefs.prefs(context).getFloat(KEY_AVG, 0f).toDouble().takeIf { it > 0 }
            ?: s.avgL100

    @Synchronized
    fun onSessionStart(context: Context) {
        load(context)
        if (FuelPrefs.autoReset(context) || startWall == 0L) clear()
        active = true
        session = null
        lastAt = 0L
        lastTripM = -1.0
        bucketStart = SystemClock.elapsedRealtime()
        if (buckets.isNotEmpty()) buckets.add(DoubleArray(2)) // nuova sessione, nuovo intervallo
        if (buckets.size > MAX_BUCKETS) merge()
        save(context)
    }

    @Synchronized
    fun onSessionStop(context: Context) {
        if (!active) return
        active = false
        save(context)
        Diag.log("Consumi: viaggio di %.2f km, %.2f l%s".format(Locale.ROOT, meters / 1000, liters,
            snapshot(context).avgL100?.let { ", %.1f l/100 km".format(Locale.ROOT, it) } ?: ""))
    }

    /** Azzerato a mano da Configura. */
    @Synchronized
    fun reset(context: Context) {
        load(context)
        clear()
        lastAt = 0L
        lastTripM = -1.0
        bucketStart = SystemClock.elapsedRealtime()
        save(context)
        Diag.log("Consumi: viaggio azzerato")
    }

    private fun clear() {
        startWall = System.currentTimeMillis()
        liters = 0.0; meters = 0.0
        buckets.clear()
        bucketMs = FIRST_BUCKET_MS
    }

    /**
     * Una lettura dell'adattatore: il carburante dalla lettura prima (consumo medio dei due
     * istanti per il tempo passato) e la strada fatta intanto (dal viaggio di [Trip]).
     */
    fun onObd(context: Context) = onReading(context) { FuelCalc.litersPerHour(context, Obd.state) }

    /** [litersPerHour] si calcola solo se la lettura serve; null = l'auto non lo dice adesso. */
    @Synchronized
    internal fun onReading(context: Context, litersPerHour: () -> Double?) {
        if (!active) return
        val now = SystemClock.elapsedRealtime()
        val dt = now - lastAt
        if (lastAt != 0L && dt < 500) return // piu' avvisi per lo stesso giro, o cruscotto a lancette
        val lph = litersPerHour()
        if (lph == null) { lastAt = 0L; return }
        val tripM = Trip.snapshot(context)?.takeIf { it.active }?.meters ?: -1.0
        val first = lastAt == 0L || dt > GAP_MS
        val dm = if (tripM >= 0 && lastTripM >= 0 && tripM >= lastTripM) tripM - lastTripM else 0.0
        val mean = (lph + lastLph) / 2
        lastAt = now
        lastTripM = tripM
        lastLph = lph
        if (first) return
        val dl = mean * dt / 3_600_000.0
        liters += dl
        meters += dm
        session = ((session?.first ?: 0.0) + dl) to ((session?.second ?: 0.0) + dm)
        if (buckets.isEmpty()) { buckets.add(DoubleArray(2)); bucketStart = now }
        if (now - bucketStart >= bucketMs) {
            buckets.add(DoubleArray(2))
            bucketStart = now
            if (buckets.size > MAX_BUCKETS) merge()
        }
        buckets.last().let { it[0] += dl; it[1] += dm }
        if (now - lastSave >= SAVE_EVERY_MS) save(context)
    }

    /** Intervalli uniti a due a due: meta' dei punti, ognuno lungo il doppio. */
    private fun merge() {
        val merged = buckets.chunked(2).map { p -> DoubleArray(2).also { m -> p.forEach { m[0] += it[0]; m[1] += it[1] } } }
        buckets.clear()
        buckets.addAll(merged)
        bucketMs *= 2
    }

    private fun save(context: Context) {
        lastSave = SystemClock.elapsedRealtime()
        val o = JSONObject().put("v", 1).put("start", startWall).put("l", liters).put("m", meters).put("bms", bucketMs)
            .put("b", JSONArray().apply { buckets.forEach { put(JSONArray().put(it[0]).put(it[1])) } })
        val e = LauncherPrefs.prefs(context).edit().putString(KEY, o.toString())
        if (meters >= LONG_AVG_M) e.putFloat(KEY_AVG, (liters / (meters / 1000) * 100).toFloat())
        e.apply()
    }

    private fun load(context: Context) {
        if (loaded) return
        loaded = true
        runCatching {
            val o = JSONObject(LauncherPrefs.prefs(context).getString(KEY, null) ?: return)
            if (o.optInt("v") != 1) return
            startWall = o.optLong("start")
            liters = o.optDouble("l", 0.0)
            meters = o.optDouble("m", 0.0)
            bucketMs = o.optLong("bms", FIRST_BUCKET_MS).coerceAtLeast(FIRST_BUCKET_MS)
            val a = o.optJSONArray("b") ?: JSONArray()
            buckets.clear()
            for (i in 0 until a.length()) a.optJSONArray(i)?.let { buckets.add(doubleArrayOf(it.optDouble(0, 0.0), it.optDouble(1, 0.0))) }
        }.onFailure { Diag.error("viaggio dei consumi illeggibile", it) }
    }
}

/**
 * Tutto quello che mostra la scheda Consumi, gia' calcolato (anche per le anteprime finte).
 * Consumi in l/100 km e volumi in litri: l'unita' scelta la applica la scheda.
 */
data class FuelData(
    /** Consumo istantaneo in l/100 km quando si va, null da fermi o senza dati. */
    val nowL100: Double?,
    /** Litri all'ora adesso (da fermi si mostra questo). */
    val nowLph: Double?,
    val trip: FuelTrip.Snapshot,
    /** Litri nel serbatoio (livello × capacita'), null senza capacita' o livello. */
    val tankLeftL: Double?,
    val rangeKm: Double?,
    /** Livello del carburante in percentuale, se l'auto lo da'. */
    val levelPct: Double?,
    /** Costo del viaggio, null senza prezzo. */
    val cost: Double?,
    val unit: FuelUnit,
    /** Giorno del prezzo se viene dal MIMIT, null se e' scritto a mano. */
    val priceDay: java.time.LocalDate? = null,
    /** La stima e' corretta sui pieni dell'utente ([dev.openboxauto.Refuels]): la scheda lo dice. */
    val corrected: Boolean = false,
) {
    companion object {
        fun of(context: Context, s: Obd.State): FuelData {
            val fix = correction(context)
            val lph = FuelCalc.litersPerHour(context, s)?.times(fix ?: 1.0)
            val kmh = s.values[ObdPid.SPEED.pid]?.takeIf { s.status == Obd.Status.CONNECTED } ?: Trip.gpsKmh()
            val now = if (lph != null && kmh != null && kmh >= FuelCalc.MOVING_KMH) (lph / kmh * 100).coerceAtMost(99.9) else null
            val raw = FuelTrip.snapshot(context)
            val trip = if (fix == null) raw else raw.copy(liters = raw.liters * fix, buckets = raw.buckets.map { (l, m) -> l * fix to m })
            val car = FuelCalc.car(context, s)
            val level = s.values[ObdPid.FUEL.pid]?.takeIf { s.status == Obd.Status.CONNECTED }
            // Con due serbatoi il livello e' della benzina e il consumo del gas: niente autonomia.
            val left = if (level != null && car.tankL > 0 && !car.twoTanks) level / 100 * car.tankL else null
            val avg = FuelTrip.rangeAvgL100(context, raw)?.times(fix ?: 1.0)
            val range = if (left != null && avg != null && avg > 0) left / avg * 100 else null
            val price = FuelPrefs.price(context, car.type)
            val cost = price?.let { it.perLiter * trip.liters }
            return FuelData(now, lph, trip, left, range, level, cost, FuelPrefs.unit(context), price?.day, fix != null)
        }

        /** Correzione accesa dall'utente per l'auto in uso; mai sui dati del simulatore. */
        private fun correction(context: Context): Double? =
            if (!RefuelReminder.real(context)) null else Garage.current(context)?.let { Refuels.factor(context, it.id) }
    }
}
