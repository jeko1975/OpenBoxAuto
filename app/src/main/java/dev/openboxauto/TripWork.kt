package dev.openboxauto

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

/** Quanto si rimborsa per ogni chilometro (o miglio, [miles]), come l'ha scritto l'utente. */
data class TripRate(val perUnit: BigDecimal, val currency: String, val miles: Boolean)

/**
 * Tariffe del rimborso, una per auto (chiave vuota = viaggi senza auto). L'app non ne propone nessuna:
 * cambiano per auto, per anno e per legge. Stanno in una preferenza sola, quindi nel backup.
 * Senza Android in [encode], [decode] e [parse].
 */
object TripRates {
    const val KEY = "trip_rates"
    private val MAX = BigDecimal(1_000_000)

    fun all(context: Context): Map<String, TripRate> = decode(LauncherPrefs.prefs(context).getString(KEY, null))

    fun set(context: Context, carId: String?, rate: TripRate?) {
        val now = all(context).let { if (rate == null) it - carId.orEmpty() else it + (carId.orEmpty() to rate) }
        LauncherPrefs.prefs(context).edit().apply { if (now.isEmpty()) remove(KEY) else putString(KEY, encode(now)) }.apply()
    }

    fun encode(m: Map<String, TripRate>): String = JSONObject().apply {
        m.forEach { (car, r) -> put(car, JSONObject().put("rate", r.perUnit.toPlainString()).put("currency", r.currency).put("miles", r.miles)) }
    }.toString()

    fun decode(s: String?): Map<String, TripRate> = runCatching {
        val o = JSONObject(s ?: return emptyMap())
        o.keys().asSequence().mapNotNull { car ->
            val r = o.optJSONObject(car) ?: return@mapNotNull null
            val v = parse(r.optString("rate")) ?: return@mapNotNull null
            car to TripRate(v, r.optString("currency"), r.optBoolean("miles"))
        }.toMap()
    }.getOrDefault(emptyMap())

    /** "0,45" o "0.45", fino a cinque decimali; null se non e' un numero maggiore di zero. */
    fun parse(s: String): BigDecimal? = s.trim().takeIf { Regex("\\d{1,7}([.,]\\d{1,5})?").matches(it) }
        ?.replace(',', '.')?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 && it < MAX }
}

/**
 * Regola dell'utente (spenta di base): propone «Lavoro» per i viaggi non segnati partiti in certi giorni
 * e orari, con una certa auto o con tutte. Propone soltanto: la proposta si calcola quando si guarda il
 * diario e nel viaggio non si scrive niente finche' l'utente non conferma.
 */
data class TripRule(
    val on: Boolean = false,
    /** Auto del garage, null = tutte. */
    val carId: String? = null,
    val days: Set<DayOfWeek> = emptySet(),
    /** Minuti dalla mezzanotte, [from] compreso e [to] escluso. Uguali = tutto il giorno; [to] prima di [from] = a cavallo della mezzanotte. */
    val from: Int = 8 * 60,
    val to: Int = 18 * 60,
) {
    fun proposes(t: TripRecord, zone: ZoneId): Boolean {
        if (!on || t.tag != TripTag.NONE || (carId != null && t.carId != carId)) return false
        val at = Instant.ofEpochMilli(t.start).atZone(zone)
        val m = at.hour * 60 + at.minute
        if (from == to) return at.dayOfWeek in days
        if (from < to) return m in from until to && at.dayOfWeek in days
        // Turno di notte: dopo la mezzanotte vale il giorno in cui e' cominciato.
        return if (m >= from) at.dayOfWeek in days else m < to && at.dayOfWeek.minus(1) in days
    }

    fun encode(): String = JSONObject().put("on", on).putOpt("car", carId).put("days", JSONArray(days.map { it.value }.sorted()))
        .put("from", from).put("to", to).toString()

    companion object {
        const val KEY = "trip_rule"
        private const val DAY = 24 * 60

        fun get(context: Context): TripRule = decode(LauncherPrefs.prefs(context).getString(KEY, null))

        fun set(context: Context, r: TripRule) { LauncherPrefs.prefs(context).edit().putString(KEY, r.encode()).apply() }

        /** Una regola che non si legge e' una regola spenta. */
        fun decode(s: String?): TripRule = runCatching {
            val o = JSONObject(s ?: return TripRule())
            val days = o.getJSONArray("days").let { a -> (0 until a.length()).map { DayOfWeek.of(a.getInt(it)) }.toSet() }
            TripRule(o.getBoolean("on"), o.optString("car").ifEmpty { null }, days,
                o.getInt("from").also { require(it in 0 until DAY) }, o.getInt("to").also { require(it in 0 until DAY) })
        }.getOrDefault(TripRule())
    }
}

/** Somma di un gruppo di viaggi; la strada in decimi di km (o di miglio). */
data class TripSum(val count: Int = 0, val tenths: Long = 0, val drivingMs: Long = 0) {
    operator fun plus(o: TripSum) = TripSum(count + o.count, tenths + o.tenths, drivingMs + o.drivingMs)
    val distance: BigDecimal get() = BigDecimal.valueOf(tenths, 1)
}

/**
 * Totali di un periodo per etichetta e per auto, col rimborso. Senza Android: lo provano i test.
 *
 * Arrotondamenti, perche' chi controlla con la calcolatrice ritrovi gli stessi numeri: ogni viaggio si
 * arrotonda al decimo, come nel CSV e nell'elenco del PDF, e i totali sommano quei decimi; il rimborso di
 * un'auto e' i suoi chilometri di lavoro cosi' sommati per la tariffa, al centesimo (mezzo centesimo in su);
 * il totale somma quei centesimi. I viaggi non segnati e quelli personali non entrano mai nel rimborso.
 */
class TripSummary(val byTag: Map<TripTag, TripSum>, val cars: List<Car>) {

    /** Un'auto; [rate] null se non c'e' o se e' nell'altra unita' ([otherUnit]). */
    class Car(val id: String?, val name: String?, val byTag: Map<TripTag, TripSum>, val rate: TripRate?, val otherUnit: Boolean) {
        val work: TripSum get() = byTag[TripTag.WORK] ?: TripSum()
        val total: TripSum get() = byTag.values.fold(TripSum(), TripSum::plus)
        val amount: BigDecimal? get() = rate?.takeIf { work.count > 0 }?.let { money(work.distance.multiply(it.perUnit), it.currency) }
    }

    fun of(tag: TripTag): TripSum = byTag[tag] ?: TripSum()
    val work: TripSum get() = of(TripTag.WORK)

    /** Rimborso per valuta, di solito una sola; vuoto senza tariffe. */
    val amounts: Map<String, BigDecimal> get() = LinkedHashMap<String, BigDecimal>().apply {
        cars.forEach { c -> c.amount?.let { merge(c.rate!!.currency, it, BigDecimal::add) } }
    }

    /** Viaggi di lavoro che nel rimborso non ci sono perche' manca la tariffa della loro auto. */
    val workWithoutRate: TripSum get() = cars.filter { it.rate == null }.fold(TripSum()) { s, c -> s + c.work }

    companion object {
        private val METERS_PER_MILE = BigDecimal("1609.344")
        private val KM = BigDecimal(1000)

        fun tenths(meters: Double, miles: Boolean): Long =
            BigDecimal.valueOf(meters).multiply(BigDecimal.TEN).divide(if (miles) METERS_PER_MILE else KM, 0, RoundingMode.HALF_UP).toLong()

        /** Ai decimali della valuta: due per l'euro, nessuno per lo yen. */
        fun money(v: BigDecimal, currency: String): BigDecimal = v.setScale(
            runCatching { java.util.Currency.getInstance(currency).defaultFractionDigits }.getOrDefault(2).coerceAtLeast(0), RoundingMode.HALF_UP)

        /** La tariffa per un viaggio nell'unita' [miles]: una scritta per l'altra unita' non si converte e non vale. */
        fun usable(rates: Map<String, TripRate>, carId: String?, miles: Boolean): TripRate? = rates[carId.orEmpty()]?.takeIf { it.miles == miles }

        fun of(trips: List<TripRecord>, rates: Map<String, TripRate>, miles: Boolean): TripSummary {
            fun sums(l: List<TripRecord>) = l.groupBy { it.tag }.mapValues { (_, g) ->
                TripSum(g.size, g.sumOf { tenths(it.meters, miles) }, g.sumOf { it.drivingMs })
            }
            val cars = trips.groupBy { it.carId.orEmpty() }.map { (id, l) ->
                Car(id.ifEmpty { null }, l.sortedByDescending { it.start }.firstNotNullOfOrNull { it.carName }, sums(l),
                    usable(rates, id, miles), rates[id]?.let { it.miles != miles } ?: false)
            }.sortedWith(compareByDescending<Car> { it.work.tenths }.thenByDescending { it.total.tenths })
            return TripSummary(sums(trips), cars)
        }
    }
}
