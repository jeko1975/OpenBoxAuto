package dev.openboxauto.obd

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import androidx.core.content.ContextCompat
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import dev.openboxauto.Diag
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Adattatori USB (ELM327 con chip FTDI, CH340, CP210x, PL2303 o CDC) attaccati al telefono con un cavo OTG. */
object ObdUsb {
    private const val ACTION = "dev.openboxauto.USB"

    class Device(val address: String, val name: String)

    private fun manager(context: Context) = context.getSystemService(UsbManager::class.java)

    private fun drivers(context: Context): List<UsbSerialDriver> =
        runCatching { manager(context)?.let { UsbSerialProber.getDefaultProber().findAllDrivers(it) } }.getOrNull().orEmpty()

    /** Costruttore e modello del chip: il percorso cambia a ogni collegamento. */
    private fun address(d: UsbSerialDriver) = "%04x:%04x".format(d.device.vendorId, d.device.productId)

    fun list(context: Context): List<Device> = drivers(context).map { Device(address(it), it.device.productName?.trim()?.ifEmpty { null } ?: "USB") }

    /** Chiede il permesso ad Android; [done] sul thread principale. */
    fun ask(context: Context, address: String, done: (Boolean) -> Unit) {
        val m = manager(context)
        val d = drivers(context).firstOrNull { address(it) == address }?.device
        if (m == null || d == null) return done(false)
        if (m.hasPermission(d)) return done(true)
        val app = context.applicationContext
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                app.unregisterReceiver(this)
                done(m.hasPermission(d))
            }
        }
        ContextCompat.registerReceiver(app, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        m.requestPermission(d, PendingIntent.getBroadcast(app, 0, Intent(ACTION).setPackage(app.packageName), PendingIntent.FLAG_IMMUTABLE))
    }

    /** Le velocita' di fabbrica dei cavi ELM327, dalla piu' comune: vale la prima a cui risponde. */
    private val BAUD = listOf(38_400, 115_200, 9_600, 230_400, 500_000, 921_600, 2_000_000, 460_800, 57_600, 19_200)

    class Transport(private val context: Context, private val address: String) : ObdTransport {
        private var port: UsbSerialPort? = null

        @Volatile private var closed = false

        override fun open() {
            val m = manager(context) ?: throw IOException("USB assente")
            val d = drivers(context).firstOrNull { address(it) == address } ?: throw IOException("adattatore USB non attaccato")
            if (!m.hasPermission(d.device)) throw IOException("permesso USB mancante")
            val c = m.openDevice(d.device) ?: throw IOException("adattatore USB occupato")
            val p = d.ports.first()
            p.open(c)
            port = p
            if (closed) { close(); throw IOException("chiuso") }
            for (b in BAUD) {
                if (closed) throw IOException("chiuso")
                // Le piu' alte non le regge ogni chip: si passa alla successiva.
                if (runCatching { p.setParameters(b, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE) }.isFailure) continue
                runCatching { p.dtr = true; p.rts = true }
                runCatching { p.purgeHwBuffers(true, true) }
                p.write("ATE0\r".toByteArray(), 500) // mai un invio da solo: l'ELM327 ripeterebbe l'ultimo comando, qualunque fosse
                val until = System.nanoTime() + 1_200_000_000L
                val got = StringBuilder()
                val buf = ByteArray(256)
                while (System.nanoTime() < until && '>' !in got) { val n = p.read(buf, 200); got.append(String(buf, 0, n, Charsets.ISO_8859_1)) }
                if ('>' in got) { Diag.log("OBD: USB $address a $b baud"); return }
            }
            throw IOException("l'adattatore USB non risponde")
        }

        override val input: InputStream = object : InputStream() {
            private val buf = ByteArray(4096)
            private var at = 0
            private var end = 0

            private fun fill(wait: Int): Boolean {
                if (at < end) return true
                val p = port ?: throw IOException("non collegato")
                end = p.read(buf, wait)
                at = 0
                return end > 0
            }

            // Elm327 guarda available() prima di leggere, e aspetta lui fra una volta e l'altra.
            override fun available(): Int { fill(20); return end - at }
            override fun read(): Int { while (!fill(200)) if (closed) return -1; return buf[at++].toInt() and 0xFF }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                while (!fill(200)) if (closed) return -1
                val n = minOf(len, end - at)
                buf.copyInto(b, off, at, at + n)
                at += n
                return n
            }
        }

        override val output: OutputStream = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()))
            override fun write(b: ByteArray, off: Int, len: Int) { (port ?: throw IOException("non collegato")).write(b.copyOfRange(off, off + len), 1000) }
        }

        override fun close() {
            closed = true
            runCatching { port?.close() }
            port = null
        }
    }
}
