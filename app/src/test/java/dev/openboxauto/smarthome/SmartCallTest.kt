package dev.openboxauto.smarthome

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.security.KeyStore
import java.util.Collections
import kotlin.concurrent.thread
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory

/** [SmartCall] contro un server https sul PC, con un certificato creato al momento. */
class SmartCallTest {

    private lateinit var server: SSLServerSocket
    private lateinit var before: SSLSocketFactory
    private val seen = Collections.synchronizedList(mutableListOf<String>())
    private val base get() = "https://localhost:${server.localPort}"

    @Before fun start() {
        val file = File.createTempFile("smart", ".p12").apply { delete() }
        val done = ProcessBuilder(File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-alias", "t", "-keyalg", "RSA",
            "-dname", "CN=localhost", "-ext", "san=dns:localhost", "-storetype", "PKCS12", "-keystore", file.path, "-storepass", "prova-test")
            .redirectErrorStream(true).start().also { it.inputStream.readBytes() }.waitFor()
        check(done == 0)
        val store = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, "prova-test".toCharArray()) } }
        file.delete()
        val ssl = SSLContext.getInstance("TLS").apply {
            init(KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, "prova-test".toCharArray()) }.keyManagers,
                TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }.trustManagers, null)
        }
        before = HttpsURLConnection.getDefaultSSLSocketFactory()
        HttpsURLConnection.setDefaultSSLSocketFactory(ssl.socketFactory)
        server = ssl.serverSocketFactory.createServerSocket(0) as SSLServerSocket
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                // Un certificato rifiutato chiude qui: la richiesta non arriva.
                runCatching { socket.use { answer(it) } }
            }
        }
    }

    private fun answer(socket: java.net.Socket) {
        socket.soTimeout = 5_000
        val input = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val (method, uri) = (input.readLine() ?: return).split(' ')
        val headers = generateSequence { input.readLine()?.takeIf { it.isNotEmpty() } }.toList()
        val length = headers.firstOrNull { it.startsWith("Content-Length:", true) }?.substringAfter(':')?.trim() ?: "-"
        seen += "$method $uri $length"
        val (status, body) = when (uri.substringBefore('?')) {
            "/ok" -> "200 OK" to "{\"error\":0}"
            "/no" -> "200 OK" to "{\"error\":405,\"msg\":\"invalid\"}"
            "/via" -> "302 Found\r\nLocation: $base/ok" to ""
            "/401" -> "401 Unauthorized" to "{\"error\":\"INVALID_TOKEN\"}"
            "/500" -> "500 Error" to "x".repeat(100_000)
            else -> "404 Not Found" to ""
        }
        socket.getOutputStream().apply {
            write("HTTP/1.1 $status\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray())
            flush()
        }
    }

    @After fun stop() {
        server.close()
        HttpsURLConnection.setDefaultSSLSocketFactory(before)
    }

    private fun call(path: String, post: Boolean = false) = SmartCall.send(base + path, post).let { it.outcome to it.code }

    @Test fun `GET e POST arrivano una volta, con i parametri`() {
        assertEquals(SmartOutcome.SENT to 200, call("/ok?token=a&device=b"))
        assertEquals(SmartOutcome.SENT to 200, call("/ok", post = true))
        assertEquals(listOf("GET /ok?token=a&device=b -", "POST /ok 0"), seen)
    }

    @Test fun `i rifiuti e gli errori del servizio`() {
        assertEquals(SmartOutcome.REFUSED to 200, call("/no"))
        assertEquals(SmartOutcome.REFUSED to 401, call("/401"))
        assertEquals(SmartOutcome.REFUSED to 401, call("/401", post = true))
        assertEquals(SmartOutcome.UNKNOWN to 500, call("/500"))
        assertEquals(4, seen.size)
    }

    @Test fun `un rinvio non si segue`() {
        assertEquals(SmartOutcome.REFUSED to 302, call("/via"))
        assertEquals(listOf("GET /via -"), seen)
    }

    @Test fun `senza collegamento, o in http, non parte niente`() {
        val closed = ServerSocket(0).use { it.localPort }
        assertEquals(SmartOutcome.NOT_SENT, SmartCall.send("https://localhost:$closed/ok", false).outcome)
        assertEquals(SmartOutcome.NOT_SENT, SmartCall.send("http://localhost:${server.localPort}/ok", false).outcome)
        assertEquals(emptyList<String>(), seen)
    }

    @Test fun `certificato non riconosciuto, non parte niente`() {
        HttpsURLConnection.setDefaultSSLSocketFactory(before)
        assertEquals(SmartOutcome.NOT_SENT to 0, call("/ok"))
        assertEquals(emptyList<String>(), seen)
    }
}
