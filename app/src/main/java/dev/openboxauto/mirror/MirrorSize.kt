package dev.openboxauto.mirror

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** Misure e regole senza Android, per i test. */
object MirrorSize {
    /** Lato lungo dell'immagine trasmessa: basta per lo schermo di un'auto e non riempie il Wi-Fi. */
    const val MAX = 1280

    /** Lo schermo rimpicciolito a [MAX] di lato lungo, con misure pari (le vuole il codificatore). */
    fun fit(width: Int, height: Int): Pair<Int, Int> {
        val k = minOf(1f, MAX.toFloat() / maxOf(width, height, 1))
        fun even(v: Int) = maxOf(2, (v * k).toInt() / 2 * 2)
        return even(width) to even(height)
    }

    /** L'immagine intera, piu' grande possibile, dentro lo spazio dato. */
    fun inside(width: Int, height: Int, maxWidth: Int, maxHeight: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return maxWidth to maxHeight
        val k = minOf(maxWidth.toFloat() / width, maxHeight.toFloat() / height)
        return (width * k).toInt() to (height * k).toInt()
    }

    /** Solo dalla stessa rete: la porta non risponde a chi arriva da Internet. */
    fun local(a: InetAddress): Boolean = when (a) {
        is Inet4Address -> a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress
        is Inet6Address -> a.isLoopbackAddress || a.isLinkLocalAddress || (a.address[0].toInt() and 0xfe) == 0xfc
        else -> false
    }

    /** «192.168.1.20» o «192.168.1.20:47820»; null se non e' un indirizzo IPv4 locale. */
    fun parse(text: String, defaultPort: Int): Pair<String, Int>? {
        val m = Regex("""\s*(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})(?::(\d{1,5}))?\s*""").matchEntire(text) ?: return null
        val parts = m.groupValues.subList(1, 5).map { it.toInt() }
        if (parts.any { it > 255 }) return null
        val port = m.groupValues[5].ifEmpty { null }?.toInt() ?: defaultPort
        if (port !in 1..65535) return null
        val a = InetAddress.getByAddress(ByteArray(4) { parts[it].toByte() })
        return if (local(a)) parts.joinToString(".") to port else null
    }
}
