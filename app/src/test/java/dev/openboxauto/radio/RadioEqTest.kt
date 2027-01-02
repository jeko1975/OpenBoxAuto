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

    /** Un pezzo di onda quadra alta [high], a sinistra; a destra [other]. Torna l'ultima coppia. */
    private fun through(e: EqProcessor, high: Int, other: Int, seconds: Int): Pair<Int, Int> {
        e.configure(androidx.media3.common.audio.AudioProcessor.AudioFormat(48_000, 2, androidx.media3.common.C.ENCODING_PCM_16BIT))
        e.flush()
        var last = 0 to 0
        repeat(seconds * 50) {
            val b = java.nio.ByteBuffer.allocateDirect(960 * 4).order(java.nio.ByteOrder.nativeOrder())
            repeat(960) { b.putShort(high.toShort()); b.putShort(other.toShort()) }
            b.flip()
            e.queueInput(b)
            e.output.asShortBuffer().let { o -> while (o.hasRemaining()) last = o.get().toInt() to o.get().toInt() }
        }
        return last
    }

    @Test fun monoEBilanciamento() {
        fun with(s: RadioEq.Sound) = through(EqProcessor({ s }) { IntArray(7) }, 1000, 3000, 1)
        assertEquals(2000 to 2000, with(RadioEq.Sound(mono = true)))
        assertEquals(1000 to 0, with(RadioEq.Sound(balance = -10)))
        assertEquals(500 to 3000, with(RadioEq.Sound(balance = 5)))
    }

    /** Una stazione forte e una piano finiscono allo stesso volume, e niente si rompe. */
    @Test fun volumeUniforme() {
        fun with(v: Int) = through(EqProcessor({ RadioEq.Sound(level = true) }) { IntArray(7) }, v, v, 10).first
        assertEquals(3932.0, with(12_000).toDouble(), 60.0) // 0,12 del massimo
        assertEquals(3932.0, with(2_000).toDouble(), 60.0)
        assertEquals(1250.0, with(500).toDouble(), 20.0) // non oltre due volte e mezza
        val l = Leveler()
        repeat(50) { l.step(0.05, 0.2, 0.1) }
        assert(l.step(0.05, 0.9, 0.1) * 0.9 <= 0.98)
        assertEquals(1.0, Leveler().step(0.0, 0.0, 0.1), 0.0)
    }

    /** Gli stessi numeri di windows/test/test_spazio.py: i due programmi suonano uguali. */
    @Test fun suonoSpaziale() {
        for ((kind, sum, all) in listOf(Triple("ears", 0.47461, 3.16529), Triple("wide", 0.84459, 4.91504), Triple("room", 1.35423, 3.61851), Triple("hall", 1.27739, 2.96174), Triple("concert", 1.17102, 2.45939))) {
            val s = Space(48_000)
            repeat(4800) { s.run(0f, 0f, kind, 10) }
            var a = 0.0
            var b = 0.0
            repeat(9600) { i ->
                s.run(if (i == 0) 1f else 0f, if (i == 0) -0.5f else 0f, kind, 10)
                a += s.l - 0.5 * s.r
                b += kotlin.math.abs(s.l) + 2.0 * kotlin.math.abs(s.r)
            }
            assertEquals(kind, sum, a, 0.002)
            assertEquals(kind, all, b, 0.002)
            repeat(4800) { s.run(0.3f, -0.2f, "", 10) }
            assert(s.quiet && s.l == 0.3f && s.r == -0.2f)
        }
    }

    /** Nella catena del lettore: mono resta mono, e niente si rompe a volume pieno. */
    @Test fun suonoSpazialeNelLettore() {
        fun with(s: RadioEq.Sound) = through(EqProcessor({ s }) { IntArray(7) }, 30_000, 30_000, 2)
        for (k in listOf("ears", "wide", "room", "hall", "concert")) with(RadioEq.Sound(space = k, strength = 10)).let { (l, r) -> assert(l in 15_000..32_767 && r in 15_000..32_767) { "$k $l $r" } }
    }

    @Test fun lettura() {
        assertArrayEquals(intArrayOf(1, -2, 0, 12, 0, 0, 3), RadioEq.parse("1,-2,0,99,0,0,3"))
        assertArrayEquals(IntArray(7), RadioEq.parse("1,2"))
        assertArrayEquals(IntArray(7), RadioEq.parse(null))
    }
}
