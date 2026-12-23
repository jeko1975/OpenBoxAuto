package dev.openboxauto.drive

import dev.openboxauto.Weather
import dev.openboxauto.obd.ObdAlert
import dev.openboxauto.obd.ObdAlertGate
import dev.openboxauto.obd.ObdAlertKind

/** Da dove viene la temperatura esterna: la striscia lo dice sempre. */
enum class TempSource { CAR, WEATHER }

/**
 * Possibile ghiaccio: temperatura esterna a [limit] °C o meno. Solo calcolo, senza Android
 * (IceRuleTest); lo usa [DriveAlerts].
 *
 * Vale il sensore dell'auto (PID 46), se no il meteo gia' scaricato dall'app, se e' recente. Un valore
 * solo non basta: servono tre letture e mezzo minuto. Il sensore sta vicino al motore e da fermi, o al
 * sole, segna piu' del vero: una lettura alta conta come risalita solo in movimento, e per tre minuti
 * di fila. Fino a quella risalita, di almeno [BACK] gradi, l'avviso non si ripete.
 */
class IceRule(val limit: Double) {

    /** [celsius] letti a [at] (elapsedRealtime, ms). */
    class Reading(val celsius: Double, val at: Long)

    private val gate = ObdAlertGate(holdMs = 30_000, quietMs = 20 * 60_000L, clearMs = 180_000)
    private var source: TempSource? = null

    /**
     * Da chiamare ogni pochi secondi. [car] l'ultima lettura dell'auto; [waitCar]: l'auto deve ancora
     * dire se ha il sensore, il meteo aspetta; [weather] il dato del meteo, con l'ora in cui e' stato
     * scaricato.
     */
    fun onTick(now: Long, car: Reading?, waitCar: Boolean, weather: Reading?, moving: Boolean): ObdAlert? {
        val fromCar = car?.takeIf { usable(now, it) }
        val fromWeather = weather?.takeIf { !waitCar && it.celsius in SANE && now - it.at in 0..WEATHER_FRESH_MS }
        val r = fromCar ?: fromWeather ?: return null
        val s = if (fromCar != null) TempSource.CAR else TempSource.WEATHER
        // Due fonti diverse non si confermano a vicenda: l'attesa riparte, quello gia' detto resta detto.
        if (s != source) gate.restart()
        source = s
        val at = if (s == TempSource.CAR) r.at else now
        val fired = gate.sample(at, over = r.celsius <= limit, clear = moving && r.celsius >= limit + BACK)
        return if (fired) ObdAlert(ObdAlertKind.ICE, r.celsius, source = s) else null
    }

    companion object {
        /** Gradi sopra la soglia per dire che e' risalita davvero. */
        const val BACK = 2.0
        const val CAR_FRESH_MS = 60_000L
        /** In mezz'ora si puo' essere altrove: piu' vecchio, il dato del meteo non vale. */
        const val WEATHER_FRESH_MS = Weather.STALE_MS
        /** Fuori: sonda staccata (-40 °C) o risposta rovinata. */
        private val SANE = -38.0..60.0

        private fun usable(now: Long, car: Reading) = car.celsius in SANE && now - car.at in 0..CAR_FRESH_MS

        /** L'auto non da' la temperatura, e non la si sta aspettando: serve il meteo. */
        fun needsWeather(now: Long, car: Reading?, waitCar: Boolean): Boolean = !waitCar && (car == null || !usable(now, car))
    }
}
