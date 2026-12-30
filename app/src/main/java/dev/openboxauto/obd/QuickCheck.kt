package dev.openboxauto.obd

import dev.openboxauto.R
import kotlin.math.abs

/**
 * Controllo rapido: quello che l'auto dice, in parole semplici. Solo conti su letture gia' fatte, coi limiti che valgono per
 * tutte le auto; dove un dato manca non se ne parla.
 */
object QuickCheck {
    enum class Level { OK, WARN, BAD }

    /** [args]: testo, numero, il nome di un valore ([ObdPid]) o un valore da scrivere con la sua unita' ([Shown]). */
    class Finding(val level: Level, val text: Int, vararg val args: Any)
    class Shown(val pid: ObdPid, val value: Double)

    private val TYRES = listOf(ObdPid.TYRE_FL to ObdPid.TYRE_FR, ObdPid.TYRE_RL to ObdPid.TYRE_RR)

    fun of(values: Map<Int, Double>, volts: Double?, mil: Boolean?, d: Diagnosis?): List<Finding> = buildList {
        fun v(p: ObdPid) = values[p.pid]
        fun add(level: Level, text: Int, vararg args: Any) = add(Finding(level, text, *args))
        fun grade(x: Double, warn: Double, bad: Double) = if (x > bad) Level.BAD else if (x > warn) Level.WARN else Level.OK

        val stored = listOfNotNull(d?.stored, d?.maker).flatMap { it.codes }.map { it.code }.distinct()
        when {
            mil == true -> add(Level.BAD, R.string.qc_codes_mil, stored.joinToString(", ").ifEmpty { "—" })
            stored.isNotEmpty() -> add(Level.WARN, R.string.qc_codes, stored.joinToString(", "))
            d?.stored?.outcome == Outcome.OK -> add(Level.OK, R.string.qc_codes_none)
            else -> add(Level.WARN, R.string.qc_codes_unread)
        }
        val pending = d?.pending?.codes.orEmpty().map { it.code }.distinct() - stored.toSet()
        if (pending.isNotEmpty()) add(Level.WARN, R.string.qc_pending, pending.joinToString(", "))

        val rpm = v(ObdPid.RPM)
        val running = rpm != null && rpm > 400
        val coolant = v(ObdPid.COOLANT)
        if (coolant != null && rpm != null) {
            if (coolant > 106) add(grade(coolant, 106.0, 112.0), R.string.qc_hot, ObdPid.COOLANT, Shown(ObdPid.COOLANT, coolant))
            else if (coolant < 70) add(Level.OK, R.string.qc_cold, Shown(ObdPid.COOLANT, coolant))
            else add(Level.OK, R.string.qc_normal, ObdPid.COOLANT, Shown(ObdPid.COOLANT, coolant))
        }
        for ((p, warn, bad) in listOf(Triple(ObdPid.OIL, 130.0, 145.0), Triple(ObdPid.GEAR_OIL, 120.0, 135.0))) v(p)?.let {
            val l = grade(it, warn, bad)
            add(l, if (l == Level.OK) R.string.qc_normal else R.string.qc_hot, p, Shown(p, it))
        }

        // La correzione piu' lontana da zero fra le bancate, a motore caldo: a freddo la miscela e' ricca apposta.
        if (running && coolant != null && coolant >= 70) {
            listOf(ObdPid.TRIM_SHORT_1 to ObdPid.TRIM_LONG_1, ObdPid.TRIM_SHORT_2 to ObdPid.TRIM_LONG_2)
                .mapNotNull { (a, b) -> v(b)?.let { it + (v(a) ?: 0.0) } }.maxByOrNull { abs(it) }?.let {
                    add(grade(abs(it), 12.0, 25.0), if (abs(it) <= 12) R.string.qc_mix_ok else if (it > 0) R.string.qc_mix_lean else R.string.qc_mix_rich, Shown(ObdPid.TRIM_LONG_1, it))
                }
        }

        // Sotto gli 8 V o sopra i 18 non e' la batteria di un'auto.
        (v(ObdPid.VOLTAGE) ?: volts)?.takeIf { it in 8.0..18.0 }?.let {
            val shown = Shown(ObdPid.VOLTAGE, it)
            when {
                it > 15.2 -> add(Level.BAD, R.string.qc_12v_high, shown)
                running && it < 12.8 -> add(if (it < 12.2) Level.BAD else Level.WARN, R.string.qc_12v_weak, shown)
                !running && it < 12.3 -> add(if (it < 11.8) Level.BAD else Level.WARN, R.string.qc_12v_low, shown)
                else -> add(Level.OK, R.string.qc_12v_ok, shown)
            }
        }

        val checks = d?.sinceClear?.ecus.orEmpty().flatMap { it.done.values }
        if (checks.isNotEmpty()) checks.count { !it }.let { if (it == 0) add(Level.OK, R.string.qc_ready) else add(Level.WARN, R.string.qc_not_ready, it) }
        v(ObdPid.KM_CLEAR)?.takeIf { it < 100 }?.let { add(Level.WARN, R.string.qc_cleared, Shown(ObdPid.KM_CLEAR, it)) }

        v(ObdPid.EV_SOH)?.let {
            val shown = Shown(ObdPid.EV_SOH, it)
            if (it >= 80) add(Level.OK, R.string.qc_normal, ObdPid.EV_SOH, shown) else add(if (it < 70) Level.BAD else Level.WARN, R.string.qc_soh_low, shown)
        }
        // Sotto sforzo o in carica le celle si allontanano da sole.
        v(ObdPid.EV_CELL_DELTA)?.takeIf { abs(v(ObdPid.EV_POWER) ?: 0.0) < 5 }?.let {
            val l = grade(it, 60.0, 150.0)
            if (l == Level.OK) add(l, R.string.qc_normal, ObdPid.EV_CELL_DELTA, Shown(ObdPid.EV_CELL_DELTA, it)) else add(l, R.string.qc_cells, Shown(ObdPid.EV_CELL_DELTA, it))
        }

        val tyres = TYRES.flatMap { it.toList() }.mapNotNull { p -> v(p)?.let { p to it } }.toMap()
        val low = tyres.filter { it.value < 1.8 }
        for ((p, x) in low) add(if (x < 1.5) Level.BAD else Level.WARN, R.string.qc_tyre_low, p, Shown(p, x))
        var far = false
        for ((a, b) in TYRES) {
            val x = tyres[a] ?: continue
            val y = tyres[b] ?: continue
            val p = if (x < y) a else b
            if (abs(x - y) > 0.3 && p !in low) { far = true; add(Level.WARN, R.string.qc_tyre_diff, p, Shown(p, minOf(x, y))) }
        }
        if (tyres.size == 4 && low.isEmpty() && !far)
            add(Level.OK, R.string.qc_tyres_ok, Shown(ObdPid.TYRE_FL, tyres.values.min()), Shown(ObdPid.TYRE_FL, tyres.values.max()))
    }.sortedByDescending { it.level }

    fun verdict(all: List<Finding>): Level = all.maxOfOrNull { it.level } ?: Level.OK
}
