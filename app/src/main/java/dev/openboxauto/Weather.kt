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
    ) {
        val description: String get() = describe(code)
    }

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
                "&daily=temperature_2m_max,temperature_2m_min&forecast_days=1&timezone=auto"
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
            ).also { cache = it }
        } catch (t: Throwable) {
            Diag.error("meteo", t)
            cache
        }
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
