package dev.openboxauto.drive

import dev.openboxauto.obd.ObdAlert
import dev.openboxauto.obd.ObdAlertKind

/**
 * Promemoria della pausa: dopo un certo tempo di guida, e di nuovo dopo altrettanto. E' un conto a tempo:
 * non sa niente di come sta chi guida. Solo calcolo, senza Android (BreakRuleTest); lo usa [DriveAlerts].
 *
 * Conta il tempo in movimento, come la scheda Viaggio. Una sosta di [BREAK_MS] azzera, una piu' breve no,
 * anche se in mezzo si e' staccato il telefono: per questo il conto si salva ([State.encode]) e va con l'ora
 * dell'orologio.
 */
class BreakRule(var state: State = State()) {

    /** [drivenMs] di guida dall'ultima sosta lunga; [lastMoving] ultima volta in movimento; [toldMs] a che punto si e' avvisato. */
    data class State(val drivenMs: Long = 0, val lastMoving: Long = 0, val toldMs: Long = 0) {
        fun encode() = "$drivenMs;$lastMoving;$toldMs"

        companion object {
            fun decode(s: String?): State = runCatching {
                val (d, l, t) = s!!.split(";").map { it.toLong().also { n -> require(n >= 0) } }
                State(d, l, t)
            }.getOrDefault(State())
        }
    }

    private var wasMoving = false

    /** Da chiamare ogni pochi secondi; [now] ora dell'orologio, [limitMs] null = promemoria spento (il conto va avanti). */
    fun onTick(now: Long, moving: Boolean, limitMs: Long?): ObdAlert? {
        if (!moving) {
            wasMoving = false
            return null
        }
        val gap = now - state.lastMoving
        var s = state
        // Orologio tornato indietro: il tratto non si sa quanto e' durato, si riparte da qui senza contarlo.
        if (state.lastMoving == 0L || gap >= BREAK_MS) s = State()
        else if (wasMoving && gap in 0..MAX_STEP_MS) s = s.copy(drivenMs = s.drivenMs + gap)
        wasMoving = true
        val tell = limitMs != null && s.drivenMs - s.toldMs >= limitMs
        state = s.copy(lastMoving = now, toldMs = if (tell) s.drivenMs else s.toldMs)
        return if (tell) ObdAlert(ObdAlertKind.BREAK, s.drivenMs / 60_000.0) else null
    }

    companion object {
        const val BREAK_MS = 15 * 60_000L
        /** Fra due controlli piu' lontani di cosi' non si sa cosa e' successo: non si conta. */
        private const val MAX_STEP_MS = 60_000L
    }
}
