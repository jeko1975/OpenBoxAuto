package dev.openboxauto.radio

import android.content.Context
import dev.openboxauto.LauncherPrefs
import org.json.JSONArray
import org.json.JSONObject

/** I gruppi delle preferite: un nome e le sue radio. Una radio puo' stare in piu' gruppi. Senza Android (test: RadioGroupsTest). */
internal data class Group(val name: String, val ids: Set<String>) {
    companion object {
        fun write(l: List<Group>): JSONArray = JSONArray().apply { l.forEach { put(JSONObject().put("name", it.name).put("ids", JSONArray(it.ids))) } }

        fun read(a: JSONArray?): List<Group> = (0 until (a?.length() ?: 0)).mapNotNull { i ->
            val o = a!!.optJSONObject(i) ?: return@mapNotNull null
            val ids = o.optJSONArray("ids")
            Group(clean(o.optString("name")).ifEmpty { return@mapNotNull null }, (0 until (ids?.length() ?: 0)).map { ids!!.optString(it) }.toSet())
        }.distinctBy { it.name }

        fun clean(name: String) = name.trim().replace(Regex("\\s+"), " ").take(40)

        /** [old] piu' quelli di un file: lo stesso nome si unisce. */
        fun merge(old: List<Group>, new: List<Group>): List<Group> =
            old.map { g -> new.firstOrNull { it.name == g.name }?.let { g.copy(ids = g.ids + it.ids) } ?: g } + new.filter { n -> old.none { it.name == n.name } }
    }
}

internal object RadioGroups {
    private const val KEY = "radio_groups"
    /** Il gruppo da cui si e' fatta partire quella che suona: avanti e indietro girano li' dentro. */
    var playing: String? = null

    fun all(c: Context): List<Group> = runCatching { Group.read(JSONArray(LauncherPrefs.prefs(c).getString(KEY, null) ?: return emptyList())) }.getOrDefault(emptyList())
    fun save(c: Context, l: List<Group>) { LauncherPrefs.prefs(c).edit().putString(KEY, Group.write(l).toString()).apply(); Radio.changed() }

    /** Le preferite del gruppo, nel loro ordine; null = tutte. */
    fun stations(c: Context, name: String?): List<Station> {
        val fav = RadioPrefs.favorites(c)
        val ids = all(c).firstOrNull { it.name == (name ?: return fav) }?.ids ?: return fav
        return fav.filter { it.id in ids }
    }
}
