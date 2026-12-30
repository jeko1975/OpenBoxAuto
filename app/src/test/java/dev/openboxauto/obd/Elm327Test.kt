package dev.openboxauto.obd

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Filo grezzo verso l'adattatore: [answer] da' i pezzi della risposta cosi' come arrivano (col
 * prompt, l'eco e tutto), e fra un pezzo e l'altro il canale resta vuoto per un momento.
 */
private class Wire(private val answer: (String) -> List<String>) : ObdTransport {
    val sent = mutableListOf<String>()
    private val chunks = ArrayDeque<String>()
    private var now = ArrayDeque<Byte>()
    private var gap = false
    private val line = StringBuilder()
    var closed = false

    /** Byte arrivati fuori tempo (la risposta a un comando di prima). */
    fun late(text: String) { chunks.addLast(text) }

    override fun open() {}
    override fun close() { closed = true }
    override val input = object : InputStream() {
        override fun available(): Int {
            if (closed) throw IOException("chiuso")
            if (now.isEmpty() && chunks.isNotEmpty()) {
                gap = !gap
                if (gap) return 0
                chunks.removeFirst().toByteArray(Charsets.ISO_8859_1).forEach { now.addLast(it) }
            }
            return now.size
        }
        override fun read() = now.removeFirstOrNull()?.toInt()?.and(0xFF) ?: -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            var n = 0
            while (n < len && now.isNotEmpty()) b[off + n++] = now.removeFirst()
            return n
        }
    }
    override val output = object : OutputStream() {
        override fun write(b: Int) {
            if (b.toChar() != '\r') { line.append(b.toChar()); return }
            val cmd = line.toString().also { line.clear() }
            sent += cmd
            answer(cmd).forEach { chunks.addLast(it) }
        }
    }
}

class Elm327Test {

    /** Un adattatore che a ogni comando risponde [text] (col prompt in fondo). */
    private fun saying(text: String) = Elm327(Wire { listOf("$text\r\r>") })

    /** La stessa risposta spezzata in ogni punto possibile, come fanno Bluetooth LE e TCP. */
    @Test fun risposteSpezzate() {
        val whole = "41 0C 1A F8\r\r>"
        for (i in 1 until whole.length) {
            val e = Elm327(Wire { listOf(whole.take(i), whole.drop(i)) })
            assertEquals("spezzata a $i", 1726.0, e.read(ObdPid.RPM)!!, 0.0)
        }
        assertEquals(1726.0, Elm327(Wire { whole.map { it.toString() } }).read(ObdPid.RPM)!!, 0.0)
    }

    /** Chilometri totali (PID A6): si chiedono solo se l'auto dice di averli. */
    @Test fun chilometriTotali() {
        val wire = Wire { listOf((if (it == "01A6") "41A6 0008499A" else "NO DATA") + "\r\r>") }
        assertEquals(54_313.0, Elm327(wire).odometer(setOf(0x0D, 0xA6))!!, 0.05)
        assertNull(Elm327(wire).odometer(setOf(0x0D)))
        assertEquals(1, wire.sent.size)
    }

    /** Un PID con due sensori, in una risposta a pezzi: resta solo quello che c'e', e una richiesta basta per tutti e due i valori. */
    @Test fun piuValoriInUnaRisposta() {
        val answers = mapOf("0100" to "4100 00000001", "0120" to "4120 00000001", "0140" to "4140 00000001",
            "0160" to "4160 02010000", "0167" to "4167 01 6E 00", "0170" to "00C\r0:4170 03 0F00 0E\r1:80 0000000000 AA", "ATDPN" to "A6")
        val wire = Wire { listOf((answers[it] ?: "NO DATA") + "\r\r>") }
        val e = Elm327(wire)
        val have = e.supportedPids()
        assertTrue(ObdPid.COOLANT_1.pid in have && ObdPid.COOLANT_2.pid !in have)
        assertTrue(ObdPid.BOOST_ASKED.pid in have && ObdPid.BOOST.pid in have)
        val before = wire.sent.size
        assertEquals(120.0, e.read(ObdPid.BOOST_ASKED)!!, 0.0)
        assertEquals(116.0, e.read(ObdPid.BOOST)!!, 0.0)
        assertEquals(before + 1, wire.sent.size)
        assertEquals(70.0, e.read(ObdPid.COOLANT_1)!!, 0.0)
    }

    /** Piu' valori in una richiesta: stessi numeri di uno per volta; chi non le capisce non le riceve piu'. */
    @Test fun piuValoriInsieme() {
        val list = mapOf("0100" to "4100181A8000", "ATDPN" to "A6", "010C" to "410C0BE0", "010D" to "410D32", "0105" to "41057B")
        val three = listOf(ObdPid.RPM, ObdPid.SPEED, ObdPid.COOLANT)
        fun Elm327.all(p: List<ObdPid>) = buildList { readAll(p) { _, v -> add(v) } }
        fun elm(answers: Map<String, String>): Pair<Elm327, Wire> {
            val w = Wire { listOf((answers[it] ?: "NO DATA") + "\r\r>") }
            return Elm327(w).also { it.supportedPids(); w.sent.clear() } to w
        }
        val (e, w) = elm(list + ("010C0D05" to "008\r0:410C0BE00D32\r1:057BAAAAAAAAAA"))
        assertEquals(listOf(760.0, 50.0, 83.0), e.all(three))
        assertEquals(listOf("010C0D05"), w.sent)
        for (bad in listOf("NO DATA", "?", "7F0112", "410C0BE0", "410C0BE00D32057B99", "410C0BE00D3205", "410D320D32", "410C0BE00D32\r410D31", "00A\r0:410C0BE00D32\r1:057B")) {
            val (x, wire) = elm(list + ("010C0D05" to bad))
            repeat(5) { assertEquals(bad, listOf(760.0, 50.0, 83.0), x.all(three)) }
            assertFalse(x.together)
            assertEquals(3, wire.sent.count { it == "010C0D05" })
        }
        // Quello che manca si chiede da solo, gli altri restano insieme.
        val (m, mw) = elm(list + mapOf("010C0D05" to "410C0BE00D32", "010C0D" to "410C0BE00D32"))
        repeat(2) { assertEquals(listOf(760.0, 50.0, 83.0), m.all(three)) }
        assertEquals(listOf("010C0D05", "0105", "010C0D", "0105"), mw.sent)
        // Due centraline: i valori che danno tutte e due si chiedono da soli. Senza CAN tutti.
        val (two, tw) = elm(list + ("0100" to "4100181A8000\r410000180000"))
        two.all(three)
        assertEquals(listOf("010C", "010D", "0105"), tw.sent)
        assertFalse(elm(list + ("ATDPN" to "A5")).first.together)
        assertTrue(Elm327.ReadOnly.allowed("010C0D05") && !Elm327.ReadOnly.allowed("010CFF") && !Elm327.ReadOnly.typed("010C0D"))
    }

    /** I nomi usati da registrazioni e CSV: ogni valore ha il suo numero. */
    @Test fun numeriDiversi() {
        assertEquals(ObdPid.entries.size, ObdPid.entries.map { it.pid }.toSet().size)
        assertTrue(ObdPid.entries.all { it.did != 0 || it.at == 0 && it.bit == 0 || it.bytes + it.at <= 41 })
    }

    /** Con l'eco accesa il comando ripetuto non e' un dato; un byte nullo in mezzo si salta. */
    @Test fun ecoEDisturbi() {
        assertEquals(1726.0, Elm327(Wire { listOf("$it\r41 0C 1A F8\r\r>") }).read(ObdPid.RPM)!!, 0.0)
        assertEquals(1726.0, saying("41 0C\u0000 1A F8").read(ObdPid.RPM)!!, 0.0)
        assertEquals(1726.0, saying("\r\n410C1AF8\r\n").read(ObdPid.RPM)!!, 0.0)
        assertEquals(1726.0, saying("41 0c 1a f8").read(ObdPid.RPM)!!, 0.0)
        // Codici con l'eco: "03" ripetuto non e' una risposta.
        assertEquals(listOf("4300"), Elm327(Wire { listOf("$it\r43 00\r\r>") }).send("03", 1000))
    }

    /** Un valore che manca e' null, mai uno zero o il valore di un altro PID. */
    @Test fun valoreCheManca() {
        for (bad in listOf("NO DATA", "?", "", "CAN ERROR", "BUFFER FULL", "STOPPED", "DATA ERROR", "FB ERROR",
            "41 0C 1A F8 <DATA ERROR", "41 0C 1A F8 <RX ERROR", // rovinata: non si usa
            "41 0C 1A", // un byte su due
            "41 0D 32", // la risposta a un'altra domanda
            "7F 01 12", "SEARCHING...\rNO DATA")) {
            assertNull(bad, saying(bad).read(ObdPid.RPM))
        }
        assertNull(saying("NO DATA").readByte(0x51))
        assertNull(saying("NO DATA").monitorStatus())
    }

    /** Piu' centraline: i PID si sommano, il valore e' il primo intero, spia e codici di tutte. */
    @Test fun piuCentraline() {
        val e = Elm327(Wire { listOf(when (it) {
            "0100" -> "SEARCHING...\r41 00 80 18 00 00\r41 00 00 00 80 01"
            "0120" -> "41 20 00 02 00 00"
            "ATDPN" -> "A6"
            "010C" -> "41 0C 1A\r41 0C 1A F8\r41 0C 00 00"
            "0101" -> "41 01 81 07 65 04\r41 01 02 00 00 00"
            else -> "?"
        } + "\r\r>") })
        assertEquals(setOf(0x01, 0x0C, 0x0D, 0x11, 0x20, 0x2F), e.supportedPids())
        assertTrue(e.isCan)
        assertEquals(1726.0, e.read(ObdPid.RPM)!!, 0.0)
        assertEquals(true to 3, e.monitorStatus())
    }

    /** Non si chiede la pagina dopo se la bitmap non dice che c'e'. */
    @Test fun paginaDopoSoloSeCe() {
        val w = Wire { listOf(if (it == "0100") "4100BE3EB810\r\r>" else if (it == "ATDPN") "A6\r\r>" else "NO DATA\r\r>") }
        assertFalse(0x20 in Elm327(w).supportedPids())
        assertEquals(listOf("0100", "ATDPN"), w.sent)
    }

    @Test fun autoCheNonRisponde() {
        assertThrows(Elm327.NoCarException::class.java) { saying("SEARCHING...\rUNABLE TO CONNECT").supportedPids() }
        assertThrows(Elm327.NoCarException::class.java) { saying("UNABLE TO CONNECT").read(ObdPid.RPM) }
        assertEquals(emptySet<Int>(), saying("BUS INIT: ...ERROR").supportedPids())
    }

    /** La ricerca automatica fallisce, un protocollo scelto a mano no: si provano in ordine e ci si ferma li'. */
    @Test fun protocolliUnoPerUno() {
        var protocol = '0'
        val w = Wire { listOf(when {
            it.startsWith("ATTP") -> { protocol = it[4]; "OK" }
            it == "ATDPN" -> "7"
            it == "0100" && protocol == '7' -> "4100BE3EB810"
            else -> "UNABLE TO CONNECT"
        } + "\r\r>") }
        assertTrue(0x0C in Elm327(w).supportedPidsOneByOne())
        assertEquals(listOf("ATTP6", "0100", "ATTP8", "0100", "ATTP7", "0100", "ATDPN"), w.sent)
        // nessuno risponde: si torna alla ricerca automatica
        val mute = Wire { listOf(if (it.startsWith("AT")) "OK\r\r>" else "UNABLE TO CONNECT\r\r>") }
        assertEquals(emptySet<Int>(), Elm327(mute).supportedPidsOneByOne())
        assertEquals("ATSP0", mute.sent.last())
        assertEquals(9, mute.sent.count { it.startsWith("ATTP") })
    }

    /** Certi cloni non vanno a capo dopo «SEARCHING...» o «BUS INIT: ...OK»: i dati sono li' dietro. */
    @Test fun datiSullaRigaDelMessaggioDiServizio() {
        assertTrue(0x0C in saying("SEARCHING...41 00 00 10 00 00").supportedPids())
        assertTrue(0x0C in saying("BUS INIT: ...OK41 00 00 10 00 00").supportedPids())
        assertTrue(0x0C in saying("BUS INIT: OK\r41 00 00 10 00 00").supportedPids())
        assertThrows(Elm327.NoCarException::class.java) { saying("SEARCHING...UNABLE TO CONNECT").supportedPids() }
    }

    /** Una risposta arrivata dopo il tempo massimo non diventa quella del comando dopo. */
    @Test fun rispostaInRitardo() {
        var mute = true
        val w = Wire { if (mute) emptyList() else listOf("41 0D 32\r\r>") }
        val e = Elm327(w)
        assertThrows(IOException::class.java) { e.send("010C", 30) }
        w.late("41 0C 1A F8\r\r>")
        Thread.sleep(10)
        w.input.available() // il pezzo e' arrivato mentre nessuno leggeva
        mute = false
        assertEquals(50.0, e.read(ObdPid.SPEED)!!, 0.0)
    }

    @Test fun canaleChiuso() {
        val w = Wire { emptyList() }.apply { close() }
        assertThrows(IOException::class.java) { Elm327(w).read(ObdPid.SPEED) }
    }

    @Test fun avvio() {
        val w = Wire { listOf(if (it == "ATZ") "ATZ\r\r\rELM327 v1.5\r\r>" else "$it\rOK\r\r>") }
        val e = Elm327(w).apply { init() }
        assertEquals("ELM327V1.5", e.version)
        assertEquals(listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0"), w.sent)
    }

    @Test fun telaio() {
        val can = "014\r0: 49 02 01 4C 36 54\r1: 30 30 30 30 30 30 53\r2: 30 30 30 30 30 30 31"
        assertEquals(SimulatorTransport.VIN, saying(can).vin())
        val kwp = "49 02 01 00 00 00 4C\r49 02 02 36 54 30 30\r49 02 03 30 30 30 30\r49 02 04 53 30 30 30\r49 02 05 30 30 30 31"
        assertEquals(SimulatorTransport.VIN, saying(kwp).vin())
        assertNull(saying("NO DATA").vin())
        assertNull(saying("014\r0: 49 02 01 4C 36 54\r1: 30 30 30 30 30 30 53").vin()) // manca un frame
        assertNull(saying("49 02 01 FF FF FF FF").vin())
    }

    /** Un adattatore vero o quasi: le risposte di [answers], con le intestazioni quelle di "H:...". */
    private fun car(answers: Map<String, String>): Pair<Elm327, Wire> {
        var h = false
        val w = Wire { c ->
            if (c == "ATH1") h = true
            if (c == "ATH0") h = false
            listOf((answers[if (h) "H:$c" else c] ?: answers[c] ?: if (c.startsWith("AT")) "OK" else "NO DATA") + "\r\r>")
        }
        return Elm327(w) to w
    }

    /** Due centraline che danno il telaio insieme: i pezzi intrecciati non ne fanno uno inventato. */
    @Test fun telaioDaDue() {
        val two = mapOf("0100" to "410000180000", "ATDPN" to "A6",
            "0902" to "014\r0:490201575657\r014\r0:490201575657\r1:5A5A5A314B5A41\r1:5A5A5A314B5A41\r2:57303030303031\r2:57303030303031")
        val heads = listOf("7E8", "7E9")
        val with = listOf("1014490201575657", "215A5A5A314B5A41", "2257303030303031").flatMap { f -> heads.map { it + f } }.joinToString("\r")
        val (e, w) = car(two + ("0100" to "410000180000") + ("H:0902" to with))
        e.supportedPids()
        assertEquals("WVWZZZ1KZAW000001", e.vin())
        assertEquals("ATH0", w.sent.last())
        // Se l'adattatore non sa dire chi risponde, niente telaio.
        assertNull(car(two + ("0100" to "410000180000") + ("ATH1" to "?")).first.apply { supportedPids() }.vin())
    }

    /** Risposte registrate su auto vere (archivi OBDb): i giri del motore elettrico non coprono quelli del motore. */
    @Test fun dueCentralineDiverse() {
        val units = mapOf("0100" to "410000180000\r410000180000\r4100983B8010", "ATDPN" to "7", "H:0100" to "18DAF1DF06410000180000\r18DAF1DB06410000180000\r18DAF115064100983B8010",
            "010C" to "410C1B83\r410C0FD2\r410C1E6B", "H:010C" to "18DAF1DF04410C1B83\r18DAF11504410C0FD2\r18DAF1DB04410C1E6B",
            "010D" to "410D00\r410D83\r410DFF", "0142" to "4142005A\r41422FA8", "0105" to "4105F0\r410556")
        val (e, w) = car(units)
        e.supportedPids()
        repeat(2) {
            assertEquals(1012.5, e.read(ObdPid.RPM)!!, 0.0)
            assertEquals("ATH0", w.sent.last())
        }
        assertEquals(2, w.sent.count { it == "0100" }) // quella con le intestazioni una volta sola
        assertEquals(131.0, e.read(ObdPid.SPEED)!!, 0.0) // Renault ZOE
        val n = w.sent.size
        assertEquals(12.2, e.read(ObdPid.VOLTAGE)!!, 0.01) // Volvo XC60
        assertEquals(46.0, e.read(ObdPid.COOLANT)!!, 0.0) // Renault Clio
        assertEquals(n + 2, w.sent.size)
        // Un clone senza intestazioni: la prima risposta.
        assertEquals(1760.75, car(units + ("ATH1" to "?")).first.apply { supportedPids() }.read(ObdPid.RPM)!!, 0.0)
    }

    /** PID 4F e 50: Renault Megane, diesel Volkswagen e Peugeot 308 dichiarano massimi loro. */
    @Test fun scaleDichiarate() {
        val lists = mapOf("0100" to "410000210001", "0120" to "412010001001", "0140" to "414000030000", "ATDPN" to "6")
        fun read(p: ObdPid, raw: String, limits: String = "00000000", air: String = "00000000") =
            car(lists + ("014F" to "414F$limits") + ("0150" to "4150$air") + ("01%02X".format(p.request) to raw)).first.apply { supportedPids() }.read(p)!!
        assertEquals(100.0, read(ObdPid.MAP, "410B0A", limits = "000000FF"), 0.01)
        assertEquals(100.4, read(ObdPid.MAP, "410B40", limits = "00000028"), 0.01)
        assertEquals(99.0, read(ObdPid.MAP, "410B63"), 0.0)
        assertEquals(1.0, read(ObdPid.O2_1_WIDE, "41240800FFFF", limits = "20000000"), 0.0)
        assertEquals(1.0, read(ObdPid.O2_1_RATIO, "413408008000", limits = "20000000"), 0.0)
        assertEquals(11.81, read(ObdPid.MAF, "41100306", air = "64000000"), 0.01)
        assertEquals(7.74, read(ObdPid.MAF, "41100306"), 0.0)
    }

    /** Elenco dei valori vuoto: si provano i soliti. */
    @Test fun elencoVuoto() {
        val (e, _) = car(mapOf("0100" to "BUS INIT: ...OK\r41 00 00 00 00 00", "ATDPN" to "A5", "010C" to "41 0C 1A F8", "0105" to "41 05 7B"))
        assertEquals(setOf(0x05, 0x0C), e.supportedPids())
        assertEquals("A5", e.protocol)
    }

    @Test fun protocolloDalNome() {
        val codes = mapOf("0100" to "410000180000", "H:03" to "7E806430201330420", "03" to "430201330420")
        for (no in listOf("0", "A0", "?", "NO DATA")) {
            val e = car(codes + ("ATDPN" to no) + ("ATDP" to "AUTO, ISO 15765-4 (CAN 11/500)")).first.apply { supportedPids() }
            assertEquals("6", e.protocol)
            assertEquals(listOf("P0133", "P0420"), e.diagnosis { e.codes(3) }.codes.map { it.code })
        }
        // Neanche il nome: nessun codice inventato.
        val e = car(codes + mapOf("ATDPN" to "?", "ATDP" to "?", "ATH1" to "?")).first.apply { supportedPids() }
        assertEquals(CodeList(Outcome.FAILED), e.diagnosis { e.codes(3) })
        for ((n, name) in listOf("1" to "SAEJ1850PWM", "2" to "SAEJ1850VPW", "3" to "ISO9141-2", "4" to "ISO14230-4(KWP5BAUD)", "5" to "ISO14230-4(KWPFAST)", "9" to "ISO15765-4(CAN29/250)"))
            assertEquals(n, Elm327.protocolByName(name))
    }

    /** Tutti FF vuol dire «non disponibile»: vale la centralina che il valore ce l'ha. */
    @Test fun valoreNonDisponibile() {
        assertEquals(50.0, saying("41 0D FF\r41 0D 32").read(ObdPid.SPEED)!!, 0.0)
        assertEquals(50.0, saying("41 0D 32\r41 0D FF").read(ObdPid.SPEED)!!, 0.0)
    }

    @Test fun aspetta() {
        var n = 0
        val w = Wire { c -> listOf((if (c == "03") (if (n++ == 0) "7F0378" else "43010133") else if (c == "0100") "410000180000" else if (c == "ATDPN") "6" else "?") + "\r\r>") }
        val e = Elm327(w).apply { supportedPids() }
        assertEquals(listOf("P0133"), e.codes(3).codes.map { it.code })
        // La cancellazione non si ripete mai: decide la rilettura.
        for ((answer, after, ok) in listOf(Triple("7F 04 78", "43 00", true), Triple("7F 04 78", "43 01 01 33", false), Triple("44\r7F 04 22", "43 01 01 33", false), Triple("44", "", true))) {
            val (c, wire) = car(mapOf("0100" to "410000180000", "ATDPN" to "6", "ATH1" to "?", "04" to answer, "03" to after))
            c.supportedPids()
            assertEquals(answer, ok, c.clearDtcs())
            assertEquals(1, wire.sent.count { it == "04" })
        }
    }

    /** Un saluto arrivato appena dopo ATZ: le risposte non restano spostate di una. */
    @Test fun salutoInRitardo() {
        val w = Wire { listOf(if (it == "ATZ") "WIFI OBD\r>" else if (it == "ATE0") "" else "OK\r\r>", if (it == "ATZ") "ELM327 v1.5\r\r>" else if (it == "ATE0") "OK\r\r>" else "") }
        val e = Elm327(w).apply { init() }
        assertNull(e.read(ObdPid.RPM))
        assertEquals(listOf("ATZ", "ATE0"), w.sent.take(2))
        assertEquals("ATSP0", w.sent.dropLast(1).last())
    }

    // ---- sola lettura ----

    /** Tutti i comandi di uno, due e tre byte: passano solo le letture. */
    @Test fun soloLettura() {
        val one = (0..0xFF).map { "%02X".format(it) }
        assertEquals(setOf("03", "07", "0A"), one.filter { Elm327.ReadOnly.allowed(it) }.toSet())
        val two = (0..0xFFFF).map { "%04X".format(it) }.filter { Elm327.ReadOnly.allowed(it) }
        assertEquals(setOf("01", "06", "09"), two.map { it.take(2) }.toSet())
        assertEquals(listOf("0902"), two.filter { it.startsWith("09") })
        val three = (0..0xFFFFFF).asSequence().map { "%06X".format(it) }
            .filter { it.startsWith("02") || it.startsWith("19") || it.startsWith("22") || it[5] == '0' }.filter { Elm327.ReadOnly.allowed(it) }.toList()
        val (together, others) = three.partition { it.startsWith("01") } // piu' valori insieme: solo quelli di lunghezza nota
        assertTrue(together.isNotEmpty() && together.all { c -> c.drop(2).chunked(2).all { it.toInt(16) in Elm327.SIZE } })
        val (freeze, psa) = others.partition { it.startsWith("02") }
        assertEquals(256, freeze.size)
        assertTrue(freeze.all { it.endsWith("00") })
        assertEquals(Psa.REQUESTS, psa.toSet()) // solo i dati PSA elencati e l'elenco dei guasti
    }

    /** Quello che scrive, comanda o riprogramma non arriva al filo, comunque sia scritto. */
    @Test fun comandiVietati() {
        val w = Wire { listOf("OK\r\r>") }
        val e = Elm327(w)
        for (cmd in listOf("04", " 0 4 ", "08", "0801", "10 03", "11 01", "14FFFFFF", "27 01", "2E F1 90 00", "2F 01", "31 01 FF 00",
            "34", "36", "3B 01", "3D", "3E 00", "85 02", "ATSH 7E0", "atsh7e0", "ATSH6A9", "ATSH752", "ATCRA652", "22F190", "22D4", "22D46700", "2ED467", "ATPP 0C SV 23", "ATMA", "ATCRA 7E8", "ATSP6", "ATCV 1240", "ATRV\r04",
            "ATH1\r04", "010C\r04", "010C\n04", "010C;04", "010C\u000004", "", " ", "\r", "0", "01", "010", "010CFF", "0202", "020C01", "03 04")) {
            assertThrows(cmd, IllegalArgumentException::class.java) { e.send(cmd, 100) }
        }
        assertEquals(emptyList<String>(), w.sent)
        e.send("01 0c", 100)
        assertEquals(1, w.sent.size)
    }

    /** Tensione dell'adattatore (ATRV): legge e basta; se non la sa dire non si richiede piu'. */
    @Test fun tensioneAdattatore() {
        assertEquals(12.4, saying("12.4V").adapterVolts()!!, 0.0)
        assertEquals(14.1, saying("ATRV\r14.1 V").adapterVolts()!!, 0.0)
        val w = Wire { listOf("?\r\r>") }
        val e = Elm327(w)
        assertNull(e.adapterVolts())
        assertNull(e.adapterVolts())
        assertEquals(listOf("ATRV"), w.sent)
    }

    /** La cancellazione dei codici ha la sua strada e crede solo alla conferma dell'auto. */
    @Test fun cancellazione() {
        val w = Wire { listOf("44\r\r>") }
        assertTrue(Elm327(w).clearDtcs())
        assertEquals(listOf("04"), w.sent)
        for (no in listOf("NO DATA", "?", "7F 04 22", "")) assertFalse(no, saying(no).clearDtcs())
    }
}
