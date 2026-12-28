package dev.openboxauto.radio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin

class RadioEqTest {
    /** Quanti dB cambia un tono di [hz] coi guadagni [g]. */
    private fun change(hz: Double, vararg g: Int, rate: Int = 48_000): Double {
        val f = EqFilter(rate, 2).apply { set(g) }
        var top = 0.0
        for (i in 0 until rate) {
            val x = (sin(2 * PI * hz * i / rate) * 0.25).toFloat()
            f.run(-x, 1)
            val y = f.run(x, 0)
            if (i > rate / 2) top = maxOf(top, abs(y.toDouble()))
        }
        return 20 * log10(top / 0.25)
    }

    @Test fun bandaAlzata() {
        // Tutto scende di 12: la banda alzata resta dov'era, il resto si abbassa.
        for ((i, hz) in listOf(1 to 170.0, 3 to 1200.0, 5 to 7000.0)) assertEquals(0.0, change(hz, *IntArray(7) { if (it == i) 12 else 0 }), 0.3)
        assertEquals(-12.0, change(60.0, 0, 0, 0, 0, 12, 0, 0), 0.5)
    }

    @Test fun estremi() {
        assertEquals(0.0, change(25.0, 8, 0, 0, 0, 0, 0, 0), 0.7)
        assertEquals(-8.0, change(2000.0, 8, 0, 0, 0, 0, 0, 0), 0.3)
        assertEquals(0.0, change(19_000.0, 0, 0, 0, 0, 0, 0, 8), 1.0)
        assertEquals(-8.0, change(1000.0, 0, 0, 0, 0, 0, 0, 8), 0.3)
        assertEquals(-12.0, change(3000.0, 0, 0, 0, 0, -12, 0, 0), 0.3)
    }

    @Test fun preselezioniSenzaDistorsione() {
        for (p in RadioEq.PRESETS) for (hz in listOf(40.0, 60.0, 100.0, 170.0, 300.0, 500.0, 900.0, 1200.0, 2000.0, 3000.0, 5000.0, 7000.0, 10_000.0, 14_000.0))
            assert(change(hz, *p.gains) < 2.5) { "${p.id} a $hz Hz: ${change(hz, *p.gains)} dB" }
    }

    /** Le radio a 22 kHz: le bande che non ci stanno si saltano. */
    @Test fun frequenzaBassa() { assertEquals(-8.0, change(1000.0, 0, 0, 0, 0, 0, 0, 8, rate = 22_050), 0.3) }

    /** Dentro la catena del lettore: pezzi vuoti compresi, che il lettore passa davvero. */
    @Test fun catena() {
        var g = IntArray(7)
        val e = EqProcessor { g }
        val f = androidx.media3.common.audio.AudioProcessor.AudioFormat(48_000, 2, androidx.media3.common.C.ENCODING_PCM_16BIT)
        e.configure(f)
        e.flush()
        fun pass(n: Int): ShortArray {
            val b = java.nio.ByteBuffer.allocateDirect(n * 2).order(java.nio.ByteOrder.nativeOrder())
            repeat(n) { b.putShort(1000) }
            b.flip()
            e.queueInput(b)
            assertEquals(0, b.remaining())
            return e.output.asShortBuffer().let { o -> ShortArray(o.remaining()) { o.get() } }
        }
        e.queueInput(androidx.media3.common.audio.AudioProcessor.EMPTY_BUFFER)
        assertEquals(0, e.output.remaining())
        assertArrayEquals(ShortArray(64) { 1000 }, pass(64))
        g = intArrayOf(0, 0, 0, 0, 0, 0, 12)
        val low = pass(9600)
        assertEquals(9600, low.size)
        assertEquals(251.0, low.last().toDouble(), 3.0) // il continuo scende di 12 dB
        e.queueInput(androidx.media3.common.audio.AudioProcessor.EMPTY_BUFFER)
    }

    @Test fun lettura() {
        assertArrayEquals(intArrayOf(1, -2, 0, 12, 0, 0, 3), RadioEq.parse("1,-2,0,99,0,0,3"))
        assertArrayEquals(IntArray(7), RadioEq.parse("1,2"))
        assertArrayEquals(IntArray(7), RadioEq.parse(null))
    }
}
