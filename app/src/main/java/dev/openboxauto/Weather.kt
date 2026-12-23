package dev.openboxauto

import android.content.Context
import android.location.Geocoder
import android.location.Location
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Meteo da Open-Meteo (gratuito, senza chiave). Si invia solo la posizione arrotondata a
 * ~1 km (due decimali). Il risultato resta in memoria 15 minuti.
 *
 * Due livelli: [fetch]/[Now] per la scheda del cruscotto (poche cose, una richiesta piccola) e
 * [forecast]/[Forecast] per la schermata Meteo dell'auto (ore, 7 giorni, vento, aria), che
 * passa da [source] e quindi puo' cambiare sorgente.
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

    @Volatile
    private var cache: Now? = null

    private const val MAX_AGE_MS = 15 * 60 * 1000L

    fun cached(): Now? = cache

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

    @Volatile
    private var forecastCache: Forecast? = null

    fun cachedForecast(): Forecast? = forecastCache

    /**
     * Solo per le prove (DebugWeatherActivity): cambia tempo e giorno/notte delle previsioni in
     * memoria (schermata e scheda del cruscotto), per vedere sfondi e icone senza aspettare la
     * pioggia. Il prossimo aggiornamento vero lo sostituisce.
     */
    fun overrideForTest(code: Int, isDay: Boolean, temperature: Double? = null) {
        forecastCache = forecastCache?.let { it.copy(current = it.current.copy(code = code, isDay = isDay)) }
        cache = cache?.copy(code = code, isDay = isDay) // anche la scheda del cruscotto
        if (temperature != null) cache = cache?.copy(temperature = temperature) // per l'avviso del ghiaccio
    }

    /**
     * Previsioni complete, bloccante: da chiamare fuori dal thread principale. Con [force] si
     * ignora la copia in memoria (tocco sulla schermata). In caso d'errore resta l'ultima
     * copia, anche vecchia: meglio di uno schermo vuoto in galleria.
     */
    fun forecast(context: Context, location: Location, force: Boolean = false): Forecast? {
        if (!force) forecastCache?.let { if (System.currentTimeMillis() - it.time < MAX_AGE_MS) return it }
        return try {
            val f = source.forecast(location.latitude, location.longitude)
                .copy(place = placeName(context, location))
            forecastCache = f
            // La scheda del cruscotto usa gli stessi dati: niente seconda richiesta.
            cache = nowFrom(f)
            Diag.log("Meteo (${f.source}): ${f.current.temperature}° codice ${f.current.code}, " +
                "${f.hours.size} ore, ${f.days.size} giorni, aria ${f.air?.europeanAqi ?: "n.d."}")
            f
        } catch (t: Throwable) {
            Diag.error("previsioni meteo", t)
            forecastCache
        }
    }

    private fun placeName(context: Context, location: Location): String? = runCatching {
        @Suppress("DEPRECATION")
        Geocoder(context, Locale.getDefault()).getFromLocation(location.latitude, location.longitude, 1)
            ?.firstOrNull()?.let { it.locality ?: it.subAdminArea }
    }.getOrNull()

    /** La scheda del cruscotto mostra le ore dopo quella in corso. */
    private fun nowFrom(f: Forecast): Now? {
        val today = f.days.firstOrNull() ?: return null
        return Now(
            f.place, f.current.temperature, f.current.code, today.min, today.max, f.time,
            f.hours.drop(1).take(HOURS).map {
                Hour(hourLabel(it.time), it.temperature, it.code, it.rain, it.isDay)
            },
            f.current.isDay,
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

    /** Bloccante: da chiamare fuori dal thread principale. */
    fun fetch(context: Context, location: Location): Now? {
        cache?.let { if (System.currentTimeMillis() - it.time < MAX_AGE_MS) return it }
        val lat = String.format(Locale.US, "%.2f", location.latitude)
        val lon = String.format(Locale.US, "%.2f", location.longitude)
        val url = URL(
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,weather_code,is_day" +
                "&daily=temperature_2m_max,temperature_2m_min" +
                "&hourly=temperature_2m,weather_code,precipitation_probability,is_day" +
                "&forecast_days=2&timezone=auto"
        )
        return try {
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val json = JSONObject(body)
            val current = json.getJSONObject("current")
            val daily = json.getJSONObject("daily")
            val place = runCatching {
                @Suppress("DEPRECATION")
                Geocoder(context, Locale.getDefault()).getFromLocation(location.latitude, location.longitude, 1)
                    ?.firstOrNull()?.let { it.locality ?: it.subAdminArea }
            }.getOrNull()
            Now(
                place,
                current.getDouble("temperature_2m"),
                current.getInt("weather_code"),
                daily.getJSONArray("temperature_2m_min").getDouble(0),
                daily.getJSONArray("temperature_2m_max").getDouble(0),
                System.currentTimeMillis(),
                runCatching { hours(json, current.getString("time")) }.getOrDefault(emptyList()),
                current.optInt("is_day", 1) == 1,
            ).also { cache = it }
        } catch (t: Throwable) {
            Diag.error("meteo", t)
            cache
        }
    }

    /**
     * Ore dopo [now] ("2026-12-21T15:00", ora locale del posto come le orarie): le stringhe
     * ISO dello stesso formato si confrontano come testo.
     */
    private fun hours(json: JSONObject, now: String): List<Hour> {
        val h = json.getJSONObject("hourly")
        val times = h.getJSONArray("time")
        val temps = h.getJSONArray("temperature_2m")
        val codes = h.getJSONArray("weather_code")
        val rain = h.optJSONArray("precipitation_probability")
        val day = h.optJSONArray("is_day")
        val out = mutableListOf<Hour>()
        for (i in 0 until times.length()) {
            val t = times.getString(i)
            if (t <= now) continue
            out += Hour(hourLabel(t), temps.getDouble(i), codes.getInt(i),
                rain?.optInt(i, -1) ?: -1, day?.optInt(i, 1) != 0)
            if (out.size == HOURS) break
        }
        return out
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
