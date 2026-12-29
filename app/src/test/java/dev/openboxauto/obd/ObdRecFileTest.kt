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
        val head = 15 + "auto-1".length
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

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    /** Gli stessi byte che scrive OpenCarScan su telefono e PC: i viaggi passano dall'uno all'altro. */
    @Test fun `stessi byte di OpenCarScan`() {
        val b = ByteArrayOutputStream().also {
            ObdRecFile.Writer(it, ObdRecFile.Header(1_700_000_000_000, "auto", "petrol")).apply {
                value(0, 0x0D, 50.0); value(300, ObdPid.BOOST.pid, 120.25); code(400, "P0420", isNew = false)
            }
        }.toByteArray()
        assertEquals("4f435352010000018bcfe568000461757" + "46f06706574726f6c000d904eac02ef0170f2bb0164f00420", hex(b))
        val r = b.read()
        assertEquals(120.25, r.series[ObdPid.BOOST.pid]!!.v[0], 0.0)
        assertEquals("petrol", r.header.fuel)
    }

    /** Le registrazioni fatte prima (.obr) si leggono, e si mandano come .ocs senza perdere niente. */
    @Test fun `file di prima`() {
        val now = rec { value(0, 0x0D, 10.0); value(500, 0x0C, 900.0); gap(600) }
        val cut = 14 + "auto-1".length // dove il formato nuovo ha in piu' il carburante, vuoto
        val old = "OBXR".toByteArray() + now.copyOfRange(4, cut) + now.copyOfRange(cut + 1, now.size)
        val r = old.read()
        assertEquals("auto-1", r.header.car)
        assertEquals(900.0, r.series[0x0C]!!.v[0], 0.0)
        assertEquals(listOf(600L), r.gaps)
        assertArrayEquals(now, ObdRecFile.toOcs(old))
        assertArrayEquals(now, ObdRecFile.toOcs(now))
    }

    @Test fun `valori a un istante`() {
        val r = rec { value(0, 0x0D, 10.0); value(1000, 0x0D, 20.0); value(1000, 0x05, 80.0); value(20_000, 0x0D, 30.0) }.read()
        assertEquals(mapOf(0x0D to 10.0), r.at(999))
        assertEquals(mapOf(0x0D to 20.0, 0x05 to 80.0), r.at(1000))
        assertEquals(mapOf(0x0D to 30.0), r.at(20_000)) // il liquido e' troppo vecchio
    }

    // ---- conti del viaggio ----

    private fun hour(vararg v: Pair<ObdPid, Double>, step: Int = 5) = rec { for (s in 0..3600 step step) for ((p, x) in v) value(s * 1000L, p.pid, x) }.read()
    private val petrol = FuelCalc.Car(FuelType.PETROL, false, 0, 0)

    @Test fun viaggio() {
        val t = TripCalc.of(hour(ObdPid.SPEED to 100.0, ObdPid.RPM to 2500.0, ObdPid.MAF to 10.0), petrol)
        assertEquals(100.0, t.km, 0.001)
        assertEquals(3600.0, t.moving, 0.001)
        assertEquals(3.287, t.litres!!, 0.01)
        assertEquals(3.287, t.per100!!, 0.01)
        assertEquals(6.0, TripCalc.of(hour(ObdPid.FUEL_RATE to 6.0, step = 10), petrol).litres!!, 0.001)
        assertEquals(null, TripCalc.of(hour(ObdPid.SPEED to 10.0), petrol).litres)
        assertEquals(null, TripCalc.of(hour(ObdPid.FUEL_RATE to 6.0), null).litres) // elettrica
        // Due letture lontane un minuto: in mezzo non si sa niente.
        assertEquals(0.0, TripCalc.of(hour(ObdPid.SPEED to 100.0, step = 60), petrol).km, 0.0)
    }

    // ---- limiti su ogni valore, terminale, cavo USB ----

    @Test fun `limiti scelti`() {
        val g = AlertGate()
        val limits = mapOf(ObdPid.OIL to AlertGate.Limits(high = 110.0), ObdPid.BOOST to AlertGate.Limits(low = 90.0))
        fun say(p: ObdPid, vararg v: Int) = v.sumOf { g.feed(listOf(NewReadings.Reading(p, 0, it.toDouble())), limits).size }
        assertEquals(0, say(ObdPid.OIL, 111, 111, 90, 111, 112))
        assertEquals(1, say(ObdPid.OIL, 113, 114, 115))
        assertEquals(0, say(ObdPid.OIL, 109, 111, 111, 111)) // appena sotto non si riarma
        assertEquals(1, say(ObdPid.OIL, 100, 111, 111, 111))
        assertEquals(1, say(ObdPid.BOOST, 80, 80, 80, 80))
        assertEquals(limits, ValueAlerts.parse(ValueAlerts.text(limits)))
        assertTrue(ValueAlerts.parse("""{"COOLANT":{"high":90},"INESISTENTE":{"low":1}}""").isEmpty()) // il liquido ha il suo avviso
    }

    @Test fun `letture nuove`() {
        val n = NewReadings()
        val s = Obd.State(values = mapOf(0x0D to 10.0, 0x0C to 800.0), readAt = mapOf(0x0D to 5L, 0x0C to 3L))
        assertEquals(listOf(ObdPid.RPM, ObdPid.SPEED), n.of(s).map { it.pid })
        assertEquals(0, n.of(s).size)
        assertEquals(listOf(ObdPid.SPEED), n.of(s.copy(readAt = mapOf(0x0D to 9L, 0x0C to 3L))).map { it.pid })
    }

    @Test fun `terminale di sola lettura`() {
        for (c in listOf("010C", "0902", "03", "ATRV", "020C00")) assertTrue(c, Elm327.ReadOnly.typed(c))
        for (c in listOf("04", "ATZ", "ATSP0", "ATSH6A8", "22D467", "2EF190", "010C\r04", "", "08")) assertFalse(c, Elm327.ReadOnly.typed(c))
    }

    @Test fun `adattatore USB`() = assertEquals(ObdSource(ObdSource.Kind.USB, "1a86:7523"), ObdSource.parse("usb:1a86:7523").also { assertEquals("usb:1a86:7523", it.key) })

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
