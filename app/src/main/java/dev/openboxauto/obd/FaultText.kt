package dev.openboxauto.obd

import android.content.Context
import dev.openboxauto.CarKm
import dev.openboxauto.Garage
import dev.openboxauto.R
import dev.openboxauto.tr
import dev.openboxauto.trn
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Testi dello storico dei guasti: pagina delle anomalie, storico e rapporto. */
object FaultText {

    fun day(ms: Long): String =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    fun time(ms: Long): String =
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    /** "98.765 km", o "circa ..." se non li ha appena detti l'auto; in miglia se l'app le usa. */
    fun km(context: Context, o: Odometer): String = CarKm.label(context, o.km.toDouble()).let { if (o.about) tr(R.string.fh_km_about, it) else it }

    fun first(r: FaultRecord): String = tr(if (r.before != null) R.string.fh_first_new else R.string.fh_first_seen, day(r.first))

    /** Com'e' andata dopo l'ultima cancellazione; null se non si e' mai cancellato. */
    fun clear(r: FaultRecord): String? {
        val c = r.cleared ?: return null
        val after = r.afterClear
        return when {
            after?.type == FaultEventType.BACK -> tr(R.string.fh_after_back, day(c.at), day(after.at))
            after != null -> tr(R.string.fh_after_still, day(c.at))
            r.unchecked -> tr(R.string.fh_after_unknown, day(c.at))
            else -> tr(R.string.fh_after_none, day(c.at))
        }
    }

    fun returns(r: FaultRecord): String? = if (r.returns > 0) trn(R.plurals.fh_returns, r.returns) else null

    /** Una riga sotto il codice nella pagina delle anomalie: vecchio o nuovo? */
    fun brief(r: FaultRecord): String = listOfNotNull(first(r), returns(r), clear(r)).joinToString(" · ")

    /** Cosa cambia [brief] di una lettura all'altra. */
    fun briefKey(l: FaultLog?): Any? = l?.faults?.values?.map { Triple(it.code, it.returns, it.events.size) }

    fun kind(k: FaultKind): String = tr(when (k) {
        FaultKind.STORED -> R.string.fh_kind_stored
        FaultKind.PENDING -> R.string.fh_kind_pending
        FaultKind.MAKER -> R.string.obd_diag_maker
        FaultKind.PERMANENT -> R.string.fh_kind_permanent
    })

    fun presence(p: Presence): String = tr(when (p) {
        Presence.PRESENT -> R.string.fh_is_present
        Presence.ABSENT -> R.string.fh_is_absent
        Presence.CLEARED -> R.string.fh_is_cleared
    })

    /** "Memorizzato, permanente" o perche' non c'e' piu'. */
    fun status(r: FaultRecord): String = when {
        r.present.isNotEmpty() -> FaultKind.entries.filter { it in r.present }.joinToString(", ") { kind(it) }
        r.unchecked -> tr(R.string.fh_is_cleared)
        else -> tr(R.string.fh_gone_on, day(r.events.lastOrNull { it.type == FaultEventType.GONE }?.at ?: r.checked))
    }

    fun event(e: FaultEventType): String = tr(when (e) {
        FaultEventType.SEEN -> R.string.fh_ev_seen
        FaultEventType.NEW -> R.string.fh_ev_new
        FaultEventType.GONE -> R.string.fh_ev_gone
        FaultEventType.CLEARED -> R.string.fh_ev_cleared
        FaultEventType.STILL -> R.string.fh_ev_still
        FaultEventType.BACK -> R.string.fh_ev_back
    })

    /** Per quest'auto valgono le descrizioni PSA? Anche se non e' quella in uso. */
    fun psa(context: Context, car: String, sim: Boolean, log: FaultLog): Boolean {
        if (FaultKind.MAKER in log.reads || log.faults.values.any { FaultKind.MAKER in it.kinds }) return true
        if (sim) return SimulatorTransport.psa
        val c = Garage.get(context, car) ?: return false
        return PsaDtc.applies(c.effectiveMake, c.model, c.effectiveYear)
    }

    /** Marca di quest'auto per i codici del costruttore; il simulatore non ne ha. */
    fun make(context: Context, car: String, sim: Boolean): String =
        if (sim) "" else Garage.get(context, car)?.effectiveMake.orEmpty()

    /** Prima quelli che ci sono (i solo «in attesa» dopo quelli confermati), poi i piu' recenti. */
    fun sorted(l: FaultLog): List<FaultRecord> =
        l.faults.values.sortedWith(compareByDescending<FaultRecord> { it.active }.thenBy { it.active && it.present == setOf(FaultKind.PENDING) }.thenByDescending { it.last }.thenBy { it.code })
}
