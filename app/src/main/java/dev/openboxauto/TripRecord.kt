package dev.openboxauto

import androidx.annotation.StringRes
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/** Etichetta di un viaggio del diario; [key] e' il valore salvato. */
enum class TripTag(val key: String, @StringRes val labelRes: Int) {
    NONE("", R.string.triplog_tag_none),
    PERSONAL("personal", R.string.triplog_tag_personal),
    WORK("work", R.string.triplog_tag_work);

    companion object {
        fun of(key: String?): TripTag = entries.firstOrNull { it.key == key } ?: NONE
    }
}

/**
 * Un viaggio del diario ([TripLog]): solo il riepilogo, senza coordinate e senza i campioni OBD.
 * Quello che l'auto o il telefono non hanno dato e' null, mai zero.
 */
data class TripRecord(
    val id: Long = 0,
    /** Prima partenza e ultimo arresto (ora del telefono, ms): le attese a inizio e fine non contano. */
    val start: Long,
    val end: Long,
    val drivingMs: Long,
    val meters: Double,
    val maxKmh: Float,
    val carId: String? = null,
    val carName: String? = null,
    /** Litri calcolati dai dati dell'auto (stima), e i metri su cui c'erano quei dati. */
    val liters: Double? = null,
    val fuelMeters: Double = 0.0,
    val pricePerLiter: Double? = null,
    /** Valuta del prezzo, codice ISO. */
    val currency: String? = null,
    val tag: TripTag = TripTag.NONE,
    /** Localita' di partenza e arrivo, solo se l'utente ha acceso i luoghi. */
    val from: String? = null,
    val to: String? = null,
    /** Nota breve dell'utente (il motivo del viaggio), al piu' [MAX_NOTE] lettere. */
    val note: String? = null,
) {
    /** Dalla partenza all'arrivo, soste brevi comprese; mai meno del tempo di guida. */
    val totalMs: Long get() = (end - start).coerceAtLeast(drivingMs)

    /** Media in movimento, con la stessa soglia della scheda Viaggio. */
    val avgKmh: Double? get() = if (drivingMs >= 60_000L && meters >= 200.0) meters / (drivingMs / 1000.0) * 3.6 else null

    val cost: Double? get() = if (liters != null && pricePerLiter != null) liters * pricePerLiter else null

    /** Consumo medio sul tratto coperto dai dati dell'auto. */
    val l100: Double? get() = if (liters != null && fuelMeters >= 300.0) liters / (fuelMeters / 1000) * 100 else null

    /** I dati dell'auto mancano per piu' di un decimo della strada: litri e costo sono solo di quel tratto. */
    val partialFuel: Boolean get() = liters != null && fuelMeters < meters * 0.9

    fun month(zone: ZoneId): YearMonth = YearMonth.from(Instant.ofEpochMilli(start).atZone(zone))

    companion object {
        const val MAX_NOTE = 80

        /** Una riga sola, senza spazi in piu'; vuota = null. */
        fun cleanNote(s: String?): String? = s?.replace(Regex("\\s+"), " ")?.trim()?.take(MAX_NOTE)?.trim()?.ifEmpty { null }
    }
}

/** Regole del diario: quando due tratti sono lo stesso viaggio e quando un viaggio non conta. */
object TripRules {
    /** Fermi meno di cosi' (rifornimento, caffe', consegna) il viaggio e' lo stesso. */
    const val SHORT_STOP_MS = 10 * 60_000L
    /** Sotto questa strada o questo tempo di guida non e' un viaggio (manovre in cortile). */
    const val MIN_METERS = 500.0
    const val MIN_DRIVING_MS = 60_000L
    /** L'orologio del telefono puo' essere corretto di poco fra due tratti. */
    private const val CLOCK_SLACK_MS = 60_000L

    fun significant(r: TripRecord) = r.meters >= MIN_METERS && r.drivingMs >= MIN_DRIVING_MS

    /** Due auto diverse, tutte e due note. */
    fun otherCar(a: TripRecord, b: TripRecord) = a.carId != null && b.carId != null && a.carId != b.carId

    fun sameTrip(prev: TripRecord, next: TripRecord) =
        !otherCar(prev, next) && next.start - prev.end in -CLOCK_SLACK_MS until SHORT_STOP_MS

    /** [prev] che continua con [next]: etichetta e partenza del primo, arrivo e prezzo del secondo. */
    fun merge(prev: TripRecord, next: TripRecord) = prev.copy(
        end = maxOf(prev.end, next.end),
        drivingMs = prev.drivingMs + next.drivingMs,
        meters = prev.meters + next.meters,
        maxKmh = maxOf(prev.maxKmh, next.maxKmh),
        carId = prev.carId ?: next.carId,
        carName = if (prev.carId == null || next.carName != null) next.carName else prev.carName,
        liters = if (prev.liters == null && next.liters == null) null else (prev.liters ?: 0.0) + (next.liters ?: 0.0),
        fuelMeters = prev.fuelMeters + next.fuelMeters,
        pricePerLiter = next.pricePerLiter ?: prev.pricePerLiter,
        currency = if (next.pricePerLiter != null) next.currency else prev.currency,
        to = next.to,
    )
}

/**
 * Scrive nel diario il viaggio in corso mentre si fa. Ogni aggiornamento salva la riga intera,
 * quindi se l'app viene chiusa di colpo si perde al piu' l'ultimo minuto; alla ripresa la sosta e'
 * breve e la sessione nuova continua lo stesso viaggio. Senza Android: lo provano i test.
 */
class TripJournal(private val store: Store) {

    interface Store {
        /** Il viaggio cominciato per ultimo, anche insignificante; null se il diario e' vuoto. */
        fun last(): TripRecord?
        fun insert(r: TripRecord): Long
        /** Riscrive tutto tranne etichetta e nota (le cambia l'utente); false se la riga non c'e' piu'. */
        fun save(r: TripRecord): Boolean
        fun setTag(id: Long, tag: TripTag)
        fun delete(id: Long)
    }

    /** Il viaggio di prima che questa sessione continua, com'era. */
    private var base: TripRecord? = null
    private var id = 0L
    private var from: String? = null
    private var to: String? = null
    /** Eliminato dall'utente mentre si guidava: per questa sessione basta cosi'. */
    private var dropped = false
    /** Etichetta scelta durante questa sessione, anche prima che ci sia la riga. */
    private var chosen: TripTag? = null

    /** Riga del viaggio in corso, 0 se non ce n'e' ancora una. */
    val currentId: Long get() = if (dropped) 0L else id

    /** Nuova sessione dell'auto. */
    fun begin() {
        base = null; id = 0L; from = null; to = null; dropped = false; chosen = null
    }

    /** L'utente etichetta il viaggio in corso; se non e' ancora partito vale appena c'e' la riga. */
    fun tag(tag: TripTag) {
        chosen = tag
        if (currentId != 0L) store.setTag(id, tag)
    }

    /** I numeri della sessione fin qui ([live] senza id, etichetta e luoghi). */
    fun update(live: TripRecord) {
        if (dropped) return
        if (id == 0L) {
            val last = store.last()
            if (last != null && TripRules.sameTrip(last, live)) {
                base = last; id = last.id
                chosen?.let { store.setTag(id, it) }
            }
            else {
                if (last != null && !TripRules.significant(last)) store.delete(last.id)
                id = store.insert(live.copy(tag = chosen ?: TripTag.NONE))
            }
        }
        val b = base
        if (b != null && TripRules.otherCar(b, live)) {
            // Il telaio letto a viaggio cominciato dice che l'auto e' un'altra: il viaggio di prima
            // torna com'era e questo diventa un viaggio suo.
            store.save(b)
            if (chosen != null) store.setTag(b.id, b.tag)
            base = null
            id = store.insert(live.copy(tag = chosen ?: TripTag.NONE))
        }
        write(live)
        lastLive = live
    }

    private var lastLive: TripRecord? = null

    /** Localita' trovate (null = non trovata, resta quella che c'era). */
    fun places(from: String? = null, to: String? = null) {
        if (from != null) this.from = from
        if (to != null) this.to = to
        if (id != 0L && !dropped) lastLive?.let(::write)
    }

    private fun write(live: TripRecord) {
        val own = live.copy(id = id, from = from, to = to)
        val r = base?.let { TripRules.merge(it, own) } ?: own
        if (!store.save(r)) dropped = true
    }
}

/** Somme di un gruppo di viaggi; accanto a litri e costo, quanti viaggi li avevano. */
data class TripTotals(
    val count: Int,
    val meters: Double,
    val drivingMs: Long,
    val liters: Double,
    val withLiters: Int,
    /** Viaggi con i dati del consumo solo su una parte della strada. */
    val partial: Int,
    /** Somma per valuta: di solito una sola. */
    val cost: Map<String, Double>,
    val withCost: Int,
) {
    companion object {
        fun of(trips: List<TripRecord>): TripTotals {
            val cost = LinkedHashMap<String, Double>()
            trips.forEach { t -> t.cost?.let { cost.merge(t.currency.orEmpty(), it, Double::plus) } }
            return TripTotals(trips.size, trips.sumOf { it.meters }, trips.sumOf { it.drivingMs },
                trips.sumOf { it.liters ?: 0.0 }, trips.count { it.liters != null }, trips.count { it.partialFuel },
                cost, trips.count { it.cost != null })
        }
    }
}
