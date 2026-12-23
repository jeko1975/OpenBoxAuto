package dev.openboxauto

import android.content.Context
import android.location.Geocoder
import android.os.SystemClock
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Meteo da Open-Meteo (gratuito, senza chiave). Si invia solo la posizione arrotondata a
 * ~1 km (due decimali). Un dato solo per tutti, in memoria: [Forecast] per la schermata Meteo dell'auto
 * e, ricavato da quello, [Now] per la scheda del cruscotto e l'avviso del ghiaccio. Quando si scarica
 * lo decide [WeatherKeeper]; da dove, [source].
 */
object Weather {

    data class Now(
        val place: String?,
        val temperature: Double,
        val code: Int,
        val min: Double,
        val max: Double,
        val time: Long,
        /** Le prossime ore (dalla prossima ora piena), al massimo [HOURS]. */
        val hours: List<Hour> = emptyList(),
        /** Giorno o notte nel posto (per l'icona: sole o luna). */
        val isDay: Boolean = true,
        /** [time] sull'orologio che non si sposta mai (elapsedRealtime), per sapere quanto e' vecchio. */
        val at: Long = 0,
    ) {
        val description: String get() = describe(code)
    }

    /** Previsione di un'ora: "16", temperatura, codice WMO, probabilita' di pioggia (%; -1 = n.d.). */
    data class Hour(
        val label: String,
        val temperature: Double,
        val code: Int,
        val rain: Int,
        /** Giorno o notte a quell'ora (per l'icona: sole o luna). */
        val isDay: Boolean = true,
    )

    private const val HOURS = 4

    /** Oltre questa eta' l'avviso del ghiaccio non lo usa e dove si vede c'e' scritto di quando e'. */
    const val STALE_MS = 30 * 60_000L
    /** Oltre non si mostra piu': l'ora da sola non direbbe di che giorno e'. */
    private const val GONE_MS = 12 * 60 * 60_000L

    /** L'ultimo dato, con l'ora e il posto (gia' arrotondato) dello scaricamento. */
    private class Stored(val forecast: Forecast, val now: Now?, val data: WeatherSchedule.Data, val airAsked: Boolean)

    @Volatile
    private var stored: Stored? = null

    private fun age(s: Stored) = SystemClock.elapsedRealtime() - s.data.at
    private fun shown(): Stored? = stored?.takeIf { age(it) < GONE_MS }

    fun cached(): Now? = shown()?.now

    /** Dato vecchio: si puo' essere altrove. */
    fun stale(): Boolean = shown()?.let { age(it) > STALE_MS } == true

    /** Quando e per dove e' stato scaricato, per [WeatherSchedule]. */
    fun data(): WeatherSchedule.Data? = stored?.data

    /** Previsioni ancora senza la qualita' dell'aria, mai chiesta. */
    fun airMissing(): Boolean = stored?.airAsked == false

    // ---- previsioni complete (schermata Meteo dell'auto) ----

    /** Previsioni complete da una [WeatherSource]. */
    data class Forecast(
        val place: String?,
        /** Nome della sorgente, mostrato sulla schermata. */
        val source: String,
        val time: Long,
        val current: Current,
        /** Dall'ora in corso (etichetta "Ora") in avanti. */
        val hours: List<HourItem>,
        /** Da oggi (etichetta "Oggi"), di solito 7. */
        val days: List<Day>,
        /** Qualita' dell'aria, se la sorgente la da'. */
        val air: Air?,
    )

    data class Current(
        val temperature: Double,
        val feelsLike: Double,
        val code: Int,
        val isDay: Boolean,
        /** Umidita' relativa in %, -1 = n.d. */
        val humidity: Int,
        val windKmh: Double,
        val gustKmh: Double,
        /** Da dove soffia, in gradi (0 = nord); -1 = n.d. */
        val windDirection: Int,
        /** Ora locale del posto, "2026-12-21T15:15". */
        val localTime: String,
    )

    /** Un'ora: "15" (o "Ora"), temperatura, codice WMO, pioggia (% e mm). */
    data class HourItem(
        val time: String,
        /** La prima ora della lista, che si mostra come "Ora". */
        val first: Boolean,
        val temperature: Double,
        val code: Int,
        /** Probabilita' di pioggia in %, -1 = n.d. */
        val rain: Int,
        val precipitation: Double,
        val isDay: Boolean,
    ) {
        /** Calcolata a ogni uso, cosi' segue subito la lingua del sistema. */
        val label: String get() = if (first) tr(R.string.info_weather_now) else hourLabel(time)
    }

    data class Day(
        val date: String,
        /** 0 = oggi. */
        val index: Int,
        val code: Int,
        val min: Double,
        val max: Double,
        val rain: Int,
        val precipitation: Double,
        /** "7:42", ora locale del posto. */
        val sunrise: String?,
        val sunset: String?,
        val uv: Double?,
    ) {
        /** "Oggi", poi il giorno della settimana nella lingua del sistema: "Lun", "Mar"... */
        val label: String get() =
            if (index == 0) tr(R.string.info_today)
            else runCatching {
                java.time.LocalDate.parse(date).dayOfWeek
                    .getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault())
                    .trimEnd('.').replaceFirstChar { it.uppercase() }
            }.getOrDefault(date.takeLast(5))
    }

    /** Indice europeo della qualita' dell'aria (EAQI) e PM2.5 in µg/m³. */
    data class Air(val europeanAqi: Int, val pm25: Double?) {
        val label: String get() = when {
            europeanAqi <= 20 -> tr(R.string.info_air_good)
            europeanAqi <= 40 -> tr(R.string.info_air_fair)
            europeanAqi <= 60 -> tr(R.string.info_air_moderate)
            europeanAqi <= 80 -> tr(R.string.info_air_poor)
            europeanAqi <= 100 -> tr(R.string.info_air_very_poor)
            else -> tr(R.string.info_air_extremely_poor)
        }
    }

    /** Sorgente delle previsioni complete: si cambia qui (per esempio Google con una chiave). */
    @Volatile
    var source: WeatherSource = OpenMeteoSource

    fun cachedForecast(): Forecast? = shown()?.forecast

    /**
     * Solo per le prove (DebugWeatherActivity): cambia tempo e giorno/notte delle previsioni in
     * memoria (schermata e scheda del cruscotto), per vedere sfondi e icone senza aspettare la
     * pioggia. Il prossimo aggiornamento vero lo sostituisce.
     */
    fun overrideForTest(code: Int, isDay: Boolean, temperature: Double? = null) {
        val s = stored ?: return
        stored = Stored(
            s.forecast.copy(current = s.forecast.current.copy(code = code, isDay = isDay)),
            // La temperatura solo nella scheda: per l'avviso del ghiaccio.
            s.now?.copy(code = code, isDay = isDay, temperature = temperature ?: s.now.temperature),
            s.data, s.airAsked,
        )
    }

    /** Solo per le prove: come se il dato fosse stato scaricato [minutes] minuti prima. */
    fun ageForTest(minutes: Int) {
        val s = stored?.takeIf { BuildConfig.DEBUG } ?: return
        val ms = minutes * 60_000L
        stored = Stored(s.forecast.copy(time = s.forecast.time - ms), s.now?.copy(time = s.now.time - ms, at = s.now.at - ms),
            WeatherSchedule.Data(s.data.at - ms, s.data.place), s.airAsked)
    }

    /**
     * Scarica per [place] (gia' arrotondato), bloccante: lo chiama solo [WeatherKeeper]. In caso
     * d'errore resta l'ultimo dato, anche vecchio: meglio di uno schermo vuoto in galleria.
     */
    fun download(context: Context, place: WeatherSchedule.Place, air: Boolean): Boolean = try {
        val before = stored
        val sameSpot = before?.data?.place?.takeIf { it.latitude == place.latitude && it.longitude == place.longitude } != null
        val f = source.forecast(place.latitude, place.longitude).copy(
            place = before?.forecast?.place?.takeIf { sameSpot } ?: placeName(context, place),
            // Senza chiederla resta quella di prima, finche' la schermata Meteo non la chiede di nuovo.
            air = if (air) airOrNull(place) else before?.forecast?.air,
        )
        val at = SystemClock.elapsedRealtime()
        stored = Stored(f, nowFrom(f, at), WeatherSchedule.Data(at, place), air)
        Diag.log("Meteo (${f.source}): ${f.current.temperature}° codice ${f.current.code}, " +
            "${f.hours.size} ore, ${f.days.size} giorni" + if (air) ", aria ${f.air?.europeanAqi ?: "n.d."}" else "")
        true
    } catch (t: Throwable) {
        Diag.error("meteo", t)
        false
    }

    /** Solo la qualita' dell'aria, per le previsioni gia' in memoria. Bloccante, come [download]. */
    fun downloadAir() {
        val s = stored ?: return
        val air = airOrNull(s.data.place)
        stored = Stored(s.forecast.copy(air = air), s.now, s.data, airAsked = true)
        if (air != null) Diag.log("Meteo: aggiunta l'aria ${air.europeanAqi}")
    }

    /** E' un servizio a parte: se manca, la schermata non la mostra. */
    private fun airOrNull(place: WeatherSchedule.Place): Air? = runCatching { source.air(place.latitude, place.longitude) }
        .onFailure { Diag.log("Meteo: qualita' dell'aria non disponibile (${it.message})") }.getOrNull()

    /** Anche il nome del posto si chiede con la posizione arrotondata. */
    private fun placeName(context: Context, place: WeatherSchedule.Place): String? = runCatching {
        @Suppress("DEPRECATION")
        Geocoder(context, Locale.getDefault()).getFromLocation(place.latitude, place.longitude, 1)
            ?.firstOrNull()?.let { it.locality ?: it.subAdminArea }
    }.getOrNull()

    /** La scheda del cruscotto mostra le ore dopo quella in corso. */
    private fun nowFrom(f: Forecast, at: Long): Now? {
        val today = f.days.firstOrNull() ?: return null
        return Now(
            f.place, f.current.temperature, f.current.code, today.min, today.max, f.time,
            f.hours.drop(1).take(HOURS).map {
                Hour(hourLabel(it.time), it.temperature, it.code, it.rain, it.isDay)
            },
            f.current.isDay,
            at,
        )
    }

    /** Emoji a colori per la schermata grande, con la luna di notte. */
    fun emoji(code: Int, isDay: Boolean = true): String = when (code) {
        0 -> if (isDay) "☀️" else "🌙"
        1 -> if (isDay) "🌤️" else "🌙"
        2 -> if (isDay) "⛅" else "☁️"
        3 -> "☁️"
        // L'emoji della nebbia in ColorOS e' un riquadro grigio che sembra un carattere
        // mancante: si usa il simbolo meteorologico della nebbia.
        45, 48 -> "≡"
        51, 53, 55, 56, 57 -> "🌦️"
        61, 63, 65, 66, 67 -> "🌧️"
        80, 81, 82 -> if (isDay) "🌦️" else "🌧️"
        71, 73, 75, 77, 85, 86 -> "🌨️"
        95, 96, 99 -> "⛈️"
        else -> "·"
    }

    /** Direzione da cui soffia il vento, nella lingua dell'app: "N", "NE"... "NO". */
    fun windName(degrees: Int): String {
        if (degrees < 0) return ""
        val names = OpenBoxApp.instance.resources.getStringArray(R.array.info_wind_directions)
        return names[((degrees % 360) + 22) / 45 % 8]
    }

    // ---- orari mostrati: lingua del sistema e 12/24 ore come nelle impostazioni ----

    private fun is24h() = android.text.format.DateFormat.is24HourFormat(OpenBoxApp.instance)

    /** Ora piena per le colonne delle ore: "15" (24 h) o "3 PM" (12 h); da "2026-12-21T15:00". */
    fun hourLabel(iso: String): String {
        val h = iso.substring(11, 13).toInt()
        return if (is24h()) h.toString() else clockText("h", h, 0)
    }

    /** Orario "7:42" (ora locale del posto, come arriva dalla sorgente) nel formato del sistema. */
    fun clockLabel(hhmm: String): String = runCatching {
        val p = hhmm.trim().split(":")
        clockText(if (is24h()) "Hm" else "hm", p[0].toInt(), p[1].take(2).toInt())
    }.getOrDefault(hhmm)

    /** Orario di un istante del telefono (fuso del telefono) nel formato del sistema. */
    fun timeLabel(millis: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = millis }
        return clockText(if (is24h()) "Hm" else "hm", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    }

    /** Ore e minuti senza fuso (in UTC: niente salti dell'ora legale) con lo schema della lingua. */
    private fun clockText(skeleton: String, hour: Int, minute: Int): String {
        val locale = Locale.getDefault()
        val utc = TimeZone.getTimeZone("UTC")
        val c = Calendar.getInstance(utc).apply { clear(); set(2000, 0, 1, hour, minute) }
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton)
        return android.icu.text.SimpleDateFormat(pattern, locale).apply {
            timeZone = android.icu.util.TimeZone.getTimeZone("UTC")
        }.format(Date(c.timeInMillis))
    }

    /** Codici WMO del tempo presente. */
    fun describe(code: Int): String = when (code) {
        0 -> tr(R.string.info_wmo_clear)
        1 -> tr(R.string.info_wmo_mainly_clear)
        2 -> tr(R.string.info_wmo_partly_cloudy)
        3 -> tr(R.string.info_wmo_overcast)
        45, 48 -> tr(R.string.info_wmo_fog)
        51, 53, 55 -> tr(R.string.info_wmo_drizzle)
        56, 57 -> tr(R.string.info_wmo_freezing_drizzle)
        61, 63 -> tr(R.string.info_wmo_rain)
        65 -> tr(R.string.info_wmo_heavy_rain)
        66, 67 -> tr(R.string.info_wmo_freezing_rain)
        71, 73, 75, 77 -> tr(R.string.info_wmo_snow)
        80, 81, 82 -> tr(R.string.info_wmo_showers)
        85, 86 -> tr(R.string.info_wmo_snow_showers)
        95 -> tr(R.string.info_wmo_thunderstorm)
        96, 99 -> tr(R.string.info_wmo_thunderstorm_hail)
        else -> "—"
    }

    fun symbol(code: Int): String = when (code) {
        0 -> "☀"
        1, 2 -> "⛅"
        3 -> "☁"
        45, 48 -> "≡" // l'emoji della nebbia in ColorOS e' un riquadro grigio
        in 51..67, in 80..82 -> "🌧"
        in 71..77, 85, 86 -> "❄"
        in 95..99 -> "⛈"
        else -> "·"
    }
}
