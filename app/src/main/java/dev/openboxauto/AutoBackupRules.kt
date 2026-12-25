package dev.openboxauto

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Le regole del backup automatico ([AutoBackup]), senza Android: quando tocca, se dall'ultima copia e'
 * cambiato qualcosa, quali copie vecchie si possono togliere e che cosa non ha funzionato.
 */
object AutoBackupRules {

    enum class Every(val key: String) {
        DAY("day"), WEEK("week"), MONTH("month");

        fun after(d: LocalDate): LocalDate = when (this) {
            DAY -> d.plusDays(1)
            WEEK -> d.plusWeeks(1)
            MONTH -> d.plusMonths(1)
        }

        companion object {
            fun of(key: String?) = entries.firstOrNull { it.key == key } ?: WEEK
        }
    }

    val KEEP_CHOICES = listOf(3, 5, 10)
    const val KEEP = 5

    /** Dopo un errore non si riprova da soli prima di tanto: niente tentativi a ripetizione. */
    const val RETRY_MS = 6 * 60 * 60_000L

    // ---- quando ----

    /**
     * Tocca fare (o controllare) la copia? Si ragiona a giorni del calendario: con «ogni giorno» quella di ieri sera
     * non fa saltare quella di stamattina. [lastCopy] ultima copia riuscita, [lastCheck] ultimo controllo che non ha
     * trovato niente di nuovo (uno al giorno basta), [failedAt] ultimo tentativo fallito; 0 = mai. Una data nel futuro
     * (orologio del telefono sbagliato) non ferma le copie.
     */
    fun due(now: Long, zone: ZoneId, every: Every, lastCopy: Long, lastCheck: Long, failedAt: Long): Boolean {
        if (failedAt in (now - RETRY_MS + 1)..now) return false
        fun day(t: Long) = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
        val today = day(now)
        if (lastCheck > 0 && day(lastCheck) == today) return false
        if (lastCopy <= 0 || lastCopy > now) return true
        return today >= every.after(day(lastCopy))
    }

    // ---- nomi ----

    /** Provvisorio finche' la copia non e' riletta: un file cosi' non e' una copia, per l'app e per chi guarda. */
    const val PART = ".part"
    private val NAME = Regex("OpenBoxAuto-auto-(\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{2})\\.zip")
    private val STAMP = DateTimeFormatter.ofPattern("uuuu-MM-dd_HH-mm-ss", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)

    /** Diverso da quello dei backup a mano ([Backup.suggestedFileName]). */
    fun fileName(now: Long, zone: ZoneId): String =
        "OpenBoxAuto-auto-" + STAMP.format(Instant.ofEpochMilli(now).atZone(zone)) + ".zip"

    /** Quando e' stata fatta la copia, dal suo nome; null se non e' un nome del backup automatico. */
    fun madeAt(name: String): LocalDateTime? =
        NAME.matchEntire(name)?.let { m -> runCatching { LocalDateTime.parse(m.groupValues[1], STAMP) }.getOrNull() }

    // ---- quali togliere ----

    /** Una copia scritta da questa installazione: [id] e' il riferimento del file nella cartella [tree]. */
    data class Copy(val tree: String, val id: String, val name: String, val size: Long, val at: Long) {
        fun toJson(): JSONObject = JSONObject().put("tree", tree).put("id", id).put("name", name).put("size", size).put("at", at)

        companion object {
            /** Elenco salvato; quello che non si capisce si salta (e allora non si toglie). */
            fun listFrom(raw: String?): List<Copy> {
                val a = raw?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
                return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { o ->
                    Copy(o.optString("tree"), o.optString("id"), o.optString("name"), o.optLong("size", -1), o.optLong("at"))
                        .takeIf { it.tree.isNotEmpty() && it.id.isNotEmpty() && it.name.isNotEmpty() }
                }
            }

            fun listToString(list: List<Copy>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()
        }
    }

    /** Un file com'e' adesso nella cartella; [size] null se chi la tiene non lo dice. */
    class Seen(val name: String, val size: Long?)

    /** Il file e' ancora la nostra copia, senza dubbi: nome dell'automatico, uguale a quello salvato, stessa misura. */
    fun surelyOurs(c: Copy, now: Seen?): Boolean =
        now != null && madeAt(now.name) != null && now.name == c.name && now.size != null && now.size == c.size

    /** La copia c'e' ancora: qui basta il nome, se la misura non si sa. */
    fun stillThere(c: Copy, now: Seen?): Boolean = now != null && now.name == c.name && (now.size == null || now.size == c.size)

    /**
     * Le copie da togliere: fra quelle di questa installazione ([mine], dalla piu' vecchia alla piu' nuova, nell'ordine
     * in cui sono state scritte) che sono ancora sicuramente nostre, tutte tranne le ultime [keep]. L'ultima scritta
     * ([fresh]) deve esserci, altrimenti non si toglie niente. Tutto il resto della cartella qui non compare nemmeno.
     */
    fun toRemove(mine: List<Copy>, seen: Map<String, Seen?>, keep: Int, fresh: String): List<Copy> {
        val ours = mine.filter { surelyOurs(it, seen[it.id]) }.distinctBy { it.id }
        if (ours.lastOrNull()?.id != fresh) return emptyList()
        return ours.dropLast(keep.coerceAtLeast(1))
    }

    // ---- cambiato o no ----

    /**
     * Preferenze che cambiano da sole usando l'app: stanno nel file, ma da sole non meritano una copia nuova (che
     * spingerebbe fuori una vecchia con le stesse impostazioni).
     */
    private val VOLATILE = setOf("recents", "last_left", "last_right", "radio_last", "music_apps_seen", "msg_alert_seen")

    /**
     * Impronta del contenuto di un file di [Backup]: due file con le stesse impostazioni e gli stessi dati hanno la
     * stessa, anche se fatti in momenti diversi, con le chiavi in un altro ordine o con un'altra versione dell'app.
     */
    fun fingerprint(zip: InputStream): String {
        val parts = sortedMapOf<String, String>()
        ZipInputStream(zip).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val md = MessageDigest.getInstance("SHA-256")
                if (e.name.endsWith(".json")) {
                    val text = z.readBytes().toString(Charsets.UTF_8)
                    val v: Any = if (text.startsWith("[")) JSONArray(text) else JSONObject(text).also(::withoutNoise)
                    md.update(canonical(v).toByteArray(Charsets.UTF_8))
                } else {
                    val buf = ByteArray(16 * 1024)
                    while (true) { val n = z.read(buf); if (n < 0) break; md.update(buf, 0, n) }
                }
                parts[e.name] = hex(md.digest())
            }
        }
        val all = MessageDigest.getInstance("SHA-256")
        parts.forEach { (n, h) -> all.update("$n $h\n".toByteArray(Charsets.UTF_8)) }
        return hex(all.digest())
    }

    private fun withoutNoise(o: JSONObject) {
        if (o.optString("format") != Backup.FORMAT) return
        o.remove("created")
        o.remove("app_version")
        val prefs = o.optJSONObject("prefs") ?: return
        prefs.keys().asSequence().toList().forEach { file -> prefs.optJSONObject(file)?.let { p -> VOLATILE.forEach { p.remove(it) } } }
    }

    private fun canonical(v: Any?): String = when (v) {
        is JSONObject -> v.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { JSONObject.quote(it) + ":" + canonical(v.get(it)) }
        is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { canonical(v.get(it)) }
        is String -> JSONObject.quote(v)
        else -> v.toString()
    }

    fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(Locale.ROOT, it) }

    // ---- che cosa non va ----

    enum class Problem(val key: String) {
        /** Permesso sulla cartella revocato. */ PERMISSION("permission"),
        /** Cartella sparita o memoria scollegata. */ FOLDER("folder"),
        /** Spazio finito. */ SPACE("space"),
        /** La copia riletta non e' uguale a quella scritta. */ CHECK("check"),
        /** Ogni altro errore di scrittura. */ WRITE("write");

        companion object {
            fun of(key: String?) = entries.firstOrNull { it.key == key }
        }
    }

    /** Un problema gia' riconosciuto dalla cartella. */
    class FolderException(val problem: Problem, cause: Throwable? = null) : java.io.IOException(problem.key, cause)

    fun problemOf(t: Throwable): Problem {
        val chain = generateSequence(t) { it.cause }.take(8).toList()
        chain.firstNotNullOfOrNull { (it as? FolderException)?.problem }?.let { return it }
        if (chain.any { e -> e.message.orEmpty().let { "ENOSPC" in it || "EDQUOT" in it || "No space left" in it } }) return Problem.SPACE
        if (chain.any { it is SecurityException }) return Problem.PERMISSION
        return Problem.WRITE
    }
}
