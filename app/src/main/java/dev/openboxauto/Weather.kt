package dev.openboxauto

import android.content.Context
import android.location.Geocoder
import android.location.Location
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Meteo da Open-Meteo (gratuito, senza chiave). Si invia solo la posizione arrotondata a
 * ~1 km (due decimali). Il risultato resta in memoria 15 minuti.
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
    ) {
        val description: String get() = describe(code)
    }

    /** Previsione di un'ora: "16", temperatura, codice WMO, probabilita' di pioggia (%; -1 = n.d.). */
    data class Hour(val label: String, val temperature: Double, val code: Int, val rain: Int)

    private const val HOURS = 4

    @Volatile
    private var cache: Now? = null

    private const val MAX_AGE_MS = 15 * 60 * 1000L

    fun cached(): Now? = cache

    /** Bloccante: da chiamare fuori dal thread principale. */
    fun fetch(context: Context, location: Location): Now? {
        cache?.let { if (System.currentTimeMillis() - it.time < MAX_AGE_MS) return it }
        val lat = String.format(Locale.US, "%.2f", location.latitude)
        val lon = String.format(Locale.US, "%.2f", location.longitude)
        val url = URL(
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,weather_code" +
                "&daily=temperature_2m_max,temperature_2m_min" +
                "&hourly=temperature_2m,weather_code,precipitation_probability" +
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
                Geocoder(context, Locale.ITALY).getFromLocation(location.latitude, location.longitude, 1)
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
        val out = mutableListOf<Hour>()
        for (i in 0 until times.length()) {
            val t = times.getString(i)
            if (t <= now) continue
            out += Hour(t.substring(11, 13).trimStart('0').ifEmpty { "0" }, temps.getDouble(i), codes.getInt(i),
                rain?.optInt(i, -1) ?: -1)
            if (out.size == HOURS) break
        }
        return out
    }

    /** Codici WMO del tempo presente. */
    fun describe(code: Int): String = when (code) {
        0 -> "Sereno"
        1 -> "Poco nuvoloso"
        2 -> "Parzialmente nuvoloso"
        3 -> "Coperto"
        45, 48 -> "Nebbia"
        51, 53, 55 -> "Pioviggine"
        56, 57 -> "Pioviggine gelata"
        61, 63 -> "Pioggia"
        65 -> "Pioggia forte"
        66, 67 -> "Pioggia gelata"
        71, 73, 75, 77 -> "Neve"
        80, 81, 82 -> "Rovesci"
        85, 86 -> "Rovesci di neve"
        95 -> "Temporale"
        96, 99 -> "Temporale con grandine"
        else -> "—"
    }

    fun symbol(code: Int): String = when (code) {
        0 -> "☀"
        1, 2 -> "⛅"
        3 -> "☁"
        45, 48 -> "🌫"
        in 51..67, in 80..82 -> "🌧"
        in 71..77, 85, 86 -> "❄"
        in 95..99 -> "⛈"
        else -> "·"
    }
}
