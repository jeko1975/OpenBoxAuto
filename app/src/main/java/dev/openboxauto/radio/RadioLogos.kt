package dev.openboxauto.radio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** I loghi delle radio, quelli dell'elenco o, se mancano, le icone del sito di ognuna: scaricati una volta dopo l'elenco (in Wi-Fi) o quando si vedono e tenuti nella cache dell'app. */
internal object RadioLogos {
    private const val SIDE = 192
    private const val MAX_BYTES = 1_500_000
    private const val HEAD_BYTES = 250_000
    /** Circa 10 KB l'uno. Quelli scaricati da soli non lo passano mai: se no a ogni avvio se ne buttano e se ne riscaricano. */
    private const val MAX_FILES = 16_000
    /** Di una nazione si scaricano da soli i loghi delle piu' ascoltate; gli altri quando si vedono. */
    private const val MOST = 2000
    /** Sotto questa misura sono meglio le iniziali. */
    private const val MIN_SIDE = 32
    private const val MAX_ZOOM = 3f
    /** Per quanto non si richiede un logo che non c'era. */
    private const val NONE_MS = 14 * 86_400_000L
    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newFixedThreadPool(6)
    private val locks = java.util.concurrent.ConcurrentHashMap<String, Any>()
    private val memory = LruCache<String, Bitmap>(60)
    /** In arrivo, con chi li aspetta; e quelli che non ci sono o non si leggono: non si richiedono. */
    private val waiting = HashMap<String, MutableList<() -> Unit>>()
    private val missing = HashSet<String>()

    /** Dal thread principale: il logo, o null mentre arriva (poi [ready]) o se non c'e'. */
    fun get(context: Context, s: Station, ready: () -> Unit): Bitmap? {
        memory.get(s.id)?.let { return it }
        if (s.logo.isEmpty() && s.site.isEmpty() || s.id in missing) return null
        waiting[s.id]?.let { it += ready; return null }
        waiting[s.id] = mutableListOf(ready)
        val dir = File(context.cacheDir, "radio_logos")
        work.execute {
            val bmp = runCatching { load(dir, s) }.getOrNull()
            main.post {
                if (bmp != null) memory.put(s.id, bmp) else if (RadioCheck.online()) missing += s.id
                val w = waiting.remove(s.id)
                if (bmp != null) w?.forEach { it() }
            }
        }
        return null
    }

    private val bulk = Executors.newFixedThreadPool(4) { Thread(it, "radio-loghi").apply { priority = Thread.MIN_PRIORITY } }
    /** Le nazioni gia' fatte in questa accensione. */
    private val done = HashSet<String>()

    /**
     * Scarica in sottofondo i loghi che mancano di un elenco, appena arrivato o aggiornato ([again]: anche quelli che non si
     * erano trovati). Solo in Wi-Fi: coi dati si scaricano quando si vedono. Interrotto, riprende la volta dopo.
     */
    fun all(context: Context, country: String, list: List<Station>, again: Boolean) {
        if (!RadioCheck.online(free = true)) return
        synchronized(done) { if (!done.add(country) && !again) return }
        val dir = File(context.cacheDir, "radio_logos")
        bulk.execute {
            tidy(dir)
            val have = dir.list().orEmpty().toHashSet()
            val todo = list.take(MOST).filter { s ->
                val name = clean(s.id)
                if (again && "$name.no" in have) File(dir, "$name.no").delete()
                (s.logo.isNotEmpty() || s.site.isNotEmpty()) && "$name.webp" !in have && (again || "$name.no" !in have)
            }.take(room(have.size))
            if (todo.isEmpty()) return@execute
            if (again) main.post { missing.clear() }
            val from = System.currentTimeMillis()
            val left = java.util.concurrent.atomic.AtomicInteger(todo.size)
            val found = java.util.concurrent.atomic.AtomicInteger()
            for (s in todo) bulk.execute {
                // Uscendo dal Wi-Fi ci si ferma.
                if (RadioCheck.online(free = true) && runCatching { load(dir, s) }.getOrNull() != null) found.incrementAndGet()
                if (left.decrementAndGet() == 0) dev.openboxauto.Diag.log("Radio: ${found.get()} loghi nuovi su ${todo.size} (${country.ifEmpty { "mondo" }}) in ${(System.currentTimeMillis() - from) / 1000} s")
            }
        }
    }

    /** Quanti se ne possono scaricare da soli con [have] file: ognuno puo' portarsi dietro quello del suo sito. */
    internal fun room(have: Int) = ((MAX_FILES - have) / 2).coerceAtLeast(0)

    private fun tidy(dir: File) {
        val files = dir.listFiles() ?: return
        files.filter { it.name.endsWith(".png") }.forEach { it.delete() } // quelli della 0.30.0, piu' pesanti
        if (files.size > MAX_FILES) files.sortedBy { it.lastModified() }.take(MAX_FILES / 4).forEach { it.delete() }
    }

    private fun load(dir: File, s: Station): Bitmap? {
        val f = File(dir, clean(s.id) + ".webp")
        read(f)?.let { return it }
        val none = File(dir, clean(s.id) + ".no")
        if (System.currentTimeMillis() - none.lastModified() in 0..NONE_MS) return null
        val out = (if (s.logo.isEmpty()) null else fetch(s.logo)) ?: fromSite(dir, s.site)
        dir.mkdirs()
        if (out == null) { if (RadioCheck.online()) none.writeText(""); return null }
        save(f, out)
        return out
    }

    /** Il logo che il sito della radio mostra nel browser; uno solo per sito, anche per tutte le radio di un gruppo. */
    private fun fromSite(dir: File, site: String): Bitmap? {
        // Di una pagina su Facebook verrebbe il logo di Facebook.
        if (site.isEmpty() || Categorizer.SHARED.any { site == it || site.endsWith(".$it") }) return null
        synchronized(locks.getOrPut(site) { Any() }) {
            val f = File(dir, "sito_" + clean(site) + ".webp")
            read(f)?.let { return it }
            for (page in listOf("https://$site/", "https://www.$site/", "http://$site/")) {
                val (html, at) = runCatching { download(page, HEAD_BYTES, true) }.getOrNull() ?: continue
                for (u in RadioRules.icons(String(html, Charsets.UTF_8), at)) fetch(u)?.let { dir.mkdirs(); save(f, it); return it }
                return null
            }
        }
        return null
    }

    // Gli id e i siti vengono dalla rete: nel nome del file solo lettere, cifre, punti e trattini.
    private fun clean(s: String) = s.filter { it.isLetterOrDigit() || it == '-' || it == '.' }.take(80)

    private fun read(f: File): Bitmap? = if (f.exists()) BitmapFactory.decodeFile(f.path) else null

    private fun save(f: File, b: Bitmap) { f.outputStream().use { b.compress(@Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP, 88, it) } }

    /** L'immagine a quell'indirizzo, in un quadrato; null se non c'e', non si legge o e' troppo piccola. */
    private fun fetch(url: String): Bitmap? = runCatching {
        val bytes = download(url, MAX_BYTES, false)?.first ?: return null
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        if (maxOf(size.outWidth, size.outHeight) < MIN_SIDE) return null
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
            inSampleSize = Integer.highestOneBit((maxOf(size.outWidth, size.outHeight) / SIDE).coerceAtLeast(1))
        }) ?: return null
        // Quadrato su fondo bianco: molti loghi sono scritte scure su fondo trasparente. Quelli piccoli restano piu' piccoli: a tutta misura sgranano.
        val out = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val k = (SIDE.toFloat() / maxOf(raw.width, raw.height)).coerceAtMost(MAX_ZOOM)
        val w = raw.width * k
        val h = raw.height * k
        Canvas(out).apply {
            drawColor(Color.WHITE)
            drawBitmap(raw, null, RectF((SIDE - w) / 2, (SIDE - h) / 2, (SIDE + w) / 2, (SIDE + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        out
    }.getOrNull()

    /** I dati e l'indirizzo dove sono finiti; se superano [most], null o ([cut]) i primi. I passaggi da http a https li segue qui: Android non lo fa. */
    private fun download(url: String, most: Int, cut: Boolean): Pair<ByteArray, String>? {
        var at = url
        repeat(5) {
            val c = URL(at).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 5000
                c.readTimeout = 5000
                c.instanceFollowRedirects = false
                RadioData.ask(c)
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) ${RadioDirectory.agent}")
                val code = c.responseCode
                if (code in 300..399) {
                    at = URL(URL(at), c.getHeaderField("Location") ?: return null).toString().takeIf(RadioRules::playable) ?: return null
                    return@repeat
                }
                if (code != 200) return null
                val out = ByteArrayOutputStream()
                val b = ByteArray(8192)
                RadioData.body(c).use { i ->
                    while (true) {
                        val n = i.read(b)
                        if (n < 0) break
                        out.write(b, 0, n)
                        if (out.size() > most) { if (cut) break else return null }
                    }
                }
                return out.toByteArray() to at
            } finally { c.disconnect() }
        }
        return null
    }
}
