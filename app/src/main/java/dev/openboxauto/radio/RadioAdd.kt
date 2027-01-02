package dev.openboxauto.radio

import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.openboxauto.Diag
import dev.openboxauto.OpenBoxApp
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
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
    const val PAGE_BYTES = 900_000
    private const val TRIES = 8
    private val QUOTED = Regex("""["'`](https?://[^"'`\s<>{}]+|//[^"'`\s<>{}]+|/[^"'`\s<>{}]+)["'`]""")
    private val SOUND_TAG = Regex("""<(?:audio|source)\b[^>]*?\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val FILE = Regex("""\.(?:mp3|aac|m3u8?|pls|ogg|opus|flac)(?:[?;#]|$)""", RegexOption.IGNORE_CASE)
    private val PLACE = Regex("""(?:stream|/live|/listen|icecast|shoutcast|/;|:\d{4,5}/)""", RegexOption.IGNORE_CASE)
    private val NO = Regex("""\.(?:js|css|png|jpe?g|gif|svg|webp|ico|woff2?|html?|php|json|xml|mp4)(?:[?#]|$)""", RegexOption.IGNORE_CASE)
    // Dove un sito tiene il lettore: una cornice, una pagina «ascolta», uno script.
    private val FRAME = Regex("""<iframe\b[^>]*?\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val HREF = Regex("""<a\b[^>]*?\bhref\s*=\s*["']([^"'#]+)["']""", RegexOption.IGNORE_CASE)
    private val SCRIPT = Regex("""<script\b[^>]*?\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val LISTEN = Regex("""(?:player|streaming|livestream|ascolta\w*|on-?air|web-?radio|listen|diretta|[eé]couter|directo|h[oö]ren)[^/]*/?(?:index\.html)?$""", RegexOption.IGNORE_CASE)
    private val PLAYER = Regex("""player|radio|stream|config|main|bundle|chunks?/""", RegexOption.IGNORE_CASE)
    private val OTHERS = Regex("""google|youtube|facebook|instagram|twitter|apple\.com|cookie|iubenda|jquery|bootstrap|doubleclick|wp-includes|recaptcha""", RegexOption.IGNORE_CASE)
    private val FACTORY = Regex("""/.*|(?:no|stream|station) ?name|unspecified.*""", RegexOption.IGNORE_CASE)

    private fun plain(html: String) = html.replace("\\/", "/").replace("&amp;", "&").replace("\\u0026", "&").replace("\\u002F", "/")
    private fun Regex.all(t: String) = findAll(t).map { it.groupValues[1] }.toList()
    private fun host(url: String) = runCatching { URL(url).host.orEmpty().lowercase() }.getOrDefault("").removePrefix("www.")

    /** Indirizzi interi, senza doppioni ne' i siti che non c'entrano. */
    private fun whole(page: String, some: List<String>) = some.mapNotNull { h -> runCatching { URL(URL(page), h.trim()).toString() }.getOrNull() }
        .filter { RadioRules.playable(it) && it != page && !OTHERS.containsMatchIn(it) }.distinct()

    /** Gli indirizzi scritti nella pagina [page] di una radio che possono essere il suo flusso, i piu' probabili prima. */
    fun streams(html: String, page: String, name: String = brand(page)): List<String> {
        val t = plain(html)
        val all = QUOTED.all(t).filter { !NO.containsMatchIn(it) }
        val some = whole(page, SOUND_TAG.all(t) + all.filter(FILE::containsMatchIn) + all.filter { it.startsWith("http") && PLACE.containsMatchIn(it) })
        // Un sito con piu' canali li nomina tutti: prima quello che si chiama come la pagina.
        return some.sortedBy { u -> name.isNotEmpty() && name !in runCatching { URL(u).path.lowercase() }.getOrDefault("") }.take(TRIES)
    }

    /** Come si chiama la radio, dall'indirizzo: l'ultima parte della pagina o il dominio, senza «radio». */
    fun brand(url: String): String {
        val last = part(url)
        val name = (if (last != null && !LISTEN.containsMatchIn(last)) last.replace(Regex("""\.\w+$"""), "") else host(url).substringBefore('.')).lowercase()
        return name.replaceFirst("radio", "").replace(Regex("[^a-z0-9]"), "").ifEmpty { name }
    }

    private fun part(url: String) = runCatching { URL(url).path }.getOrDefault("").split('/').lastOrNull { it.length > 2 }

    /** (pagine, script) dove puo' stare il lettore. */
    fun places(html: String, page: String): Pair<List<String>, List<String>> {
        val t = plain(html)
        val here = host(page).split('.').takeLast(2).joinToString(".")
        val scripts = whole(page, SCRIPT.all(t)).filter { host(it).endsWith(here) || PLAYER.containsMatchIn(it) }
        return whole(page, FRAME.all(t) + HREF.all(t).filter(LISTEN::containsMatchIn)).take(4) to scripts.sortedBy { !PLAYER.containsMatchIn(it) }.take(10)
    }

    /**
     * Le radio di [all] che hanno il sito di [address], prima quella che si chiama come lui. [sure]: se l'indirizzo e' di una
     * pagina interna, solo quelle che si chiamano come la pagina.
     */
    fun listed(address: String, all: List<Station>, sure: Boolean): List<Station> {
        val where = RadioFamily.home(host(address))
        val some = if (where.isEmpty()) emptyList() else all.filter { RadioFamily.home(it.site) == where }
        if (some.isEmpty() || some.size > RadioFamily.MOST) return emptyList()
        val last = part(address)
        val names = some.map { RadioRules.plain(it.name).replaceFirst("radio", "") to it }
        val called = (if (last != null) listOf(last.replace(Regex("""\.\w+$"""), "")) else listOf(host(address).substringBefore('.'), where.substringBefore('.')))
            .map { RadioRules.plain(it).replaceFirst("radio", "") }
            .flatMap { n -> names.filter { it.first == n } + names.filter { n.length > 1 && n in it.first && it.first != n } }.map { it.second }.distinctBy { it.id }
        return if (last != null && sure) called else called + (some - called.toSet())
    }

    /** Il nome detto dalla radio, se non e' quello di fabbrica o del punto del server; se no il titolo della pagina. */
    fun named(said: String, title: String) = said.takeIf { it.isNotBlank() && !FACTORY.matches(it) } ?: title.ifBlank { said }

    /** L'indirizzo dentro un testo condiviso ("Radio X https://…"), e il resto come nome. */
    fun shared(text: String): Pair<String, String>? = LINK.find(text)?.value?.let { u -> u to text.replace(u, "").trim().trim('-', '\u2013', ':').trim().lines().first().take(100) }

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
    private val app get() = OpenBoxApp.instance

    fun mine(s: Station) = s.id.startsWith(AddRules.MINE)
    internal fun all(context: Context) = RadioPrefs.favorites(context).filter(::mine)

    /** Prova l'indirizzo e, se risponde una radio, la mette fra le preferite; lo stesso indirizzo cambia solo nome. [done] sul thread principale, null se no. */
    fun add(context: Context, address: String, name: String, country: String, done: (Station?) -> Unit) {
        thread(name = "radio-aggiungi") {
            val s = AddRules.addresses(address).firstNotNullOfOrNull { u -> runCatching { open(u, 0) }.onFailure { Diag.log("Radio: aggiunta, non risponde (${it.javaClass.simpleName})") }.getOrNull() }
            Handler(Looper.getMainLooper()).post {
                done(s?.let { f ->
                    // C'e' gia' nell'elenco: e' quella, col suo nome o con quello scelto.
                    if (f.id.isNotEmpty()) return@let f.copy(name = name.trim().replace(Regex("\\s+"), " ").take(100).ifEmpty { f.name })
                        .also { if (RadioPrefs.isFavorite(context, it)) RadioPrefs.refresh(context, it) else RadioPrefs.toggleFavorite(context, it) }
                    val old = all(context).firstOrNull { it.url == f.url }
                    f.copy(id = old?.id ?: (AddRules.MINE + UUID.randomUUID()), country = country,
                        name = name.ifBlank { f.name.ifBlank { URL(f.url).host } }.trim().replace(Regex("\\s+"), " ").take(100))
                        .also { if (old == null) RadioPrefs.toggleFavorite(context, it) else RadioPrefs.refresh(context, it) }
                })
            }
        }
    }

    /** Il resto di una pagina gia' cominciata. */
    private fun rest(c: HttpURLConnection, begin: ByteArray = ByteArray(0)): String {
        val out = java.io.ByteArrayOutputStream().apply { write(begin) }
        val b = ByteArray(8192)
        while (out.size() < AddRules.PAGE_BYTES) { val r = c.inputStream.read(b); if (r < 0) break; out.write(b, 0, r) }
        RadioData.add((out.size() - begin.size).toLong())
        return out.toString("UTF-8")
    }

    /** Una pagina o uno script del sito: (testo, indirizzo); null se non risponde o se e' altro. */
    private fun read(url: String, vararg kinds: String): Pair<String, String>? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 7_000
            c.readTimeout = 7_000
            c.setRequestProperty("User-Agent", RadioDirectory.agent)
            if (c.responseCode != 200 || kinds.none { it in c.contentType.orEmpty().lowercase() }) null else rest(c) to c.url.toString()
        } finally { c.disconnect() }
    }.getOrNull()

    /** Il sito di una radio: prima si guarda se e' nell'elenco gia' scaricato, poi i flussi che nomina la pagina, poi il suo lettore. */
    private fun page(typed: String, html: String, url: String): Station? {
        val title = Regex("<title[^>]*>([^<]*)", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.trim().orEmpty().replace("&amp;", "&")
        val name = AddRules.brand(typed)
        val have = RadioDirectory.have(app).filter { !RadioHealth.muted(it) }
        val pool = Executors.newFixedThreadPool(8)
        try {
            val tried = HashSet<String>()
            // Si provano tutti insieme, vale il primo nell'ordine.
            fun first(some: List<String>): Station? = some.filter(tried::add).take(10).map { u -> pool.submit(Callable { runCatching { open(u, 1, true) }.getOrNull() }) }.firstNotNullOfOrNull { it.get() }
            fun known(sure: Boolean): Station? {
                val some = (AddRules.listed(typed, have, sure) + AddRules.listed(url, have, sure)).distinctBy { it.url }.filter { tried.add(it.url) }.take(4)
                return some.map { s -> s to pool.submit(Callable { runCatching { open(s.url, 1, true) }.getOrNull() }) }.firstOrNull { it.second.get() != null }?.first
            }
            fun <T> every(some: List<String>, get: (String) -> T?) = some.map { u -> pool.submit(Callable { get(u) }) }.mapNotNull { it.get() }
            known(true)?.let { return it }
            val found = first(AddRules.streams(html, url, name)) ?: run {
                val (pages, scripts) = AddRules.places(html, url)
                val read = every(pages) { read(it, "html") }
                first(read.flatMap { (t, u) -> AddRules.streams(t, u, name) }) ?: run {
                    // In uno script gli indirizzi partono dalla pagina che lo usa.
                    val code = every((scripts + read.flatMap { (t, u) -> AddRules.places(t, u).second }).distinct().take(14)) { read(it, "javascript", "ecmascript", "text/plain", "json") }
                    first(code.flatMap { (t, _) -> AddRules.streams(t, url, name) })
                }
            } ?: return known(false)
            return found.copy(name = AddRules.named(found.name, title), site = RadioRules.site(url))
        } finally { pool.shutdownNow() }
    }

    /** [inPage]: nominato da una pagina, quindi vale solo una diretta e non un file che finisce (i podcast di un sito). */
    private fun open(url: String, hops: Int, inPage: Boolean = false, typed: String = url): Station? {
        if (hops > 5 || !RadioRules.playable(url)) return null
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 8_000
            c.instanceFollowRedirects = false // da http a https da solo non ci va
            c.setRequestProperty("User-Agent", RadioDirectory.agent)
            if (c.responseCode in 300..399) return c.getHeaderField("Location")?.let { open(URL(URL(url), it).toString(), hops + 1, inPage, typed) }?.let { if (it.hls || it.site.isNotEmpty()) it else it.copy(url = url) }
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val begin = ByteArray(2048)
            var n = 0
            while (n < begin.size) { val r = c.inputStream.read(begin, n, begin.size - n); if (r < 0) break; n += r }
            RadioData.add(n.toLong())
            val head = String(begin, 0, n, Charsets.ISO_8859_1).trimStart('\uFEFF', '\u00EF', '\u00BB', '\u00BF', ' ', '\r', '\n', '\t')
            if (!inPage && ("html" in c.contentType.orEmpty().lowercase() || head.startsWith("<!doctype", true) || head.startsWith("<html", true))) return page(typed, rest(c, begin.copyOf(n)), url)
            val type = c.contentType.orEmpty()
            val s = Station("", c.getHeaderField("icy-name").orEmpty(), url, codec = AddRules.codec(type),
                bitrate = c.getHeaderField("icy-br")?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0)
            return when (val f = AddRules.look(type, begin.copyOf(n))) {
                null -> null
                AddRules.Sound -> s.takeIf { !inPage || c.getHeaderField("Content-Length") == null || c.headerFields.keys.any { it.orEmpty().startsWith("icy-", true) } }
                AddRules.Hls -> s.copy(hls = true).takeIf { !inPage || !ends(begin.copyOf(n), url) }
                is AddRules.Moved -> open(f.url, hops + 1, true)
            }
        } finally { c.disconnect() }
    }

    /** Una HLS finita (una puntata), non una diretta. */
    private fun ends(begin: ByteArray, url: String): Boolean {
        val t = String(begin, Charsets.ISO_8859_1)
        if ("#EXT-X-ENDLIST" in t || "#EXT-X-PLAYLIST-TYPE:VOD" in t) return true
        if ("#EXT-X-STREAM-INF" !in t) return false
        val next = t.lines().firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: return false
        return read(URL(URL(url), next.trim()).toString(), "url")?.let { "#EXT-X-ENDLIST" in it.first } ?: false
    }
}
