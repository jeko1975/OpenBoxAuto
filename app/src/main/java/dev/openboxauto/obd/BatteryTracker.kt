package dev.openboxauto.obd

import java.util.Locale

/**
 * Batteria dell'auto a ogni accensione: regole e conti, senza Android, cosi' si provano con i test
 * unitari (BatteryTrackerTest, BatteryTrendTest). Chi legge e salva e' [BatteryHistory].
 *
 * Cosa si puo' cogliere con una lettura al secondo, e cosa no:
 * - **a riposo**: solo se l'adattatore si collega prima dell'avviamento. Vale una tensione letta
 *   col motore fermo e seguita da un'altra lettura a zero giri (se no potrebbe essere gia' quella del
 *   motorino). Se a motore fermo la tensione e' gia' da carica (ibride, caricabatterie) non e' a riposo;
 * - **all'avviamento**: il calo vero dura meno di un secondo. Se una lettura ci cade dentro si tiene come
 *   «la piu' bassa vista», mai come la minima; quasi sempre non c'e';
 * - **in carica**: mediana delle letture a motore acceso, da [CHARGE_AFTER_MS] dopo l'accensione.
 */

/** Chi ha misurato la tensione: valori vicini ma non uguali, quindi mai nella stessa serie. */
enum class VoltSource(val key: String) {
    /** Centralina, PID 42: 1 mV di risoluzione, risente di cio' che e' acceso. */
    ECU("e"),
    /** Adattatore, ATRV: 0,1 V, misurata sulla presa OBD. */
    ADAPTER("a"),
}

/** Tensioni di un'accensione da una fonte; null = non misurata. */
data class VoltStats(
    val rest: Double? = null,
    val restN: Int = 0,
    /** La piu' bassa vista mentre il motore si avviava: non e' la minima vera. */
    val low: Double? = null,
    val charge: Double? = null,
    val chargeN: Int = 0,
) {
    val isEmpty: Boolean get() = rest == null && low == null && charge == null
}

data class Ignition(
    /** Prima e ultima lettura (ora di sistema, ms). */
    val start: Long,
    val end: Long,
    /** Motore visto acceso la prima e l'ultima volta, 0 = mai. */
    val firstOn: Long = 0,
    val lastOn: Long = 0,
    /** Minuti dall'ultima volta che il motore era stato visto acceso; null = non si sa. */
    val pauseMin: Int? = null,
    /** Tensione gia' da carica prima dell'avviamento (ibrida o caricabatterie). */
    val offCharging: Boolean = false,
    val volts: Map<VoltSource, VoltStats> = emptyMap(),
) {
    /** Motore fermo da abbastanza perche' la tensione dica qualcosa della batteria. */
    val rested: Boolean get() = pauseMin != null && pauseMin >= BatteryTracker.RESTED_MIN

    fun encode(): String = buildString {
        append("2;$start;$end;$firstOn;$lastOn;${pauseMin ?: ""};${if (offCharging) 1 else 0}")
        for ((s, v) in volts) if (!v.isEmpty)
            append(";${s.key}:${num(v.rest)},${v.restN},${num(v.low)},${num(v.charge)},${v.chargeN}")
    }

    companion object {
        private fun num(v: Double?) = v?.let { "%.2f".format(Locale.ROOT, it) }.orEmpty()

        /** Null per una riga tagliata a meta' o di un'altra versione: si salta, le altre restano. */
        fun decode(line: String): Ignition? = runCatching {
            val f = line.trim().split(";")
            if (f[0] != "2" || f.size < 7) return null
            val volts = f.drop(7).associate { part ->
                val src = VoltSource.entries.first { it.key == part.substringBefore(":") }
                val n = part.substringAfter(":").split(",")
                src to VoltStats(n[0].toDoubleOrNull(), n[1].toInt(), n[2].toDoubleOrNull(), n[3].toDoubleOrNull(), n[4].toInt())
            }
            Ignition(f[1].toLong(), f[2].toLong(), f[3].toLong(), f[4].toLong(),
                f[5].ifEmpty { null }?.toInt(), f[6] == "1", volts)
        }.getOrNull()
    }
}

/** Mediana delle letture da un istogramma a passi di 10 mV: memoria fissa anche su un viaggio lungo. */
private class VoltHistogram {
    private val bins = IntArray(2000)
    var n = 0
        private set

    fun add(v: Double) {
        bins[Math.round(v * 100).toInt().coerceIn(0, bins.size - 1)]++
        n++
    }

    val median: Double? get() {
        if (n == 0) return null
        fun at(rank: Int): Int {
            var left = rank
            for (i in bins.indices) { left -= bins[i]; if (left < 0) return i }
            return bins.size - 1
        }
        return (at((n - 1) / 2) + at(n / 2)) / 200.0
    }
}

/**
 * Segue le letture e riconosce le accensioni. I tempi sono ms dell'ora di sistema, in ordine.
 * [previousOn]: ultima volta che il motore era acceso, dallo storico (0 = non si sa).
 */
class BatteryTracker(private var previousOn: Long = 0) {

    private class Track {
        val rest = VoltHistogram()
        val charge = VoltHistogram()
        var low: Double? = null
        /** Letture che aspettano il prossimo valore dei giri per sapere com'era il motore. */
        val pending = ArrayList<Pair<Long, Double>>()
    }

    private var tracks = VoltSource.entries.associateWith { Track() }
    private var start = 0L
    private var last = 0L
    private var firstOn = 0L
    private var lastOn = 0L
    private var offSince = 0L
    private var pauseMin: Int? = null
    private var offCharging = false
    /** L'auto si muove a motore fermo: ibrida in elettrico, la batteria non e' a riposo. */
    private var electric = false
    private var cranking = false
    /** Motore visto fermo prima di partire: solo allora un calo e' quello dell'avviamento. */
    private var seenOff = false
    private var rpmAt = 0L
    private var engineOn = false

    /** Il motore non e' ancora partito: vale la pena leggere giri e tensione a ogni giro. */
    fun waitingStart(now: Long): Boolean = firstOn == 0L && (start == 0L || now - start < WAIT_START_MS)

    /** Accensione in corso; null se non c'e' ancora niente. */
    fun current(): Ignition? {
        if (start == 0L) return null
        val volts = tracks.mapValues { (_, t) ->
            val charge = t.charge.median.takeIf { t.charge.n >= MIN_CHARGE_N }
            VoltStats(t.rest.median, t.rest.n, t.low, charge, if (charge == null) 0 else t.charge.n)
        }.filterValues { !it.isEmpty }
        return Ignition(start, last, firstOn, lastOn, pauseMin, offCharging, volts)
    }

    /**
     * Da chiamare prima di ogni lettura fatta a [at]: true se comincia un'altra accensione
     * (molto tempo senza letture, o col motore fermo). Chi salva legge [current] prima.
     */
    fun startsNew(at: Long): Boolean =
        start != 0L && (at - last > NEW_AFTER_MS || (firstOn != 0L && offSince != 0L && at - offSince > NEW_AFTER_MS))

    private fun touch(at: Long) {
        if (startsNew(at)) {
            if (lastOn != 0L) previousOn = lastOn
            tracks = VoltSource.entries.associateWith { Track() }
            start = 0L; firstOn = 0L; lastOn = 0L; offSince = 0L
            offCharging = false; electric = false; cranking = false; seenOff = false
            rpmAt = 0L; engineOn = false
        }
        if (start == 0L) {
            start = at
            // L'orologio puo' tornare indietro (fuso no, ora corretta dalla rete si'): meglio «non si sa».
            pauseMin = if (previousOn in 1..at) ((at - previousOn) / 60_000).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else null
        }
        last = maxOf(last, at)
    }

    fun volts(source: VoltSource, at: Long, v: Double) {
        if (v !in SANE) return
        touch(at)
        val p = tracks.getValue(source).pending
        p += at to v
        if (p.size > MAX_PENDING) p.removeAt(0) // auto senza giri: non si sapra' mai com'era il motore
    }

    fun speed(at: Long, kmh: Double) {
        touch(at)
        if (kmh > 0 && !engineOn && firstOn == 0L) electric = true
    }

    /** L'adattatore risponde e la centralina no: quadro spento, quindi motore fermo. */
    fun mute(at: Long) = rpm(at, 0.0)

    fun rpm(at: Long, rpm: Double) {
        touch(at)
        val prev = rpmAt
        rpmAt = at
        when {
            rpm >= ObdLimits.ENGINE_ON_RPM -> {
                if (firstOn == 0L) firstOn = at
                for (t in tracks.values) {
                    for ((pAt, v) in t.pending) {
                        // Fra l'ultimo «fermo» e il primo «acceso»: puo' essere caduta nell'avviamento.
                        if (!engineOn && firstOn == at) crank(t, v, seenOff && at - pAt <= CRANK_WINDOW_MS)
                        else if (engineOn && pAt >= prev && pAt - firstOn >= CHARGE_AFTER_MS && at - pAt <= SAME_STATE_MS) t.charge.add(v)
                    }
                    t.pending.clear()
                }
                engineOn = true
                cranking = false
                lastOn = at
                offSince = 0L
            }
            rpm > 0 -> {
                // Giri bassi: motorino d'avviamento, o motore che si ferma (allora e' gia' partito).
                for (t in tracks.values) {
                    for ((pAt, v) in t.pending) if (firstOn == 0L) crank(t, v, at - pAt <= CRANK_WINDOW_MS)
                    t.pending.clear()
                }
                if (firstOn == 0L) cranking = true
                engineOn = false
            }
            else -> {
                for (t in tracks.values) {
                    for ((pAt, v) in t.pending) {
                        if (firstOn != 0L || cranking || electric || at - pAt > SAME_STATE_MS) continue
                        if (v >= CHARGING_V) offCharging = true else t.rest.add(v)
                    }
                    t.pending.clear()
                }
                if (firstOn == 0L) { seenOff = true; cranking = false }
                else if (offSince == 0L) offSince = at
                engineOn = false
            }
        }
    }

    /** Conta solo un calo vero rispetto al riposo (o, senza riposo, a una batteria carica). */
    private fun crank(t: Track, v: Double, near: Boolean) {
        val rest = t.rest.median ?: CRANK_BASE_V
        if (near && !electric && v <= rest - CRANK_DROP_V) t.low = minOf(t.low ?: v, v)
    }

    companion object {
        /** Senza letture, o a motore fermo dopo un viaggio, da cosi' tanto: la prossima e' un'altra accensione. */
        const val NEW_AFTER_MS = 10 * 60_000L
        /** Sosta da cui la tensione a motore fermo conta come «a riposo» nel grafico e nella tendenza. */
        const val RESTED_MIN = 240
        /** Prima l'alternatore sta ancora recuperando l'avviamento. */
        const val CHARGE_AFTER_MS = 30_000L
        const val MIN_CHARGE_N = 3
        /** A motore fermo, da qui in su qualcosa sta caricando la batteria. */
        const val CHARGING_V = 13.2
        /** Oltre: sensore staccato, risposta rovinata, impianto a 24 V. */
        val SANE = 5.0..17.0
        const val WAIT_START_MS = 5 * 60_000L
        private const val CRANK_WINDOW_MS = 5_000L
        private const val CRANK_DROP_V = 0.5
        private const val CRANK_BASE_V = 12.0
        private const val SAME_STATE_MS = 15_000L
        private const val MAX_PENDING = 8
    }
}

/** Un giorno del grafico: mediana delle accensioni di quel giorno, null = non misurata. */
data class BatteryDay(val day: Long, val rest: Double?, val charge: Double?)

/** La tensione a riposo cala: da quanti giorni, di quanto e su quante misure. */
data class BatteryDrop(val days: Int, val volts: Double, val readings: Int)

object BatteryTrend {
    const val WINDOW_DAYS = 60
    const val MIN_READINGS = 5
    const val MIN_SPAN_DAYS = 7
    /** Ultima misura piu' vecchia di cosi': non si dice niente di adesso. */
    const val FRESH_DAYS = 14

    private fun median(v: List<Double>): Double = v.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }

    /** Giorni (epochDay da [dayOf]) dal piu' vecchio, con i valori della fonte [source]. */
    fun days(list: List<Ignition>, source: VoltSource, dayOf: (Long) -> Long): List<BatteryDay> =
        list.groupBy { dayOf(it.start) }.toSortedMap().mapNotNull { (day, l) ->
            val rest = l.filter { it.rested }.mapNotNull { it.volts[source]?.rest }
            val charge = l.mapNotNull { it.volts[source]?.charge }
            if (rest.isEmpty() && charge.isEmpty()) null
            else BatteryDay(day, rest.ifEmpty { null }?.let { median(it) }, charge.ifEmpty { null }?.let { median(it) })
        }

    /** Fonte da mostrare: quella con piu' giorni a riposo, poi con piu' giorni; a pari merito la centralina. */
    fun source(list: List<Ignition>, dayOf: (Long) -> Long): VoltSource {
        val e = days(list, VoltSource.ECU, dayOf)
        val a = days(list, VoltSource.ADAPTER, dayOf)
        val byRest = a.count { it.rest != null } - e.count { it.rest != null }
        return if (byRest > 0 || (byRest == 0 && a.size > e.size)) VoltSource.ADAPTER else VoltSource.ECU
    }

    /**
     * Calo della tensione a riposo, o null. Prudente: almeno [MIN_READINGS] giorni misurati in almeno
     * [MIN_SPAN_DAYS], quasi tutte le coppie in discesa e un calo piu' grande di [minDrop] (il triplo
     * di quanto balla una lettura). I giorni si contano dall'ultima volta che era vicina al massimo.
     */
    fun drop(days: List<BatteryDay>, today: Long, minDrop: Double): BatteryDrop? {
        val p = days.filter { it.rest != null && it.day in today - WINDOW_DAYS..today }.map { it.day to it.rest!! }
        if (p.isEmpty() || today - p.last().first > FRESH_DAYS) return null
        for (from in 0..p.size - MIN_READINGS) {
            val w = p.subList(from, p.size)
            if (w.last().first - w.first().first < MIN_SPAN_DAYS) return null
            var s = 0
            for (i in w.indices) for (j in i + 1 until w.size) s += Math.signum(w[j].second - w[i].second).toInt()
            val pairs = w.size * (w.size - 1) / 2
            if (s > -MIN_AGREEMENT * pairs) continue
            val third = maxOf(2, w.size / 3)
            val fall = median(w.take(third).map { it.second }) - median(w.takeLast(third).map { it.second })
            if (fall < minDrop - 1e-9) continue
            val top = median(w.take(third).map { it.second })
            val since = w.last { it.second >= top - minDrop / 4 }.first
            val n = (w.last().first - since).toInt()
            if (n < MIN_SPAN_DAYS - 2) continue
            return BatteryDrop(n, fall, w.size)
        }
        return null
    }

    fun minDrop(source: VoltSource) = if (source == VoltSource.ECU) 0.15 else 0.2

    private const val MIN_AGREEMENT = 0.6
}
