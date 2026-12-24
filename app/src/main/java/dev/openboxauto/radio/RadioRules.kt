package dev.openboxauto.radio

import org.json.JSONArray
import java.net.URLEncoder
import java.text.Normalizer

/** Le regole della radio senza Android (test: RadioRulesTest). */
internal object RadioRules {
    /** Paese non scelto: vale quello impostato in Android. */
    const val AUTO = ""
    /** Tutti i paesi. */
    const val WORLD = "*"

    /** Il paese in cui cercare: quello scelto o, senza una scelta, quello di Android ([system], anche vuoto). */
    fun country(chosen: String?, system: String): String = when {
        chosen == WORLD -> ""
        !chosen.isNullOrEmpty() -> chosen
        else -> system.uppercase().takeIf { c -> c.length == 2 && c.all { it in 'A'..'Z' } } ?: ""
    }

    fun playable(url: String) = url.startsWith("http://", true) || url.startsWith("https://", true)

    /** Radio per richiesta, e quante al massimo per paese: solo Stati Uniti e Germania ne hanno di piu', e interi peserebbero 8-12 MB. */
    const val PAGE = 1000
    const val MOST = 5000

    /** Le radio di un paese a blocchi di [PAGE] ("" = le piu' ascoltate del mondo) o, con [text], quelle con quel nome; prima le piu' ascoltate. */
    fun query(country: String, text: String = "", offset: Int = 0): String = buildString {
        val limit = if (text.isNotBlank()) 100 else if (country.isEmpty()) 500 else PAGE
        append("/json/stations/search?hidebroken=true&order=clickcount&reverse=true&limit=").append(limit)
        if (offset > 0) append("&offset=").append(offset)
        if (country.isNotEmpty()) append("&countrycode=").append(country)
        if (text.isNotBlank()) append("&name=").append(URLEncoder.encode(text.trim(), "UTF-8"))
    }

    /** La risposta dell'elenco; le radio ripetute con lo stesso nome restano una volta, la piu' ascoltata. */
    fun parse(json: String): List<Station> = LinkedHashMap<String, Station>().also { parse(json, it) }.values.toList()

    /** Aggiunge a [seen] un blocco della risposta, e a [ids] tutte le voci, doppioni compresi; torna quante erano. */
    fun parse(json: String, seen: LinkedHashMap<String, Station>, ids: MutableSet<String> = HashSet()): Int {
        val a = JSONArray(json)
        (0 until a.length()).forEach { i ->
            val o = a.optJSONObject(i) ?: return@forEach
            val url = o.optString("url_resolved").trim().takeIf(::playable) ?: o.optString("url").trim()
            val name = o.optString("name").replace(Regex("""\s+"""), " ").trim().removePrefix("name ").trim()
            val id = o.optString("stationuuid").also { ids += it }
            if (id.isEmpty() || name.isEmpty() || !playable(url)) return@forEach
            val tags = o.optString("tags").trim()
            val key = plain(name) + "/" + o.optString("countrycode")
            // Di un doppione si tengono le etichette: spesso le ha solo lui.
            seen[key]?.let { if (tags.isNotEmpty()) seen[key] = it.copy(tags = listOf(it.tags, tags).filter(String::isNotEmpty).joinToString(",")); return@forEach }
            seen[key] = Station(id, name, url, o.optInt("hls") == 1 || url.substringBefore('?').endsWith(".m3u8", true),
                o.optString("favicon").trim().takeIf(::playable) ?: "", o.optString("countrycode"), o.optString("state").trim(),
                o.optString("codec"), o.optInt("bitrate"), tags, site(o.optString("homepage")))
        }
        return a.length()
    }

    /** Il sito di una pagina, senza "www."; "" se non c'e' o non si capisce. */
    fun site(page: String): String = page.trim().substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore(':').lowercase().removePrefix("www.")

    /** Senza accenti, maiuscole e segni: per confrontare i nomi. */
    fun plain(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).lowercase().filter { it.isLetterOrDigit() }

    /** Quelle con tutte le parole di [text] nel nome, nella provincia o nel genere: prima chi comincia cosi', in fondo chi le ha solo nel genere. */
    fun filter(list: List<Station>, text: String): List<Station> {
        val words = text.split(' ', '-', ',').map(::plain).filter { it.isNotEmpty() }
        if (words.isEmpty()) return list
        val whole = words.joinToString("")
        return list.map { it to plain(it.name) }.filter { (s, n) -> words.all { it in n || it in plain(s.place) || it in plain(s.tags) } }
            .sortedBy { (s, n) -> if (n == whole || n == "radio$whole") 0 else if (n.startsWith(whole) || n.startsWith("radio$whole")) 1
                else if (words.all { it in n || it in plain(s.place) }) 2 else 3 }
            .map { it.first }
    }

    /** La radio [step] posti piu' in la', in tondo; null se non ce n'e' un'altra. */
    fun neighbour(list: List<Station>, current: Station?, step: Int): Station? {
        if (list.isEmpty()) return null
        val i = list.indexOfFirst { it.id == current?.id }
        if (i < 0) return if (step > 0) list.first() else list.last()
        return list[Math.floorMod(i + step, list.size)].takeIf { it.id != current?.id }
    }

    /** Il brano in onda come lo manda la radio, ripulito: certe mandano codici della regia (`text="..."`) o solo un trattino. */
    fun song(raw: String?): String {
        if (raw == null) return ""
        val t = Regex("text=\"([^\"]*)\"").find(raw)?.groupValues?.get(1) ?: raw
        return t.replace(Regex("""\s+"""), " ").trim().trim('-', '~', '*', '|').trim().take(200)
    }

    /** Attesa prima del tentativo [n] (da 1): 1, 2, 4, 8 e poi 15 secondi. */
    fun retryMs(n: Int): Long = minOf(1000L shl (n - 1).coerceIn(0, 4), 15_000L)
}
