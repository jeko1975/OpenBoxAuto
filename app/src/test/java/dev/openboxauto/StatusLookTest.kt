package dev.openboxauto

import dev.openboxauto.car.StatusLook
import dev.openboxauto.car.StatusView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusLookTest {

    private fun items(value: String = "Casa") = listOf(StatusView.Item(1, 2, "Wi-Fi", value))
    private fun extra(ram: Float = 0.52f, disk: Float = 0.08f, ramFree: String = "3,5 GB", signal: Int? = 3) =
        StatusView.Extra(ram, disk, ramFree, "99 GB", signal)
    private fun shown(ram: Float, disk: Float, signal: Float) = floatArrayOf(ram, disk, signal)

    @Test fun laMemoriaCheOscillaNonSiVede() {
        assertEquals(StatusLook.of(items(), extra(0.5210f)), StatusLook.of(items(), extra(0.5290f)))
    }

    @Test fun quelloCheSiVedeConta() {
        val a = StatusLook.of(items(), extra())
        assertNotEquals(a, StatusLook.of(items("Ufficio"), extra()))
        assertNotEquals(a, StatusLook.of(items(), extra(ram = 0.535f)))
        assertNotEquals(a, StatusLook.of(items(), extra(disk = 0.095f)))
        assertNotEquals(a, StatusLook.of(items(), extra(ramFree = "3,4 GB")))
        assertNotEquals(a, StatusLook.of(items(), extra(signal = 2)))
        assertNotEquals(a, StatusLook.of(items(), extra(signal = null)))
    }

    @Test fun siAnimanoSoloISaltiDegliIndicatori() {
        val now = shown(0.52f, 0.08f, 3f)
        assertFalse(StatusLook.jumps("gauges", now, shown(0.54f, 0.08f, 2f)))
        assertTrue(StatusLook.jumps("gauges", now, shown(0.60f, 0.08f, 3f)))
        assertTrue(StatusLook.jumps("gauges", now, shown(0.52f, 0.08f, 0f)))
        assertTrue(StatusLook.jumps("gauges", shown(0f, 0f, 0f), now))
        for (kind in listOf("tiles", "quick", "lights")) assertFalse(kind, StatusLook.jumps(kind, shown(0f, 0f, 0f), now))
    }
}
