package dev.openboxauto.drive

import dev.openboxauto.obd.ObdAlertKind.PHONE_HOT
import dev.openboxauto.obd.ObdAlertKind.PHONE_HOTTER
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Quando si avvisa del telefono caldo e quando le animazioni si fermano e tornano ([HeatRule]). */
class HeatRuleTest {

    private val rule = HeatRule()
    private var now = 10_000_000L

    /** [seconds] con un controllo ogni 5 s, come [DriveAlerts]. */
    private fun run(status: Int?, battery: Double?, seconds: Int) =
        (0 until seconds / 5).mapNotNull { now += 5_000; rule.onTick(now, status, battery) }

    private fun kinds(status: Int?, battery: Double?, seconds: Int) = run(status, battery, seconds).map { it.kind }

    @Test fun `telefono normale niente`() {
        assertTrue(run(0, 36.0, 3600).isEmpty())
        assertTrue(run(1, 44.0, 3600).isEmpty()) // «leggero» non si sente
        assertFalse(rule.saving)
    }

    @Test fun `comincia a rallentare, un avviso solo e animazioni ferme`() {
        val a = run(2, 38.0, 3600).single()
        assertEquals(PHONE_HOT, a.kind)
        assertNull(a.value) // la batteria non e' calda: il suo numero confonderebbe
        assertTrue(rule.saving)
    }

    @Test fun `peggiora, uno solo in piu'`() {
        assertEquals(listOf(PHONE_HOT), kinds(2, 40.0, 120))
        assertEquals(listOf(PHONE_HOTTER), kinds(3, 40.0, 600))
        assertTrue(run(2, 40.0, 600).isEmpty())
        assertTrue(run(5, 55.0, 600).isEmpty())
    }

    @Test fun `subito molto caldo, solo il secondo avviso`() {
        assertEquals(listOf(PHONE_HOTTER), kinds(4, 40.0, 600))
    }

    @Test fun `basta la batteria, anche se Android non dice lo stato`() {
        val a = run(null, 46.0, 60).single()
        assertEquals(PHONE_HOT, a.kind)
        assertEquals(46.0, a.value!!, 0.0)
        assertEquals(listOf(PHONE_HOTTER), kinds(0, 51.0, 60))
    }

    @Test fun `un picco di pochi secondi non conta`() {
        assertTrue(run(3, 40.0, 10).isEmpty())
        assertTrue(run(0, 40.0, 60).isEmpty())
        assertFalse(rule.saving)
    }

    @Test fun `le animazioni tornano solo raffreddato davvero`() {
        run(2, 46.0, 60)
        run(0, 43.5, 600) // sotto la soglia ma dentro il margine
        assertTrue(rule.saving)
        run(0, 41.0, 100)
        assertTrue(rule.saving)
        run(2, 41.0, 5) // di nuovo caldo: l'attesa riparte
        run(0, 41.0, 100)
        assertTrue(rule.saving)
        run(0, 41.0, 30)
        assertFalse(rule.saving)
    }

    @Test fun `caldo di nuovo poco dopo, si risparmia senza ripeterlo`() {
        assertEquals(1, run(2, 40.0, 60).size)
        run(0, 38.0, 180)
        assertFalse(rule.saving)
        assertTrue(run(2, 40.0, 60).isEmpty())
        assertTrue(rule.saving)
        assertEquals(listOf(PHONE_HOTTER), kinds(3, 40.0, 60)) // questo non era ancora stato detto
    }

    @Test fun `dopo venti minuti lo ridice`() {
        run(2, 40.0, 60)
        run(0, 36.0, 1300)
        assertEquals(listOf(PHONE_HOT), kinds(2, 40.0, 60))
    }

    @Test fun `senza dati niente avviso e niente cambia`() {
        assertTrue(run(null, null, 600).isEmpty())
        assertTrue(run(null, -270.0, 600).isEmpty())
        run(2, 40.0, 60)
        run(null, null, 600)
        assertTrue(rule.saving)
    }
}
