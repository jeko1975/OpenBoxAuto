package dev.openboxauto.mirror

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import dev.openboxauto.Diag
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.Executors

/** Un telefono in auto trovato sulla rete. */
data class MirrorCar(val host: String, val port: Int, val name: String?)

/**
 * Come i due telefoni si trovano: l'auto si annuncia in mDNS mentre la schermata e' aperta. Chi e' collegato all'hotspot
 * dell'altro lo trova comunque: e' il suo gateway. Se no si scrive l'indirizzo, che l'auto mostra.
 */
object MirrorNet {
    const val TYPE = "_openboxauto._tcp"
    const val PORT = 47820

    /** Indirizzi di questo telefono sulle reti locali (Wi-Fi, hotspot, USB). */
    fun addresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isPointToPoint && !it.name.startsWith("rmnet") && !it.name.startsWith("ccmni") }
            .flatMap { it.inetAddresses.toList() }
            .filter { it is Inet4Address && it.isSiteLocalAddress }
            .mapNotNull { it.hostAddress }
    }.getOrDefault(emptyList())

    internal fun multicast(context: Context) = runCatching {
        context.applicationContext.getSystemService(WifiManager::class.java)
            ?.createMulticastLock("openboxauto-mirror")?.apply { setReferenceCounted(false); acquire() }
    }.getOrNull()

    /** Senza, il Wi-Fi dorme fra un pacchetto e l'altro e l'immagine arriva a scatti. */
    @Suppress("DEPRECATION")
    private fun awake(context: Context) = listOf(WifiManager.WIFI_MODE_FULL_HIGH_PERF, WifiManager.WIFI_MODE_FULL_LOW_LATENCY).mapNotNull { mode ->
        runCatching {
            context.applicationContext.getSystemService(WifiManager::class.java)
                ?.createWifiLock(mode, "openboxauto-mirror")?.apply { setReferenceCounted(false); acquire() }
        }.getOrNull()
    }

    /** Annuncia l'auto finche' non si chiude. [txt]: chiave, valore, chiave, valore... */
    class Announce(context: Context, name: String, port: Int, type: String = TYPE, txt: List<String> = emptyList(),
        private val log: (String) -> Unit = { Diag.log("Altro schermo: $it") }) {
        private val nsd = context.getSystemService(NsdManager::class.java)
        private val lock = multicast(context)
        private val awake = awake(context)
        private val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) = log("annuncio non riuscito ($error)")
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
        }

        init {
            runCatching {
                nsd?.registerService(NsdServiceInfo().apply { 
                    serviceName = name
                    serviceType = type
                    setPort(port)
                    txt.chunked(2).forEach { (k, v) -> setAttribute(k, v) }
                },
                    NsdManager.PROTOCOL_DNS_SD, listener)
            }.onFailure { log("annuncio non riuscito (${it.javaClass.simpleName})") }
        }

        fun close() {
            runCatching { nsd?.unregisterService(listener) }
            awake.forEach { runCatching { it.release() } }
            runCatching { lock?.release() }
        }
    }

    /** Cerca le auto; [onFound] sul thread principale con l'elenco aggiornato. */
    class Finder(private val context: Context, private val onFound: (List<MirrorCar>) -> Unit) {
        private val main = Handler(Looper.getMainLooper())
        private val worker = Executors.newSingleThreadExecutor()
        private val nsd = context.getSystemService(NsdManager::class.java)
        private val lock = multicast(context)
        private val found = LinkedHashMap<String, MirrorCar>()
        @Volatile private var closed = false

        private val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, error: Int) = Diag.log("Altro schermo: ricerca non partita ($error)")
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onServiceFound(info: NsdServiceInfo) = later { resolve(info) }
            override fun onServiceLost(info: NsdServiceInfo) {
                main.post {
                    if (found.values.removeAll { it.name == info.serviceName } && !closed) onFound(found.values.toList())
                }
            }
        }

        init {
            runCatching { nsd?.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
                .onFailure { Diag.log("Altro schermo: ricerca non partita (${it.javaClass.simpleName})") }
            probe()
        }

        private fun later(work: () -> Unit) {
            if (!closed) runCatching { worker.execute(work) }
        }

        private fun add(car: MirrorCar) {
            main.post {
                if (closed) return@post
                val old = found[car.host]
                if (old == car || old?.name != null && car.name == null) return@post
                found[car.host] = car
                onFound(found.values.toList())
            }
        }

        /** Una risoluzione per volta: fino ad Android 13 NsdManager non ne accetta due insieme. */
        @Suppress("DEPRECATION")
        private fun resolve(info: NsdServiceInfo) {
            val done = java.util.concurrent.CountDownLatch(1)
            runCatching {
                nsd?.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(i: NsdServiceInfo, error: Int) = done.countDown()
                    override fun onServiceResolved(i: NsdServiceInfo) {
                        val host = i.host
                        if (host is Inet4Address && MirrorSize.local(host)) add(MirrorCar(host.hostAddress!!, i.port, i.serviceName))
                        done.countDown()
                    }
                })
                done.await(5, java.util.concurrent.TimeUnit.SECONDS)
            }
        }

        /** Il telefono che fa da hotspot: ogni 3 secondi, finche' risponde. */
        private fun probe() {
            if (closed) return
            later {
                val g = gateway(context)
                if (g != null && listens(context, g)) add(MirrorCar(g, PORT, null))
            }
            main.postDelayed({ probe() }, 3000)
        }

        fun close() {
            closed = true
            main.removeCallbacksAndMessages(null)
            runCatching { nsd?.stopServiceDiscovery(listener) }
            runCatching { lock?.release() }
            worker.shutdownNow()
        }
    }

    /** Il gateway del Wi-Fi: se la rete viene dall'hotspot dell'altro telefono, e' lui. */
    private fun gateway(context: Context): String? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        return wifi(cm).firstNotNullOfOrNull { n ->
            cm.getLinkProperties(n)?.routes?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway
                ?.takeIf { MirrorSize.local(it) }?.hostAddress
        }
    }

    @Suppress("DEPRECATION")
    private fun wifi(cm: ConnectivityManager): List<Network> = runCatching {
        cm.allNetworks.filter { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
    }.getOrDefault(emptyList())

    /**
     * Collegamento all'auto. Un Wi-Fi senza Internet (l'hotspot di un'auto o di un telefono senza dati) per Android non e'
     * la rete normale, e il collegamento uscirebbe dai dati mobili: se l'indirizzo e' del Wi-Fi si passa di li'.
     */
    fun open(context: Context, host: String, port: Int, timeoutMs: Int): Socket {
        val address = InetAddress.getByName(host)
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val network = cm?.let { c ->
            wifi(c).firstOrNull { n ->
                c.getLinkProperties(n)?.routes?.any { !it.isDefaultRoute && it.matches(address) } == true
            }
        }
        val s = Socket()
        try {
            network?.bindSocket(s)
            s.connect(InetSocketAddress(address, port), timeoutMs)
        } catch (e: Exception) {
            s.close()
            throw e
        }
        return s
    }

    private fun listens(context: Context, host: String) = runCatching {
        open(context, host, PORT, 800).close()
        true
    }.getOrDefault(false)
}
