package dev.openboxauto

import android.content.Context
import dev.openboxauto.obd.ObdPrefs
import dev.openboxauto.obd.ObdSource
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToLong

/**
 * Chilometri totali delle auto del [Garage]: l'unico posto da cui prenderli.
 *
 * Si parte da una lettura ([Reading]): dell'auto (dato PSA, o PID standard A6 se l'auto lo dichiara) o
 * scritta a mano. Fra una lettura e l'altra si aggiungono i chilometri del diario dei viaggi di
 * quell'auto, e allora il valore e' una stima ([Origin.ESTIMATE]) e cosi' va chiamato: il diario puo'
 * essere spento, e i viaggi fatti senza il telefono non ci sono.
 *
 * Una lettura che torna indietro o fa un salto impossibile non sostituisce quella buona: resta da parte
 * ([odd]) e decide l'utente dal garage. A mano si puo' scrivere quello che si vuole.
 *
 * In km, anche dove si mostrano miglia. Una riga di preferenze per auto: la scrive il thread dell'OBD e
 * non deve riscrivere il garage mentre l'utente lo modifica. Entra nel backup; quelle del simulatore no.
 */
object CarKm {
    const val PREFIX = "car_km_"
    /** Al prossimo cambio olio secondo l'auto (solo PSA). */
    const val OIL_PREFIX = "car_oil_"
    /** Letture messe da parte: stato, fuori dal backup. */
    const val ODD_PREFIX = "car_kmodd_"
    /** Solo prove: le letture del simulatore valgono per l'auto in uso. */
    const val KEY_TEST = "car_kmtest"
    const val SIM = "sim"

    private const val DAY_MS = 86_400_000.0
    val RANGE = 1.0..2_000_000.0
    /** Quanto si puo' andare avanti fra due letture: subito, e per ogni giorno passato. */
    private const val JUMP_KM = 300.0
    private const val KM_PER_DAY = 1500.0
    /** Chi scrive a mano arrotonda: di tanto l'auto puo' correggerlo all'indietro. */
    private const val HAND_SLACK_KM = 100.0
    private const val CAR_SLACK_KM = 1.0
    /** Stessa lettura ripetuta: non si riscrive prima di cosi'. */
    private const val REWRITE_MS = 10 * 60_000L

    enum class Origin { CAR, MANUAL, ESTIMATE }

    /** Una lettura: [at] e' l'ora del telefono in ms. */
    data class Reading(val km: Double, val at: Long, val byHand: Boolean)

    /**
     * I chilometri da usare. [at] e' quando valevano (per una stima, la fine dell'ultimo viaggio contato);
     * [base] la lettura da cui si parte, uguale al valore se non e' una stima.
     */
    data class Value(val km: Double, val at: Long, val origin: Origin, val base: Reading)

    // ---- da usare ----

    /**
     * Chilometri dell'auto in uso (del simulatore, se e' la sorgente OBD scelta); null se non si sanno.
     * Legge il database del diario: non va chiamata a ogni fotogramma.
     */
    fun current(context: Context): Value? = liveKey(context, simulated(context))?.let { of(context, it) }

    /** Chilometri dell'auto [carId] del garage; null se non si sanno. */
    fun of(context: Context, carId: String): Value? {
        val base = reading(context, carId) ?: return null
        val trips = runCatching { tripsSince(context, base.at) }.onFailure { Diag.error("chilometri dal diario", it) }.getOrDefault(emptyList())
        return estimate(base, trips.filter { it.carId == carId })
    }

    /** "98.765 km, letti dall'auto il 23 dic 2026", "circa ..., stimati dal diario". */
    fun text(context: Context, v: Value): String = when (v.origin) {
        Origin.CAR -> context.getString(R.string.km_from_car, label(context, v.km), day(v.at))
        Origin.MANUAL -> context.getString(R.string.km_by_hand, label(context, v.km), day(v.at))
        Origin.ESTIMATE -> context.getString(R.string.km_estimate, label(context, v.km), label(context, v.base.km), day(v.base.at))
    }

    /** "98.765 km" o "61.370 mi", secondo l'unita' dell'app ([Trip.miles]). */
    fun label(context: Context, km: Double): String = Trip.miles(context).let { miles ->
        NumberFormat.getIntegerInstance().format(shown(km, miles)) + if (miles) " mi" else " km"
    }

    fun shown(km: Double, miles: Boolean): Long = (if (miles) km / Trip.KM_PER_MILE.toDouble() else km).roundToLong()

    fun fromShown(n: Long, miles: Boolean): Double = if (miles) n * Trip.KM_PER_MILE.toDouble() else n.toDouble()

    fun date(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()

    fun day(at: Long): String = date(at).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

    // ---- conti ----

    /** [base] piu' i viaggi finiti dopo; di uno a cavallo conta la parte di tempo che resta. */
    fun estimate(base: Reading, trips: List<TripRecord>): Value {
        val later = trips.filter { it.end > base.at }
        val km = later.sumOf { t ->
            val part = if (t.start >= base.at) 1.0 else (t.end - base.at).toDouble() / (t.end - t.start)
            t.meters / 1000 * part
        }
        if (km < 1) return Value(base.km, base.at, if (base.byHand) Origin.MANUAL else Origin.CAR, base)
        return Value(base.km + km, later.maxOf { it.end }, Origin.ESTIMATE, base)
    }

    /** La lettura dell'auto [km] puo' venire dopo [prev]? */
    fun believable(prev: Reading?, km: Double, at: Long): Boolean {
        if (prev == null) return true
        val days = (at - prev.at).coerceAtLeast(0L) / DAY_MS
        return km >= prev.km - (if (prev.byHand) HAND_SLACK_KM else CAR_SLACK_KM) && km <= prev.km + JUMP_KM + days * KM_PER_DAY
    }

    // ---- letture ----

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    private fun simulated(context: Context) = ObdPrefs.source(context).kind == ObdSource.Kind.SIMULATOR

    private fun liveKey(context: Context, sim: Boolean): String? =
        if (sim && !prefs(context).getBoolean(KEY_TEST, false)) SIM else Garage.current(context)?.id

    private fun tripsSince(context: Context, at: Long) = TripLog.store(context).trips(from = at - 2 * DAY_MS.toLong())

    fun encode(r: Reading): String = "1;${r.km};${r.at};${if (r.byHand) "hand" else "car"}"

    fun decode(s: String?): Reading? = runCatching {
        val p = s!!.split(";")
        Reading(p[1].toDouble(), p[2].toLong(), p[3] == "hand").takeIf { p[0] == "1" && it.km.isFinite() && it.km >= 0 }
    }.getOrNull()

    private fun get(context: Context, key: String) = decode(prefs(context).getString(key, null))

    /** L'ultima lettura buona, senza la stima. */
    fun reading(context: Context, carId: String): Reading? = get(context, PREFIX + carId)

    /** Una lettura dell'auto che non torna con quella buona, da far decidere all'utente. */
    fun odd(context: Context, carId: String): Reading? = get(context, ODD_PREFIX + carId)

    /** Al prossimo cambio olio secondo l'auto, e quando lo ha detto. */
    fun oilNext(context: Context, carId: String): Reading? = get(context, OIL_PREFIX + carId)

    /** Da [dev.openboxauto.obd.Obd], sul suo thread: chilometri totali e, se l'auto lo dice, al prossimo cambio olio. */
    @Synchronized
    fun onRead(context: Context, source: ObdSource, km: Double?, oilNext: Double? = null, now: Long = System.currentTimeMillis()) {
        val id = liveKey(context, source.kind == ObdSource.Kind.SIMULATOR) ?: return
        if (oilNext != null && oilNext >= 0) keep(context, OIL_PREFIX + id, Reading(oilNext, now, false))
        if (km == null || km !in RANGE) return
        val prev = reading(context, id)
        if (believable(prev, km, now)) {
            // Un passo indietro di un arrotondamento non e' un passo indietro.
            val good = if (prev != null && !prev.byHand) maxOf(km, prev.km) else km
            keep(context, PREFIX + id, Reading(good, now, false))
            if (prefs(context).contains(ODD_PREFIX + id)) prefs(context).edit().remove(ODD_PREFIX + id).apply()
        } else {
            if (odd(context, id) == null) Diag.log("Chilometri: l'auto dice ${km.roundToLong()}, prima erano ${prev?.km?.roundToLong()}: da parte")
            keep(context, ODD_PREFIX + id, Reading(km, now, false))
        }
    }

    private fun keep(context: Context, key: String, r: Reading) {
        val old = get(context, key)
        if (old != null && !old.byHand && old.km.roundToLong() == r.km.roundToLong() && r.at - old.at in 0 until REWRITE_MS) return
        prefs(context).edit().putString(key, encode(r)).apply()
    }

    /** Scritti dall'utente: valgono sempre, anche indietro (quadro cambiato, errore di prima). */
    @Synchronized
    fun setByHand(context: Context, carId: String, km: Double, at: Long = System.currentTimeMillis()) {
        prefs(context).edit().putString(PREFIX + carId, encode(Reading(km, at, true))).remove(ODD_PREFIX + carId).apply()
        Diag.log("Chilometri: scritti a mano")
    }

    /** L'utente dice che ha ragione l'auto. */
    @Synchronized
    fun acceptOdd(context: Context, carId: String) {
        val r = odd(context, carId) ?: return
        prefs(context).edit().putString(PREFIX + carId, encode(r)).remove(ODD_PREFIX + carId).apply()
        Diag.log("Chilometri: presi quelli dell'auto")
    }

    @Synchronized
    fun clear(context: Context, carId: String) =
        prefs(context).edit().remove(PREFIX + carId).remove(OIL_PREFIX + carId).remove(ODD_PREFIX + carId).apply()

    // ---- backup ----

    fun isState(key: String) = key == KEY_TEST || key == PREFIX + SIM || key == OIL_PREFIX + SIM || key.startsWith(ODD_PREFIX)

    fun isReading(key: String) = !isState(key) && (key.startsWith(PREFIX) || key.startsWith(OIL_PREFIX))

    /** Fra la lettura di questo telefono e quella del file resta la piu' recente. */
    fun newest(here: String?, saved: String?): String? {
        val a = decode(here) ?: return saved.takeIf { decode(it) != null }
        val b = decode(saved) ?: return here
        return if (b.at > a.at) saved else here
    }
}
