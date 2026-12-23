package dev.openboxauto.obd

import dev.openboxauto.R
import dev.openboxauto.tr
import java.util.Locale

/** Cosa dice lo storico della batteria, a parole: la schermata e il rapporto. */
object BatteryText {

    enum class Level { DROP, UNKNOWN, STABLE }

    fun volts(v: Double): String = "%.2f".format(Locale.getDefault(), v)

    /** La tendenza della tensione a riposo, o perche' non si puo' dire. [all] non vuoto, [days] di [source]. */
    fun trend(all: List<Ignition>, days: List<BatteryDay>, source: VoltSource, today: Long): Pair<Level, String> {
        val drop = BatteryTrend.drop(days, today, BatteryTrend.minDrop(source))
        val rest = days.filter { it.rest != null && it.day > today - BatteryTrend.WINDOW_DAYS }
        return when {
            drop != null -> Level.DROP to tr(R.string.bat_drop, drop.days, volts(drop.volts), drop.readings)
            rest.isEmpty() && all.last().offCharging -> Level.UNKNOWN to tr(R.string.bat_hybrid)
            rest.isNotEmpty() && today - rest.last().day > BatteryTrend.FRESH_DAYS -> Level.UNKNOWN to tr(R.string.bat_old, BatteryTrend.FRESH_DAYS)
            rest.size < BatteryTrend.MIN_READINGS || rest.last().day - rest.first().day < BatteryTrend.MIN_SPAN_DAYS ->
                Level.UNKNOWN to tr(R.string.bat_few, BatteryTrend.MIN_READINGS, rest.size)
            else -> Level.STABLE to tr(R.string.bat_stable, BatteryTrend.WINDOW_DAYS)
        }
    }
}
