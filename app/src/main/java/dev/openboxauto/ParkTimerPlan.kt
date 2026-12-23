package dev.openboxauto

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Conti della scadenza della sosta ([ParkTimer]), senza Android: quando avvisare, cosa e' dovuto
 * adesso, prolungamento, auto ricollegata, ora scelta sull'orologio.
 *
 * La scadenza e' un istante (millisecondi UTC), non un'ora scritta: cambiando fuso o passando
 * all'ora legale resta la stessa e cambia solo come si legge.
 */
object ParkTimerPlan {

    /**
     * Sosta in corso. [set] = quando e' stata impostata (o prolungata). [away]: 0 = impostata con
     * l'auto collegata e mai scollegata da allora, [FROM_PHONE] = impostata ad auto gia' lasciata, se no
     * l'istante dello scollegamento. [warned] ed [expired] = avvisi gia' dati. [walkMin] = minuti a
     * piedi in linea d'aria dall'auto l'ultima volta che si e' vista la posizione ([walkAt]), -1 = mai.
     */
    data class Stay(
        val end: Long, val set: Long, val away: Long,
        val warned: Boolean = false, val expired: Boolean = false,
        val walkMin: Int = -1, val walkAt: Long = 0L,
    )

    enum class Due { NOTHING, WARNING, EXPIRY }

    const val MINUTE = 60_000L
    const val FROM_PHONE = 1L
    /** Una sosta scaduta da tanto e' stata dimenticata: sparisce da sola. */
    const val FORGET_MS = 6 * 60 * MINUTE
    /** Scollegamento piu' breve di cosi' = caduta di Android Auto, non una sosta. */
    const val FLAP_MS = 2 * MINUTE
    /** La strada vera e' piu' lunga della linea d'aria, e serve un po' di margine. */
    private const val DETOUR = 1.3
    private const val MARGIN_MIN = 5
    private const val MAX_ADVANCE_MIN = 90L
    /** Passo d'uomo, 5 km/h: come lo stile «A piedi» della scheda. */
    private const val WALK_M_PER_MIN = 5000f / 60f

    fun start(end: Long, now: Long, connected: Boolean) = Stay(end, now, if (connected) 0L else FROM_PHONE)

    /** Prolunga dalla scadenza; se e' gia' passata, da adesso. Gli avvisi ripartono, la distanza resta. */
    fun extend(s: Stay, ms: Long, now: Long, connected: Boolean) =
        start(maxOf(s.end, now) + ms, now, connected).copy(walkMin = s.walkMin, walkAt = s.walkAt)

    fun walkMinutes(meters: Float): Int = ceil(meters / WALK_M_PER_MIN).toInt()

    /**
     * Quando dare il primo avviso: [leadMin] minuti prima, ma per le soste brevi mai prima di meta'
     * (con 20 minuti di sosta un avviso a 15 dalla fine arriverebbe subito). Con [useWalk], prima se
     * per tornare serve piu' tempo.
     */
    fun warnAt(s: Stay, leadMin: Int, useWalk: Boolean): Long {
        val lead = minOf(leadMin * MINUTE, (s.end - s.set) / 2)
        return maxOf(s.end - maxOf(lead, if (useWalk) walkAdvance(s) else 0L), s.set + MINUTE / 2)
    }

    private fun walkAdvance(s: Stay): Long =
        if (s.walkMin <= 0) 0L else minOf(ceil(s.walkMin * DETOUR).toLong() + MARGIN_MIN, MAX_ADVANCE_MIN) * MINUTE

    /** Avviso dovuto e non ancora dato. A scadenza passata il primo non serve piu'. */
    fun due(s: Stay, now: Long, warnAt: Long): Due = when {
        now >= s.end -> if (s.expired) Due.NOTHING else Due.EXPIRY
        now >= warnAt && !s.warned -> Due.WARNING
        else -> Due.NOTHING
    }

    fun mark(s: Stay, d: Due) = when (d) {
        Due.WARNING -> s.copy(warned = true)
        Due.EXPIRY -> s.copy(warned = true, expired = true)
        Due.NOTHING -> s
    }

    /** Prossimo allarme, o null se gli avvisi sono finiti. */
    fun next(s: Stay, warnAt: Long): Long? = when {
        s.expired -> null
        s.warned -> s.end
        else -> minOf(warnAt, s.end)
    }

    fun forgotten(s: Stay, now: Long) = now > s.end + FORGET_MS

    /**
     * Collegamento dell'auto visto adesso. null = l'auto e' di nuovo in uso e la sosta e' finita. Impostata dallo
     * schermo dell'auto prima di scendere resta finche' non ci si scollega davvero e si torna.
     */
    fun onConnection(s: Stay, connected: Boolean, now: Long): Stay? = when {
        !connected -> if (s.away == 0L) s.copy(away = now) else s
        s.away == 0L -> s
        s.away == FROM_PHONE || abs(now - s.away) >= FLAP_MS -> null
        else -> s.copy(away = 0L)
    }

    /**
     * L'istante delle [hour]:[minute] piu' vicine nel futuro, nel fuso [zone]. Un'ora che il cambio
     * dell'ora salta slitta avanti; una che si ripete vale la prima volta (se passata, la seconda).
     */
    fun endAt(hour: Int, minute: Int, now: Long, zone: ZoneId): Long {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        fun at(days: Long) = ZonedDateTime.of(today.plusDays(days), LocalTime.of(hour, minute), zone)
        return listOf(at(0).withEarlierOffsetAtOverlap(), at(0).withLaterOffsetAtOverlap(), at(1).withEarlierOffsetAtOverlap())
            .map { it.toInstant().toEpochMilli() }.first { it > now }
    }

    /**
     * Senza il permesso degli allarmi esatti Android puo' ritardare un allarme fino al 75% di quanto
     * manca (un'ora al massimo): ci si sveglia prima e si riprogramma, cosi' il ritardo si stringe. In
     * Doze resta comunque circa un allarme ogni 9 minuti.
     */
    fun inexactTrigger(target: Long, now: Long): Long =
        if (target - now <= 10 * MINUTE) target else now + (target - now) * 4 / 7

    /** Minuti che mancano, per eccesso (a 14:01 dalla fine ne mancano 15); dopo la scadenza, passati per difetto. */
    fun minutes(ms: Long): Long = if (ms >= 0) (ms + MINUTE - 1) / MINUTE else -ms / MINUTE
}
