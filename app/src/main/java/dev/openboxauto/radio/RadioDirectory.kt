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
    private val work = Executors.newFixedThreadPool(3)
    /** Server che ha risposto; all'inizio quelli noti, poi l'elenco che danno loro. */
    private var hosts = listOf("de1.api.radio-browser.info", "fi1.api.radio-browser.info", "all.api.radio-browser.info")
    private var asked = false

    internal val agent = "OpenBoxAuto/${BuildConfig.VERSION_NAME}"

    /** Gli elenchi letti e fino a quando valgono: chi gira fra le pagine e le nazioni non li rilegge da disco. */
    private class Loaded(val list: StationList, val until: Long)
    private val loaded = java.util.concurrent.ConcurrentHashMap<String, Loaded>()
    /** Uno per nazione: chi arriva mentre si scarica aspetta quello, non ne chiede un altro. */
    private val locks = java.util.concurrent.ConcurrentHashMap<String, Any>()

    /** "2": con le etichette, che prima non si salvavano. Uno per paese: tornando su uno gia' scaricato c'e' subito. */
    private fun file(context: Context, country: String) = File(context.cacheDir, "radio2_${country.ifEmpty { "world" }}.json")

    /** Quando e' stato scaricato l'elenco di quel paese; null se non c'e'. */
    fun date(context: Context, country: String): Long? = file(context, country).lastModified().takeIf { it > 0 }

    /** Tutte le radio del paese, gia' divise; [done] sul thread principale, null se non c'e' rete ne' copia. */
    fun lists(context: Context, country: String, done: (StationList?) -> Unit) = run(done) { load(context, country) }

    /** Lo scarica di nuovo adesso; null se non ci riesce, e resta quello di prima. */
    fun update(context: Context, country: String, done: (StationList?) -> Unit) = run(done) { fresh(context, country) }

    /** Gli elenchi di [countries], uno dopo l'altro, scaricati di nuovo se [update]; mancano quelli non raggiungibili. */
    fun many(context: Context, countries: List<String>, update: Boolean, done: (Map<String, StationList>) -> Unit) = run({ done(it.orEmpty()) }) {
        countries.mapNotNull { c -> runCatching { c to if (update) fresh(context, c) else load(context, c) }
            .onFailure { Diag.error("elenco delle radio", it) }.getOrNull() }.toMap()
    }

    /** Chiesto da chi usa l'app: si riprova anche con i loghi che non c'erano. */
    private fun fresh(context: Context, country: String): StationList = synchronized(lock(country)) { download(context, country) }.also { RadioLogos.all(context, country, it.all, true) }

    private fun lock(country: String) = locks.getOrPut(country) { Any() }

    private fun load(context: Context, country: String): StationList =
        synchronized(lock(country)) { read(context, country) }.also { RadioLogos.all(context, country, it.all, false) }

    private fun read(context: Context, country: String): StationList {
        val now = System.currentTimeMillis()
        loaded[country]?.let { if (now < it.until) return it.list }
        val copy = file(context, country)
        val old = if (copy.exists()) Station.list(copy.readText()) else emptyList()
        val age = now - copy.lastModified()
        if (old.isNotEmpty() && age in 0..FRESH_MS) return keep(country, old, now + FRESH_MS - age)
        return try { download(context, country) } catch (e: Exception) {
            if (old.isEmpty()) throw e
            Diag.log("Radio: elenco non raggiungibile, uso la copia (${e.message})")
            keep(country, old, now + 3_600_000L) // fra un'ora si riprova
        }
    }

    /** Sta scaricando: la pagina lo mostra accanto al paese (sull'auto gli avvisi a comparsa non si vedono). */
    val downloading get() = busy.get() > 0
    private val busy = java.util.concurrent.atomic.AtomicInteger()

    private fun download(context: Context, country: String): StationList {
        busy.incrementAndGet()
        main.post { Radio.changed() }
        try { return fetch(context, country) } finally { busy.decrementAndGet(); main.post { Radio.changed() } }
    }

    private fun fetch(context: Context, country: String): StationList {
        val t0 = System.currentTimeMillis()
        val found = LinkedHashMap<String, Station>()
        val ids = HashSet<String>()
        val every = ArrayList<Station>()
        var offset = 0
        do {
            val n = RadioRules.parse(get(RadioRules.query(country, offset = offset)), found, ids, every)
            offset += n
        } while (country.isNotEmpty() && n == RadioRules.PAGE && offset < RadioRules.MOST)
        val l = found.values.toList()
        if (l.isEmpty()) throw IOException("elenco vuoto ($country)")
        file(context, country).writeText(Station.write(l))
        RadioHealth.prune(country, ids)
        RadioLight.save(context, country, every)
        File(context.cacheDir, "radio_${country.ifEmpty { "world" }}.json").delete() // quello della 0.30.0
        Diag.log("Radio: ${l.size} stazioni (${country.ifEmpty { "mondo" }}) in ${System.currentTimeMillis() - t0} ms")
        return keep(country, l, System.currentTimeMillis() + FRESH_MS)
    }

    private fun keep(country: String, list: List<Station>, until: Long) = StationList(RadioExtra.with(country, list)).also {
        if (loaded.size > 5) loaded.clear() // girando fra tante nazioni la memoria non cresce
        loaded[country] = Loaded(it, until)
    }

    /** Le radio delle nazioni [countries] con quelle parole nel nome, nella provincia o nel genere; se non ce ne sono, si chiede al resto del mondo. */
    fun search(context: Context, countries: List<String>, text: String, done: (List<Station>?) -> Unit) = run(done) {
        val here = RadioRules.filter(RadioAdd.all(context) + countries.filter { it.isNotEmpty() }.flatMap { load(context, it).all }, text)
        here.ifEmpty { RadioRules.filter(RadioExtra.ALL, text) + RadioRules.parse(get(RadioRules.query("", text))) }
    }

    /**
     * [choose] su tutte le radio di [countries], fuori dal thread principale; riceve null se non c'e' nessun elenco. Senza
     * [download] si guardano solo gli elenchi gia' scaricati e ancora buoni. Il testo cercato non esce mai dal telefono.
     */
    internal fun <T : Any> among(context: Context, countries: List<String>, download: Boolean, choose: (List<Station>?) -> T, done: (T?) -> Unit) = run(done) {
        val age = { c: String -> System.currentTimeMillis() - file(context, c).lastModified() }
        val lists = countries.filter { download || age(it) in 0..FRESH_MS }.mapNotNull { c ->
            runCatching { synchronized(lock(c)) { read(context, c) } }.onFailure { Diag.error("elenco delle radio", it) }.getOrNull()
        }
        choose(if (lists.isEmpty()) null else lists.flatMap { it.all })
    }

    /** Gli elenchi gia' scaricati delle nazioni scelte, uno dopo l'altro. Legge da disco: non sul thread principale. */
    internal fun have(context: Context): List<Station> = RadioPrefs.countries(context).filter { file(context, it).exists() }
        .flatMap { c -> loaded[c]?.list?.all ?: RadioExtra.with(c, Station.list(file(context, c).readText())) }

    /** I canali della stessa emittente di [s] ([RadioFamily]), dagli elenchi gia' scaricati: alla rete non si chiede niente. */
    fun family(context: Context, s: Station, done: (List<Station>) -> Unit) = run({ done(it.orEmpty()) }) {
        val c = listOf(s.country, "").firstOrNull { file(context, it).exists() }
        val all = if (c == null) emptyList() else loaded[c]?.list?.all ?: RadioExtra.with(c, Station.list(file(context, c).readText()))
        RadioFamily.of(s, (all + RadioAdd.all(context)).filter { it.country == s.country })
    }

    /** I dati di adesso di una radio salvata tempo fa; null se non c'e' piu'. */
    internal fun byId(id: String): Station? = when {
        id.startsWith(AddRules.MINE) -> throw IOException("aggiunta a mano")
        id.startsWith(RadioExtra.MARK) -> RadioExtra.byId(id) // l'indirizzo di questa versione dell'app
        else -> RadioRules.parse(get("/json/stations/byuuid/$id")).firstOrNull()
    }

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
            RadioData.ask(c)
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            return RadioData.body(c).bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }
}
