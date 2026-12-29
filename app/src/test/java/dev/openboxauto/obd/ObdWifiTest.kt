package dev.openboxauto.obd

import dev.openboxauto.ObdWifiDialog
import dev.openboxauto.ObdWifiDialog.Mark
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Adattatore Wi-Fi: indirizzi, sottorete e un ELM327 finto ([SimulatorTransport]) su un socket vero. */
class ObdWifiTest {

    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val clients = mutableListOf<Socket>()

    @After fun dopo() {
        server.close()
        synchronized(clients) { clients.forEach { it.close() } }
    }

    /** Ogni collegamento ha il suo simulatore; [cutAfter] = dopo tanti comandi l'adattatore chiude. */
    private fun serve(cutAfter: Int = Int.MAX_VALUE) = thread(isDaemon = true) {
        runCatching {
            while (true) {
                val s = server.accept()
                synchronized(clients) { clients += s }
                thread(isDaemon = true) {
                    runCatching {
                        val sim = SimulatorTransport().apply { open() }
                        val buf = ByteArray(256)
                        var commands = 0
                        while (true) {
                            val b = s.getInputStream().read()
                            if (b < 0) break
                            sim.output.write(b)
                            if (b.toChar() == '\r' && ++commands >= cutAfter) { s.close(); break }
                            // Un byte per volta: i pezzi di TCP non rispettano le righe.
                            while (sim.input.available() > 0) {
                                val n = sim.input.read(buf, 0, 1)
                                s.getOutputStream().write(buf, 0, n); s.getOutputStream().flush()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun transport() = TcpTransport("127.0.0.1", server.localPort) { Socket() }

    @Test fun collegamentoInteroSuTcp() {
        serve()
        val t = transport()
        t.open()
        val e = Elm327(t).apply { init() }
        assertEquals("ELM327V1.5", e.version)
        assertEquals(SimulatorTransport.supported, e.supportedPids().filter { it <= 0xFF && it % 0x20 != 0 }.toSet())
        assertEquals(22.0, e.read(ObdPid.COOLANT)!!, 3.0)
        assertEquals(SimulatorTransport.VIN, e.vin())
        assertEquals(listOf("P0133", "P0420"), e.diagnosis { e.codes(3) }.codes.map { it.code })
        t.close()
        assertThrows(IOException::class.java) { e.read(ObdPid.SPEED) }
        // Ricollegamento, come fa Obd: un trasporto nuovo ogni volta.
        transport().run { open(); Elm327(this).init(); close() }
    }

    /** L'adattatore che chiude (o si spegne) si scopre subito, non allo scadere del comando. */
    @Test fun adattatoreCheChiude() {
        serve(cutAfter = 2)
        val t = transport().apply { open() }
        val e = Elm327(t)
        e.send("ATZ", 4000)
        val t0 = System.nanoTime()
        assertThrows(IOException::class.java) { e.send("0100", 15_000) }
        assertTrue((System.nanoTime() - t0) / 1_000_000 < 3000)
        t.close()
    }

    @Test fun nessunoInAscolto() {
        server.close()
        val t = transport()
        assertThrows(IOException::class.java) { t.open() }
        assertThrows(IOException::class.java) { t.output }
        // Cambio di adattatore mentre si apre: chiuso prima, non si collega piu'.
        val closed = TcpTransport("127.0.0.1", 1) { Socket() }.apply { close() }
        assertThrows(IOException::class.java) { closed.open() }
    }

    @Test fun reteNonTrovata() {
        val t = TcpTransport("192.168.0.10", 35000) { throw ObdWifiOffException() }
        assertThrows(ObdWifiOffException::class.java) { t.open() }
    }

    @Test fun indirizzi() {
        assertEquals("192.168.0.10:35000", ObdWifi.parse(" 192.168.0.10:35000 ").toString())
        assertEquals("192.168.0.10", ObdWifi.host("192.168.000.010")) // decimale, non ottale
        for (bad in listOf("", "192.168.0", "192.168.0.256", "192.168.0.10.1", "a.b.c.d", "obd.local", "1..2.3", "-1.2.3.4", "0.0.0.0", "255.255.255.255", "224.0.0.1", "192.168.0.10/24"))
            assertNull(bad, ObdWifi.host(bad))
        for (bad in listOf("", "0", "65536", "-1", "35 000", "x")) assertNull(bad, ObdWifi.port(bad))
        for (bad in listOf(null, "", "192.168.0.10", "192.168.0.10:", ":35000", "192.168.0.10:35000:1")) assertNull(bad, ObdWifi.parse(bad))
    }

    @Test fun sorgenteSalvata() {
        val s = ObdSource(ObdSource.Kind.WIFI, "192.168.0.10:35000")
        assertEquals("wifi:192.168.0.10:35000", s.key)
        assertEquals(s, ObdSource.parse(s.key))
        assertFalse(s.isBluetooth)
        assertEquals(ObdSource.NONE, ObdSource.parse("wifi:rovinato"))
        for (k in listOf("bt:00:11:22:33:44:55", "ble:00:11:22:33:44:55", "sim", "")) assertEquals(k, ObdSource.parse(k).key)
    }

    @Test fun stessaSottorete() {
        fun ip(s: String) = s.split('.').map { it.toInt().toByte() }.toByteArray()
        fun on(host: String, own: String, prefix: Int) = ObdWifi.onLink(ip(host), ip(own), prefix)
        assertTrue(on("192.168.0.10", "192.168.0.11", 24))
        assertFalse(on("192.168.0.10", "192.168.1.11", 24)) // il Wi-Fi di casa: non si bussa li'
        assertTrue(on("192.168.0.10", "192.168.1.11", 23))
        assertTrue(on("192.168.0.10", "192.168.0.9", 28))
        assertFalse(on("192.168.0.10", "192.168.0.17", 28))
        assertFalse(on("192.168.0.10", "192.168.0.10", 24)) // il telefono stesso
        assertFalse(on("192.168.0.10", "10.0.0.1", 0))
        assertFalse(ObdWifi.onLink(ip("192.168.0.10"), ByteArray(16), 64)) // indirizzo IPv6
    }

    @Test fun passiDellaProva() {
        assertEquals(listOf(Mark.FAIL, Mark.WAIT, Mark.WAIT), ObdWifiDialog.marks(Obd.Status.WIFI_OFF))
        assertEquals(listOf(Mark.OK, Mark.FAIL, Mark.WAIT), ObdWifiDialog.marks(Obd.Status.ERROR))
        assertEquals(listOf(Mark.OK, Mark.OK, Mark.FAIL), ObdWifiDialog.marks(Obd.Status.NO_CAR))
        assertTrue(ObdWifiDialog.marks(Obd.Status.CONNECTED).all { it == Mark.OK })
    }
}
