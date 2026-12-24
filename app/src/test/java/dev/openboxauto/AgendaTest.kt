package dev.openboxauto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgendaTest {

    private val minute = 29_000_000L * 60_000L

    @Test fun rileggeUnaVoltaAlMinuto() {
        // Dieci minuti di cruscotto, un giro al secondo.
        var shown = 0L
        var reads = 0
        for (s in 0 until 600) {
            val now = minute + s * 1_000L
            if (Agenda.due(shown, now)) { shown = now; reads++ }
        }
        assertEquals(10, reads)
    }

    @Test fun alCambioDiMinuto() {
        assertFalse(Agenda.due(minute + 100, minute + 59_999))
        assertTrue(Agenda.due(minute + 59_999, minute + 60_000))
    }

    @Test fun azzerataRileggeSubitoEAncheConLOrologioIndietro() {
        assertTrue(Agenda.due(0L, minute))
        assertTrue(Agenda.due(minute, minute - 3_600_000L))
    }
}
