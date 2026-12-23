package dev.openboxauto.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Registro OBD da condividere (obd/ObdLog.kt): cosa si toglie, cosa resta, quanto cresce. */
class ObdLogTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun toglieNomeEIndirizzoDellAdattatore() {
        assertEquals("OBD: collegato a adattatore (ELM327 v2.1, protocollo A6), PID: 05 0C",
            ObdLog.clean("OBD: collegato a Auto di prova (ELM327 v2.1, protocollo A6), PID: 05 0C", "Auto di prova"))
        assertEquals("OBD: IOException: <indirizzo> non risponde", ObdLog.clean("OBD: IOException: 00:11:22:AA:BB:CC non risponde", ""))
        assertEquals("OBD: ConnectException: failed to connect to /<rete> (port 35000) from /<rete>",
            ObdLog.clean("OBD: ConnectException: failed to connect to /192.0.2.10 (port 35000) from /192.0.2.77", "Wi-Fi"))
    }

    @Test
    fun adattatoreChiamatoObdNonRovinaLeRighe() {
        assertEquals("OBD: Bluetooth collegato (adattatore)", ObdLog.clean("OBD: Bluetooth collegato (OBD)", "OBD"))
    }

    @Test
    fun toglieIlTelaioMaNonIDatiGrezzi() {
        assertEquals("OBD: errore <telaio>", ObdLog.clean("OBD: errore L6T000000S0000001", ""))
        val raw = "OBD: dati PSA: confermati; D40A=0017 D49C=000181CD D526=0000000000000012 D47D=00112233445566778899"
        assertEquals(raw, ObdLog.clean(raw, "VEEPEAK"))
    }

    @Test
    fun soloRigheObd() {
        assertTrue(ObdLog.wanted("OBD: codici di errore P1434, spia true"))
        assertTrue(ObdLog.wanted("Avviso OBD: Batteria 11,6 V (bassa)"))
        assertFalse(ObdLog.wanted("Distributori: letti i dintorni"))
        assertFalse(ObdLog.wanted("Viaggio: partenza da un comune"))
    }

    @Test
    fun iTentativiRipetutiSiScrivonoUnaVolta() {
        val fail = "OBD: IOException: non risponde; riprovo fra "
        assertTrue(ObdLog.fresh(fail + "2 s", 0))
        assertFalse(ObdLog.fresh(fail + "4 s", 5_000))
        assertTrue(ObdLog.fresh(fail + "30 s", 11 * 60_000L))
        assertTrue(ObdLog.fresh("OBD: collegato a adattatore (x)", 11 * 60_000L + 1))
        assertTrue(ObdLog.fresh(fail + "2 s", 11 * 60_000L + 2))
        // Codici e dati non si saltano mai.
        repeat(2) { assertTrue(ObdLog.fresh("OBD: codici di errore P1434, spia true", 0)) }
    }

    @Test
    fun alMassimoDueFile() {
        val dir = File(folder.root, "obd_log")
        repeat(100) { ObdLog.append(dir, "riga %03d\n".format(it), 90) }
        assertEquals(setOf("log.txt", "old.txt"), dir.list()!!.toSet())
        assertTrue(dir.listFiles()!!.all { it.length() <= 99 })
        assertTrue(File(dir, "log.txt").readText().endsWith("riga 099\n"))
    }
}
