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

    /** Tutte le radio di un paese ("" = le piu' ascoltate del mondo) o, con [text], quelle con quel nome; prima le piu' ascoltate. */
    fun query(country: String, text: String = ""): String = buildString {
        val limit = if (text.isNotBlank()) 100 else if (country.isEmpty()) 500 else 10_000
        append("/json/stations/search?hidebroken=true&order=clickcount&reverse=true&limit=").append(limit)
        if (country.isNotEmpty()) append("&countrycode=").append(country)
        if (text.isNotBlank()) append("&name=").append(URLEncoder.encode(text.trim(), "UTF-8"))
    }

    /** La risposta dell'elenco; le radio ripetute con lo stesso nome restano una volta, la piu' ascoltata. */
    fun parse(json: String): List<Station> {
        val a = JSONArray(json)
        val seen = HashSet<String>()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val url = o.optString("url_resolved").trim().takeIf(::playable) ?: o.optString("url").trim()
            val name = o.optString("name").replace(Regex("""\s+"""), " ").trim().removePrefix("name ").trim()
            val id = o.optString("stationuuid")
            if (id.isEmpty() || name.isEmpty() || !playable(url)) return@mapNotNull null
            if (!seen.add(plain(name) + "/" + o.optString("countrycode"))) return@mapNotNull null
            Station(id, name, url, o.optInt("hls") == 1 || url.substringBefore('?').endsWith(".m3u8", true),
                o.optString("favicon").trim().takeIf(::playable) ?: "", o.optString("countrycode"), o.optString("state").trim(),
                o.optString("codec"), o.optInt("bitrate"))
        }
    }

    /** Senza accenti, maiuscole e segni: per confrontare i nomi. */
    fun plain(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).lowercase().filter { it.isLetterOrDigit() }

    /** Quelle con tutte le parole di [text] nel nome o nella provincia: prima chi comincia cosi', poi le piu' ascoltate. */
    fun filter(list: List<Station>, text: String): List<Station> {
        val words = text.split(' ', '-', ',').map(::plain).filter { it.isNotEmpty() }
        if (words.isEmpty()) return list
        val whole = words.joinToString("")
        return list.map { it to plain(it.name) }.filter { (s, n) -> words.all { it in n || it in plain(s.place) } }
            .sortedBy { (_, n) -> if (n == whole || n == "radio$whole") 0 else if (n.startsWith(whole) || n.startsWith("radio$whole")) 1 else 2 }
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
