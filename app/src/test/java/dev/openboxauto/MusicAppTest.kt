package dev.openboxauto

import org.junit.Assert.assertEquals
import org.junit.Test

class MusicAppTest {

    @Test fun laRispostaValeMezzoMinuto() {
        val r = MusicApp.Remembered<String, Boolean>(30_000L)
        var reads = 0
        // Due domande al secondo per due minuti.
        for (i in 0 until 240) r.get("a", 1_000L + i * 500L) { reads++; false }
        assertEquals(4, reads)
    }

    @Test fun unAltraAppSiChiedeSubito() {
        val r = MusicApp.Remembered<String, Boolean>(30_000L)
        assertEquals(false, r.get("a", 0L) { false })
        assertEquals(true, r.get("b", 1L) { true })
        assertEquals(true, r.get("a", 2L) { true })
    }
}
