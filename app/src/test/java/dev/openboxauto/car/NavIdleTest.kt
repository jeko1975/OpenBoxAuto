package dev.openboxauto.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** I ritmi della scheda «Navigazione» senza viaggio: restano nei limiti e non fanno salti. */
class NavIdleTest {
    private val times = (0 until 72_000).map { it * 0.05f }

    @Test fun `puntatore e curva restano nei limiti e si muovono piano`() {
        var h = NavIdle.heading(0f)
        var b = NavIdle.bend(0f)
        for (t in times) {
            assertTrue(abs(NavIdle.heading(t)) <= 40.01f)
            assertTrue(abs(NavIdle.bend(t)) <= 1.001f)
            assertTrue("salto a $t", abs(NavIdle.heading(t) - h) < 4f && abs(NavIdle.bend(t) - b) < 0.1f)
            h = NavIdle.heading(t); b = NavIdle.bend(t)
        }
    }

    @Test fun `le svolte passano tutte e cambiano solo quando non si vedono`() {
        val seen = mutableSetOf<Int>()
        var last = NavIdle.turn(0f, NavIdle.TURNS)
        for (t in times) {
            val now = NavIdle.turn(t, NavIdle.TURNS)
            assertTrue(now.first in 0 until NavIdle.TURNS && now.second in 0f..1f)
            if (now.first != last.first) assertTrue("cambio visibile a $t", now.second < 0.2f && last.second < 0.2f)
            seen += now.first
            last = now
        }
        assertEquals(NavIdle.TURNS, seen.size)
    }

    @Test fun `la luce passa su tutte le tacche`() {
        for (i in 0 until 12) assertTrue(times.take(100).any { NavIdle.scan(it, i, 12) > 0.8f })
        assertTrue(times.all { t -> (0 until 12).count { NavIdle.scan(t, it, 12) > 0f } in 1..6 })
    }
}
