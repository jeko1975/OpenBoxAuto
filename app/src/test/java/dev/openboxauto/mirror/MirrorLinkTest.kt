package dev.openboxauto.mirror

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MirrorLinkTest {

    private class Keys : MirrorKeys {
        val map = HashMap<String, ByteArray>()
        override fun get(id: String) = map[id]
        override fun put(id: String, name: String, key: ByteArray) { map[id] = key }
        override fun remove(id: String) { map.remove(id) }
    }

    private val phone = MirrorId(ByteArray(16) { 1 }, "Telefono")
    private val car = MirrorId(ByteArray(16) { 2 }, "Auto")
    private val phoneKeys = Keys()
    private val carKeys = Keys()

    private class Ends(val phone: Result<MirrorLink>, val car: Result<MirrorLink>, val sent: ByteArray, val sockets: List<Socket>)

    /** I due capi su una connessione vera; quello che manda il telefono si conserva in [Ends.sent]. */
    private fun run(shown: String?, typed: String?): Ends {
        val pool = Executors.newFixedThreadPool(2)
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val b = Socket().apply { connect(InetSocketAddress(server.inetAddress, server.localPort)); soTimeout = 5000 }
            val a = server.accept().apply { soTimeout = 5000 }
            val log = ByteArrayOutputStream()
            val out = object : java.io.OutputStream() {
                override fun write(x: Int) { log.write(x); b.getOutputStream().write(x) }
                override fun write(x: ByteArray, o: Int, n: Int) { log.write(x, o, n); b.getOutputStream().write(x, o, n) }
            }
            val carEnd = pool.submit(Callable {
                runCatching { MirrorLink.accept(a.getInputStream(), a.getOutputStream(), car, carKeys) { shown } }.onFailure { a.close() }
            })
            val phoneEnd = pool.submit(Callable {
                runCatching { MirrorLink.connect(b.getInputStream(), out, phone, phoneKeys) { typed } }.onFailure { b.close() }
            })
            val r = Ends(phoneEnd.get(20, TimeUnit.SECONDS), carEnd.get(20, TimeUnit.SECONDS), log.toByteArray(), listOf(a, b))
            pool.shutdown()
            return r
        }
    }

    @Test fun primaVoltaColCodicePoiSenza() {
        val first = run("012345", "012345")
        val p = first.phone.getOrThrow(); val c = first.car.getOrThrow()
        assertEquals("Auto", p.peer.name)
        assertEquals("Telefono", c.peer.name)
        p.send(MirrorLink.VIDEO, byteArrayOf(1, 2, 3))
        p.send(MirrorLink.PING)
        val f = c.read()
        assertEquals(MirrorLink.VIDEO, f.type)
        assertArrayEquals(byteArrayOf(1, 2, 3), f.data)
        assertEquals(MirrorLink.PING, c.read().type)
        c.send(MirrorLink.WANT_KEY)
        assertEquals(MirrorLink.WANT_KEY, p.read().type)

        // Codice mai chiesto: la chiave c'e' gia'.
        val again = run(null, null)
        again.phone.getOrThrow().send(MirrorLink.BYE)
        assertEquals(MirrorLink.BYE, again.car.getOrThrow().read().type)
    }

    @Test fun codiceSbagliato() {
        val r = run("012345", "012346")
        assertTrue(r.phone.exceptionOrNull().toString(), r.phone.exceptionOrNull() is MirrorLink.WrongCode)
        assertTrue(r.car.exceptionOrNull().toString(), r.car.exceptionOrNull() is MirrorLink.WrongCode)
        assertTrue(phoneKeys.map.isEmpty() && carKeys.map.isEmpty())
    }

    @Test fun autoCheNonAbbinaENienteCodice() {
        assertTrue(run(null, "012345").car.exceptionOrNull() is MirrorLink.NoCode)
        assertTrue(run("012345", null).phone.exceptionOrNull() is MirrorLink.NoCode)
        assertTrue(phoneKeys.map.isEmpty() && carKeys.map.isEmpty())
    }

    @Test fun chiaveDiversaSiRifaLAbbinamento() {
        run("111111", "111111").phone.getOrThrow()
        carKeys.map[phone.key] = ByteArray(32) { 9 }
        val r = run("222222", "222222")
        assertTrue(r.phone.exceptionOrNull().toString(), r.phone.exceptionOrNull() is MirrorLink.KeyLost)
        assertTrue(r.car.exceptionOrNull() is MirrorLink.KeyLost)
        run("222222", "222222").phone.getOrThrow()
    }

    /** L'auto ha dimenticato il telefono: si richiede il codice. */
    @Test fun autoSenzaChiave() {
        run("111111", "111111").phone.getOrThrow()
        carKeys.map.clear()
        run("333333", "333333").phone.getOrThrow()
        assertArrayEquals(phoneKeys.map[car.key], carKeys.map[phone.key])
    }

    @Test fun pacchettoRipetutoORovinato() {
        val r = run("012345", "012345")
        val p = r.phone.getOrThrow(); val c = r.car.getOrThrow()
        val before = ByteArrayOutputStream()
        // Un pacchetto buono, poi gli stessi byte mandati una seconda volta.
        val raw = r.sockets[1].getOutputStream()
        p.send(MirrorLink.PING)
        assertEquals(MirrorLink.PING, c.read().type)
        before.write(byteArrayOf(0, 0, 0, 17)); before.write(ByteArray(17) { 7 })
        raw.write(before.toByteArray())
        assertTrue(runCatching { c.read() }.isFailure)
    }

    @Test fun nienteInChiaro() {
        run("012345", "012345")
        val r = run(null, null)
        val sizeBefore = r.sent.size
        r.phone.getOrThrow().send(MirrorLink.VIDEO, "schermo segreto".toByteArray())
        assertTrue(sizeBefore > 0)
        assertFalse(String(r.sent, Charsets.ISO_8859_1).contains("segreto"))
        assertEquals("schermo segreto", String(r.car.getOrThrow().read().data))
    }

    @Test fun nomiDallaRete() {
        assertEquals("Pixel 7", MirrorLink.cleanName(" Pixel\u0007 7\u202e\n"))
        assertEquals("?", MirrorLink.cleanName("\n"))
        assertEquals(40, MirrorLink.cleanName("a".repeat(300)).length)
    }

    @Test fun misure() {
        assertEquals(576 to 1280, MirrorSize.fit(1080, 2400))
        assertEquals(1280 to 576, MirrorSize.fit(2400, 1080))
        assertEquals(800 to 480, MirrorSize.fit(801, 481))
        assertEquals(180 to 400, MirrorSize.inside(576, 1280, 744, 400))
        assertEquals(744 to 334, MirrorSize.inside(1280, 576, 744, 400))
    }

    @Test fun soloReteLocale() {
        fun ok(s: String) = MirrorSize.local(InetAddress.getByName(s))
        assertTrue(listOf("192.168.43.1", "10.0.0.2", "172.20.10.1", "127.0.0.1", "fe80::1", "fd00::1").all(::ok))
        assertTrue(listOf("8.8.8.8", "100.64.0.1", "2001:db8::1").none(::ok))
        assertEquals("192.168.1.20" to 47820, MirrorSize.parse(" 192.168.1.20 ", 47820))
        assertEquals("192.168.1.20" to 5000, MirrorSize.parse("192.168.1.20:5000", 47820))
        assertNull(MirrorSize.parse("8.8.8.8", 47820))
        assertNull(MirrorSize.parse("192.168.1.300", 47820))
        assertNull(MirrorSize.parse("example.com", 47820))
    }
}
