package dev.openboxauto.obd

import android.content.Context
import dev.openboxauto.Diag
import dev.openboxauto.LauncherPrefs
import org.json.JSONObject
import kotlin.math.abs

/** Le letture nuove rispetto all'ultima volta: gli stati ripetono anche i valori di prima. */
class NewReadings {
    class Reading(val pid: ObdPid, val at: Long, val value: Double)

    private val seen = HashMap<Int, Long>()

    fun of(s: Obd.State): List<Reading> = s.readAt.mapNotNull { (key, at) ->
        if (at <= (seen[key] ?: 0L)) return@mapNotNull null
        seen[key] = at
        s.values[key]?.let { v -> KEYS[key]?.let { Reading(it, at, v) } }
    }.sortedBy { it.at }

    private companion object { val KEYS = ObdPid.entries.associateBy { it.pid } }
}

/** Tre letture di fila oltre il limite, poi di nuovo solo se il valore e' rientrato (le regole di OpenCarScan). */
class AlertGate {
    class Value(val pid: ObdPid, val value: Double, val limit: Double, val low: Boolean)

    data class Limits(val low: Double? = null, val high: Double? = null)

    private val count = HashMap<Pair<ObdPid, Boolean>, Int>()
    private val spent = HashSet<Pair<ObdPid, Boolean>>()

    fun feed(read: List<NewReadings.Reading>, limits: Map<ObdPid, Limits>): List<Value> {
        val out = mutableListOf<Value>()
        for (r in read) {
            val l = limits[r.pid] ?: continue
            for ((low, limit) in listOf(true to l.low, false to l.high)) {
                val k = r.pid to low
                if (limit == null) { count -= k; spent -= k; continue }
                val past = if (low) limit - r.value else r.value - limit
                if (past > 0) {
                    val n = (count[k] ?: 0) + 1
                    count[k] = n
                    if (n >= NEED && spent.add(k)) out += Value(r.pid, r.value, limit, low)
                } else {
                    count[k] = 0
                    if (-past >= abs(limit) * BACK) spent -= k
                }
            }
        }
        return out
    }

    private companion object {
        const val NEED = 3
        const val BACK = 0.03
    }
}

/**
 * Avvisi coi limiti scelti dall'utente su qualunque altro valore dell'auto. Liquido, batteria e carburante hanno i
 * loro ([ObdAlerts.Setting]), con regole fatte apposta. Li chiama [ObdAlerts], che li mostra e li fa suonare.
 */
object ValueAlerts {
    /** Dentro [ObdAlerts.KEY_PREFIX]: cambiandoli la sessione dell'auto ricomincia da capo. */
    private const val KEY = ObdAlerts.KEY_PREFIX + "values"
    private val OWN = ObdAlerts.Setting.entries.map { it.pid }.toSet()

    fun allowed(p: ObdPid) = p !in OWN

    @Volatile private var cached: Pair<String?, Map<ObdPid, AlertGate.Limits>> = null to emptyMap()

    fun limits(context: Context): Map<ObdPid, AlertGate.Limits> {
        val raw = LauncherPrefs.prefs(context).getString(KEY, null)
        cached.let { if (it.first == raw) return it.second }
        return runCatching { parse(raw) }.getOrDefault(emptyMap()).also { cached = raw to it }
    }

    internal fun parse(raw: String?): Map<ObdPid, AlertGate.Limits> {
        val o = JSONObject(raw ?: return emptyMap())
        return o.keys().asSequence().mapNotNull { k ->
            val p = ObdPid.entries.firstOrNull { it.name == k && allowed(it) } ?: return@mapNotNull null
            val l = o.getJSONObject(k)
            p to AlertGate.Limits(l.optDouble("low").takeIf { !it.isNaN() }, l.optDouble("high").takeIf { !it.isNaN() })
        }.toMap()
    }

    internal fun text(all: Map<ObdPid, AlertGate.Limits>): String = JSONObject().apply {
        for ((p, l) in all) put(p.name, JSONObject().apply { l.low?.let { put("low", it) }; l.high?.let { put("high", it) } })
    }.toString()

    fun set(context: Context, pid: ObdPid, limits: AlertGate.Limits?) {
        val all = limits(context).toMutableMap()
        if (limits == null || limits.low == null && limits.high == null) all -= pid else all[pid] = limits
        LauncherPrefs.prefs(context).edit().putString(KEY, text(all)).apply()
        Diag.log("Avvisi OBD: ${pid.name} ${all[pid] ?: "tolto"}")
    }
}
