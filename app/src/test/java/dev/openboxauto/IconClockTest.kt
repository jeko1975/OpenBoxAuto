package dev.openboxauto

import dev.openboxauto.car.IconClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IconClockTest {

    /** Istanti in cui si sveglia una vista calma partita a [start], con [late] ms di ritardo a ogni giro. */
    private fun ticks(start: Long, late: Long, until: Long, fps: Int = IconClock.CALM_FPS): List<Long> {
        val out = mutableListOf<Long>()
        var now = start
        while (true) {
            now += IconClock.untilNext(now, fps)
            if (now > until) return out
            out += now
            now += late
        }
    }

    @Test fun leIconeSiMuovonoInsieme() {
        // Cinque icone nate in momenti diversi e un po' in ritardo: dieci fotogrammi al secondo in tutto, non cinquanta.
        val all = listOf(3L, 21L, 47L, 68L, 99L).flatMap { ticks(it, it % 7, 10_000L) }.toSet()
        assertEquals(100, all.size)
        assertTrue(all.all { it % 100L == 0L })
    }

    @Test fun lAttesaNonEMaiZero() {
        for (now in 0L..500L) {
            assertTrue(IconClock.untilNext(now, IconClock.CALM_FPS) in 1L..100L)
            assertTrue(IconClock.untilNext(now, IconClock.TRIP_FPS) in 1L..67L)
        }
    }

    @Test fun meteoENavigazioneCondividonoIBattiti() {
        val trip = ticks(13L, 4L, 10_000L, IconClock.TRIP_FPS)
        assertEquals(150, trip.size)
        // Un battito su due del Meteo cade con quello della Navigazione: 20 fotogrammi al secondo, non 25.
        assertEquals(200, (trip + ticks(47L, 3L, 10_000L)).toSet().size)
    }
}
