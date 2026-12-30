package dev.openboxauto.radio

import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.openboxauto.Diag
import dev.openboxauto.LauncherPrefs
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** Quale versione leggera, e quando cambiare. Senza Android (test: RadioNetTest). */
internal object LightRules {
    /** Nel nome: cio' che dice la qualita' e non la radio. Un numero da solo no: e' una frequenza o un decennio. */
    private val QUALITY = Regex("""(?i)(?<![\p{L}\d])(\d{2,3}\s*(kbit/s|kbits?|kbps|kbs|kb/s|kb|k)|mp3|aac\+?|aacp|he-?aac|ogg|vorbis|opus|flac|hls|m3u8|hq|lq|hd|hi-?fi|(high|low|alta|bassa)\s+(quality|qualit[aà]|bitrate)|stereo)(?![\p{L}\d])\+?""")

    /**
     * La stessa radio: stesso nome senza la qualita', stesso sito, stesso paese. null se non si puo' dire: senza sito, o
     * col sito di chi ospita tutti.
     */
    fun key(s: Station): String? {
        val name = RadioRules.same(QUALITY.replace(s.name, " ").trim())
        if (name.length < 2 || s.site.isEmpty() || Categorizer.SHARED.any { s.site == it || s.site.endsWith(".$it") }) return null
        return "$name/${s.site}/${s.country}"
    }

    /** Le radio con piu' versioni, solo quelle: di solito poche decine per paese. */
    fun index(all: List<Station>): Map<String, List<Station>> = all.filter { it.bitrate > 0 }.groupBy { key(it) ?: "" }
        .filter { (k, v) -> k.isNotEmpty() && v.distinctBy { it.url }.size > 1 && v.distinctBy { it.bitrate }.size > 1 }

    /** La versione da usare con poca rete: almeno un quarto meno dati; fra quelle fino a 64 kbit/s la migliore, se no la piu' piccola. */
    fun lighter(now: Station, all: List<Station>): Station? {
        val k = key(now) ?: return null
        val ok = all.filter { it.url != now.url && key(it) == k && it.bitrate >= 16 && now.bitrate > 0 && it.bitrate * 4 <= now.bitrate * 3 }
        return ok.filter { it.bitrate <= 64 }.maxByOrNull { it.bitrate } ?: ok.minByOrNull { it.bitrate }
    }

    /** Dopo un vuoto si riparte con piu' scorta, se i vuoti si ripetono: un silenzio un po' piu' lungo invece di tanti corti. */
    fun restartMs(stalls: Int): Long = when { stalls <= 1 -> 3_000L; stalls == 2 -> 6_000L; else -> 10_000L }
}

/**
 * Decide quando la rete non regge e quando regge di nuovo, senza saltellare: due vuoti vicini, o uno lungo, e si scende; si
 * risale dopo [calm] senza vuoti, e se risalendo si inciampa subito l'attesa raddoppia. Tempi in ms, orologio di chi chiama.
 */
internal class NetJudge {
    private val stalls = ArrayDeque<Long>()
    private var smooth = 0L
    private var risen = -1L
    var calm = CALM_MS
        private set

    /** Quanti vuoti di recente. */
    fun recent(now: Long): Int { while (stalls.isNotEmpty() && now - stalls.first() > NEAR_MS) stalls.removeFirst(); return stalls.size }

    /** Un vuoto comincia adesso; true = scendere. */
    fun stall(now: Long): Boolean {
        stalls += now
        smooth = now
        val slipped = risen >= 0 && now - risen < TRIAL_MS
        if (slipped) { calm = minOf(calm * 2, MOST_MS); risen = -1 }
        return slipped || recent(now) >= 2
    }

    /** Il vuoto in corso dura da [ms]: se internet c'e' ([online]) e' la rete che non regge. */
    fun long(ms: Long, online: Boolean) = online && ms > LONG_MS

    /** Si e' scesi. */
    fun light(now: Long) { smooth = now; stalls.clear() }

    /** Suona la leggera senza vuoti da abbastanza? */
    fun steady(now: Long) = now - smooth >= calm

    /** La prova dice che la rete non basta ancora: si aspetta di piu'. */
    fun notYet(now: Long) { smooth = now; calm = minOf(calm * 2, MOST_MS) }

    /** Si e' risaliti. */
    fun best(now: Long) { risen = now; stalls.clear() }

    /** Suona la migliore, tutto bene: dopo un po' si dimentica che inciampava. */
    fun fine(now: Long) { if (risen >= 0 && now - risen >= FORGET_MS) { risen = -1; calm = CALM_MS } }

    companion object {
        const val CALM_MS = 3 * 60_000L
        const val MOST_MS = 24 * 60_000L
        private const val NEAR_MS = 3 * 60_000L
        private const val TRIAL_MS = 2 * 60_000L
        private const val LONG_MS = 12_000L
        private const val FORGET_MS = 10 * 60_000L
    }
}

/**
 * Le versioni leggere delle stazioni, prese dall'elenco quando si scarica: li' la stessa radio c'e' anche piu' volte, e la
 * pagina ne mostra una. Si cerca sul telefono, senza chiedere niente a nessuno.
 */
object RadioLight {
    private const val KEY = "radio_light"
    /** La prova prima di risalire: tanti secondi, e in quel tempo deve arrivare almeno altrettanto suono. */
    private const val PROBE_MS = 8_000L

    fun enabled(context: Context) = LauncherPrefs.prefs(context).getBoolean(KEY, false)
    fun enable(context: Context, on: Boolean) {
        LauncherPrefs.prefs(context).edit().putBoolean(KEY, on).apply()
        Diag.log("Radio: versione leggera con poca rete ${if (on) "si'" else "no"}")
    }

    private fun file(context: Context, country: String) = File(context.cacheDir, "radio_light_${country.ifEmpty { "world" }}.json")

    internal fun save(context: Context, country: String, all: List<Station>) {
        val index = LightRules.index(all)
        file(context, country).writeText(JSONObject().apply { index.forEach { (k, v) -> put(k, Station.write(v)) } }.toString())
        Diag.log("Radio: ${index.size} stazioni con piu' versioni (${country.ifEmpty { "mondo" }})")
    }

    /** Prove: una versione leggera finta della stazione finta di DebugRadioActivity. */
    fun fake(context: Context, url: String) = save(context, "ZZ", listOf(128 to "http://prova", 64 to url).map { (k, u) ->
        Station("prova$k", "Radio di prova", u, country = "ZZ", bitrate = k, site = "prova.it") })

    /** La versione leggera di [s]; [done] sul thread principale, null se non c'e'. */
    internal fun find(context: Context, s: Station, done: (Station?) -> Unit) {
        thread(name = "radio-leggera") {
            val r = runCatching {
                val k = LightRules.key(s) ?: return@runCatching null
                listOf(s.country, "").distinct().map { file(context, it) }.filter { it.exists() }
                    .firstNotNullOfOrNull { f -> JSONObject(f.readText()).optString(k).takeIf { it.isNotEmpty() }?.let { LightRules.lighter(s, Station.list(it)) } }
            }.onFailure { Diag.error("radio leggera", it) }.getOrNull()
            Handler(Looper.getMainLooper()).post { done(r) }
        }
    }

    /** La rete regge [s]? Se ne scarica un po' mentre suona l'altra. Le HLS si adattano da sole: li' si prova e basta. */
    internal fun probe(s: Station, done: (Boolean) -> Unit) {
        if (s.hls) return done(true)
        thread(name = "radio-prova-rete") {
            val need = s.bitrate * 125L * PROBE_MS / 1000
            var got = 0L
            runCatching {
                val c = URL(s.url).openConnection() as HttpURLConnection
                try {
                    c.connectTimeout = 5_000
                    c.readTimeout = 5_000
                    c.setRequestProperty("User-Agent", RadioDirectory.agent)
                    val end = System.nanoTime() + PROBE_MS * 1_000_000
                    val b = ByteArray(8192)
                    c.inputStream.use { i -> while (got < need && System.nanoTime() < end) { val n = i.read(b); if (n < 0) break; got += n; RadioData.add(n.toLong()) } }
                } finally { c.disconnect() }
            }
            Diag.log("Radio: prova della rete, ${got / 1000} KB su ${need / 1000}")
            Handler(Looper.getMainLooper()).post { done(got >= need) }
        }
    }
}
