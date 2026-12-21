package dev.openboxauto

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * Da dove arrivano le previsioni della schermata Meteo dell'auto. Oggi c'e' solo Open-Meteo
 * (gratuito, senza chiave); un'altra sorgente (per esempio la Weather API di Google, che
 * vuole una chiave con fatturazione data dall'utente) implementa questa interfaccia e si
 * assegna a [Weather.source], senza toccare la schermata.
 */
interface WeatherSource {
    /** Nome mostrato in piccolo sulla schermata ("Dati Open-Meteo"). */
    val name: String

    /**
     * Previsioni per la posizione (gia' arrotondata dal chiamante). Bloccante, fuori dal
     * thread principale; in caso d'errore lancia un'eccezione. Il luogo lo aggiunge [Weather].
     */
    fun forecast(latitude: Double, longitude: Double): Weather.Forecast
}

/**
 * Open-Meteo: previsioni (oggi, ore, 7 giorni) e, a parte, qualita' dell'aria. Le ore e i
 * giorni arrivano gia' nel fuso del posto (timezone=auto) come testo "2026-12-21T15:00".
 */
object OpenMeteoSource : WeatherSource {

    override val name = "Open-Meteo"

    /** Ore tenute (la schermata ne mostra quante ne stanno nella larghezza). */
    private const val HOURS = 24

    override fun forecast(latitude: Double, longitude: Double): Weather.Forecast {
        val lat = String.format(Locale.US, "%.2f", latitude)
        val lon = String.format(Locale.US, "%.2f", longitude)
        val json = get(
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,apparent_temperature,relative_humidity_2m,is_day,weather_code," +
                "wind_speed_10m,wind_direction_10m,wind_gusts_10m" +
                "&hourly=temperature_2m,weather_code,precipitation_probability,precipitation,is_day" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max," +
                "precipitation_sum,sunrise,sunset,uv_index_max" +
                "&forecast_days=7&timezone=auto&wind_speed_unit=kmh"
        )
        val c = json.getJSONObject("current")
        val now = c.getString("time")
        val current = Weather.Current(
            temperature = c.getDouble("temperature_2m"),
            feelsLike = c.optDouble("apparent_temperature", c.getDouble("temperature_2m")),
            code = c.getInt("weather_code"),
            isDay = c.optInt("is_day", 1) == 1,
            humidity = c.optInt("relative_humidity_2m", -1),
            windKmh = c.optDouble("wind_speed_10m", 0.0),
            gustKmh = c.optDouble("wind_gusts_10m", 0.0),
            windDirection = c.optInt("wind_direction_10m", -1),
            localTime = now,
        )
        // La qualita' dell'aria e' un servizio a parte: se manca, la schermata non la mostra.
        val air = runCatching { air(lat, lon) }
            .onFailure { Diag.log("Meteo: qualita' dell'aria non disponibile (${it.message})") }
            .getOrNull()
        return Weather.Forecast(
            place = null,
            source = name,
            time = System.currentTimeMillis(),
            current = current,
            hours = hours(json.getJSONObject("hourly"), now),
            days = days(json.getJSONObject("daily")),
            air = air,
        )
    }

    /**
     * Dall'ora in corso in poi: le stringhe ISO dello stesso formato si confrontano come testo,
     * e "2026-12-21T15" (le prime 13 lettere) e' l'ora piena di "2026-12-21T15:20".
     */
    private fun hours(h: JSONObject, now: String): List<Weather.HourItem> {
        val times = h.getJSONArray("time")
        val temps = h.getJSONArray("temperature_2m")
        val codes = h.getJSONArray("weather_code")
        val rain = h.optJSONArray("precipitation_probability")
        val mm = h.optJSONArray("precipitation")
        val day = h.optJSONArray("is_day")
        val hourNow = now.take(13)
        val out = mutableListOf<Weather.HourItem>()
        for (i in 0 until times.length()) {
            val t = times.getString(i)
            if (t.take(13) < hourNow) continue
            out += Weather.HourItem(
                time = t,
                label = if (out.isEmpty()) "Ora" else t.substring(11, 13).trimStart('0').ifEmpty { "0" },
                temperature = temps.getDouble(i),
                code = codes.getInt(i),
                rain = rain.intOr(i, -1),
                precipitation = mm.doubleOr(i, 0.0),
                isDay = day.intOr(i, 1) == 1,
            )
            if (out.size == HOURS) break
        }
        return out
    }

    private fun days(d: JSONObject): List<Weather.Day> {
        val dates = d.getJSONArray("time")
        val out = mutableListOf<Weather.Day>()
        for (i in 0 until dates.length()) {
            val date = dates.getString(i)
            out += Weather.Day(
                date = date,
                label = dayLabel(date, i),
                code = d.getJSONArray("weather_code").getInt(i),
                min = d.getJSONArray("temperature_2m_min").getDouble(i),
                max = d.getJSONArray("temperature_2m_max").getDouble(i),
                rain = d.optJSONArray("precipitation_probability_max").intOr(i, -1),
                precipitation = d.optJSONArray("precipitation_sum").doubleOr(i, 0.0),
                sunrise = d.optJSONArray("sunrise")?.optString(i)?.let(::clock),
                sunset = d.optJSONArray("sunset")?.optString(i)?.let(::clock),
                uv = d.optJSONArray("uv_index_max").doubleOr(i, -1.0).takeIf { it >= 0 },
            )
        }
        return out
    }

    private fun air(lat: String, lon: String): Weather.Air {
        val c = get(
            "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$lat&longitude=$lon" +
                "&current=european_aqi,pm2_5&timezone=auto"
        ).getJSONObject("current")
        return Weather.Air(c.getInt("european_aqi"), c.optDouble("pm2_5").takeIf { !it.isNaN() })
    }

    /** "Oggi", poi il giorno della settimana: "Lun", "Mar"... */
    private fun dayLabel(date: String, index: Int): String =
        if (index == 0) "Oggi"
        else runCatching {
            LocalDate.parse(date).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ITALIAN)
                .trimEnd('.').replaceFirstChar { it.uppercase() }
        }.getOrDefault(date.takeLast(5))

    /** "2026-12-21T07:42" -> "7:42". */
    private fun clock(iso: String): String? =
        iso.takeIf { it.length >= 16 }?.substring(11, 16)?.trimStart('0')?.let { if (it.startsWith(":")) "0$it" else it }

    // Valori mancanti: Open-Meteo mette null dove non ha il dato.
    private fun JSONArray?.intOr(i: Int, def: Int) = if (this == null || isNull(i)) def else optInt(i, def)
    private fun JSONArray?.doubleOr(i: Int, def: Double) = if (this == null || isNull(i)) def else optDouble(i, def)

    private fun get(url: String): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
        }
        try {
            if (conn.responseCode != 200) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }
                throw IllegalStateException("HTTP ${conn.responseCode}: ${err?.take(200)}")
            }
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }
}
