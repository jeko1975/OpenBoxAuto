package dev.openboxauto.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Soglie, attesa, isteresi e ripetizioni degli avvisi OBD ([ObdAlertEngine], [ObdFaultMemory]). */
class ObdAlertEngineTest {

    private val engine = ObdAlertEngine()
    private var now = 1_000L

    /** Tiene i valori per [seconds] con una lettura ogni [step] s; restituisce gli avvisi usciti. */
    private fun hold(seconds: Int, step: Int = 4, vararg values: Pair<ObdPid, Double>): List<ObdAlertKind> {
        val out = mutableListOf<ObdAlertKind>()
        repeat(seconds / step) {
            now += step * 1000L
            val map = values.associate { (p, v) -> p.pid to v }
            out += engine.onValues(map, map.mapValues { now }).map { it.kind }
        }
        return out
    }

    private fun coolant(c: Double, seconds: Int) = hold(seconds, 4, ObdPid.COOLANT to c)
    private fun volts(v: Double, rpm: Double, seconds: Int) = hold(seconds, 4, ObdPid.RPM to rpm, ObdPid.VOLTAGE to v)
    private fun fuel(f: Double, seconds: Int) = hold(seconds, 8, ObdPid.FUEL to f)

    // ---- liquido ----

    @Test fun `temperatura normale nessun avviso`() {
        assertTrue(coolant(98.0, 600).isEmpty())
        assertTrue(coolant(109.0, 600).isEmpty())
    }

    @Test fun `temperatura alta avvisa una volta`() {
        assertEquals(listOf(ObdAlertKind.COOLANT), coolant(113.0, 120))
    }

    @Test fun `picco breve non avvisa`() {
        assertTrue(coolant(95.0, 20).isEmpty())
        assertTrue(coolant(120.0, 8).isEmpty())
        assertTrue(coolant(95.0, 60).isEmpty())
    }

    @Test fun `avanti e indietro sulla soglia non ripete`() {
        var n = 0
        repeat(6) { n += coolant(111.0, 24).size; n += coolant(108.0, 24).size } // meno di 5 minuti
        assertEquals(1, n)
    }

    @Test fun `rientrato davvero avvisa di nuovo`() {
        assertEquals(1, coolant(113.0, 40).size)
        assertTrue(coolant(95.0, 400).isEmpty())
        assertEquals(1, coolant(113.0, 40).size)
    }

    @Test fun `ancora alta lo ricorda ogni cinque minuti`() {
        assertEquals(3, coolant(115.0, 11 * 60).size)
    }

    @Test fun `valori assurdi e mancanti ignorati`() {
        assertTrue(coolant(215.0, 120).isEmpty())
        assertTrue(volts(0.0, 800.0, 120).isEmpty())
        assertTrue(volts(27.5, 800.0, 120).isEmpty())
        assertTrue(fuel(0.0, 600).isEmpty())
        assertTrue(engine.onValues(emptyMap(), emptyMap()).isEmpty())
    }

    @Test fun `la stessa lettura ripubblicata non conta`() {
        val map = mapOf(ObdPid.COOLANT.pid to 130.0)
        repeat(100) { assertTrue(engine.onValues(map, mapOf(ObdPid.COOLANT.pid to 5_000L)).isEmpty()) }
    }

    @Test fun `un buco nelle letture fa ripartire l attesa`() {
        assertTrue(coolant(113.0, 8).isEmpty())
        now += 60_000
        assertTrue(coolant(113.0, 8).isEmpty())
    }

    // ---- tensione ----

    @Test fun `avviamento non avvisa`() {
        assertTrue(volts(12.4, 0.0, 20).isEmpty())
        assertTrue(volts(9.2, 200.0, 4).isEmpty())
        assertTrue(volts(11.5, 900.0, 12).isEmpty())
        assertTrue(volts(14.1, 800.0, 300).isEmpty())
    }

    @Test fun `stop e start non avvisa`() {
        repeat(5) {
            assertTrue(volts(14.0, 850.0, 60).isEmpty())
            assertTrue(volts(12.1, 0.0, 60).isEmpty())
        }
    }

    @Test fun `tensione bassa distingue motore acceso e spento`() {
        assertTrue(volts(11.9, 0.0, 120).isEmpty())
        assertEquals(listOf(ObdAlertKind.VOLT_LOW_ON), volts(11.9, 800.0, 120))
        assertEquals(listOf(ObdAlertKind.VOLT_LOW_OFF), volts(11.6, 0.0, 120))
    }

    @Test fun `alternatore intelligente a 12 e mezzo non avvisa`() {
        assertTrue(volts(12.4, 2000.0, 600).isEmpty())
    }

    @Test fun `senza giri vale la soglia a motore spento`() {
        assertTrue(hold(120, 4, ObdPid.VOLTAGE to 11.9).isEmpty())
        assertEquals(listOf(ObdAlertKind.VOLT_LOW_OFF), hold(120, 4, ObdPid.VOLTAGE to 11.5))
    }

    @Test fun `tensione alta`() {
        assertEquals(listOf(ObdAlertKind.VOLT_HIGH), volts(15.6, 1500.0, 120))
    }

    // ---- carburante ----

    @Test fun `carburante che oscilla in curva non avvisa`() {
        repeat(10) {
            assertTrue(fuel(9.0, 24).isEmpty())
            assertTrue(fuel(12.0, 16).isEmpty())
        }
    }

    @Test fun `carburante basso una volta sola fino al pieno`() {
        assertEquals(listOf(ObdAlertKind.FUEL), fuel(9.0, 3 * 3600))
        assertTrue(fuel(11.0, 600).isEmpty())
        assertTrue(fuel(9.0, 3600).isEmpty())
        assertTrue(fuel(90.0, 3600).isEmpty())
        assertEquals(listOf(ObdAlertKind.FUEL), fuel(9.0, 600))
    }

    // ---- colori ----

    @Test fun `colore d allarme e avviso concordano`() {
        val l = ObdLimits()
        assertEquals(ObdLimits.Level.ALARM, l.level(ObdPid.COOLANT, l.coolant, null))
        assertEquals(ObdLimits.Level.ATTENTION, l.level(ObdPid.COOLANT, l.coolant - 1, null))
        assertEquals(ObdLimits.Level.NORMAL, l.level(ObdPid.COOLANT, 95.0, null))
        assertEquals(ObdLimits.Level.ALARM, l.level(ObdPid.VOLTAGE, 11.9, 800.0))
        assertEquals(ObdLimits.Level.ATTENTION, l.level(ObdPid.VOLTAGE, 11.9, 0.0))
        assertEquals(ObdLimits.Level.ALARM, l.level(ObdPid.VOLTAGE, 15.3, 800.0))
        assertEquals(ObdLimits.Level.ATTENTION, l.level(ObdPid.FUEL, 10.0, null))
        assertEquals(ObdLimits.Level.NORMAL, l.level(ObdPid.FUEL, 11.0, null))
    }

    // ---- codici ----

    @Test fun `codice nuovo una volta sola`() {
        val (m1, a1) = ObdFaultMemory().onRead(listOf("P0420"), true, 1)
        assertEquals(listOf("P0420"), a1?.codes)
        assertTrue(a1!!.mil)
        val (m2, a2) = m1.onRead(listOf("P0420"), true, 1)
        assertNull(a2)
        val (_, a3) = m2.onRead(listOf("P0420", "P0133"), true, 2)
        assertEquals(listOf("P0133"), a3?.codes)
    }

    @Test fun `risposta a meta non fa tornare nuovo un codice`() {
        val m = ObdFaultMemory(setOf("P0420"), true)
        val (m1, a1) = m.onRead(emptyList(), true, 1)
        assertNull(a1)
        assertNull(m1.onRead(listOf("P0420"), true, 1).second)
    }

    @Test fun `codice cancellato che torna e nuovo`() {
        val m = ObdFaultMemory(setOf("P0420"), true)
        val (m1, _) = m.onRead(emptyList(), false, 0)
        assertTrue(m1.seen.isEmpty())
        assertFalse(m1.mil)
        assertEquals(ObdAlertKind.DTC, m1.onRead(listOf("P0420"), true, 1).second?.kind)
        // Senza PID 01 vale la cancellazione fatta dal cruscotto.
        assertTrue(m.onRead(emptyList(), null, null, cleared = true).first.seen.isEmpty())
        assertEquals(setOf("P0420"), m.onRead(emptyList(), null, null).first.seen)
    }

    @Test fun `spia accesa su un auto che non da i codici`() {
        val (m, a) = ObdFaultMemory().onRead(emptyList(), true, 1)
        assertEquals(ObdAlertKind.MIL, a?.kind)
        assertNull(m.onRead(emptyList(), true, 1).second)
    }

    @Test fun `spia accesa senza codici nuovi`() {
        val m = ObdFaultMemory(setOf("P0420"), false)
        val (m1, a) = m.onRead(listOf("P0420"), true, 1)
        assertEquals(ObdAlertKind.MIL, a?.kind)
        assertNull(m1.onRead(listOf("P0420"), true, 1).second)
    }
}
