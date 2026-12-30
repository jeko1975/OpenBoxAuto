package dev.openboxauto.radio

import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.openboxauto.Diag
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.concurrent.thread

/** Che cosa risponde a un indirizzo scritto a mano. Senza Android (test: RadioAddTest). */
internal object AddRules {
    /** Comincia cosi' l'id delle stazioni aggiunte a mano: Radio Browser non le conosce. */
    const val MINE = "mia-"

    sealed interface Found
    object Sound : Found
    object Hls : Found
    /** Un file .m3u o .pls: la radio sta a questo indirizzo. */
    data class Moved(val url: String) : Found

    private val LINK = Regex("""https?://[^\s"'<>]+""")

    /** Gli indirizzi da provare: senza http davanti, prima quello sicuro. */
    fun addresses(text: String): List<String> = text.trim().let { t -> if ("://" in t) listOf(t) else listOf("https://$t", "http://$t") }
        .filter { u -> RadioRules.playable(u) && runCatching { URL(u).host.isNotEmpty() }.getOrDefault(false) }

    /** Dal tipo dichiarato e dai primi byte; null se non e' una radio. */
    fun look(type: String, begin: ByteArray): Found? {
        val kind = type.substringBefore(';').trim().lowercase()
        val text = String(begin, Charsets.ISO_8859_1).removePrefix("\u00EF\u00BB\u00BF").trimStart()
        return when {
            text.startsWith("#EXTM3U") && "#EXT-X-" in text -> Hls
            "mpegurl" in kind || "scpls" in kind || text.startsWith("#EXTM3U") || text.startsWith("[playlist]", true) -> LINK.find(text)?.let { Moved(it.value) }
            text.startsWith("<") || "html" in kind -> null
            text.startsWith("OggS") || text.startsWith("fLaC") || text.startsWith("ID3") || text.drop(4).startsWith("ftyp") -> Sound
            kind.startsWith("audio/") || kind == "application/ogg" -> Sound
            else -> Sound.takeIf { begin.size > 1 && begin[0] == 0xFF.toByte() && begin[1].toInt() and 0xE0 == 0xE0 } // MP3 e AAC senza un tipo giusto
        }
    }

    fun codec(type: String) = type.lowercase().let { if ("mpeg" in it && "url" !in it || "mp3" in it) "MP3" else if ("aac" in it) "AAC" else if ("ogg" in it) "OGG" else if ("flac" in it) "FLAC" else "" }
}

/** Le radio che mancano dall'elenco, col loro indirizzo. Stanno fra le preferite, solo sul telefono. */
object RadioAdd {
    fun mine(s: Station) = s.id.startsWith(AddRules.MINE)
    internal fun all(context: Context) = RadioPrefs.favorites(context).filter(::mine)

    /** Prova l'indirizzo e, se risponde una radio, la mette fra le preferite; lo stesso indirizzo cambia solo nome. [done] sul thread principale, null se no. */
    fun add(context: Context, address: String, name: String, country: String, done: (Station?) -> Unit) {
        thread(name = "radio-aggiungi") {
            val s = AddRules.addresses(address).firstNotNullOfOrNull { u -> runCatching { open(u, 0) }.onFailure { Diag.log("Radio: aggiunta, non risponde (${it.javaClass.simpleName})") }.getOrNull() }
            Handler(Looper.getMainLooper()).post {
                done(s?.let { f ->
                    val old = all(context).firstOrNull { it.url == f.url }
                    f.copy(id = old?.id ?: (AddRules.MINE + UUID.randomUUID()), country = country,
                        name = name.ifBlank { f.name.ifBlank { URL(f.url).host } }.trim().replace(Regex("\\s+"), " ").take(100))
                        .also { if (old == null) RadioPrefs.toggleFavorite(context, it) else RadioPrefs.refresh(context, it) }
                })
            }
        }
    }

    private fun open(url: String, hops: Int): Station? {
        if (hops > 5 || !RadioRules.playable(url)) return null
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 8_000
            c.instanceFollowRedirects = false // da http a https da solo non ci va
            c.setRequestProperty("User-Agent", RadioDirectory.agent)
            if (c.responseCode in 300..399) return c.getHeaderField("Location")?.let { open(URL(URL(url), it).toString(), hops + 1) }?.let { if (it.hls) it else it.copy(url = url) }
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val begin = ByteArray(2048)
            var n = 0
            while (n < begin.size) { val r = c.inputStream.read(begin, n, begin.size - n); if (r < 0) break; n += r }
            RadioData.add(n.toLong())
            val type = c.contentType.orEmpty()
            val s = Station("", c.getHeaderField("icy-name").orEmpty(), url, codec = AddRules.codec(type),
                bitrate = c.getHeaderField("icy-br")?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0)
            return when (val f = AddRules.look(type, begin.copyOf(n))) {
                null -> null
                AddRules.Sound -> s
                AddRules.Hls -> s.copy(hls = true)
                is AddRules.Moved -> open(f.url, hops + 1)
            }
        } finally { c.disconnect() }
    }
}
