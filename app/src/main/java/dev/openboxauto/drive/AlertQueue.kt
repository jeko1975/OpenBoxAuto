package dev.openboxauto.drive

import dev.openboxauto.obd.ObdAlert
import dev.openboxauto.obd.ObdAlertKind

/**
 * Avvisi di viaggio pronti da mostrare. Durante una telefonata aspettano, e se nel frattempo passano
 * [FRESH_MS] non servono piu'. Escono dal piu' importante. Solo calcolo (AlertQueueTest).
 */
class AlertQueue {
    private val waiting = LinkedHashMap<ObdAlertKind, Pair<Long, ObdAlert>>()

    fun add(at: Long, a: ObdAlert) { waiting[a.kind] = at to a }

    fun remove(kind: ObdAlertKind) { waiting -= kind }

    fun clear() = waiting.clear()

    fun due(now: Long, inCall: Boolean): List<ObdAlert> {
        waiting.values.removeAll { now - it.first > FRESH_MS }
        if (inCall || waiting.isEmpty()) return emptyList()
        return waiting.values.map { it.second }.sortedByDescending { it.kind.rank }.also { waiting.clear() }
    }

    companion object {
        const val FRESH_MS = 5 * 60_000L
    }
}
