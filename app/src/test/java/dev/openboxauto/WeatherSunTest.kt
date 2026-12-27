package dev.openboxauto

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** Alba e tramonto dalla risposta di Open-Meteo, anche dove il sole non sorge o non tramonta (valori veri di Kiruna). */
class WeatherSunTest {
    private fun sun(sunrise: String, sunset: String): Pair<String?, String?> {
        val day = OpenMeteoSource.days(JSONObject("""{"time":["2026-12-27"],"weather_code":[0],"temperature_2m_min":[-9.0],
            "temperature_2m_max":[-3.0],"sunrise":[$sunrise],"sunset":[$sunset]}""")).single()
        return day.sunrise to day.sunset
    }

    @Test fun giornoNormale() = assertEquals("7:42" to "16:45", sun("\"2026-12-27T07:42\"", "\"2026-12-27T16:45\""))

    @Test fun nottePolare() = assertEquals(null to null, sun("\"2026-12-27T00:00\"", "\"2026-12-27T00:00\""))

    @Test fun soleDiMezzanotte() = assertEquals(null to null, sun("\"2026-06-20T00:00\"", "\"2026-06-21T00:00\""))

    @Test fun tramontoVeroAMezzanotte() = assertEquals("1:31" to "0:00", sun("\"2026-05-24T01:31\"", "\"2026-05-25T00:00\""))

    @Test fun datoMancante() = assertEquals(null to null, sun("null", "null"))
}
