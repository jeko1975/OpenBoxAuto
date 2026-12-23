package dev.openboxauto

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.roundToLong

/**
 * Una voce di manutenzione di un'auto del [Garage]: ogni quanti chilometri, ogni quanti mesi o tutti e
 * due (vale quello che arriva prima), contando dall'ultimo intervento. Gli intervalli li scrive l'utente:
 * l'app non ne propone, perche' cambiano da auto ad auto e stanno sul libretto.
 *
 * In km, anche dove si mostrano miglia. Sta nel JSON dell'auto (campo "upkeep"), accanto alle scadenze a
 * data ([Garage.Deadline]), che restano com'erano.
 */
data class Upkeep(
    val id: String = UUID.randomUUID().toString(),
    val kind: Kind,
    /** Nome della voce libera. */
    val name: String = "",
    /** 0 = i chilometri non contano. */
    val everyKm: Double = 0.0,
    /** 0 = il tempo non conta. */
    val everyMonths: Int = 0,
    val lastKm: Double? = null,
    val lastDate: LocalDate? = null,
) {
    enum class Kind(val json: String, val labelRes: Int) {
        SERVICE("service", R.string.garage_service),
        OIL("oil", R.string.upkeep_oil),
        FILTERS("filters", R.string.upkeep_filters),
        TYRES("tyres", R.string.upkeep_tyres),
        BELT("belt", R.string.upkeep_belt),
        CUSTOM("custom", R.string.upkeep_custom),
    }

    enum class State {
        /** Manca qualcosa per fare il conto: l'ultimo intervento o i chilometri dell'auto. */
        UNKNOWN,
        FAR, SOON, OVER,
    }

    /** Quanto manca (negativo = passata), per i chilometri e per il tempo; null dove non c'e' il conto. */
    data class Due(val kmLeft: Double?, val date: LocalDate?, val daysLeft: Long?, val state: State)

    /** Una voce col suo conto e i chilometri usati per farlo. */
    class Item(val car: Garage.Car, val upkeep: Upkeep, val due: Due, val km: CarKm.Value?)

    fun title(context: Context): String = name.takeIf { kind == Kind.CUSTOM && it.isNotBlank() } ?: context.getString(kind.labelRes)

    val dueKm: Double? get() = if (everyKm > 0 && lastKm != null) lastKm + everyKm else null
    val dueDate: LocalDate? get() = if (everyMonths > 0) lastDate?.plusMonths(everyMonths.toLong()) else null

    /** [nowKm] = chilometri dell'auto (null se non si sanno), [warnKm] = da quanti km si segnala. */
    fun due(nowKm: Double?, warnKm: Double, today: LocalDate = LocalDate.now()): Due {
        val km = if (nowKm != null) dueKm?.minus(nowKm) else null
        val days = dueDate?.let { ChronoUnit.DAYS.between(today, it) }
        val byKm = km?.roundToLong()?.let { if (it < 0) State.OVER else if (it <= warnKm) State.SOON else State.FAR } ?: State.UNKNOWN
        val byDate = days?.let { if (it < 0) State.OVER else if (it <= Garage.WARN_DAYS) State.SOON else State.FAR } ?: State.UNKNOWN
        return Due(km, dueDate, days, maxOf(byKm, byDate))
    }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("kind", kind.json).put("name", name)
        .put("km", everyKm).put("months", everyMonths).putOpt("lastKm", lastKm).putOpt("lastDate", lastDate?.toString())

    companion object {
        /** Preavviso in km, scelto dall'utente; uno per tutte le auto. */
        const val KEY_WARN = "garage_warn_km"

        fun fromJson(a: JSONArray?): List<Upkeep> = (0 until (a?.length() ?: 0)).mapNotNull { i ->
            val o = a?.optJSONObject(i) ?: return@mapNotNull null
            val kind = Kind.entries.firstOrNull { it.json == o.optString("kind") } ?: Kind.CUSTOM
            Upkeep(id = o.optString("id").ifEmpty { UUID.randomUUID().toString() }, kind = kind, name = o.optString("name"),
                everyKm = o.optDouble("km").takeIf { it.isFinite() && it > 0 } ?: 0.0, everyMonths = o.optInt("months").coerceAtLeast(0),
                lastKm = o.optDouble("lastKm").takeIf { it.isFinite() && it >= 0 },
                lastDate = o.optString("lastDate").takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() })
        }

        /** Preavviso: 1000 km, o 600 miglia dove si usano, finche' non se ne sceglie un altro. */
        fun warnKm(context: Context): Double =
            LauncherPrefs.prefs(context).getFloat(KEY_WARN, 0f).toDouble().takeIf { it > 0 }
                ?: if (Trip.miles(context)) CarKm.fromShown(600, true) else 1000.0

        fun setWarnKm(context: Context, km: Double) =
            LauncherPrefs.prefs(context).edit().putFloat(KEY_WARN, km.toFloat()).apply()

        /** Le voci di [car] col conto di oggi. */
        fun of(context: Context, car: Garage.Car): List<Item> {
            if (car.upkeep.isEmpty()) return emptyList()
            val km = CarKm.of(context, car.id)
            val warn = warnKm(context)
            return car.upkeep.map { Item(car, it, it.due(km?.km, warn), km) }
        }

        /** Voci passate o vicine di tutte le auto, le passate per prime. */
        fun upcoming(context: Context): List<Item> = Garage.cars(context).flatMap { of(context, it) }
            .filter { it.due.state >= State.SOON }
            .sortedWith(compareByDescending<Item> { it.due.state }.thenBy { it.due.daysLeft ?: Long.MAX_VALUE }.thenBy { it.due.kmLeft })

        private var soonestAt = 0L
        private var soonest: Item? = null

        /**
         * Tagliando o cambio olio dell'auto in uso, il piu' urgente dei due, per il quadro K.I.T.T. che lo
         * chiede ogni secondo: si rifa' il conto ogni mezzo minuto.
         */
        @Synchronized
        fun serviceNow(context: Context): Item? {
            val now = android.os.SystemClock.elapsedRealtime()
            if (soonestAt == 0L || now - soonestAt > 30_000L) {
                soonestAt = now
                soonest = Garage.current(context)?.let { of(context, it) }.orEmpty()
                    .filter { it.upkeep.kind == Kind.SERVICE || it.upkeep.kind == Kind.OIL }
                    .filter { it.due.state != State.UNKNOWN }
                    .maxWithOrNull(compareBy<Item> { it.due.state }.thenByDescending { it.due.kmLeft ?: Double.MAX_VALUE })
            }
            return soonest
        }

        /**
         * I chilometri scritti per un intervento di oggi sono quelli del quadro: valgono anche come lettura,
         * se l'auto non ne ha una migliore. Quelli di un intervento passato no, non dicono dove si e' ora.
         */
        fun learnKm(context: Context, carId: String, km: Double, date: LocalDate, today: LocalDate = LocalDate.now()) {
            if (date != today) return
            val v = CarKm.of(context, carId)
            if (v != null && (v.km.roundToLong() == km.roundToLong() || !CarKm.believable(v.base, km, System.currentTimeMillis()) ||
                    (v.origin == CarKm.Origin.CAR && km < v.km))) return
            CarKm.setByHand(context, carId, km)
        }
    }
}
