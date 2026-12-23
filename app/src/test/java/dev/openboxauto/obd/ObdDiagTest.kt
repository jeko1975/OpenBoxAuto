package dev.openboxauto.obd

import java.io.InputStream
import java.io.OutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Adattatore finto senza attese: risponde alle richieste con le righe date da [answers]. */
private class Script(private val answers: (String) -> List<String>) : ObdTransport {
    val sent = mutableListOf<String>()
    private val pending = ArrayDeque<Byte>()
    private val line = StringBuilder()
    override fun open() {}
    override fun close() {}
    override val input = object : InputStream() {
        override fun available() = pending.size
        override fun read() = pending.removeFirstOrNull()?.toInt()?.and(0xFF) ?: -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            var n = 0
            while (n < len && pending.isNotEmpty()) b[off + n++] = pending.removeFirst()
            return n
        }
    }
    override val output = object : OutputStream() {
        override fun write(b: Int) {
            if (b.toChar() != '\r') { line.append(b.toChar()); return }
            val cmd = line.toString().also { line.clear() }
            sent += cmd
            (answers(cmd).joinToString("\r") + "\r\r>").toByteArray().forEach { pending.addLast(it) }
        }
    }
}

class ObdDiagTest {

    /** ELM327 collegato a un'auto che risponde come [SimulatedDiag]. */
    private fun elm(scenario: SimScenario, cleared: Boolean = false): Elm327 {
        val e = Elm327(car(scenario, cleared))
        e.supportedPids()
        return e
    }

    private fun car(scenario: SimScenario, cleared: Boolean = false): Script {
        var headers = false
        return Script { cmd ->
            val diag = SimulatedDiag(scenario, cleared, headers)
            when {
                cmd == "ATDPN" -> listOf(diag.protocol)
                cmd == "ATH1" && diag.refusesHeaders -> listOf("?")
                cmd == "ATH1" || cmd == "ATH0" -> { headers = cmd == "ATH1"; listOf("OK") }
                cmd == "0100" -> listOf("410080000000")
                cmd == "010D" -> diag.render(listOf(SimulatedDiag.Msg(0, "410D32")))
                else -> diag.answer(cmd)
            }
        }
    }

    private fun Script.lastHeader() = sent.last { it.startsWith("ATH") }

    @Test fun ogniValoreDelGuastoUnaVoltaSola() = assertEquals(FreezePid.ALL.map { it.pid }.distinct(), FreezePid.ALL.map { it.pid })

    /** Con le intestazioni si sa chi risponde: CAN a 11 e 29 bit, KWP2000 e ISO 9141. */
    @Test fun intestazioni() {
        fun stored(s: SimScenario) = elm(s).let { e -> e.diagnosis { e.codes(3) } }
        assertEquals(CodeList(Outcome.OK, listOf(EcuCode("P0133", "7E8"), EcuCode("P0420", "7E8")), ecus = setOf("7E8")), stored(SimScenario.FAULTS))
        // Chi risponde senza codici si sa lo stesso: serve allo storico dei guasti.
        assertEquals(setOf("7E8", "7E9"), elm(SimScenario.MULTI).let { e -> e.diagnosis { e.codes(7) } }.ecus)
        val multi = stored(SimScenario.MULTI).codes.groupBy({ it.ecu }, { it.code })
        assertEquals(mapOf("7E8" to listOf("P0133", "P0420", "P0171", "P1456"), "7E9" to listOf("P0700")), multi)
        val can29 = stored(SimScenario.CAN29).codes.groupBy({ it.ecu }, { it.code })
        assertEquals(mapOf("10" to listOf("P0133", "P0420", "P0171", "P1456"), "18" to listOf("P0700")), can29)
        for (s in listOf(SimScenario.KLINE, SimScenario.ISO)) {
            assertEquals(s.name, CodeList(Outcome.OK, listOf(EcuCode("P0133", "10"), EcuCode("P0420", "10")), ecus = setOf("10")), stored(s))
        }
    }

    /** Tutta la diagnosi da' gli stessi dati con e senza intestazioni, su ogni protocollo. */
    @Test fun stessiDatiConESenzaIntestazioni() {
        for (s in SimScenario.entries) {
            if (s == SimScenario.MIXED || s == SimScenario.CLONE) continue
            val e = elm(s)
            fun all() = listOf(e.codes(3).let { it.outcome to it.codes.map { c -> c.code }.toSet() }, e.codes(7).outcome, e.codes(10).outcome,
                e.freezeFrames(FreezePid.PIDS).let { it.outcome to it.frames.map { f -> f.code to f.values } },
                e.readiness(1).ecus.map { it.done }, e.readiness(0x41).ecus.map { it.done },
                e.selfTests().let { it.outcome to it.tests.map { t -> t.copy(ecu = "") } })
            assertEquals(s.name, all(), e.diagnosis { all() })
        }
    }

    /** I frame intrecciati si separano con l'intestazione; col clone che la rifiuta no, e lo si dice. */
    @Test fun frameIntrecciati() {
        val e = elm(SimScenario.MIXED)
        val codes = e.diagnosis { e.codes(3) }
        assertEquals(mapOf("7E8" to listOf("P0133", "P0420", "P0171"), "7E9" to listOf("P0700", "P0730", "U0100")),
            codes.codes.groupBy({ it.ecu }, { it.code }))
        val car = car(SimScenario.CLONE)
        val c = Elm327(car).also { it.supportedPids() }
        assertEquals(CodeList(Outcome.FAILED), c.diagnosis { c.codes(3) })
        assertEquals(50.0, c.read(ObdPid.SPEED)!!, 0.0)
        c.diagnosis { c.codes(7) }
        assertEquals(1, car.sent.count { it == "ATH1" }) // rifiutato una volta, non si riprova
    }

    /** Clone che dice OK ad ATH1 ma non stampa le intestazioni: si legge come senza. */
    @Test fun cloneBugiardo() {
        val diag = SimulatedDiag(SimScenario.FAULTS, false)
        val e = Elm327(Script { if (it.startsWith("ATH")) listOf("OK") else if (it == "ATDPN") listOf("A6") else if (it == "0100") listOf("410080000000") else diag.answer(it) })
        e.supportedPids()
        assertEquals(listOf(EcuCode("P0133", ""), EcuCode("P0420", "")), e.diagnosis { e.codes(3) }.codes)
    }

    @Test fun frameConIntestazionePersoORovinato() {
        fun parse(vararg l: String) = DiagDecoder.parseHeaders(3, l.toList(), HeaderKind.CAN11)
        assertEquals(Outcome.FAILED, parse("7E81012430801330420", "7E82201710302AAAAAA").outcome) // manca il frame 21
        assertEquals(Outcome.FAILED, parse("7E8100A430401330420").outcome) // finisce a meta'
        assertEquals(Outcome.OK, parse("7E8037F0378AAAAAAAA", "7E8024300AAAAAAAAAA").outcome) // «aspetta», poi la risposta
        assertEquals(Outcome.UNSUPPORTED, parse("7E8037F0311AAAAAAAA").outcome)
        assertTrue(parse("7E8024300AAAAAAAAAA", "7E9100A430401330420").garbled)
    }

    /** Velocita' in mezzo alla diagnosi: intestazioni spente prima, riaccese dopo, spente alla fine. */
    @Test fun lettureNormaliDuranteLaDiagnosi() {
        val car = car(SimScenario.FAULTS)
        val e = Elm327(car).also { it.supportedPids() }
        val speeds = mutableListOf<Double?>()
        val t = e.diagnosis { e.selfTests { e.plain { speeds += e.read(ObdPid.SPEED) } } }
        assertEquals(13, t.tests.size)
        assertTrue(speeds.size > 5 && speeds.all { it == 50.0 })
        var on = false
        for (c in car.sent) when {
            c.startsWith("ATH") -> on = c == "ATH1"
            c == "010D" -> assertFalse("velocita' con le intestazioni accese", on)
            c.startsWith("06") -> assertTrue(on)
        }
        assertEquals("ATH0", car.lastHeader())
        // Senza passare da plain la lettura non parte nemmeno.
        assertThrows(IllegalStateException::class.java) { e.diagnosis { e.read(ObdPid.SPEED) } }
        assertThrows(IllegalStateException::class.java) { e.diagnosis { e.clearDtcs() } }
        assertFalse("04" in car.sent)
        assertEquals("ATH0", car.lastHeader())
    }

    /** Errore o annullamento a meta': ATH0 parte lo stesso. Se non e' confermato il collegamento non vale piu'. */
    @Test fun intestazioniSpenteAncheConUnErrore() {
        for (error in listOf(java.io.IOException("timeout"), InterruptedException())) {
            val car = car(SimScenario.FAULTS)
            val e = Elm327(car).also { it.supportedPids() }
            assertThrows(error.javaClass) { e.diagnosis<Unit> { throw error } }
            assertEquals("ATH0", car.lastHeader())
            assertEquals(50.0, e.read(ObdPid.SPEED)!!, 0.0)
        }
        val deaf = Elm327(Script { if (it == "ATH0") listOf("?") else listOf("OK") })
        assertThrows(Elm327.AdapterStateException::class.java) { deaf.diagnosis { } }
        assertThrows(IllegalStateException::class.java) { deaf.read(ObdPid.SPEED) }
    }

    private fun CodeList.text() = codes.joinToString(" ") { it.code }

    @Test fun codiciPerTipo() {
        val e = elm(SimScenario.FAULTS)
        assertEquals("P0133 P0420", e.codes(3).text())
        assertEquals("P0171", e.codes(7).text())
        assertEquals("P0420", e.codes(0x0A).text())
    }

    @Test fun nessunCodiceNonENonSupportato() {
        for (mode in listOf(3, 7, 0x0A)) assertEquals(CodeList(Outcome.OK, ecus = setOf("")), elm(SimScenario.CLEAN).codes(mode))
        val e = elm(SimScenario.UNSUPPORTED)
        assertEquals(CodeList(Outcome.OK, ecus = setOf("")), e.codes(3))
        assertEquals(Outcome.UNSUPPORTED, e.codes(7).outcome) // rifiuto 7F 07 11
        assertEquals(Outcome.UNSUPPORTED, e.codes(0x0A).outcome) // NO DATA su CAN
        assertEquals(Outcome.UNSUPPORTED, e.freezeFrames(setOf(5)).outcome)
        assertEquals(Outcome.UNSUPPORTED, e.selfTests().outcome)
    }

    @Test fun protocolloNonCan() {
        val e = elm(SimScenario.KLINE)
        assertEquals("P0133 P0420", e.codes(3).text())
        assertEquals(Outcome.NO_ANSWER, e.codes(7).outcome)
        assertEquals(Outcome.UNSUPPORTED, e.codes(0x0A).outcome)
        assertEquals(Outcome.UNSUPPORTED, e.selfTests().outcome)
    }

    @Test fun piuCentraline() {
        val e = elm(SimScenario.MULTI)
        assertEquals(setOf("P0133", "P0420", "P0171", "P1456", "P0700"), e.codes(3).codes.map { it.code }.toSet())
        assertFalse(e.codes(3).partial)
        assertEquals(2, e.readiness(1).ecus.size)
        assertEquals(true to 5, e.monitorStatus())
    }

    /** Due messaggi lunghi intrecciati: mai codici inventati, si dice che non si leggono. */
    @Test fun frameMescolati() {
        val r = elm(SimScenario.MIXED).codes(3)
        assertEquals(Outcome.FAILED, r.outcome)
        assertTrue(r.codes.isEmpty())
    }

    @Test fun messaggioIncompletoORovinato() {
        assertEquals(Outcome.FAILED, DiagDecoder.parse(3, listOf("00A", "0:430401330420"), true).outcome)
        assertEquals(Outcome.FAILED, DiagDecoder.parse(3, listOf("CANERROR"), true).outcome)
        val r = DiagDecoder.parse(3, listOf("43010133", "BUFFERFULL"), true)
        assertEquals(Outcome.OK, r.outcome)
        assertTrue(DiagDecoder.codes(r, true).partial)
    }

    /** Oltre 16 frame il numero di riga riparte da 0. */
    @Test fun messaggioDiOltreSediciFrame() {
        val codes = (1..60).map { "%04X".format(it) }
        val hex = "43" + "%02X".format(codes.size) + codes.joinToString("")
        val lines = listOf("%03X".format(hex.length / 2), "0:" + hex.take(12)) +
            hex.drop(12).chunked(14).mapIndexed { i, p -> "%X:".format((i + 1) % 16) + p.padEnd(14, '0') }
        assertEquals(60, DiagDecoder.codes(DiagDecoder.parse(3, lines, true), true).codes.size)
    }

    @Test fun datiDelGuasto() {
        val f = elm(SimScenario.FAULTS).freezeFrames(setOf(0x05, 0x0C, 0x0D, 0x5C))
        val frame = f.frames.single()
        assertEquals("P0420", frame.code)
        assertEquals(setOf(0x05, 0x0C, 0x0D), frame.values.keys) // l'olio (5C) non e' stato salvato
        assertEquals(87.0, ObdPid.SPEED.decode(frame.values.getValue(0x0D).toIntArray()), 0.0)
        assertEquals(2250.0, ObdPid.RPM.decode(frame.values.getValue(0x0C).toIntArray()), 0.0)
        assertEquals(FreezeFrames(Outcome.OK), elm(SimScenario.CLEAN).freezeFrames(setOf(0x05)))
    }

    @Test fun controlliBenzinaEDiesel() {
        val petrol = elm(SimScenario.FAULTS).readiness(1).ecus.single()
        assertFalse(petrol.diesel)
        assertTrue(petrol.mil)
        assertEquals(2, petrol.storedCount)
        assertEquals(setOf(Monitor.CATALYST, Monitor.EVAP), petrol.done.filterValues { !it }.keys)
        val diesel = elm(SimScenario.DIESEL).readiness(1).ecus.single()
        assertTrue(diesel.diesel)
        assertTrue(Monitor.CATALYST !in diesel.done)
        assertEquals(setOf(Monitor.NOX, Monitor.PARTICULATE), diesel.done.filterValues { !it }.keys)
    }

    /** Cancellando: via i codici, controlli da capo, permanenti ancora li'. */
    @Test fun dopoLaCancellazione() {
        val e = elm(SimScenario.FAULTS, cleared = true)
        assertTrue(e.codes(3).codes.isEmpty())
        assertEquals("P0420", e.codes(0x0A).text())
        assertTrue(e.readiness(1).ecus.single().done.values.none { it })
        assertTrue(e.selfTests().tests.all { it.result == SelfTest.Result.NOT_RUN })
    }

    @Test fun testInterni() {
        val t = elm(SimScenario.FAULTS).selfTests()
        assertEquals(Outcome.OK, t.outcome)
        assertFalse(t.partial)
        assertEquals(13, t.tests.size)
        val bad = t.tests.single { it.result == SelfTest.Result.FAILED }
        assertEquals(0x21, bad.mid)
        assertEquals(1.52, bad.scaled(bad.value)!!, 0.001)
        assertEquals(0x3C, t.tests.single { it.result == SelfTest.Result.NOT_RUN }.mid)
        assertNull(t.tests.single { it.mid == 0xE1 }.scaled(1)) // unita' sconosciuta: nessuna scala inventata
    }

    @Test fun testInterniColSegno() {
        val t = elm(SimScenario.DIESEL).selfTests().tests.first { it.unit == 0xAF }
        assertEquals(-10.0, t.scaled(t.value)!!, 0.001)
        assertEquals(SelfTest.Result.PASSED, t.result)
    }

    @Test fun soloLettura() {
        for (ok in listOf("ATH0", "ATH1", "03", "07", "0A", "020200", "020C00", "0600", "06A2", "0101", "0141", "0902")) {
            assertTrue(ok, Elm327.ReadOnly.allowed(ok))
        }
        for (no in listOf("04", "0400", "0201", "020201", "02", "06", "0601FF", "0A00", "07FF", "08", "0800", "1003", "1101",
            "14FFFFFF", "190209FF", "19020900", "1902", "2701", "ATFCSH7E0", "ATFCSD31", "ATFCSM2", "2E1234", "2F1234", "3101", "3B01", "ATPP", "ATSH7E0", "ATSH", "ATH", "ATH2", "ATH1 1", "ATCRA7E8", "ATCAF0", "ATWS", "0904", "03\r04")) {
            assertFalse(no, Elm327.ReadOnly.allowed(no))
        }
        val script = Script { listOf("NO DATA") }
        assertThrows(IllegalArgumentException::class.java) { Elm327(script).send("04", 100) }
        assertTrue(script.sent.isEmpty())
    }

    /** Con tutta la diagnosi letta, sul filo sono passati solo comandi ammessi (mai il 04). */
    @Test fun nessunComandoInPiu() {
        val diag = SimulatedDiag(SimScenario.FAULTS, false)
        val script = Script { if (it == "ATDPN") listOf("A6") else if (it == "0100") listOf("410080000000") else diag.answer(it) }
        val e = Elm327(script)
        e.supportedPids()
        for (m in listOf(3, 7, 0x0A)) e.codes(m)
        e.freezeFrames((0..0x5F).toSet())
        e.readiness(1); e.readiness(0x41); e.selfTests()
        assertTrue(script.sent.size > 30)
        assertTrue(script.sent.all { Elm327.ReadOnly.allowed(it) })
        assertFalse("04" in script.sent)
    }
}
