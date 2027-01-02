package dev.openboxauto.radio

import org.json.JSONArray
import org.json.JSONObject

/** Una radio dell'elenco di Radio Browser. Nei preferiti si salva intera: suona anche se l'elenco non risponde. */
data class Station(
    val id: String,
    val name: String,
    /** Indirizzo del flusso, gia' seguito dall'elenco oltre i file .m3u e .pls. */
    val url: String,
    val hls: Boolean = false,
    val logo: String = "",
    val country: String = "",
    /** Provincia o regione, se c'e'. */
    val place: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
    /** Etichette libere, separate da virgole: da qui le categorie ([Genre]). */
    val tags: String = "",
    /** Il sito, senza "www.": le radio di uno stesso gruppo si somigliano ([Categorizer]). */
    val site: String = "",
) {
    /** "MP3 128k", o solo quello che si sa. */
    val quality: String
        get() = listOfNotNull(codec.takeIf { it.isNotEmpty() && it != "UNKNOWN" }, "${bitrate}k".takeIf { bitrate > 0 }).joinToString(" ")

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("url", url)
        .put("hls", hls).put("logo", logo).put("country", country).put("place", place).put("codec", codec).put("bitrate", bitrate)
        .apply { if (tags.isNotEmpty()) put("tags", tags); if (site.isNotEmpty()) put("site", site) }

    companion object {
        fun fromJson(o: JSONObject): Station? {
            val id = o.optString("id")
            val url = o.optString("url")
            if (id.isEmpty() || !RadioRules.playable(url)) return null
            return Station(id, o.optString("name"), url, o.optBoolean("hls"),
                o.optString("logo"), o.optString("country"), o.optString("place"), o.optString("codec"), o.optInt("bitrate"), o.optString("tags"), o.optString("site"))
        }

        fun list(json: String?): List<Station> = runCatching {
            val a = JSONArray(json ?: return emptyList())
            (0 until a.length()).mapNotNull { fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())

        /** [list] nell'ordine di [ids]; chi non c'e' resta in fondo. */
        fun ordered(list: List<Station>, ids: List<String>): List<Station> {
            val at = ids.withIndex().associate { it.value to it.index }
            return list.sortedBy { at[it.id] ?: ids.size }
        }

        /** Le radio [ids] si scambiano fra loro i posti che hanno in [list]; le altre non si muovono. */
        fun placed(list: List<Station>, ids: List<String>): List<Station> {
            val by = list.associateBy { it.id }
            val next = ids.distinct().mapNotNull(by::get).iterator()
            val some = ids.toSet()
            return list.map { if (it.id in some) next.next() else it }
        }

        fun write(list: List<Station>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()
    }
}
