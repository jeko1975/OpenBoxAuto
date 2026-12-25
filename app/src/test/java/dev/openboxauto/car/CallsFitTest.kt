package dev.openboxauto.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallsFitTest {

    private fun circles(n: Int, w: Float, h: Float, page: Int = 0) = CallsFit.of(n, w, h, 56, 48, 1f, page)

    @Test fun schedaNormale() {
        // Scheda di un terzo dello schermo: sei contatti in tre per due.
        circles(6, 222f, 111f).let { assertEquals(3, it.cols); assertFalse(it.more) }
        assertEquals(3, circles(3, 222f, 111f).cols)
        assertEquals(1, circles(1, 222f, 111f).cols)
    }

    @Test fun schedaLarga() = assertEquals(6, circles(6, 600f, 100f).cols)

    @Test fun schedaStretta() {
        val f = circles(6, 100f, 200f)
        assertEquals(1, f.cols)
        assertTrue(f.more)
    }

    /** Sfogliando si vedono tutti, una volta sola, e poi si ricomincia; anche in una scheda minuscola. */
    @Test fun siVedonoTutti() {
        for (w in listOf(1f, 60f, 130f, 230f)) for (h in listOf(1f, 50f, 90f, 130f)) for (n in 1..6) {
            val seen = mutableListOf<Int>()
            var page = 0
            do {
                val f = circles(n, w, h, page)
                seen += f.from until f.to
                page++
            } while (f.more && f.to < n)
            assertEquals("$w x $h, $n", (0 until n).toList(), seen)
            assertEquals(0, circles(n, w, h, page).page)
        }
    }

    @Test fun nessuno() = assertFalse(circles(0, 200f, 100f).more)
}
