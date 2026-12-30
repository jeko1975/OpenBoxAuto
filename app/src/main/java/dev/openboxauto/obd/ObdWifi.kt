package dev.openboxauto.obd

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import dev.openboxauto.Diag
import dev.openboxauto.LauncherPrefs
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/** Il telefono non e' sul Wi-Fi dell'adattatore (o il Wi-Fi e' spento). */
class ObdWifiOffException : IOException("il telefono non e' sul Wi-Fi dell'adattatore")

/**
 * Adattatori ELM327 Wi-Fi: fanno una loro rete Wi-Fi, di solito senza password e senza Internet, e
 * parlano lo stesso protocollo degli altri su una connessione TCP ([DEFAULT_HOST]:[DEFAULT_PORT]).
 *
 * Si lega alla rete dell'adattatore solo questo socket ([Network.getSocketFactory]), mai il
 * processo ne' il telefono: il resto dell'app e le altre app restano sulla rete scelta da Android,
 * di solito i dati mobili perche' quel Wi-Fi non ha Internet. Senza legarlo il socket uscirebbe dai
 * dati mobili e non troverebbe niente.
 *
 * Ci si collega solo se l'indirizzo e' nella stessa sottorete di un Wi-Fi collegato: su un altro
 * Wi-Fi (casa, l'auto con Android Auto senza fili) non si bussa a un indirizzo che li' e' di altri.
 *
 * Permessi: bastano INTERNET e ACCESS_NETWORK_STATE. Passando a targetSdk 37 servira' anche
 * ACCESS_LOCAL_NETWORK, da chiedere all'utente.
 */
object ObdWifi {
    const val DEFAULT_HOST = "192.168.0.10"
    const val DEFAULT_PORT = 35000
    /** Ultimo indirizzo scritto a mano: lo si ritrova tornando al Wi-Fi da un altro adattatore. */
    const val KEY_ADDRESS = "obd_wifi_address"

    data class Address(val host: String, val port: Int) {
        override fun toString() = "$host:$port"
    }

    /** Indirizzi di fabbrica conosciuti, dal piu' comune: (indirizzo, chi lo usa). Il WiCAN va messo prima sul protocollo elm327. */
    val PLACES = listOf(
        "192.168.0.10:35000" to "ELM327, OBDLink MX, WiCAN PRO",
        "192.168.80.1:3333" to "WiCAN",
        "192.168.4.1:35000" to "ESP32",
        "192.168.1.10:35000" to "ELM327",
        "169.254.1.10:23" to "OBDLink WiFi",
    )

    /** Da proporre: l'ultimo usato, o quello di fabbrica che sta sulla rete Wi-Fi di adesso. */
    fun proposed(context: Context): Address {
        val last = lastAddress(context)
        fun near(a: Address) = network(context, InetAddress.getByName(a.host)) != null
        return if (near(last)) last else PLACES.mapNotNull { parse(it.first) }.firstOrNull(::near) ?: last
    }

    /** "192.168.0.10:35000"; null se non e' un indirizzo IPv4 con una porta valida. */
    fun parse(text: String?): Address? {
        val t = text?.trim() ?: return null
        val host = host(t.substringBefore(':')) ?: return null
        val port = port(t.substringAfter(':', "")) ?: return null
        return Address(host, port)
    }

    /** Indirizzo IPv4 scritto dall'utente, senza zeri davanti; null se non lo e'. */
    fun host(text: String): String? {
        val p = text.trim().split('.')
        if (p.size != 4) return null
        val n = p.map { s -> s.takeIf { it.length in 1..3 && it.all { c -> c in '0'..'9' } }?.toInt()?.takeIf { it <= 255 } ?: return null }
        if (n[0] == 0 || n[0] >= 224) return null // nessuno, multicast, broadcast
        return n.joinToString(".")
    }

    fun port(text: String): Int? = text.trim().takeIf { s -> s.length in 1..5 && s.all { it in '0'..'9' } }?.toInt()?.takeIf { it in 1..65535 }

    /** Indirizzo da proporre: quello in uso, se no l'ultimo scritto, se no quello di quasi tutti. */
    fun lastAddress(context: Context): Address =
        ObdPrefs.source(context).takeIf { it.kind == ObdSource.Kind.WIFI }?.let { parse(it.address) } ?: parse(LauncherPrefs.prefs(context).getString(KEY_ADDRESS, null)) ?: Address(DEFAULT_HOST, DEFAULT_PORT)

    fun setLastAddress(context: Context, a: Address) {
        LauncherPrefs.prefs(context).edit().putString(KEY_ADDRESS, a.toString()).apply()
    }

    /** [host] nella sottorete di [own] (indirizzo del telefono, [prefix] bit), e non il telefono stesso. */
    fun onLink(host: ByteArray, own: ByteArray, prefix: Int): Boolean {
        if (host.size != own.size || prefix !in 1..host.size * 8 || host.contentEquals(own)) return false
        for (bit in 0 until prefix) {
            val mask = 0x80 shr (bit % 8)
            if ((host[bit / 8].toInt() xor own[bit / 8].toInt()) and mask != 0) return false
        }
        return true
    }

    /** Il Wi-Fi collegato che arriva a [host] senza passare da un router; null se non ce n'e'. */
    fun network(context: Context, host: InetAddress): Network? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        @Suppress("DEPRECATION") // l'alternativa e' un ascoltatore sempre acceso; qui basta guardare adesso
        return cm.allNetworks.firstOrNull { n ->
            val caps = cm.getNetworkCapabilities(n)
            // Una VPN sopra il Wi-Fi dichiara anche il Wi-Fi: non e' la rete dell'adattatore.
            caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                cm.getLinkProperties(n)?.linkAddresses.orEmpty().any { onLink(host.address, it.address.address, it.prefixLength) }
        }
    }

    fun transport(context: Context, address: String): ObdTransport {
        val a = parse(address)
        return TcpTransport(a?.host ?: DEFAULT_HOST, a?.port ?: DEFAULT_PORT) { host ->
            if (a == null) throw IOException("indirizzo dell'adattatore non valido")
            // Il telefono stesso: un ELM327 finto, o quello del PC con adb reverse. Niente rete da scegliere.
            if (host.isLoopbackAddress) Socket()
            else (network(context, host) ?: throw ObdWifiOffException()).socketFactory.createSocket()
        }
    }
}

/**
 * ELM327 su un socket TCP. [newSocket] da' il socket non ancora collegato, gia' legato alla rete
 * giusta. Niente thread in piu': il socket si accorge che l'altro ha chiuso solo leggendo, quindi
 * quando non c'e' niente ogni tanto [input] prova a leggere un byte e lo tiene da parte.
 */
class TcpTransport(private val host: String, private val port: Int, private val newSocket: (InetAddress) -> Socket) : ObdTransport {

    @Volatile private var socket: Socket? = null
    @Volatile private var closed = false

    override fun open() {
        val address = InetAddress.getByName(host) // un numero: nessuna ricerca DNS
        val s = newSocket(address)
        socket = s
        try {
            if (closed) throw IOException("chiuso") // chiuso da un altro thread intanto
            s.tcpNoDelay = true // comandi di pochi byte: subito
            s.connect(InetSocketAddress(address, port), CONNECT_MS)
        } catch (e: IOException) {
            close()
            throw e
        }
        Diag.log("OBD: Wi-Fi collegato")
    }

    private fun live(): Socket = socket ?: throw IOException("non collegato")

    override val input: InputStream = object : InputStream() {
        private var peeked = -1
        private var probedAt = 0L

        override fun available(): Int {
            val s = live()
            val n = s.getInputStream().available()
            if (peeked >= 0) return n + 1
            if (n > 0) return n
            val now = SystemClock.elapsedRealtime()
            if (now - probedAt < PROBE_MS) return 0
            probedAt = now
            s.soTimeout = 1
            val b = try { s.getInputStream().read() } catch (e: SocketTimeoutException) { return 0 }
            if (b < 0) throw IOException("l'adattatore ha chiuso il collegamento")
            peeked = b
            return 1
        }

        override fun read(): Int {
            val b = ByteArray(1)
            return if (read(b, 0, 1) == 1) b[0].toInt() and 0xFF else -1
        }

        /** Solo quello che c'e' gia', come il Bluetooth LE: 0 se non c'e' niente. */
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (peeked >= 0) {
                b[off] = peeked.toByte()
                peeked = -1
                return 1
            }
            val s = live().getInputStream()
            val n = s.available()
            return if (n <= 0) 0 else s.read(b, off, minOf(len, n))
        }
    }

    override val output: OutputStream get() = live().getOutputStream()

    override fun close() {
        closed = true
        runCatching { socket?.close() }
    }

    companion object {
        private const val CONNECT_MS = 6000
        private const val PROBE_MS = 100L
    }
}
