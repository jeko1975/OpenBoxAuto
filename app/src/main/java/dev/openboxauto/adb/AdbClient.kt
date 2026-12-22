package dev.openboxauto.adb

import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.net.ssl.SSLSocket

/**
 * Client ADB minimo verso l'adbd del telefono stesso, sul Debug wireless (TLS, Android 11+):
 * CNXN in chiaro, adbd risponde STLS, si passa a TLS con la nostra chiave accoppiata
 * ([AdbPairing]) e da li' si aprono flussi "shell:". Serve solo ad avviare il processo shell di
 * OpenBoxAuto ([dev.openboxauto.service.ShellMain]) e a concedere un permesso: nessuna sessione
 * interattiva.
 */
class AdbClient(private val host: String, private val port: Int, private val key: AdbKey) : Closeable {

    /** adbd non ci conosce: la chiave non e' accoppiata (o l'accoppiamento e' stato revocato). */
    class NotPairedException(msg: String) : IOException(msg)

    private val plain = Socket()
    private var input: DataInputStream? = null
    private var output: OutputStream? = null
    private var active: Socket = plain
    private var nextLocalId = 1

    fun connect() {
        plain.connect(InetSocketAddress(host, port), 10_000)
        plain.soTimeout = 15_000
        plain.tcpNoDelay = true
        var inp: InputStream = plain.getInputStream()
        var out: OutputStream = plain.getOutputStream()
        write(out, A_CNXN, A_VERSION, MAX_PAYLOAD, "host::\u0000".toByteArray())
        var msg = read(DataInputStream(inp))
        if (msg.command == A_STLS) {
            write(out, A_STLS, A_STLS_VERSION, 0, ByteArray(0))
            val ssl = key.sslContext.socketFactory.createSocket(plain, host, port, true) as SSLSocket
            try {
                ssl.startHandshake()
            } catch (e: IOException) {
                throw NotPairedException("TLS rifiutato da adbd: ${e.message}")
            }
            active = ssl
            ssl.soTimeout = 15_000
            inp = ssl.inputStream
            out = ssl.outputStream
            msg = try {
                read(DataInputStream(inp))
            } catch (e: IOException) {
                // Con TLS 1.3 il rifiuto del certificato arriva dopo la stretta di mano.
                throw NotPairedException("adbd ha chiuso la connessione: ${e.message}")
            }
        }
        when (msg.command) {
            A_CNXN -> Unit
            A_AUTH -> throw NotPairedException("adbd chiede l'autenticazione RSA (non e' il Debug wireless)")
            else -> throw IOException("risposta inattesa ${Integer.toHexString(msg.command)}")
        }
        input = DataInputStream(inp)
        output = out
    }

    /** Esegue un comando nella shell di adb (uid 2000) e restituisce l'output. */
    fun shell(command: String, timeoutMs: Int = 30_000): String {
        val inp = input ?: throw IllegalStateException("non collegato")
        val out = output!!
        val local = nextLocalId++
        active.soTimeout = timeoutMs
        write(out, A_OPEN, local, 0, "shell:$command\u0000".toByteArray())
        val text = StringBuilder()
        var remote = 0
        while (true) {
            val msg = read(inp)
            if (msg.arg1 != local) continue
            when (msg.command) {
                A_OKAY -> remote = msg.arg0
                A_WRTE -> {
                    text.append(String(msg.payload, Charsets.UTF_8))
                    write(out, A_OKAY, local, msg.arg0, ByteArray(0))
                }
                A_CLSE -> {
                    // CLSE senza OKAY: adbd ha rifiutato il flusso (visto il 22/12 subito dopo
                    // un aggiornamento dell'app), il comando non e' partito.
                    if (remote == 0) throw IOException("adbd ha rifiutato il comando")
                    write(out, A_CLSE, local, remote, ByteArray(0))
                    return text.toString()
                }
            }
        }
    }

    override fun close() {
        runCatching { plain.close() }
    }

    private class Message(val command: Int, val arg0: Int, val arg1: Int, val payload: ByteArray)

    private fun write(out: OutputStream, command: Int, arg0: Int, arg1: Int, payload: ByteArray) {
        val b = ByteBuffer.allocate(24 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(command).putInt(arg0).putInt(arg1).putInt(payload.size)
        b.putInt(payload.fold(0) { s, x -> s + (x.toInt() and 0xff) })
        b.putInt(command.inv())
        b.put(payload)
        out.write(b.array())
        out.flush()
    }

    private fun read(inp: DataInputStream): Message {
        val h = ByteArray(24).also { inp.readFully(it) }
        val b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
        val command = b.int
        val arg0 = b.int
        val arg1 = b.int
        val len = b.int
        b.int // checksum: da A_VERSION 0x01000001 non si controlla piu'
        val magic = b.int
        if (magic != command.inv()) throw IOException("intestazione adb non valida")
        if (len < 0 || len > MAX_PAYLOAD) throw IOException("messaggio adb di $len byte")
        val payload = ByteArray(len).also { inp.readFully(it) }
        return Message(command, arg0, arg1, payload)
    }

    companion object {
        private const val A_CNXN = 0x4e584e43
        private const val A_AUTH = 0x48545541
        private const val A_OPEN = 0x4e45504f
        private const val A_OKAY = 0x59414b4f
        private const val A_CLSE = 0x45534c43
        private const val A_WRTE = 0x45545257
        private const val A_STLS = 0x534c5453
        private const val A_VERSION = 0x01000001
        private const val A_STLS_VERSION = 0x01000000
        private const val MAX_PAYLOAD = 1024 * 1024
    }
}
