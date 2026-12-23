package dev.openboxauto.obd

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.ZoneId
import java.util.Locale

/** Formato delle registrazioni, pulizia, 0-100 e CSV. */
class ObdRecFileTest {

    private fun rec(write: ObdRecFile.Writer.() -> Unit): ByteArray = ByteArrayOutputStream().also {
        ObdRecFile.Writer(it, ObdRecFile.Header(1_798_000_000_000, "auto-1")).write()
    }.toByteArray()

    private fun ByteArray.read() = ObdRecFile.read(inputStream())

    // ---- formato ----

    @Test fun `andata e ritorno`() {
        val r = rec {
            code(0, "P0420", isNew = false)
            value(0, 0x0D, 0.0); value(70, 0x0C, 812.25); value(140, 0x05, -12.0); value(210, 0x42, 14.12)
            value(1000, 0x0D, 255.0); value(1070, 0x0C, 16383.75); value(1140, 0x05, 215.0)
            gap(1200)
            code(3_600_000, "U3FFF", isNew = true)
            value(3_600_001, 0x0D, 3.0)
        }.read()
        assertEquals(1_798_000_000_000, r.header.start)
        assertEquals("auto-1", r.header.car)
        assertArrayEquals(longArrayOf(0, 1000, 3_600_001), r.series[0x0D]!!.t)
        assertArrayEquals(doubleArrayOf(0.0, 255.0, 3.0), r.series[0x0D]!!.v, 0.0)
        assertArrayEquals(doubleArrayOf(812.25, 16383.75), r.series[0x0C]!!.v, 0.0)
        assertArrayEquals(doubleArrayOf(-12.0, 215.0), r.series[0x05]!!.v, 0.0)
        assertEquals(14.12, r.series[0x42]!!.v[0], 1e-9)
        assertEquals(listOf(ObdRecFile.Code(0, "P0420", false), ObdRecFile.Code(3_600_000, "U3FFF", true)), r.codes)
        assertEquals(3_600_001, r.durationMs)
        assertTrue(r.gapBetween(1000, 3_600_001))
        assertFalse(r.gapBetween(0, 1000))
    }

    @Test fun `file tagliato in qualunque punto resta leggibile`() {
        val full = rec { for (i in 0 until 50) { value(i * 1000L, 0x0D, i * 3.0); value(i * 1000L + 70, 0x0C, 800 + i * 123.25) } }
        val head = 14 + "auto-1".length
        for (n in head..full.size) {
            val s = full.copyOf(n).read().series[0x0D] ?: continue
            for (k in 0 until s.size) assertEquals(k * 3.0, s.v[k], 0.0)
        }
        assertEquals(50, full.read().series[0x0D]!!.size)
    }

    @Test fun `compatto`() {
        // Un'ora con sei valori al secondo.
        val b = rec { for (i in 0 until 3600) for (p in 0 until 6) value(i * 1000L + p * 70, 0x0C + p, 50 + 30 * Math.sin(i / 9.0 + p)) }
        assertTrue("${b.size} byte", b.size < 110_000)
    }

    @Test(expected = ObdRecFile.BadFile::class) fun `altro file rifiutato`() { "ciao a tutti, non sono una registrazione".toByteArray().read() }

    @Test fun `intestazione da sola`() {
        assertEquals("auto-1", ObdRecFile.header(rec { value(0, 0x0D, 1.0) }.inputStream()).car)
    }

    @Test fun `codici nei due byte e ritorno`() {
        for (c in listOf("P0133", "C1234", "B2ABC", "U3FFF")) {
            val raw = ObdRecFile.codeBytes(c)!!
            assertEquals(c, Dtc.decode(raw shr 8, raw and 0xFF))
        }
        assertEquals(null, ObdRecFile.codeBytes("P9999"))
    }

    // ---- pulizia ----

    private fun item(n: Int, mb: Long, keep: Boolean = false, open: Boolean = false) = ObdRecRetention.Item("$n", n.toLong(), mb, keep, open)

    @Test fun `si cancellano le piu' vecchie non da tenere`() {
        val l = listOf(item(1, 40, keep = true), item(2, 30), item(3, 30), item(4, 30), item(5, 10, open = true))
        assertEquals(listOf("2", "3"), ObdRecRetention.toDelete(l, 100).map { it.name })
        assertTrue(ObdRecRetention.toDelete(l, 140).isEmpty())
        // Da tenere e in corso restano anche se il limite non basta.
        assertEquals(listOf("2", "3", "4"), ObdRecRetention.toDelete(l, 10).map { it.name })
        assertTrue(ObdRecRetention.full(l, 40))
        assertFalse(ObdRecRetention.full(l, 41))
    }

    // ---- 0-100 ----

    /** Accelerazione costante, letta ogni [step] ms con uno sfasamento, arrotondata in giu' come fa l'OBD. */
    private fun run(seconds: Double, step: Long, phase: Long, top: Double = 130.0): Pair<LongArray, DoubleArray> {
        val t = LongArray((40_000 / step).toInt()) { it * step + phase }
        val v = DoubleArray(t.size) { i -> Math.floor(((t[i] - 5_000) / 1000.0 * 100 / seconds).coerceIn(0.0, top)) }
        return t to v
    }

    @Test fun `il tempo vero sta dentro l'errore dichiarato`() {
        for (sec in listOf(4.5, 8.0, 10.3, 14.0)) for (step in listOf(200L, 1000L)) for (phase in 0L until step step 100) {
            val (t, v) = run(sec, step, phase)
            val r = ZeroTo100Calc.find(t, v).single()
            assertTrue("$sec s ogni $step: $r", Math.abs(r.seconds - sec) <= r.error)
            assertTrue("$sec s ogni $step: $r", r.error <= 2 * step / 1000.0 + 3 * sec / 100) // un intervallo di letture e 1 km/h a ogni capo
        }
    }

    @Test fun `non arriva a 100 o frena in mezzo`() {
        val (t, v) = run(10.0, 1000, 0, top = 99.0)
        assertTrue(ZeroTo100Calc.find(t, v).isEmpty())
        val s = longArrayOf(0, 1000, 2000, 3000, 4000, 5000, 6000, 7000, 8000)
        assertTrue(ZeroTo100Calc.find(s, doubleArrayOf(0.0, 20.0, 45.0, 60.0, 40.0, 60.0, 80.0, 95.0, 105.0)).isEmpty())
        // Il calo di un cambio marcia invece va bene.
        assertEquals(1, ZeroTo100Calc.find(s, doubleArrayOf(0.0, 20.0, 45.0, 60.0, 58.0, 70.0, 80.0, 95.0, 105.0)).size)
    }

    @Test fun `senza partenza da fermo, con un buco o col collegamento caduto niente`() {
        val (t, v) = run(10.0, 1000, 0)
        val from = v.indexOfFirst { it > 0 }
        assertTrue(ZeroTo100Calc.find(t.copyOfRange(from, t.size), v.copyOfRange(from, v.size)).isEmpty())
        val hole = t.indices.filter { it !in from + 2..from + 4 }
        assertTrue(ZeroTo100Calc.find(hole.map { t[it] }.toLongArray(), hole.map { v[it] }.toDoubleArray()).isEmpty())
        assertTrue(ZeroTo100Calc.find(t, v) { a, _ -> a == t[from + 2] }.isEmpty())
    }

    // ---- CSV ----

    private fun csv(r: ObdRecFile.Recording, l: Locale) = StringBuilder().also {
        ObdRecCsv.write(r, it, l, ZoneId.of("Europe/Rome"), listOf("Data", "Ora", "Secondi", "Codici guasto"),
            { p -> if (p == 0x0D) "Velocità (km/h)" else "Tensione (V)" }, { p -> if (p == 0x0D) 0 else 2 })
    }.toString()

    @Test fun `csv per Excel italiano`() {
        val r = rec {
            value(0, 0x0D, 0.0); value(80, 0x42, 12.5)
            value(1000, 0x0D, 7.0)
            code(1500, "P0420", isNew = true)
            value(2000, 0x0D, 12.0); value(2080, 0x42, 14.13)
        }.read()
        val lines = csv(r, Locale.ITALY).split("\r\n")
        assertEquals("\uFEFFData;Ora;Secondi;Velocità (km/h);Tensione (V);Codici guasto", lines[0])
        val w = java.time.Instant.ofEpochMilli(1_798_000_000_000).atZone(ZoneId.of("Europe/Rome"))
        val d = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy;HH:mm:ss").format(w)
        assertEquals("$d;0,00;0;12,50;", lines[1])
        assertTrue(lines[2], lines[2].endsWith(";1,00;7;;P0420"))
        assertTrue(lines[3], lines[3].endsWith(";2,00;12;14,13;"))
        assertEquals("", lines[4])
        assertEquals(5, lines.size)
    }

    @Test fun `csv in inglese con la virgola e senza l'auto`() {
        val text = csv(rec { value(0, 0x0D, 50.0); value(10, 0x42, 14.1) }.read(), Locale.UK)
        assertTrue(text, text.contains(",0.00,50,14.10,"))
        assertFalse(text.contains("auto-1"))
    }
}
