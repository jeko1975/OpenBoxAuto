package dev.openboxauto.radio

import android.content.Context
import dev.openboxauto.Diag
import dev.openboxauto.OpenBoxApp
import org.json.JSONObject
import java.io.File

/** Le radio mute: id, paese dell'elenco e quando non hanno suonato. Senza Android (test: RadioRulesTest). */
internal class MuteList(json: String? = null) {
    private class Mute(val country: String, val at: Long)
    private val map = HashMap<String, Mute>()

    init {
        runCatching {
            val o = JSONObject(json ?: "{}")
            for (id in o.keys()) o.getJSONObject(id).let { map[id] = Mute(it.optString("c"), it.optLong("t")) }
        }
    }

    val size get() = map.size
    fun at(id: String): Long? = map[id]?.at
    fun add(s: Station, at: Long) { map[s.id] = Mute(s.country, at) }
    fun remove(id: String): Boolean = map.remove(id) != null

    /** Elenco nuovo di [country]: si dimenticano solo quelle che non ci sono piu' ([ids] = tutte le voci scaricate). */
    fun prune(country: String, ids: Set<String>): Boolean = country.isNotEmpty() && map.entries.removeAll { it.value.country == country && it.key !in ids }

    fun write(): String = JSONObject().apply { map.forEach { (id, m) -> put(id, JSONObject().put("c", m.country).put("t", m.at)) } }.toString()
}

/**
 * Si ricorda le radio che l'ultima volta non hanno suonato, ascoltandole o con la prova di tutte ([RadioCheck]). Restano
 * nell'elenco, spente e con la data: scaricarlo di nuovo non le fa tornare come nuove. Il segno va via se suonano, o se
 * spariscono dall'elenco scaricato.
 */
object RadioHealth {
    private val file get() = File(OpenBoxApp.instance.filesDir, "radio_mute.json") // non in cache: li' Android puo' cancellare
    private val list by lazy { MuteList(file.takeIf { it.exists() }?.readText()) }

    /** Quando non ha suonato; null se va o non si sa. */
    @Synchronized fun mutedAt(s: Station): Long? = list.at(s.id)

    fun muted(s: Station) = mutedAt(s) != null

    @Synchronized internal fun failed(s: Station) { list.add(s, System.currentTimeMillis()); save() }

    @Synchronized internal fun works(s: Station) { if (list.remove(s.id)) save() }

    @Synchronized internal fun prune(country: String, ids: Set<String>) {
        val before = list.size
        if (list.prune(country, ids)) { save(); Diag.log("Radio: ${before - list.size} mute sparite dall'elenco ($country)") }
    }

    private fun save() { runCatching { file.writeText(list.write()) }.onFailure { Diag.error("radio mute", it) } }

    /** "24/12", per l'elenco. */
    fun day(context: Context, at: Long): String = android.text.format.DateUtils.formatDateTime(context, at,
        android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_NUMERIC_DATE or android.text.format.DateUtils.FORMAT_NO_YEAR)
}
