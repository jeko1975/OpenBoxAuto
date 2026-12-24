package dev.openboxauto.drive

import dev.openboxauto.WeatherSchedule.Place
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sqrt

/**
 * Punti da guardare fra l'auto e la destinazione, e quando ci si arriva. Solo calcolo (RouteRuleTest); lo
 * usa [RouteWeather].
 *
 * Il percorso vero non si conosce: Google Maps non lo da'. Si sa dove si e', dov'e' la destinazione, e dalla
 * notifica di Maps quanta strada e quanto tempo mancano. I punti stanno sulla linea retta, a tempi in
 * proporzione: una stima, che vale finche' la strada le somiglia. Quando non puo' somigliarle si tace ([Why]).
 */
object RoutePlan {

    /** Un punto, gia' arrotondato, e fra quanto ci si arriva. */
    class Point(val place: Place, val afterMs: Long)

    enum class Why {
        /** Poca strada: il tempo e' quello che si vede dal finestrino. */
        SHORT,
        /** Troppa: i punti sarebbero troppo lontani fra loro. */
        LONG,
        /** La strada gira larga: puo' passare lontano dalla linea retta (un golfo, una catena di monti). */
        WINDING,
        /** Meno strada della linea retta: Maps va da un'altra parte, o l'indirizzo e' stato capito male. */
        MISMATCH,
        /** Tempo e strada non vanno d'accordo per un'auto: a piedi, traghetto, testo letto male. */
        SPEED,
    }

    class Plan(val points: List<Point>, val why: Why?)

    const val MIN_KM = 25.0
    const val MIN_MS = 20 * 60_000L
    const val MAX_KM = 600.0
    const val MAX_MS = 8 * 3_600_000L
    const val STEP_KM = 25.0
    /** Con quello di partenza fanno dieci punti. */
    const val MAX_STEPS = 9
    /** Strada diviso linea retta: oltre, si tace... */
    const val MAX_RATIO = 1.35
    /** ...a meno che anche una strada cosi' lunga non possa allontanarsi piu' di tanto. */
    const val SIDE_KM = 25.0
    /** Un po' meno della linea retta puo' venire dagli arrotondamenti di Maps e dell'indirizzo. */
    private const val MIN_RATIO = 0.95
    private val KMH = 25.0..150.0

    /** [roadKm] e [ms]: strada e tempo che mancano secondo il navigatore. */
    fun of(from: Place, to: Place, roadKm: Double, ms: Long): Plan {
        val km = from.km(to)
        val kmh = roadKm / (ms / 3_600_000.0)
        val why = when {
            roadKm < km * MIN_RATIO -> Why.MISMATCH
            km < MIN_KM || ms < MIN_MS -> Why.SHORT
            km > MAX_KM || ms > MAX_MS -> Why.LONG
            kmh !in KMH -> Why.SPEED
            roadKm > km * MAX_RATIO && sideKm(km, roadKm) > SIDE_KM -> Why.WINDING
            else -> null
        }
        if (why != null) return Plan(emptyList(), why)
        val steps = ceil(km / STEP_KM).toInt().coerceIn(1, MAX_STEPS)
        // Per la via piu' corta anche oltre il meridiano 180.
        val dLon = (to.longitude - from.longitude + 540) % 360 - 180
        return Plan((0..steps).map { i ->
            val f = i / steps.toDouble()
            val lon = (from.longitude + dLon * f + 540) % 360 - 180
            Point(coarse(Place(from.latitude + (to.latitude - from.latitude) * f, lon)), (ms * f).toLong())
        }, null)
    }

    /** Quanto puo' allontanarsi dalla linea retta, al massimo, una strada lunga [roadKm]. */
    fun sideKm(km: Double, roadKm: Double): Double = sqrt(max(0.0, roadKm * roadKm - km * km)) / 2

    /** Un decimale solo, circa 10 km: di piu' non esce dal telefono. */
    fun coarse(p: Place) = Place(round(p.latitude * 10) / 10, round(p.longitude * 10) / 10)
}

/** Quello che si cerca lungo il percorso. */
enum class Hazard { RAIN, SNOW, ICE }

/** Previsione di un punto. */
class RouteSky(
    /** Quota del punto, 0 in mare; null se non si sa. */
    val elevation: Double?,
    val hours: List<Hour>,
) {
    /** L'ora che finisce a [end] (epoca, ms): pioggia e neve sono la somma di quell'ora. Null = manca. */
    class Hour(val end: Long, val celsius: Double?, val precipitationMm: Double?, val snowCm: Double?, val code: Int?, val probability: Int?)

    /** L'ora in cui cade [at]. */
    fun at(at: Long): Hour? = hours.firstOrNull { at > it.end - HOUR_MS && at <= it.end }

    /** Ha piovuto o nevicato in quell'ora o nelle tre prima: strada bagnata. */
    fun wet(at: Long): Boolean = hours.any { it.end > at - 3 * HOUR_MS && it.end - HOUR_MS < at && (it.precipitationMm ?: 0.0) >= 0.1 }

    private companion object { const val HOUR_MS = 3_600_000L }
}

/**
 * Cosa si trovera' lungo il percorso. Solo calcolo (RouteRuleTest).
 *
 * Neve e ghiaccio dipendono dalla quota, e la linea retta in montagna passa sulle cime mentre la strada sta
 * in valle o in galleria: un punto molto piu' alto di quelli accanto non conta. Se troppi punti sono in mare
 * la strada e' un'altra, o c'e' un traghetto, e si tace del tutto.
 */
class RouteOutlook(
    /** Quando si e' fatta la stima (epoca, ms). */
    val madeAt: Long,
    /** Al piu' uno per fenomeno, dal piu' vicino. */
    val hits: List<Hit>,
    /** Qualche punto e' troppo in alto per dire di neve e ghiaccio. */
    val mountain: Boolean,
) {
    /**
     * [at] quando lo si incontra (epoca, ms). [level]: 1, o 2 se da qualche parte e' forte; serve solo a
     * ridirlo se peggiora. [celsius] la temperatura prevista li'.
     */
    class Hit(val hazard: Hazard, val level: Int, val at: Long, val celsius: Double?)

    fun fresh(now: Long): Boolean = now - madeAt in 0..MAX_AGE_MS

    /** I fenomeni ancora davanti. */
    fun ahead(now: Long): List<Hit> = if (fresh(now)) hits.filter { it.at - now >= MIN_AHEAD_MS } else emptyList()

    companion object {
        /** Senza un aggiornamento riuscito entro questo tempo la stima non vale piu'. */
        const val MAX_AGE_MS = 45 * 60_000L
        /** Piu' vicino di cosi' non e' un preavviso. */
        const val MIN_AHEAD_MS = 5 * 60_000L

        /**
         * Pioggia forte, in mm in un'ora. Le previsioni sono una media su chilometri e su un'ora: un rovescio
         * vero e' piu' forte del suo numero.
         */
        const val RAIN_MM = 4.0
        const val RAIN_VERY_MM = 10.0
        private const val STORM_MM = 2.0
        const val SNOW_CM = 0.2
        const val SNOW_HEAVY_CM = 1.5
        const val ICE_C = 0.0
        /** Sotto questa probabilita' non si dice. */
        const val MIN_PROBABILITY = 40
        /** Di quanto un punto puo' stare sopra il piu' basso dei vicini. */
        const val HIGHER_M = 500.0
        const val SEA_SHARE = 0.4

        /** Null se la stima non vale: previsioni mancanti, o troppo mare. */
        fun of(now: Long, points: List<RoutePlan.Point>, skies: List<RouteSky>): RouteOutlook? {
            if (points.size < 2 || skies.size != points.size) return null
            if (points.indices.any { skies[it].at(now + points[it].afterMs) == null }) return null
            // Solo i punti in mezzo: partenza e arrivo possono essere sulla costa.
            val sea = (1 until skies.size - 1).count { skies[it].elevation == 0.0 }
            if (sea >= 2 && sea > (skies.size - 2) * SEA_SHARE) return null
            val high = skies.indices.map { tooHigh(skies, it) }
            val hits = Hazard.entries.mapNotNull { h ->
                val levels = points.indices.map { i ->
                    if (h != Hazard.RAIN && high[i]) 0 else level(h, skies[i], now + points[i].afterMs)
                }
                // Quello che c'e' gia' qui si vede: conta solo dove peggiora.
                val first = levels.indices.firstOrNull { it > 0 && levels[it] > levels[0] } ?: return@mapNotNull null
                val at = now + points[first].afterMs
                Hit(h, levels.max(), at, skies[first].at(at)?.celsius)
            }.sortedBy { it.at }
            return RouteOutlook(now, hits, high.any { it })
        }

        private fun tooHigh(skies: List<RouteSky>, i: Int): Boolean {
            val here = skies[i].elevation ?: return false
            val low = listOfNotNull(skies.getOrNull(i - 1)?.elevation, skies.getOrNull(i + 1)?.elevation).minOrNull() ?: return false
            return here > low + HIGHER_M
        }

        /** 0 niente, 1 c'e', 2 forte. */
        fun level(h: Hazard, sky: RouteSky, at: Long): Int {
            val hour = sky.at(at) ?: return 0
            val likely = (hour.probability ?: 100) >= MIN_PROBABILITY
            val snow = hour.snowCm ?: 0.0
            val snowLevel = if (!likely || snow < SNOW_CM) 0 else if (snow < SNOW_HEAVY_CM) 1 else 2
            return when (h) {
                Hazard.SNOW -> snowLevel
                Hazard.RAIN -> {
                    // 7 cm di neve sono 10 mm d'acqua: quella gia' contata come neve non e' pioggia.
                    val mm = (hour.precipitationMm ?: 0.0) - snow / 0.7
                    val storm = hour.code in STORM && mm >= STORM_MM
                    if (!likely) 0 else if (mm >= RAIN_VERY_MM || storm && hour.code in HAIL) 2 else if (mm >= RAIN_MM || storm) 1 else 0
                }
                Hazard.ICE -> when {
                    hour.code in FREEZING && likely -> 2
                    // Dove nevica lo dice gia' la neve.
                    snowLevel > 0 || (hour.celsius ?: return 0) > ICE_C -> 0
                    sky.wet(at) || hour.code in FOG -> 1
                    else -> 0
                }
            }
        }

        private val STORM = 95..99
        private val HAIL = 96..99
        /** Pioggia o pioviggine che gela. */
        private val FREEZING = setOf(56, 57, 66, 67)
        private val FOG = setOf(45, 48)

        /**
         * Minuti da dire, dopo «circa»: a passi di 10, dall'ora in poi di 30. Piu' precisi sarebbero finti.
         */
        fun roughMinutes(ms: Long): Int {
            val min = max(0.0, ms / 60_000.0)
            return if (min < 55) max(10, round(min / 10).toInt() * 10) else round(min / 30).toInt() * 30
        }
    }
}

/**
 * Quello che si e' gia' detto in questo viaggio: un avviso per fenomeno, un altro solo se peggiora. Solo
 * calcolo (RouteRuleTest).
 */
class RouteMemory {
    private val told = mutableMapOf<Hazard, Int>()

    /**
     * I fenomeni da dire adesso. [iceHere]: c'e' gia' «possibile ghiaccio» dove si e'; il ghiaccio previsto
     * aspetta, a meno che non sia pioggia che gela.
     */
    fun news(now: Long, outlook: RouteOutlook, iceHere: Boolean): List<RouteOutlook.Hit> = outlook.ahead(now).filter { hit ->
        val said = told[hit.hazard] ?: 0
        if (hit.level <= said || hit.hazard == Hazard.ICE && hit.level < 2 && iceHere) false
        else { told[hit.hazard] = hit.level; true }
    }
}

/**
 * Quando chiedere le previsioni: poche volte per viaggio. Solo calcolo (RouteRuleTest). Gli orari sono
 * elapsedRealtime, in ms.
 */
class RouteSchedule {
    private var nextAt = Long.MIN_VALUE
    private var failures = 0
    /** Richieste fatte in questo viaggio, anche andate male. */
    var requests = 0
        private set

    fun due(now: Long): Boolean = now >= nextAt && requests < MAX_REQUESTS

    /** Appena scelta la destinazione, la notifica di Maps puo' essere ancora quella di prima. */
    fun settle(now: Long) { nextAt = now + SETTLE_MS }

    /** Niente richiesta: qui la stima non vale, si riguarda piu' avanti. */
    fun silent(now: Long) { nextAt = now + SILENT_MS }

    fun result(now: Long, ok: Boolean) {
        requests++
        failures = if (ok) 0 else failures + 1
        nextAt = now + if (ok) EVERY_MS else RETRY_MS[min(failures, RETRY_MS.size) - 1]
    }

    companion object {
        const val SETTLE_MS = 30_000L
        const val EVERY_MS = 30 * 60_000L
        const val SILENT_MS = 5 * 60_000L
        const val MAX_REQUESTS = 16
        private val RETRY_MS = longArrayOf(2 * 60_000L, 5 * 60_000L, 10 * 60_000L)
    }
}
