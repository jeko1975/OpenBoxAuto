package dev.openboxauto.drive

import dev.openboxauto.obd.ObdAlertKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tempo di guida, soste lunghe e brevi, ripetizioni del promemoria ([BreakRule]). */
class BreakRuleTest {

    private var rule = BreakRule()
    private var now = 1_800_000_000_000L
    private val two = 120 * MIN

    /** [minutes] in movimento o fermi, un controllo ogni 5 s; restituisce i minuti di guida di ogni avviso. */
    private fun run(minutes: Int, moving: Boolean, limit: Long? = two) =
        (0 until minutes * 12).mapNotNull { now += 5_000; rule.onTick(now, moving, limit) }.map { it.value!!.toInt() }

    private fun drive(minutes: Int, limit: Long? = two) = run(minutes, true, limit)
    private fun stop(minutes: Int) = run(minutes, false)

    @Test fun `dopo due ore avvisa una volta`() {
        assertTrue(drive(119).isEmpty())
        assertEquals(listOf(120), drive(2))
        assertTrue(drive(110).isEmpty())
    }

    @Test fun `dopo altre due ore lo ricorda`() {
        assertEquals(listOf(120, 240), drive(250))
    }

    @Test fun `semafori e soste brevi non azzerano e non contano`() {
        repeat(4) { assertTrue(drive(29).isEmpty()); assertTrue(stop(14).isEmpty()) }
        assertEquals(1, drive(6).size)
    }

    @Test fun `una sosta di un quarto d'ora azzera`() {
        drive(110)
        stop(15)
        assertTrue(drive(119).isEmpty())
        assertEquals(1, drive(2).size)
    }

    @Test fun `dopo l'avviso una sosta breve non lo ripete`() {
        assertEquals(1, drive(121).size)
        stop(5)
        assertTrue(drive(60).isEmpty())
    }

    @Test fun `telefono staccato, il conto resta se la sosta e' breve`() {
        for ((away, told) in listOf(10 to 1, 20 to 0)) {
            rule = BreakRule()
            drive(110)
            val saved = rule.state.encode()
            now += away * MIN
            rule = BreakRule(BreakRule.State.decode(saved)) // app ripartita
            assertEquals("fuori $away minuti", told, drive(15).size)
        }
    }

    @Test fun `staccato mentre andava, il buco non si conta come guida`() {
        drive(110)
        now += 12 * MIN
        assertTrue(drive(9).isEmpty())
        assertEquals(1, drive(2).size)
    }

    @Test fun `spento non avvisa ma il conto va avanti`() {
        assertTrue(drive(150, limit = null).isEmpty())
        assertEquals(listOf(150), drive(1))
    }

    @Test fun `la durata si cambia`() {
        assertEquals(listOf(60, 120), drive(121, limit = 60 * MIN))
    }

    @Test fun `ferma niente`() {
        assertTrue(stop(600).isEmpty())
        assertEquals(0, rule.state.drivenMs)
    }

    @Test fun `orologio che cambia e stato rovinato`() {
        drive(60)
        now -= 3 * 60 * MIN
        assertTrue(drive(59).isEmpty())
        assertEquals(1, drive(2).size)
        for (s in listOf(null, "", "x;y;z", "1;2", "-5;1;1")) assertEquals(BreakRule.State(), BreakRule.State.decode(s))
        assertEquals(ObdAlertKind.BREAK, BreakRule(BreakRule.State(two, now, 0)).onTick(now + 1000, true, two)?.kind)
    }

    private companion object { const val MIN = 60_000L }
}
