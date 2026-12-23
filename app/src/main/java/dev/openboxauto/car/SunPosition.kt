package dev.openboxauto.car

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Altezza del sole sull'orizzonte, per il giorno/notte «alba/tramonto» del cruscotto
 * ([CarTheme]). Formule semplificate dell'almanacco (errore di qualche decimo di grado,
 * cioe' un paio di minuti sull'ora del tramonto): bastano e non serve la rete.
 */
object SunPosition {

    /** Sole sotto l'orizzonte come al tramonto ufficiale (rifrazione e mezzo disco). */
    const val SUNSET_DEG = -0.833

    private fun rad(d: Double) = d * PI / 180.0
    private fun deg(r: Double) = r * 180.0 / PI

    /** Altezza del sole in gradi a [lat], [lon] (gradi, est positivo) all'istante [millis]. */
    fun elevation(lat: Double, lon: Double, millis: Long): Double {
        val d = millis / 86_400_000.0 + 2440587.5 - 2451545.0 // giorni da J2000
        val g = rad(357.529 + 0.98560028 * d)                 // anomalia media
        val q = 280.459 + 0.98564736 * d                      // longitudine media
        val l = rad(q + 1.915 * sin(g) + 0.020 * sin(2 * g))  // longitudine eclittica
        val e = rad(23.439 - 0.00000036 * d)                  // inclinazione dell'asse
        val ra = atan2(cos(e) * sin(l), cos(l))
        val dec = asin(sin(e) * sin(l))
        val gmst = (18.697374558 + 24.06570982441908 * d).mod(24.0)
        val hourAngle = rad(gmst * 15.0 + lon) - ra
        val la = rad(lat)
        return deg(asin(sin(la) * sin(dec) + cos(la) * cos(dec) * cos(hourAngle)))
    }

    /** Notte: il sole e' gia' tramontato (o non e' ancora sorto). */
    fun isNight(lat: Double, lon: Double, millis: Long = System.currentTimeMillis()) =
        elevation(lat, lon, millis) < SUNSET_DEG
}
