package dev.openboxauto.radio

import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.openboxauto.BuildConfig
import dev.openboxauto.Diag
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * L'elenco delle radio: Radio Browser (radio-browser.info), aperto e gratuito, tenuto da volontari su piu' server.
 * Quello intero del paese si scarica aprendo la pagina Radio e si cerca li' dentro, sul telefono: il testo cercato parte
 * solo se li' non c'e' niente. Che cosa si ascolta non si comunica, tranne quando una radio non risponde piu' e se ne chiede
 * l'indirizzo nuovo ([byId]).
 */
object RadioDirectory {
    private const val DAY_MS = 24 * 3_600_000L
    /** L'elenco cambia piano e quello italiano intero pesa 2 MB: vale una settimana, e senza rete anche di piu'. */
    private const val FRESH_MS = 7 * DAY_MS
    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newSingleThreadExecutor()
    /** Server che ha risposto; all'inizio quelli noti, poi l'elenco che danno loro. */
    private var hosts = listOf("de1.api.radio-browser.info", "fi1.api.radio-browser.info", "all.api.radio-browser.info")
    private var asked = false

    internal val agent = "OpenBoxAuto/${BuildConfig.VERSION_NAME}"

    /** L'ultimo elenco letto, col suo paese: chi gira fra le pagine non lo rilegge da disco. */
    @Volatile private var loaded: Pair<String, List<Station>>? = null

    /** Tutte le radio del paese, prima le piu' ascoltate; [done] sul thread principale, null se non c'e' rete ne' copia. */
    fun all(context: Context, country: String, done: (List<Station>?) -> Unit) = run(done) { load(context, country) }

    private fun load(context: Context, country: String): List<Station> {
        loaded?.let { if (it.first == country) return it.second }
        val copy = File(context.cacheDir, "radio_${country.ifEmpty { "world" }}.json")
        val old = if (copy.exists()) Station.list(copy.readText()) else emptyList()
        if (old.isNotEmpty() && System.currentTimeMillis() - copy.lastModified() in 0..FRESH_MS) return old.also { loaded = country to it }
        return try {
            RadioRules.parse(get(RadioRules.query(country))).also {
                if (it.isNotEmpty()) copy.writeText(Station.write(it))
                loaded = country to it
                Diag.log("Radio: ${it.size} stazioni (${country.ifEmpty { "mondo" }})")
            }
        } catch (e: Exception) {
            if (old.isEmpty()) throw e
            Diag.log("Radio: elenco non raggiungibile, uso la copia (${e.message})")
            old
        }
    }

    /** Le radio del paese con quelle parole nel nome o nella provincia; se non ce ne sono, si chiede al resto del mondo. */
    fun search(context: Context, country: String, text: String, done: (List<Station>?) -> Unit) = run(done) {
        val here = if (country.isEmpty()) emptyList() else RadioRules.filter(load(context, country), text)
        here.ifEmpty { RadioRules.parse(get(RadioRules.query("", text))) }
    }

    /** I dati di adesso di una radio salvata tempo fa; null se non c'e' piu'. */
    internal fun byId(id: String): Station? = RadioRules.parse(get("/json/stations/byuuid/$id")).firstOrNull()

    private fun <T : Any> run(done: (T?) -> Unit, block: () -> T) {
        work.execute {
            val r = runCatching(block).onFailure { Diag.error("elenco delle radio", it) }.getOrNull()
            main.post { done(r) }
        }
    }

    @Synchronized
    private fun get(path: String): String {
        var last: IOException? = null
        for (h in hosts) {
            try {
                val s = read("https://$h$path")
                hosts = listOf(h) + (hosts - h)
                if (!asked) { asked = true; moreHosts(h) }
                return s
            } catch (e: IOException) { last = e }
        }
        throw last ?: IOException("nessun server")
    }

    private fun moreHosts(h: String) {
        runCatching {
            val a = JSONArray(read("https://$h/json/servers"))
            // Solo nomi di quel dominio: e' una risposta di rete.
            hosts = (hosts + (0 until a.length()).map { a.getJSONObject(it).optString("name") }
                .filter { Regex("""[a-z0-9.-]+\.radio-browser\.info""").matches(it) }).distinct()
        }
    }

    private fun read(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 7000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", agent)
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }
}
