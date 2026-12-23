package dev.openboxauto.drive

import dev.openboxauto.obd.ObdAlertKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Soglia, letture ripetute, risalita vera, scelta fra auto e meteo ([IceRule]). */
class IceRuleTest {

    private val rule = IceRule(3.0)
    private var now = 10_000_000L

    /** [seconds] con una lettura dell'auto ogni 10 s; null = l'auto non la da'. */
    private fun car(c: Double?, seconds: Int, moving: Boolean = true, weather: IceRule.Reading? = null, waitCar: Boolean = false) =
        (0 until seconds / 10).mapNotNull {
            now += 10_000
            rule.onTick(now, c?.let { v -> IceRule.Reading(v, now - 500) }, waitCar, weather, moving)
        }

    private fun weather(c: Double, ageMin: Int = 5) = IceRule.Reading(c, now - ageMin * 60_000L)

    @Test fun `sopra la soglia niente`() {
        assertTrue(car(3.5, 3600).isEmpty())
        assertTrue(car(12.0, 3600).isEmpty())
    }

    @Test fun `alla soglia avvisa una volta e dice da dove viene`() {
        val a = car(3.0, 3600).single()
        assertEquals(ObdAlertKind.ICE, a.kind)
        assertEquals(TempSource.CAR, a.source)
        assertEquals(3.0, a.value!!, 0.0)
    }

    @Test fun `la soglia si cambia`() {
        val r = IceRule(0.0)
        fun run(c: Double) = (1..30).mapNotNull { now += 10_000; r.onTick(now, IceRule.Reading(c, now), false, null, true) }
        assertTrue(run(2.0).isEmpty())
        assertEquals(1, run(-1.0).size)
    }

    @Test fun `un valore solo non basta`() {
        assertTrue(car(10.0, 60).isEmpty())
        assertTrue(car(1.0, 10).isEmpty())
        assertTrue(car(10.0, 600).isEmpty())
        // La stessa lettura ripubblicata non conta come tre.
        val same = IceRule.Reading(1.0, now)
        repeat(5) { now += 10_000; assertNull(rule.onTick(now, same, false, null, true)) }
    }

    @Test fun `avanti e indietro sulla soglia non ripete`() {
        assertEquals(1, car(3.0, 60).size)
        repeat(20) {
            assertTrue(car(4.0, 300).isEmpty())
            assertTrue(car(3.0, 300).isEmpty())
        }
    }

    @Test fun `dopo una risalita vera avvisa di nuovo`() {
        assertEquals(1, car(2.0, 60).size)
        assertTrue(car(8.0, 1500).isEmpty())
        assertEquals(1, car(2.0, 60).size)
    }

    @Test fun `da fermi il sensore scaldato dal motore non e' una risalita`() {
        assertEquals(1, car(1.0, 60).size)
        assertTrue(car(9.0, 1800, moving = false).isEmpty())
        assertTrue(car(9.0, 100).isEmpty()) // ripartiti: ancora caldo per un po'
        assertTrue(car(1.0, 600).isEmpty())
    }

    @Test fun `sonda staccata e dato mancante niente avviso`() {
        assertTrue(car(-40.0, 600).isEmpty())
        assertTrue(car(null, 600).isEmpty())
    }

    @Test fun `lettura dell'auto vecchia non vale`() {
        val old = IceRule.Reading(0.0, now)
        now += IceRule.CAR_FRESH_MS
        repeat(20) { now += 10_000; assertNull(rule.onTick(now, old, false, null, true)) }
    }

    @Test fun `senza sensore vale il meteo recente`() {
        val a = car(null, 60, weather = weather(1.0)).single()
        assertEquals(TempSource.WEATHER, a.source)
    }

    @Test fun `meteo vecchio non vale`() {
        assertTrue(car(null, 600, weather = weather(1.0, ageMin = 31)).isEmpty())
        // Buono all'inizio, scade mentre si guida.
        assertTrue(car(null, 600, weather = weather(8.0, ageMin = 25)).isEmpty())
    }

    @Test fun `l'auto vince sul meteo`() {
        assertTrue(car(7.0, 600, weather = weather(-2.0)).isEmpty())
    }

    @Test fun `il meteo aspetta che l'auto risponda`() {
        assertTrue(car(null, 80, weather = weather(1.0), waitCar = true).isEmpty())
        assertEquals(TempSource.CAR, car(1.0, 60, weather = weather(1.0)).single().source)
    }

    @Test fun `cambiare fonte non ripete l'avviso`() {
        assertEquals(1, car(1.0, 60).size)
        assertTrue(car(null, 300, weather = weather(1.0)).isEmpty())
        assertTrue(car(1.0, 300).isEmpty())
    }
}
