package dev.openboxauto

import dev.openboxauto.obd.FuelUnit
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID
import kotlin.math.pow
import kotlin.math.round

/**
 * Un rifornimento scritto dall'utente nel registro di un'auto ([Refuels]). Litri e chilometri, anche dove
 * si mostrano galloni e miglia. Dove si e' fatto non si salva.
 */
data class Refuel(
    val id: String = UUID.randomUUID().toString(),
    /** Ora del telefono, ms; di un giorno passato si sa solo il giorno e vale mezzogiorno. */
    val at: Long,
    val liters: Double,
    /** Nella valuta [currency]; null = l'utente non li ha scritti. */
    val pricePerLiter: Double? = null,
    val total: Double? = null,
    val currency: String? = null,
    /** Chilometri dell'auto; null = non scritti. */
    val km: Double? = null,
    /** I chilometri erano una stima del diario ([CarKm.Origin.ESTIMATE]) lasciata com'era. */
    val kmGuess: Boolean = false,
    val full: Boolean = true,
    /** Prima di questo ne manca almeno uno. */
    val missedBefore: Boolean = false,
    /** [dev.openboxauto.obd.FuelType.key]; "" = non detto. */
    val fuel: String = "",
    /** Ultima modifica, ms: fra due copie dello stesso rifornimento vale la piu' recente. */
    val edited: Long = 0,
) {
    fun day(zone: ZoneId): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

    fun toJson(): JSONObject = JSONObject().put("id", id).put("at", at).put("liters", liters).putOpt("price", pricePerLiter)
        .putOpt("total", total).putOpt("currency", currency).putOpt("km", km).put("kmGuess", kmGuess)
        .put("full", full).put("missed", missedBefore).put("fuel", fuel).put("edited", edited)

    companion object {
        fun listToJson(list: List<Refuel>): JSONArray = JSONArray().apply { list.forEach { put(it.toJson()) } }

        /** Le righe senza senso si saltano. */
        fun listFromJson(a: JSONArray): List<Refuel> = (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            fun real(k: String) = o.optDouble(k).takeIf { it.isFinite() && it > 0 }
            Refuel(id = o.optString("id").ifEmpty { UUID.randomUUID().toString() }, at = o.optLong("at").takeIf { it > 0 } ?: return@mapNotNull null,
                liters = real("liters") ?: return@mapNotNull null, pricePerLiter = real("price"), total = real("total"),
                currency = o.optString("currency").takeIf { it.isNotEmpty() }, km = real("km"), kmGuess = o.optBoolean("kmGuess"),
                full = o.optBoolean("full", true), missedBefore = o.optBoolean("missed"), fuel = o.optString("fuel"), edited = o.optLong("edited"))
        }
    }
}

/**
 * Volume, prezzo e totale: se ne scrivono due e il terzo si calcola. Contano gli ultimi due scritti, cosi'
 * correggerne uno non cambia l'altro appena scritto. Nelle unita' che si vedono.
 */
class PumpValues(volume: Double? = null, price: Double? = null, total: Double? = null) {
    enum class Field(val decimals: Int) { VOLUME(2), PRICE(3), TOTAL(2) }

    private val values = mutableMapOf<Field, Double>()
    /** Scritti dall'utente, l'ultimo in fondo. */
    private val typed = ArrayList<Field>()
    /** Quello calcolato, se c'e'. */
    var computed: Field? = null
        private set

    init {
        volume?.let { values[Field.VOLUME] = it }
        price?.let { values[Field.PRICE] = it }
        total?.let { values[Field.TOTAL] = it }
        // Riaprendo un rifornimento: chi corregge il totale di solito aveva giusti i litri.
        listOf(Field.TOTAL, Field.PRICE, Field.VOLUME).filterTo(typed) { it in values }
        if (typed.size == 3) computed = typed.removeAt(0)
    }

    operator fun get(f: Field): Double? = values[f]

    /** L'utente ha scritto [value] in [f] (null = casella vuota); restituisce il campo da riscrivere, se ce n'e' uno. */
    fun type(f: Field, value: Double?): Field? {
        typed.remove(f)
        if (computed == f) computed = null
        if (value == null || value <= 0) values.remove(f) else { values[f] = value; typed.add(f) }
        while (typed.size > 2) typed.removeAt(0)
        if (typed.size < 2) return computed?.also { values.remove(it); computed = null }
        val third = Field.entries.first { it !in typed }
        val v = values[Field.VOLUME]; val p = values[Field.PRICE]; val t = values[Field.TOTAL]
        values[third] = rounded(when (third) {
            Field.VOLUME -> t!! / p!!
            Field.PRICE -> t!! / v!!
            Field.TOTAL -> v!! * p!!
        }, third.decimals)
        computed = third
        return third
    }

    companion object {
        fun rounded(v: Double, decimals: Int): Double = 10.0.pow(decimals).let { round(v * it) / it }

        /** "1,745" o "1.745"; null se non e' un numero. Il punto delle migliaia non si accetta: sarebbe un altro numero. */
        fun parse(s: String): Double? = s.trim().replace(',', '.').takeIf { t -> t.isNotEmpty() && t.all { it.isDigit() || it == '.' } && t.count { it == '.' } <= 1 }
            ?.toDoubleOrNull()?.takeIf { it.isFinite() }

        /** Alla pompa nel Regno Unito si comprano litri, anche se il consumo si dice in miglia per gallone. */
        fun litersPerVolume(u: FuelUnit): Double = if (u == FuelUnit.MPG_UK) 1.0 else u.litersPerVolume
    }
}

/** Da un pieno al pieno dopo: i litri messi in mezzo sono quelli consumati su quella strada. */
data class Stretch(val from: Refuel, val to: Refuel, val liters: Double, val km: Double, val cost: Double?, val currency: String?, val problem: Problem?) {
    enum class Problem {
        /** L'utente dice che ne manca uno. */
        MISSED,
        /** I chilometri tornano indietro, non vanno avanti o partono da un numero sbagliato ([RefuelMath.backward]). */
        BACKWARD,
        /** Carburanti diversi: i serbatoi sono due e la strada una. */
        MIXED,
        /** Un consumo che nessuna auto ha: un numero e' sbagliato o ne manca uno. */
        ABSURD,
    }

    /** Null dove i numeri non permettono il conto; se e' assurdo c'e', per farlo vedere. */
    val l100: Double? get() = if (problem == null || problem == Problem.ABSURD) liters / km * 100 else null
    /** Conta nelle medie. */
    val good: Boolean get() = problem == null
    /** Chilometri stimati a un capo: il consumo e' indicativo. */
    val guess: Boolean get() = from.kmGuess || to.kmGuess
}

/** I conti del registro, senza Android. */
object RefuelMath {
    /** Fuori di qui e' un errore: le ibride plug-in stanno sopra il minimo, i camper sotto il massimo. */
    val PLAUSIBLE_L100 = 1.0..35.0

    /** Dal piu' vecchio. Nello stesso giorno l'ordine lo danno i chilometri, se ci sono tutti: l'ora di un giorno passato non si sa. */
    fun sorted(list: List<Refuel>, zone: ZoneId): List<Refuel> = list.groupBy { it.day(zone) }.toSortedMap().values.flatMap { day ->
        if (day.all { it.km != null }) day.sortedWith(compareBy({ it.km }, { it.at })) else day.sortedBy { it.at }
    }

    /**
     * I tratti fra due pieni, [list] gia' in ordine. Quello che si mette prima del primo pieno non conta: non si sa
     * quanto c'era. Un pieno senza chilometri non chiude il tratto, i suoi litri vanno al prossimo.
     */
    fun stretches(list: List<Refuel>): List<Stretch> {
        val out = ArrayList<Stretch>()
        var from: Refuel? = null
        val put = ArrayList<Refuel>()
        val wrong = backward(list)
        for (r in list) {
            put += r
            if (!r.full || r.km == null) continue
            from?.let { out += stretch(it, put, wrong) }
            from = r
            put.clear()
        }
        return out
    }

    private fun stretch(from: Refuel, put: List<Refuel>, wrong: Set<String>): Stretch {
        val to = put.last()
        val liters = put.sumOf { it.liters }
        val km = to.km!! - from.km!!
        val kms = (listOf(from) + put).mapNotNull { it.km }
        val fuels = (listOf(from) + put).map { it.fuel }.filter { it.isNotEmpty() }.distinct()
        val currency = put.map { it.currency }.distinct().singleOrNull()
        val cost = if (currency != null && put.all { it.total != null }) put.sumOf { it.total!! } else null
        val problem = when {
            put.any { it.missedBefore } -> Stretch.Problem.MISSED
            km <= 0 || kms.zipWithNext().any { (a, b) -> b < a } || from.id in wrong || put.any { it.id in wrong } -> Stretch.Problem.BACKWARD
            fuels.size > 1 -> Stretch.Problem.MIXED
            liters / km * 100 !in PLAUSIBLE_L100 -> Stretch.Problem.ABSURD
            else -> null
        }
        return Stretch(from, to, liters, km, cost, currency.takeIf { cost != null }, problem)
    }

    /**
     * Rifornimenti coi chilometri che non tornano, per id. Dove tornano indietro uno dei due e' sbagliato: se quello
     * dopo supera anche il primo e' il secondo, troppo basso; se no il primo, troppo alto. Toglie di mezzo tutti e due i
     * tratti che lo toccano: quello che ne parte darebbe un consumo sbagliato ma credibile.
     */
    fun backward(list: List<Refuel>): Set<String> {
        val out = HashSet<String>()
        val l = list.filter { it.km != null }
        for (i in 1 until l.size) {
            val a = l[i - 1]; val b = l[i]
            if (b.km!! >= a.km!!) continue
            out += if ((l.getOrNull(i + 1)?.km ?: a.km) >= a.km) b.id else a.id
        }
        return out
    }
}

/** Riepilogo del registro di un'auto. Spese per valuta: di solito una sola. */
class RefuelSummary private constructor(
    /** Dal piu' vecchio. */
    val refuels: List<Refuel>,
    val stretches: List<Stretch>,
    /** Consumo medio dei tratti buoni dell'ultimo carburante, pesato sulla strada. */
    val avgL100: Double?,
    val byMonth: Map<YearMonth, Map<String, Double>>,
    val byYear: Map<Int, Map<String, Double>>,
    /** Rifornimenti senza prezzo per anno: la spesa di quell'anno e' piu' alta. */
    val unpriced: Map<Int, Int>,
    /** Costo al chilometro e sua valuta, sui tratti buoni di cui si sa la spesa. */
    val perKm: Pair<Double, String>?,
) {
    val last: Stretch? get() = stretches.lastOrNull()
    val good: List<Stretch> get() = stretches.filter { it.good }
    val byEnd: Map<String, Stretch> = stretches.associateBy { it.to.id }
    val backward: Set<String> = RefuelMath.backward(refuels)

    companion object {
        fun of(list: List<Refuel>, zone: ZoneId): RefuelSummary {
            val sorted = RefuelMath.sorted(list, zone)
            val stretches = RefuelMath.stretches(sorted)
            val good = stretches.filter { it.good }
            val same = good.lastOrNull()?.let { l -> good.filter { it.to.fuel == l.to.fuel } }.orEmpty()
            val currency = good.lastOrNull { it.cost != null }?.currency
            val paid = good.filter { it.cost != null && it.currency == currency }
            fun <K> spend(key: (Refuel) -> K): Map<K, Map<String, Double>> = sorted.filter { it.total != null }.groupBy(key)
                .mapValues { (_, l) -> l.groupBy { it.currency.orEmpty() }.mapValues { (_, c) -> c.sumOf { it.total!! } } }
            return RefuelSummary(sorted, stretches,
                avgL100 = if (same.isEmpty()) null else same.sumOf { it.liters } / same.sumOf { it.km } * 100,
                byMonth = spend { YearMonth.from(it.day(zone)) }, byYear = spend { it.day(zone).year },
                unpriced = sorted.filter { it.total == null }.groupingBy { it.day(zone).year }.eachCount(),
                perKm = if (paid.isEmpty()) null else paid.sumOf { it.cost!! } / paid.sumOf { it.km } to currency!!)
        }
    }
}

/**
 * Confronto fra il consumo reale dei pieni e quello stimato dall'OBD, che sta nel diario dei viaggi. La stima del
 * diario e' sempre quella non corretta: se no la correzione si correggerebbe da sola.
 */
class RefuelCheck private constructor(
    /** Tratti buoni con abbastanza strada coperta dai dati dell'auto. */
    val used: Int,
    /** Tratti buoni senza abbastanza dati dell'auto. */
    val skipped: Int,
    /** Consumi in l/100 km sulla stessa strada. */
    val estimate: Double,
    val real: Double,
) {
    /** Di quanto la stima e' piu' alta (o piu' bassa) del vero: 0,5 = del 50 %. */
    val error: Double? get() = if (used > 0) estimate / real - 1 else null

    /** Per quanto moltiplicare la stima; null finche' i pieni confrontati non bastano o se lo scarto non e' credibile. */
    val factor: Double? get() = if (used >= MIN_STRETCHES) (real / estimate).takeIf { it in FACTORS } else null

    companion object {
        const val MIN_STRETCHES = 3
        /** Sotto questa parte della strada i dati dell'auto non dicono il consumo del pieno. */
        const val MIN_COVERED = 0.6
        /** Contano i pieni piu' recenti: l'auto e la stagione cambiano. */
        const val MAX_STRETCHES = 10
        /** Un diesel senza lambda puo' risultare anche al triplo del vero. */
        val FACTORS = 0.2..2.5

        /** [trips] dell'auto; di un viaggio a cavallo di un pieno conta la parte di tempo che cade nel tratto. */
        fun of(stretches: List<Stretch>, trips: List<TripRecord>): RefuelCheck {
            var used = 0; var skipped = 0
            var est = 0.0; var real = 0.0; var road = 0.0
            for (s in stretches.filter { it.good && !it.guess }.takeLast(MAX_STRETCHES)) {
                var liters = 0.0; var km = 0.0
                for (t in trips) {
                    val l = t.liters ?: continue
                    val part = (minOf(t.end, s.to.at) - maxOf(t.start, s.from.at)).toDouble() / (t.end - t.start).coerceAtLeast(1)
                    if (part <= 0) continue
                    liters += l * part.coerceAtMost(1.0); km += t.fuelMeters / 1000 * part.coerceAtMost(1.0)
                }
                if (km < s.km * MIN_COVERED || liters <= 0) { skipped++; continue }
                used++
                est += liters; road += km; real += s.l100!! * km / 100
            }
            return RefuelCheck(used, skipped, if (road > 0) est / road * 100 else 0.0, if (road > 0) real / road * 100 else 0.0)
        }
    }
}
