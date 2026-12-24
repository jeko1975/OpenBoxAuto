package dev.openboxauto

import dev.openboxauto.car.TripLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripLookTest {

    /** Viaggio di [sec] secondi, di cui [driving] alla guida. */
    private fun trip(sec: Int, driving: Int, meters: Double, max: Float) =
        Trip.Snapshot(true, 0L, sec * 1000L, sec * 1000L, driving * 1000L, meters, max)

    /** Un'ora vista ogni secondo, come dal cruscotto: ridisegni e animazioni. */
    private fun hour(kind: String, at: (Int) -> Trip.Snapshot): Pair<Int, Int> {
        var look: TripLook? = null
        var shown = TripLook.targets(at(0), false)
        var draws = 0
        var runs = 0
        for (i in 0 until 3600) {
            val t = at(i)
            val to = TripLook.of(t, false, kind == "odometer")
            if (to == look) continue
            look = to
            draws++
            val next = TripLook.targets(t, false)
            if (TripLook.jumps(kind, shown, next)) runs++
            shown = next
        }
        return draws to runs
    }

    @Test fun fermoInAutoNonSiAnima() {
        for (kind in listOf("bars", "ring", "tiles", "odometer")) {
            val (draws, runs) = hour(kind) { trip(1800 + it, 1200, 15_000.0, 90f) }
            assertEquals(kind, 0, runs)
            assertTrue("$kind: $draws ridisegni", draws <= 300)
        }
    }

    @Test fun inMarciaSiScriveSoloQuelloCheCambia() {
        // 90 km/h: un decimo di km ogni 4 secondi.
        for (kind in listOf("bars", "ring", "tiles")) {
            val (draws, runs) = hour(kind) { trip(1800 + it, 1200 + it, 15_000.0 + it * 25, 95f) }
            assertEquals(kind, 0, runs)
            assertTrue("$kind: $draws ridisegni", draws in 900..1500)
        }
        // I rulli invece girano.
        assertTrue(hour("odometer") { trip(1800 + it, 1200 + it, 15_000.0 + it * 25, 95f) }.second > 3000)
    }

    @Test fun iSaltiSiAnimano() {
        val zero = floatArrayOf(0f, 0f, 0f, 0f)
        for (kind in listOf("bars", "ring", "tiles", "odometer"))
            assertTrue(kind, TripLook.jumps(kind, zero, TripLook.targets(trip(1800, 1200, 15_000.0, 90f), false)))
    }

    @Test fun ogniNumeroMostratoContaNelRidisegno() {
        val a = TripLook.of(trip(1800, 1200, 15_000.0, 90f), false, false)
        assertFalse(a == TripLook.of(trip(1860, 1200, 15_000.0, 90f), false, false))
        assertFalse(a == TripLook.of(trip(1800, 1260, 15_000.0, 90f), false, false))
        assertFalse(a == TripLook.of(trip(1800, 1200, 15_100.0, 90f), false, false))
        assertFalse(a == TripLook.of(trip(1800, 1200, 15_000.0, 91f), false, false))
        assertFalse(a == TripLook.of(trip(1800, 1200, 15_000.0, 90f), true, false))
    }
}
