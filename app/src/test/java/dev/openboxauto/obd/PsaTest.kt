package dev.openboxauto.obd

import java.io.InputStream
import java.io.OutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dati PSA (obd/Psa.kt): formule, ritorno alle richieste standard, controllo coi valori standard. */
class PsaTest {

    /** Adattatore finto: [answers] da' la risposta a ogni comando. */
    private class Line(private val answers: (String) -> String) : ObdTransport {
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
                (answers(cmd) + "\r\r>").toByteArray().forEach { pending.addLast(it) }
            }
        }
    }

    private fun bytes(hex: String) = DiagDecoder.hexBytes(hex).toIntArray()

    @Test fun formule() {
        fun v(p: ObdPid, hex: String) = Psa.decode(p, bytes(hex))
        assertEquals(87.0, v(ObdPid.PSA_CHARGE, "0570")!!, 0.0)
        assertEquals(-12.5, v(ObdPid.PSA_CURRENT, "FFFFCE00")!!, 0.0)
        assertEquals(-5.5, v(ObdPid.PSA_BATTERY_TEMP, "FFF5")!!, 0.0)
        assertEquals(98765.0, v(ObdPid.PSA_ODOMETER, "0181CD")!!, 0.0) // tre byte (motori VD56)
        assertEquals(98765.0, v(ObdPid.PSA_ODOMETER, "000181CD")!!, 0.0) // quattro byte
        assertEquals(50.0, v(ObdPid.PSA_SOOT, "0200")!!, 0.0)
        assertEquals(312.0, v(ObdPid.PSA_REGEN_SINCE, "1380")!!, 0.0)
        assertEquals(112000.0, v(ObdPid.PSA_FILTER_LEFT, "1B58")!!, 0.0)
        assertEquals(-160.0, v(ObdPid.PSA_FILTER_LEFT, "FFF6")!!, 0.0) // filtro gia' da cambiare
        assertEquals(4300.0, v(ObdPid.PSA_ADBLUE, "56")!!, 0.0)
    }

    /** Dato non disponibile, tagliato o impossibile: niente valore, mai un numero inventato. */
    @Test fun valoriNonCredibili() {
        for (p in Psa.PIDS) {
            assertNull(p.name, Psa.decode(p, IntArray(p.bytes) { 0xFF }))
            assertNull(p.name, Psa.decode(p, IntArray(p.bytes - 1)))
        }
        assertNull(Psa.decode(ObdPid.PSA_CHARGE, bytes("0000")))
        assertNull(Psa.decode(ObdPid.PSA_CHARGE, bytes("4000"))) // 1024 %
        assertNull(Psa.decode(ObdPid.PSA_BATTERY_TEMP, bytes("7FFF")))
    }

    /** I numeri dei valori non si ripetono e stanno in un byte: servono a preferenze e registrazioni. */
    @Test fun numeriDeiValori() {
        assertEquals(ObdPid.entries.size, ObdPid.entries.map { it.pid }.toSet().size)
        assertEquals(Psa.PIDS.size, Psa.PIDS.map { it.did }.toSet().size)
        assertTrue(ObdPid.entries.all { it.pid in 1..0xEF })
        assertTrue(Psa.PIDS.all { ObdPid.ofHex(it.hex) == it && it.pid > 0xC8 })
    }

    @Test fun qualiAuto() {
        assertTrue(Psa.applies("Opel", "A6"))
        assertTrue(Psa.applies("Citroën", "6"))
        assertFalse(Psa.applies("Geely", "A6"))
        assertFalse(Psa.applies("", "A6"))
        assertFalse(Psa.applies("Opel", "A7")) // CAN a 29 bit
        assertFalse(Psa.applies("Opel", "5"))
        assertEquals("Opel", Vin.decode("W0V00000000000001")?.make)
        assertEquals("Opel", Vin.decode("VXK00000000000001")?.make)
        assertNull(Vin.decode("VXK000000K0000001")?.year) // telaio europeo: il decimo carattere non e' l'anno
    }

    @Test fun confermaColValoreStandard() {
        assertTrue(Psa.verified(88.0, 0.0, bytes("0055"), null)) // 85 contro 88
        assertFalse(Psa.verified(88.0, 800.0, bytes("0370"), bytes("0320"))) // il liquido non torna: basta quello
        assertTrue(Psa.verified(null, 790.0, null, bytes("0320")))
        assertFalse(Psa.verified(null, 0.0, null, bytes("0000"))) // motore spento: non prova niente
        assertFalse(Psa.verified(88.0, 800.0, null, null))
        assertTrue(Psa.verified(-5.0, null, bytes("FFFB"), null))
    }

    @Test fun letturaERitorno() {
        val l = Line { when (it) { "22D467" -> "62 D4 67 05 70"; "22D513" -> "7F 22 31"; "010D" -> "41 0D 32"; else -> "OK" } }
        val e = Elm327(l)
        e.psa {
            assertArrayEquals(intArrayOf(0x05, 0x70), e.psaRead(0xD467))
            assertNull(e.psaRead(0xD513))
        }
        assertEquals(50.0, e.read(ObdPid.SPEED)!!, 0.0)
        assertEquals(listOf("ATSH6A8", "ATCRA688", "22D467", "22D513", "ATSH7DF", "ATAR", "010D"), l.sent)
    }

    /** «Aspetta» (7F 22 78) prima della risposta, e la risposta a un'altra domanda. */
    @Test fun risposteStrane() {
        val e = Elm327(Line { when (it) { "22D467" -> "7F2278\r62D4670570"; "22D513" -> "62D4670570"; "22D52F" -> "62D52F"; else -> "OK" } })
        e.psa {
            assertArrayEquals(intArrayOf(0x05, 0x70), e.psaRead(0xD467))
            assertNull(e.psaRead(0xD513))
            assertNull(e.psaRead(0xD52F))
        }
    }

    /** Alla centralina PSA non va mai altro, tanto meno la cancellazione; e i dati PSA non partono per tutte. */
    @Test fun nienteIndirizziSbagliati() {
        val l = Line { "OK" }
        val e = Elm327(l)
        assertThrows(IllegalStateException::class.java) { e.psaRead(0xD467) }
        e.psa {
            assertThrows(IllegalStateException::class.java) { e.read(ObdPid.SPEED) }
            assertThrows(IllegalStateException::class.java) { e.clearDtcs() }
            assertThrows(IllegalStateException::class.java) { e.codes(3) }
            assertNull(e.adapterVolts())
        }
        assertThrows(IllegalArgumentException::class.java) { e.read(ObdPid.PSA_CHARGE) }
        assertEquals(listOf("ATSH6A8", "ATCRA688", "ATSH7DF", "ATAR"), l.sent)
    }

    @Test fun adattatoreCheNonSa() {
        val old = Elm327(Line { if (it == "ATCRA688") "?" else "OK" })
        assertNull(old.psa { "letto" })
        // Senza ATAR si usa ATCRA; senza nessuno dei due si riparte da capo.
        assertEquals("letto", Elm327(Line { if (it == "ATAR") "?" else "OK" }).psa { "letto" })
        val stuck = Elm327(Line { if (it == "ATSH7DF") "?" else "OK" })
        assertThrows(Elm327.AdapterStateException::class.java) { stuck.psa { "letto" } }
        assertThrows(IllegalStateException::class.java) { stuck.read(ObdPid.SPEED) }
    }

    /** Anche con un errore a meta' si torna alle richieste standard. */
    @Test fun erroreAMeta() {
        val l = Line { if (it.startsWith("22")) "UNABLE TO CONNECT" else "OK" }
        assertThrows(Elm327.NoCarException::class.java) { Elm327(l).let { e -> e.psa { e.psaRead(0xD467) } } }
        assertEquals("ATAR", l.sent.last())
    }
}
