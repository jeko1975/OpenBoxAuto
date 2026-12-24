package dev.openboxauto.mirror

import android.content.Context
import dev.openboxauto.Diag
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * DIAL: come l'app YouTube trova lo schermo sulla rete e gli chiede di partire. Risponde solo mentre «Altro telefono» e'
 * aperto e solo a chi e' sulla rete locale; come su ogni TV non c'e' un codice.
 */
class TubeDial(context: Context, private val name: String, private val uuid: String, private val running: () -> Boolean,
    /** Vero se l'avvio e' riuscito. Su un thread della rete. */
    private val onLaunch: (TubeRules.Launch) -> Boolean) {

    private val lock = MirrorNet.multicast(context)
    private val workers = ThreadPoolExecutor(0, 4, 5, TimeUnit.SECONDS, SynchronousQueue())
    @Volatile private var closed = false
    private var server: ServerSocket? = null
    private var socket: MulticastSocket? = null

    fun start() {
        Thread({ serve() }, "tube-http").start()
        Thread({ search() }, "tube-ssdp").start()
    }

    private fun serve() {
        val s = runCatching { ServerSocket(PORT) }.recoverCatching { ServerSocket(0) }
            .onFailure { Diag.log("YouTube: porta non aperta (${it.javaClass.simpleName})") }.getOrNull() ?: return
        synchronized(this) { if (closed) { s.close(); return }; server = s }
        while (!closed) {
            val c = runCatching { s.accept() }.getOrNull() ?: break
            if (!local(c.inetAddress) || runCatching { workers.execute { c.use { runCatching { answer(it) } } } }.isFailure) c.close()
        }
    }

    private fun answer(c: Socket) {
        c.soTimeout = 5000
        val input = BufferedInputStream(c.getInputStream())
        val head = head(input)?.split("\r\n") ?: return
        val (method, path) = head.first().split(' ').let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" }.substringBefore('?').trimEnd('/') }
        val base = "http://${c.localAddress.hostAddress}:${c.localPort}"
        fun send(status: String, type: String? = null, body: String = "", vararg extra: String) {
            val bytes = body.toByteArray()
            val h = listOf("HTTP/1.1 $status", "Content-Length: ${bytes.size}", "Connection: close") +
                listOfNotNull(type?.let { "Content-Type: $it" }) + extra
            c.getOutputStream().apply { write((h.joinToString("\r\n") + "\r\n\r\n").toByteArray()); write(bytes); flush() }
        }
        when {
            method == "GET" && path == "/dd.xml" ->
                send("200 OK", "text/xml; charset=\"utf-8\"", TubeRules.device(name, uuid), "Application-URL: $base/apps")
            path == "/apps/YouTube" && !TubeRules.originAllowed(TubeRules.header(head, "Origin")) -> send("403 Forbidden")
            method == "GET" && path == "/apps/YouTube" -> send("200 OK", "text/xml; charset=\"utf-8\"", TubeRules.app(running()))
            method == "POST" && path == "/apps/YouTube" -> {
                val size = TubeRules.header(head, "Content-Length")?.toIntOrNull() ?: 0
                if (size !in 0..4096) return send("413 Payload Too Large")
                val body = ByteArray(size)
                var n = 0
                while (n < size) { val r = input.read(body, n, size - n); if (r < 0) return; n += r }
                val launch = TubeRules.launch(String(body)) ?: return send("400 Bad Request")
                if (onLaunch(launch)) send("201 Created", null, "", "Location: $base/apps/YouTube/run") else send("503 Service Unavailable")
            }
            else -> send("404 Not Found")
        }
    }

    /** Fino alla riga vuota, al massimo 8 KB. */
    private fun head(input: InputStream): String? {
        val sb = StringBuilder()
        while (sb.length < 8192) {
            val b = input.read()
            if (b < 0) return null
            sb.append(b.toChar())
            if (sb.endsWith("\r\n\r\n")) return sb.toString()
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun search() {
        val s = runCatching { MulticastSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(1900)); soTimeout = 5000 } }
            .onFailure { Diag.log("YouTube: ricerca non aperta (${it.javaClass.simpleName})") }.getOrNull() ?: return
        synchronized(this) { if (closed) { s.close(); return }; socket = s }
        val group = InetSocketAddress(InetAddress.getByName("239.255.255.250"), 1900)
        val joined = HashSet<String>()
        val packet = DatagramPacket(ByteArray(2048), 2048)
        var checked = 0L
        while (!closed) {
            // Un Wi-Fi o un hotspot acceso dopo l'apertura della schermata.
            if (System.nanoTime() - checked > 5_000_000_000L || checked == 0L) {
                checked = System.nanoTime()
                val up = runCatching { NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && it.supportsMulticast() &&
                    it.inetAddresses.toList().any { a -> a is Inet4Address && a.isSiteLocalAddress } } }.getOrDefault(emptyList())
                joined.retainAll(up.map { it.name }.toSet())
                up.filter { it.name !in joined }.forEach { n -> runCatching { s.joinGroup(group, n) }; joined += n.name }
            }
            try {
                packet.length = 2048
                s.receive(packet)
                val from = packet.address
                if (!local(from)) continue
                val st = TubeRules.search(String(packet.data, 0, packet.length), uuid) ?: continue
                val port = server?.localPort ?: continue
                DatagramSocket().use { out ->
                    out.connect(from, packet.port) // cosi' si sa con che indirizzo ci vede
                    val reply = TubeRules.searchReply(st, uuid, out.localAddress.hostAddress!!, port).toByteArray()
                    out.send(DatagramPacket(reply, reply.size))
                }
            } catch (_: java.net.SocketTimeoutException) {
            } catch (e: Exception) {
                if (closed) return
                Thread.sleep(200)
            }
        }
    }

    private fun local(a: InetAddress) = a is Inet4Address && MirrorSize.local(a)

    fun close() {
        synchronized(this) { closed = true }
        runCatching { server?.close() }
        runCatching { socket?.close() }
        workers.shutdownNow()
        runCatching { lock?.release() }
    }

    private companion object { const val PORT = 47821 }
}
