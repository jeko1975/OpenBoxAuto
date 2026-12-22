package dev.openboxauto.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import dev.openboxauto.Diag
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Porte del Debug wireless del telefono stesso, annunciate da adbd in mDNS (cambiano a ogni
 * accensione del Debug wireless):
 * - [PAIRING]: solo mentre e' aperta la finestra «Associa dispositivo con codice»;
 * - [CONNECT]: finche' il Debug wireless e' acceso.
 * Sulla stessa rete altri telefoni annunciano gli stessi servizi: teniamo solo quello con uno
 * degli indirizzi di questo telefono. Bloccante: mai dal thread principale.
 *
 * Durante la ricerca teniamo il MulticastLock del Wi-Fi: a schermo spento Android scarta i
 * pacchetti multicast (mDNS compreso) e la ricerca dal lavoro dopo l'accensione non trovava nulla.
 */
object AdbMdns {
    const val PAIRING = "_adb-tls-pairing._tcp"
    const val CONNECT = "_adb-tls-connect._tcp"

    /**
     * Porta annunciata da questo telefono. Ogni porta trovata si prova con una connessione TCP:
     * a schermo spento mDNS rispondeva con la porta della volta prima, rimasta in cache (provato
     * il 22/12), e adbd rifiutava. Se non risponde si ricomincia la ricerca fino a [timeoutMs].
     */
    fun findPort(context: Context, type: String, timeoutMs: Long): Int? {
        val nsd = context.getSystemService(NsdManager::class.java) ?: return null
        val lock = runCatching {
            context.applicationContext.getSystemService(WifiManager::class.java)
                ?.createMulticastLock("openboxauto-mdns")?.apply { setReferenceCounted(false); acquire() }
        }.getOrNull()
        val deadline = System.currentTimeMillis() + timeoutMs
        val stale = HashSet<Int>()
        try {
            while (System.currentTimeMillis() < deadline) {
                val port = discoverOnce(nsd, type, deadline, stale) ?: return null
                // Solo per CONNECT: il server di accoppiamento si aspetta un tentativo solo.
                if (type != CONNECT || listening(port)) {
                    Diag.log("mDNS $type: porta $port")
                    return port
                }
                Diag.log("mDNS $type: la porta $port non risponde (annuncio vecchio), cerco ancora")
                stale += port
                Thread.sleep(1_500)
            }
            return null
        } finally {
            runCatching { lock?.release() }
        }
    }

    /** Un giro di ricerca: la prima porta di questo telefono che non e' fra quelle [stale]. */
    private fun discoverOnce(nsd: NsdManager, type: String, deadline: Long, stale: Set<Int>): Int? {
        val found = LinkedBlockingQueue<NsdServiceInfo>()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) =
                Diag.log("mDNS $type: ricerca non partita ($errorCode)")
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onServiceFound(info: NsdServiceInfo) { found.offer(info) }
            override fun onServiceLost(info: NsdServiceInfo) {}
        }
        nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
        val own = ownAddresses()
        try {
            while (true) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) return null
                val info = found.poll(left, TimeUnit.MILLISECONDS) ?: return null
                val resolved = resolve(nsd, info, minOf(left, 5_000L)) ?: continue
                val host = resolved.host
                if (host == null || (own.isNotEmpty() && host !in own)) {
                    Diag.log("mDNS $type: ${resolved.serviceName} su ${host?.hostAddress} non e' questo telefono")
                    continue
                }
                if (resolved.port in stale) continue
                return resolved.port
            }
        } finally {
            runCatching { nsd.stopServiceDiscovery(listener) }
        }
    }

    /** adbd ascolta su questa porta? (connessione locale, chiusa subito) */
    private fun listening(port: Int): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 1_000) }
        true
    }.getOrDefault(false)

    /** Una risoluzione per volta (fino ad Android 13 NsdManager non ne accetta due insieme). */
    @Suppress("DEPRECATION")
    private fun resolve(nsd: NsdManager, info: NsdServiceInfo, timeoutMs: Long): NsdServiceInfo? {
        val latch = CountDownLatch(1)
        var result: NsdServiceInfo? = null
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = latch.countDown()
            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                result = serviceInfo
                latch.countDown()
            }
        })
        latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        return result
    }

    private fun ownAddresses(): Set<InetAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .toSet()
    }.getOrDefault(emptySet())
}
