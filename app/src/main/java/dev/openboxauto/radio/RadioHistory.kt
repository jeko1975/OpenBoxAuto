package dev.openboxauto.radio

import android.content.Context
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.Diag
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** Un brano annunciato da una radio. */
internal data class Heard(val at: Long, val station: String, val song: String)

/** Regole della cronologia, senza Android (test: RadioHistoryTest). */
internal object HistoryRules {
    const val STATIONS = 30
    const val SONGS = 300

    /** L'ultima in cima, una volta sola. */
    fun stations(old: List<Station>, s: Station): List<Station> = (listOf(s) + old.filter { it.id != s.id }).take(STATIONS)

    /** Molte radio, fra un brano e l'altro, mandano il proprio nome: non e' un brano. */
    fun songs(old: List<Heard>, h: Heard): List<Heard> {
        if (h.song.isBlank() || RadioRules.plain(h.song) == RadioRules.plain(h.station)) return old
        if (old.take(3).any { it.song == h.song && it.station == h.station }) return old
        return (listOf(h) + old).take(SONGS)
    }

    fun write(l: List<Heard>): String = JSONArray().apply { l.forEach { put(JSONObject().put("t", it.at).put("r", it.station).put("s", it.song)) } }.toString()
    fun read(json: String?): List<Heard> = runCatching {
        val a = JSONArray(json ?: return emptyList())
        (0 until a.length()).map { a.getJSONObject(it).run { Heard(getLong("t"), getString("r"), getString("s")) } }
    }.getOrDefault(emptyList())
}

/** Le ultime radio e gli ultimi brani ascoltati: solo sul telefono, e si cancellano quando si vuole. Thread principale. */
internal object RadioHistory {
    private const val KEY = "radio_recent"
    private val disk = Executors.newSingleThreadExecutor()
    private var cached: List<Station>? = null
    private var heard: List<Heard>? = null

    private fun file(c: Context) = File(c.filesDir, "radio_songs.json")

    fun stations(c: Context): List<Station> = cached ?: Station.list(LauncherPrefs.prefs(c).getString(KEY, null)).also { cached = it }
    fun songs(c: Context): List<Heard> = heard ?: HistoryRules.read(file(c).takeIf { it.exists() }?.readText()).also { heard = it }

    fun played(c: Context, s: Station) {
        val l = HistoryRules.stations(stations(c), s)
        if (l == cached) return
        cached = l
        LauncherPrefs.prefs(c).edit().putString(KEY, Station.write(l)).apply()
    }

    fun song(c: Context, s: Station, song: String) {
        val old = songs(c)
        val l = HistoryRules.songs(old, Heard(System.currentTimeMillis(), s.name, song))
        if (l === old) return
        heard = l
        disk.execute { runCatching { file(c).writeText(HistoryRules.write(l)) }.onFailure { Diag.error("brani ascoltati", it) } }
    }

    fun clear(c: Context) {
        cached = emptyList()
        heard = emptyList()
        LauncherPrefs.prefs(c).edit().remove(KEY).apply()
        disk.execute { file(c).delete() }
        Radio.changed()
    }
}
