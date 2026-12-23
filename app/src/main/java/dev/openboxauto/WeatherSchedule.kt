package dev.openboxauto

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Quando scaricare il meteo. Solo calcolo, senza Android (WeatherScheduleTest); lo usa [WeatherKeeper].
 *
 * Il dato dura un quarto d'ora; meno se intanto ci si e' spostati di molto, o si e' saliti o scesi di
 * [CLIMB_M] metri (circa 2 °C). Dopo un errore si riprova sempre piu' di rado. Con l'auto collegata
 * si scarica anche se il meteo non si vede ([inSession]), ma solo se serve a qualcosa.
 * Gli orari sono elapsedRealtime, in ms.
 */
class WeatherSchedule {

    /** Un posto; [altitude] in metri, se il GPS la da'. */
    class Place(val latitude: Double, val longitude: Double, val altitude: Double? = null) {
        /** Due decimali, circa 1 km: di piu' non esce dal telefono. */
        fun rounded() = Place(round(latitude * 100) / 100, round(longitude * 100) / 100, altitude)

        fun km(o: Place): Double {
            val a = sin(Math.toRadians(o.latitude - latitude) / 2).pow(2) +
                cos(Math.toRadians(latitude)) * cos(Math.toRadians(o.latitude)) * sin(Math.toRadians(o.longitude - longitude) / 2).pow(2)
            return 2 * EARTH_KM * asin(min(1.0, sqrt(a)))
        }
    }

    /** Il dato in memoria: scaricato a [at] per [place]. */
    class Data(val at: Long, val place: Place)

    enum class Net {
        OK,
        /** Risparmio dati acceso e rete a consumo: si scarica solo quello che si sta guardando. */
        SAVER,
        NONE,
    }

    private val sessions = mutableSetOf<Any>()
    private var failures = 0
    private var retryAt = Long.MIN_VALUE

    /** Sessioni dell'auto aperte: Android Auto puo' aprire la nuova prima di chiudere la vecchia. */
    val active: Boolean get() = sessions.isNotEmpty()

    /** True se e' la prima: l'aggiornamento parte adesso. */
    fun open(session: Any): Boolean {
        val first = sessions.isEmpty()
        return sessions.add(session) && first
    }

    /** True se era l'ultima: l'aggiornamento si ferma. Il dato e le attese restano per la prossima. */
    fun close(session: Any): Boolean = sessions.remove(session) && sessions.isEmpty()

    /** Il dato non basta piu', e non si sta aspettando dopo un errore. */
    fun due(now: Long, data: Data?, here: Place): Boolean = now >= retryAt && old(now, data, here)

    private fun old(now: Long, data: Data?, here: Place): Boolean {
        val age = now - (data ?: return true).at
        return age >= MAX_AGE_MS || age >= MIN_AGE_MS && moved(data.place, here)
    }

    /** Per una schermata che si sta guardando: anche col risparmio dati, come le altre app aperte. */
    fun onScreen(now: Long, net: () -> Net, data: Data?, here: Place): Boolean = due(now, data, here) && net() != Net.NONE

    /** Per la sessione dell'auto, qualunque app ci sia davanti. */
    fun inSession(now: Long, wanted: Boolean, net: () -> Net, data: Data?, here: Place): Boolean =
        active && wanted && due(now, data, here) && net() == Net.OK

    /** Fine di uno scaricamento. */
    fun result(now: Long, ok: Boolean) {
        failures = if (ok) 0 else failures + 1
        retryAt = if (ok) Long.MIN_VALUE else now + RETRY_MS[min(failures, RETRY_MS.size) - 1]
    }

    companion object {
        const val MAX_AGE_MS = 15 * 60_000L
        /** Anche spostandosi in fretta, non piu' spesso di cosi'. */
        const val MIN_AGE_MS = 5 * 60_000L
        const val FAR_KM = 15.0
        const val CLIMB_M = 300.0
        private val RETRY_MS = longArrayOf(60_000L, 2 * 60_000L, 5 * 60_000L, 10 * 60_000L)
        private const val EARTH_KM = 6371.0

        fun moved(from: Place, to: Place): Boolean =
            from.km(to) >= FAR_KM || from.altitude != null && to.altitude != null && abs(from.altitude - to.altitude) >= CLIMB_M
    }
}
