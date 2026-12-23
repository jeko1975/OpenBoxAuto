package dev.openboxauto

import dev.openboxauto.WeatherSchedule.Data
import dev.openboxauto.WeatherSchedule.Net
import dev.openboxauto.WeatherSchedule.Place
import dev.openboxauto.drive.IceRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Quando si scarica il meteo durante un viaggio ([WeatherSchedule]), e quando serve all'avviso ([IceRule]). */
class WeatherScheduleTest {

    private val schedule = WeatherSchedule()
    private var now = 50_000_000L
    private var data: Data? = null
    private var here = Place(45.0, 10.0)
    private var net = Net.OK
    private var wanted = true
    /** Il servizio risponde. */
    private var up = true
    private var tries = 0

    /** Un controllo ogni 30 s, come [WeatherKeeper]; verso nord a [kmh]. Dice quante volte si e' provato. */
    private fun drive(minutes: Int, kmh: Double = 0.0, climbPerMin: Double = 0.0): Int {
        val before = tries
        repeat(minutes * 2) {
            now += 30_000
            here = Place(here.latitude + kmh / 120 / 111.195, here.longitude, here.altitude?.plus(climbPerMin / 2))
            if (schedule.inSession(now, wanted, { net }, data, here)) {
                tries++
                if (up) data = Data(now, here.rounded())
                schedule.result(now, up)
            }
        }
        return tries - before
    }

    @Test fun `da fermi ogni quarto d'ora`() {
        schedule.open("auto")
        assertEquals(1, drive(1))
        assertEquals(0, drive(14))
        assertEquals(1, drive(2))
        assertEquals(4, drive(60))
    }

    @Test fun `il dato non supera mai l'eta' dell'avviso`() {
        schedule.open("auto")
        drive(1)
        repeat(180) {
            drive(1, kmh = 50.0)
            assertTrue(now - data!!.at < IceRule.WEATHER_FRESH_MS)
        }
    }

    @Test fun `in autostrada prima, ma senza esagerare`() {
        schedule.open("auto")
        val n = drive(60, kmh = 130.0)
        assertTrue("$n", n in 7..10)
        // Nemmeno in aereo piu' di una ogni cinque minuti.
        val fast = drive(60, kmh = 800.0)
        assertTrue("$fast", fast <= 12)
    }

    @Test fun `in salita conta la quota`() {
        schedule.open("auto")
        here = Place(46.0, 11.0, 300.0)
        drive(1)
        // 40 m al minuto: 300 m in meno di otto minuti, con pochi chilometri di strada.
        assertEquals(1, drive(10, kmh = 40.0, climbPerMin = 40.0))
        // Senza la quota del GPS restano tempo e distanza.
        assertFalse(WeatherSchedule.moved(Place(46.0, 11.0, 300.0), Place(46.0, 11.0)))
    }

    @Test fun `senza rete aspetta e poi riparte subito`() {
        schedule.open("auto")
        net = Net.NONE
        assertEquals(0, drive(60, kmh = 100.0))
        net = Net.OK
        assertEquals(1, drive(1))
    }

    @Test fun `col risparmio dati solo quello che si guarda`() {
        schedule.open("auto")
        net = Net.SAVER
        assertEquals(0, drive(60))
        assertTrue(schedule.onScreen(now, { net }, data, here))
        net = Net.NONE
        assertFalse(schedule.onScreen(now, { net }, data, here))
    }

    @Test fun `se il servizio non risponde riprova con calma`() {
        schedule.open("auto")
        up = false
        // Dopo 1, 2, 5 e poi ogni 10 minuti; anche aprendo una schermata.
        assertEquals(4, drive(10))
        assertFalse(schedule.onScreen(now, { net }, data, here))
        val hour = drive(60)
        assertTrue("$hour", hour in 5..7)
        up = true
        assertEquals(1, drive(10))
        // Tornato: il prossimo errore ricomincia da un minuto (alla scadenza, dopo 1, dopo altri 2).
        up = false
        assertEquals(3, drive(17))
    }

    @Test fun `se non serve non si scarica`() {
        schedule.open("auto")
        wanted = false
        assertEquals(0, drive(120, kmh = 100.0))
        wanted = true
        assertEquals(1, drive(1))
    }

    @Test fun `col sensore dell'auto l'avviso non chiede il meteo`() {
        fun car(c: Double, secondsAgo: Int) = IceRule.Reading(c, now - secondsAgo * 1000L)
        assertFalse(IceRule.needsWeather(now, car(4.0, 10), waitCar = false))
        // Non si sa ancora se l'auto ce l'ha.
        assertFalse(IceRule.needsWeather(now, null, waitCar = true))
        assertTrue(IceRule.needsWeather(now, null, waitCar = false))
        // Adattatore staccato in viaggio, o sonda staccata (-40 °C).
        assertTrue(IceRule.needsWeather(now, car(4.0, 120), waitCar = false))
        assertTrue(IceRule.needsWeather(now, car(-40.0, 10), waitCar = false))
    }

    @Test fun `finita la sessione si ferma`() {
        schedule.open("auto")
        drive(1)
        assertTrue(schedule.close("auto"))
        assertFalse(schedule.active)
        assertEquals(0, drive(120, kmh = 100.0))
    }

    @Test fun `un'interruzione breve non riscarica`() {
        schedule.open("prima")
        drive(5)
        schedule.close("prima")
        drive(1)
        assertTrue(schedule.open("seconda"))
        assertEquals(0, drive(8))
        assertEquals(1, drive(2))
    }

    @Test fun `un'interruzione non azzera l'attesa dopo un errore`() {
        schedule.open("prima")
        up = false
        drive(10)
        schedule.close("prima")
        schedule.open("seconda")
        assertEquals(0, drive(5))
    }

    @Test fun `due sessioni, un aggiornamento solo`() {
        assertTrue(schedule.open("vecchia"))
        assertFalse(schedule.open("nuova"))
        assertFalse(schedule.open("nuova"))
        assertEquals(1, drive(10))
        // La vecchia si chiude dopo: la nuova continua.
        assertFalse(schedule.close("vecchia"))
        assertFalse(schedule.close("vecchia"))
        assertTrue(schedule.active)
        assertEquals(1, drive(10))
        assertTrue(schedule.close("nuova"))
    }

    @Test fun `il dato vecchio non fa scattare l'avviso, quello che arriva si'`() {
        fun alert(at: Long) = IceRule(3.0).let { r ->
            (0..12).firstNotNullOfOrNull { r.onTick(now + it * 5_000, null, false, IceRule.Reading(1.0, at), true) }
        }
        assertNull(alert(now - IceRule.WEATHER_FRESH_MS - 1))
        assertNotNull(alert(now))
    }

    @Test fun `la posizione che esce e' arrotondata a un chilometro`() {
        val p = Place(45.123456, -10.987654, 120.0).rounded()
        assertEquals(45.12, p.latitude, 1e-9)
        assertEquals(-10.99, p.longitude, 1e-9)
        assertTrue(p.km(Place(45.123456, -10.987654)) < 1.0)
    }

    @Test fun `distanza`() {
        assertEquals(111.2, Place(45.0, 10.0).km(Place(46.0, 10.0)), 0.5)
        assertEquals(78.6, Place(45.0, 10.0).km(Place(45.0, 11.0)), 0.5)
    }
}
