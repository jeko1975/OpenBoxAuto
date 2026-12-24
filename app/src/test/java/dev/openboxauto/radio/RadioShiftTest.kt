package dev.openboxauto.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioShiftTest {
    @Test fun `indietro di 30 secondi, mai prima di quello che si tiene`() {
        assertEquals(70_000L, ShiftRules.back(100_000, 0, 100_000, 300_000))
        assertEquals(5_000L, ShiftRules.back(20_000, 5_000, 20_000, 300_000)) // si ascolta da poco
        assertNull(ShiftRules.back(5_500, 5_000, 5_500, 300_000))
        // Gia' indietro di quasi tutto: il resto e' stato buttato quando si era piu' avanti.
        assertEquals(702_000L, ShiftRules.back(710_000, 0, 1_000_000, 300_000))
        assertNull(ShiftRules.back(702_500, 0, 1_000_000, 300_000))
    }

    @Test fun `la memoria ha un limite`() {
        assertEquals(ShiftRules.SPAN_MS, ShiftRules.span(128, "MP3", false))
        assertEquals(ShiftRules.SPAN_MS, ShiftRules.span(320, "MP3", false))
        assertEquals(ShiftRules.SPAN_MS, ShiftRules.span(0, "AAC+", false))
        assertTrue(ShiftRules.span(0, "FLAC", false) < 80_000)
        assertEquals(150_000L, ShiftRules.span(320, "MP3", true))
        for (k in listOf(48, 128, 320, 1_400, 5_000)) assertTrue(ShiftRules.span(k, "", false) * k * 125 / 1000 <= maxOf(ShiftRules.HALF_BYTES, 30L * k * 125))
    }

    @Test fun `quanto si e' indietro`() {
        val c = ShiftClock()
        c.live(1_000, 0)
        c.tick(11_000, 10_000, false)
        assertEquals(0L, c.lag(11_000, 10_000))
        c.hold(11_000, 10_000) // pausa di un minuto
        assertEquals(60_000L, c.lag(71_000, 10_000))
        assertEquals(60_000L, c.lag(81_000, 20_000)) // riparte, e resta indietro uguale
        assertEquals(90_000L, c.lag(81_000, 20_000 - 30_000)) // altri 30 secondi
        c.live(90_000, 119_000)
        assertFalse(c.shifted)
        assertEquals(0L, c.lag(95_000, 124_000))
    }

    @Test fun `la telefonata lascia indietro, un intoppo no`() {
        val c = ShiftClock()
        c.live(0, 0)
        for (t in 1..60) c.tick(t * 1_000L, 0, true) // la voce ferma, la radio aspetta
        c.tick(61_000, 1_000, false)
        assertTrue(c.shifted)
        assertEquals(60_000L, c.lag(61_000, 1_000))
        val d = ShiftClock()
        d.live(0, 0)
        d.tick(4_000, 1_000, false)
        assertFalse(d.shifted)
    }

    @Test fun `i minuti si leggono`() = assertEquals(listOf("0:05", "1:20", "5:00"), listOf(5_400L, 80_000L, 300_000L).map(ShiftRules::clock))
}
