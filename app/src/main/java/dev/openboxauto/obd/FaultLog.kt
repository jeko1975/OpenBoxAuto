package dev.openboxauto.obd

import org.json.JSONArray
import org.json.JSONObject

/**
 * Regole dello storico dei guasti di un'auto, senza Android (test: FaultLogTest). File e aggancio
 * alle letture stanno in [FaultHistory].
 *
 * Un codice si da' per assente solo dopo una lettura completa e riuscita dello stesso tipo, a cui ha
 * risposto la centralina che lo aveva dato. Una lettura fallita, incompleta o non prevista puo'
 * aggiungere codici, mai toglierne.
 */
enum class FaultKind(val key: String) {
    STORED("s"), PENDING("p"),
    /** Chiesto alla centralina motore PSA. */
    MAKER("m"),
    /** Lo toglie la centralina, non la cancellazione. */
    PERMANENT("e");

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } }
}

enum class Presence {
    PRESENT, ABSENT,
    /** Cancellato dall'app, e non ancora riletto. */
    CLEARED,
}

/** Un codice in un tipo di lettura. [ecus] = chi l'ha dato e non e' ancora stato riletto senza; [at] = ultima lettura che conta. */
data class KindTrack(val presence: Presence, val ecus: Set<String>, val at: Long)

enum class FaultEventType(val key: String) {
    /** Prima volta che si vede, e nessuna lettura prima che dica che non c'era. */
    SEEN("seen"),
    /** Prima volta, e una lettura completa di prima non l'aveva. */
    NEW("new"),
    /** Una lettura completa non lo da' piu'. */
    GONE("gone"),
    /** L'app ha cancellato i codici e l'auto ha confermato. */
    CLEARED("cleared"),
    /** Alla prima lettura dopo la cancellazione c'era: rimasto li', o tornato subito. */
    STILL("still"),
    /** Tornato dopo una lettura che non l'aveva. */
    BACK("back");

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } }
}

/** Chilometri dell'auto a una certa ora; [about] = stimati, scritti a mano o di qualche giorno prima. */
data class Odometer(val km: Int, val about: Boolean) {
    internal fun encode() = if (about) "~$km" else "$km"

    companion object {
        internal fun decode(s: String): Odometer? = s.removePrefix("~").toIntOrNull()?.takeIf { it >= 0 }?.let { Odometer(it, s.startsWith("~")) }
    }
}

data class FaultEvent(val type: FaultEventType, val at: Long, val km: Odometer? = null)

data class FaultRecord(
    val code: String,
    val first: Long,
    val last: Long,
    val firstKm: Odometer? = null,
    val lastKm: Odometer? = null,
    /** Ultima lettura completa prima della prima volta, che non l'aveva; null = poteva esserci da prima. */
    val before: Long? = null,
    /** Quante volte e' ricomparso dopo una lettura che non l'aveva. */
    val returns: Int = 0,
    val kinds: Map<FaultKind, KindTrack> = emptyMap(),
    /** Dal piu' vecchio. */
    val events: List<FaultEvent> = emptyList(),
) {
    /** Tipi in cui c'era all'ultima lettura utile. */
    val present: Set<FaultKind> get() = kinds.filterValues { it.presence == Presence.PRESENT }.keys

    /** C'e' adesso, per quel che si sa. I permanenti contano solo per i codici mai visti in altro modo. */
    val active: Boolean get() = present.any { it != FaultKind.PERMANENT } || (FaultKind.PERMANENT in present && kinds.size == 1)

    /** Cancellato e nessuna lettura dopo che dica com'e' andata. */
    val unchecked: Boolean get() = !active && events.lastOrNull()?.type == FaultEventType.CLEARED

    /** Ultima lettura che ha detto qualcosa di questo codice. */
    val checked: Long get() = kinds.values.maxOfOrNull { it.at } ?: last

    val cleared: FaultEvent? get() = events.lastOrNull { it.type == FaultEventType.CLEARED }

    /** Il primo ritorno ([FaultEventType.STILL] o BACK) dopo l'ultima cancellazione; null se non e' tornato. */
    val afterClear: FaultEvent? get() = events.takeLastWhile { it.type != FaultEventType.CLEARED }
        .takeIf { it.size < events.size }?.firstOrNull { it.type == FaultEventType.STILL || it.type == FaultEventType.BACK }
}

/** Dati salvati dalla centralina col guasto (mode 02), come letti [at]. */
data class SavedFreeze(val at: Long, val frame: FreezeFrame)

/** Controlli sulle emissioni letti [at]. */
data class SavedReadiness(val at: Long, val sinceClear: List<Readiness>, val thisTrip: List<Readiness>)

/** La batteria di trazione come l'ha detta l'auto, al piu' una volta al giorno: [values] per nome di [ObdPid], [cells] volt per numero di cella. */
data class SavedEv(val at: Long, val values: Map<String, Double>, val cells: Map<Int, Double> = emptyMap(), val km: Odometer? = null)

/** Com'e' andata l'ultima lettura di un tipo, riuscita o no; [complete] = OK e per intero. */
data class Attempt(val at: Long, val outcome: Outcome, val complete: Boolean)

data class FaultLog(
    val faults: Map<String, FaultRecord> = emptyMap(),
    /** Per tipo e centralina ("" se non si sa), l'ultima lettura completa. */
    val reads: Map<FaultKind, Map<String, Long>> = emptyMap(),
    /** Per codice, gli ultimi dati salvati col guasto. */
    val freeze: Map<String, SavedFreeze> = emptyMap(),
    val readiness: SavedReadiness? = null,
    /** L'ultima lettura di ogni tipo ([FaultKind.key], [FREEZE], [READINESS]): il rapporto dice anche cosa non si e' letto. */
    val tries: Map<String, Attempt> = emptyMap(),
    /** Dal piu' vecchio. */
    val ev: List<SavedEv> = emptyList(),
) {
    fun tried(kind: FaultKind): Attempt? = tries[kind.key]

    /** Quando si sono letti per l'ultima volta i codici di [kind], per intero. */
    fun readAt(kind: FaultKind): Long? = reads[kind]?.values?.maxOrNull()

    /**
     * Le letture di uno stesso giro, insieme: un codice che cambia tipo fra l'una e l'altra non e'
     * sparito e ricomparso. [declared] = quanti codici dichiara il PID 01: se sono piu' di quelli
     * letti fra i memorizzati, qualcuno manca.
     */
    fun onRead(lists: Map<FaultKind, CodeList>, at: Long, km: Odometer? = null, declared: Int? = null): FaultLog {
        val good = lists.filterValues { it.outcome == Outcome.OK }
        fun complete(kind: FaultKind, l: CodeList) = !l.partial && !(kind == FaultKind.STORED && declared != null && declared > l.codes.size)
        val tries = tries + lists.map { (k, l) -> k.key to Attempt(at, l.outcome, l.outcome == Outcome.OK && complete(k, l)) }
        if (good.isEmpty()) return copy(tries = tries)
        val out = LinkedHashMap(faults)
        for (code in (faults.keys + good.values.flatMap { l -> l.codes.map { it.code } }).distinct()) {
            val old = faults[code]
            val kinds = LinkedHashMap(old?.kinds.orEmpty())
            var seen = false
            var verified = false
            for ((kind, list) in good) {
                val ecus = list.codes.filter { it.code == code }.map { it.ecu }.toSet()
                val track = kinds[kind]
                // Chi l'aveva dato e a questa lettura ha risposto senza.
                val full = complete(kind, list)
                val left = track?.ecus.orEmpty().filter { !full || !answered(list, it) }.toSet()
                if (ecus.isNotEmpty()) {
                    seen = true
                    kinds[kind] = KindTrack(Presence.PRESENT, ecus + if (track?.presence == Presence.PRESENT) left else emptySet(), at)
                } else if (track != null && track.presence != Presence.ABSENT && left.isEmpty()) {
                    kinds[kind] = KindTrack(Presence.ABSENT, emptySet(), at)
                    verified = true
                } else if (track != null && left.size < track.ecus.size) kinds[kind] = track.copy(ecus = left) // l'aveva dato anche un'altra
                else if (track?.presence == Presence.ABSENT && full) kinds[kind] = track.copy(at = at)
            }
            if (old == null) {
                val before = good.filter { (_, l) -> l.codes.any { it.code == code } }.mapNotNull { (kind, l) ->
                    val known = reads[kind].orEmpty()
                    l.codes.filter { it.code == code }.mapNotNull { known[it.ecu] ?: known[""] }.maxOrNull()
                }.maxOrNull()
                out[code] = FaultRecord(code, at, at, km, km, before, 0, kinds,
                    listOf(FaultEvent(if (before != null) FaultEventType.NEW else FaultEventType.SEEN, at, km)))
                continue
            }
            var r = old.copy(kinds = kinds)
            if (seen) r = r.copy(last = maxOf(old.last, at), lastKm = km ?: old.lastKm)
            val lastEvent = old.events.lastOrNull()?.type
            r = when {
                r.active && !old.active && lastEvent == FaultEventType.CLEARED -> r.with(FaultEventType.STILL, at, km)
                r.active && !old.active && lastEvent == FaultEventType.GONE -> r.with(FaultEventType.BACK, at, km).copy(returns = old.returns + 1)
                verified && !r.active && lastEvent != FaultEventType.GONE -> r.with(FaultEventType.GONE, at, km)
                else -> r
            }
            out[code] = r
        }
        val times = reads.toMutableMap()
        for ((kind, l) in good) if (complete(kind, l)) times[kind] = times[kind].orEmpty() + l.ecus.ifEmpty { setOf("") }.associateWith { at }
        return copy(faults = out, reads = times, tries = tries)
    }

    /** L'auto ha confermato la cancellazione (mode 04). I permanenti restano. */
    fun onClear(at: Long, km: Odometer? = null): FaultLog = copy(
        faults = faults.mapValues { (_, r) ->
            if (r.present.none { it != FaultKind.PERMANENT }) return@mapValues r
            r.copy(kinds = r.kinds.mapValues { (k, t) ->
                if (k != FaultKind.PERMANENT && t.presence == Presence.PRESENT) t.copy(presence = Presence.CLEARED) else t
            }).with(FaultEventType.CLEARED, at, km)
        },
        readiness = null, // i controlli ripartono da zero
        tries = tries - READINESS,
    )

    fun onFreeze(f: FreezeFrames, at: Long): FaultLog {
        val tried = copy(tries = tries + (FREEZE to Attempt(at, f.outcome, f.outcome == Outcome.OK && !f.partial)))
        if (f.outcome != Outcome.OK) return tried
        // Una lettura a meta' non prende il posto di una che ha tutti i valori.
        val add = f.frames.filter { x -> x.values.isNotEmpty() && (!f.partial || x.values.size >= (freeze[x.code]?.frame?.values?.size ?: 0)) }
        return if (add.isEmpty()) tried else tried.copy(freeze = freeze + add.associate { it.code to SavedFreeze(at, it) })
    }

    fun onReadiness(clear: ReadinessList?, trip: ReadinessList?, at: Long): FaultLog {
        clear ?: return this
        val tried = copy(tries = tries + (READINESS to Attempt(at, clear.outcome, clear.outcome == Outcome.OK && !clear.partial)))
        if (clear.outcome != Outcome.OK || clear.ecus.isEmpty()) return tried
        return tried.copy(readiness = SavedReadiness(at, clear.ecus, trip?.ecus.orEmpty()))
    }

    /** Valori della batteria di trazione; vuoto se l'auto non ne ha. Nello stesso giorno vale l'ultima lettura di ogni valore. */
    fun onEv(values: Map<String, Double>, cells: Map<Int, Double>, at: Long, km: Odometer? = null): FaultLog {
        val mine = values.filterKeys { it in EV }
        if (mine.isEmpty() && cells.isEmpty()) return this
        val old = ev.lastOrNull()?.takeIf { it.at / DAY_MS == at / DAY_MS }
        val now = SavedEv(at, old?.values.orEmpty() + mine, cells.ifEmpty { old?.cells.orEmpty() }, km ?: old?.km)
        return copy(ev = trimEv(if (old == null) ev + now else ev.dropLast(1) + now))
    }

    // ---- file ----

    fun toJson(): JSONObject = JSONObject()
        .put("v", VERSION)
        .put("reads", JSONObject().apply { reads.forEach { (k, m) -> put(k.key, JSONObject(m as Map<*, *>)) } })
        .put("faults", JSONArray().apply { faults.values.forEach { put(json(it)) } })
        .put("freeze", JSONArray().apply {
            freeze.values.forEach { (at, f) ->
                put(JSONObject().put("at", at).put("ecu", f.ecu).put("code", f.code)
                    .put("values", JSONObject().apply { f.values.forEach { (pid, b) -> put(pid.toString(), JSONArray(b)) } }))
            }
        })
        .put("tries", JSONObject().apply { tries.forEach { (k, t) -> put(k, JSONObject().put("at", t.at).put("is", t.outcome.name).put("full", t.complete)) } })
        .put("ev", JSONArray().apply {
            ev.forEach { e ->
                put(JSONObject().put("at", e.at).putOpt("km", e.km?.encode()).put("v", JSONObject(e.values as Map<*, *>))
                    .put("c", JSONObject().apply { e.cells.forEach { (n, v) -> put("$n", v) } }))
            }
        })
        .apply { readiness?.let { r -> put("ready", JSONObject().put("at", r.at).put("clear", json(r.sinceClear)).put("trip", json(r.thisTrip))) } }

    /**
     * Unisce lo storico di un backup della stessa auto: di ogni codice le date estreme e tutti gli
     * eventi; com'e' adesso lo dice chi l'ha letto per ultimo.
     */
    fun merge(o: FaultLog): FaultLog = FaultLog(
        faults = (faults.keys + o.faults.keys).associateWith { c ->
            val a = faults[c]
            val b = o.faults[c]
            if (a == null || b == null) return@associateWith (a ?: b)!!
            val early = if (a.first <= b.first) a else b
            val events = trim((a.events + b.events).distinct().sortedBy { it.at }
                // La prima volta e' una sola: quella dell'altro telefono era solo la prima che aveva visto lui.
                .let { all -> all.filterIndexed { i, e -> i == 0 || (e.type != FaultEventType.SEEN && e.type != FaultEventType.NEW) } })
            FaultRecord(c, early.first, maxOf(a.last, b.last), early.firstKm,
                (if (a.last >= b.last) a else b).lastKm, early.before, maxOf(a.returns, b.returns, events.count { it.type == FaultEventType.BACK }),
                (if (a.checked >= b.checked) a else b).kinds, events)
        },
        reads = (reads.keys + o.reads.keys).associateWith { k ->
            val a = reads[k].orEmpty()
            val b = o.reads[k].orEmpty()
            (a.keys + b.keys).associateWith { maxOf(a[it] ?: 0L, b[it] ?: 0L) }
        },
        freeze = (freeze.keys + o.freeze.keys).associateWith { c -> listOfNotNull(freeze[c], o.freeze[c]).maxBy { it.at } },
        readiness = listOfNotNull(readiness, o.readiness).maxByOrNull { it.at },
        tries = (tries.keys + o.tries.keys).associateWith { k -> listOfNotNull(tries[k], o.tries[k]).maxBy { it.at } },
        ev = trimEv((ev + o.ev).sortedBy { it.at }.distinctBy { it.at / DAY_MS }),
    )

    companion object {
        /** Quello che del rapporto sulla batteria di trazione si tiene. */
        private val EV = setOf(ObdPid.EV_SOC, ObdPid.EV_SOH, ObdPid.EV_VOLTAGE, ObdPid.EV_TEMP, ObdPid.EV_TEMP_MAX, ObdPid.EV_TEMP_MIN, ObdPid.EV_CELL_MAX,
            ObdPid.EV_CELL_MIN, ObdPid.EV_CELL_DELTA, ObdPid.EV_RANGE, ObdPid.EV_ENERGY_IN, ObdPid.EV_ENERGY_OUT).map { it.name }.toSet()
        private const val DAY_MS = 86_400_000L
        private const val MAX_EV = 200

        /** La prima lettura resta: e' il confronto di tutte le altre. */
        private fun trimEv(e: List<SavedEv>) = if (e.size <= MAX_EV) e else e.take(1) + e.takeLast(MAX_EV - 1)

        const val FREEZE = "f"
        const val READINESS = "r"
        private const val VERSION = 1
        private const val MAX_EVENTS = 60
        private val CODE = Regex("[PCBU][0-3][0-9A-F]{3}")

        /** La centralina [ecu] ha risposto? Senza intestazioni non si sa: vale la lettura completa. */
        private fun answered(l: CodeList, ecu: String) = ecu.isEmpty() || l.ecus.isEmpty() || "" in l.ecus || ecu in l.ecus

        private fun trim(e: List<FaultEvent>) = if (e.size <= MAX_EVENTS) e else e.take(1) + e.takeLast(MAX_EVENTS - 1)

        private fun FaultRecord.with(type: FaultEventType, at: Long, km: Odometer?) = copy(events = trim(events + FaultEvent(type, at, km)))

        private fun json(r: FaultRecord) = JSONObject().put("code", r.code).put("first", r.first).put("last", r.last)
            .putOpt("firstKm", r.firstKm?.encode()).putOpt("lastKm", r.lastKm?.encode()).putOpt("before", r.before).put("returns", r.returns)
            .put("kinds", JSONObject().apply {
                r.kinds.forEach { (k, t) -> put(k.key, JSONObject().put("is", t.presence.name).put("ecus", JSONArray(t.ecus)).put("at", t.at)) }
            })
            .put("events", JSONArray().apply { r.events.forEach { put(JSONObject().put("type", it.type.key).put("at", it.at).putOpt("km", it.km?.encode())) } })

        private fun json(l: List<Readiness>) = JSONArray().apply {
            l.forEach { e ->
                put(JSONObject().put("ecu", e.ecu).put("mil", e.mil).put("count", e.storedCount).put("diesel", e.diesel)
                    .put("done", JSONObject().apply { e.done.forEach { (m, d) -> put(m.name, d) } }))
            }
        }

        private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
        private fun JSONObject.km(k: String): Odometer? = Odometer.decode(optString(k))

        /** Anche da un file di backup: quello che non si capisce si salta. */
        fun fromJson(o: JSONObject): FaultLog {
            val reads = o.optJSONObject("reads")?.let { r ->
                r.keys().asSequence().mapNotNull { k ->
                    val m = r.optJSONObject(k) ?: return@mapNotNull null
                    FaultKind.of(k)?.let { kind -> kind to m.keys().asSequence().associateWith { m.optLong(it) }.filterValues { it > 0 } }
                }.toMap()
            }.orEmpty()
            val faults = o.optJSONArray("faults").objects().mapNotNull(::record).associateBy { it.code }
            val freeze = o.optJSONArray("freeze").objects().mapNotNull { f ->
                val values = f.optJSONObject("values") ?: return@mapNotNull null
                val code = f.optString("code").takeIf { CODE.matches(it) } ?: return@mapNotNull null
                SavedFreeze(f.optLong("at"), FreezeFrame(f.optString("ecu"), code, values.keys().asSequence().mapNotNull { k ->
                    val b = values.optJSONArray(k) ?: return@mapNotNull null
                    k.toIntOrNull()?.let { pid -> pid to (0 until b.length()).map { b.optInt(it) and 0xFF } }
                }.toMap()))
            }.associateBy { it.frame.code }
            val ready = o.optJSONObject("ready")?.let { SavedReadiness(it.optLong("at"), readiness(it.optJSONArray("clear")), readiness(it.optJSONArray("trip"))) }
            val tries = o.optJSONObject("tries")?.let { t ->
                t.keys().asSequence().mapNotNull { k ->
                    val a = t.optJSONObject(k) ?: return@mapNotNull null
                    Outcome.entries.firstOrNull { it.name == a.optString("is") }?.let { k to Attempt(a.optLong("at"), it, a.optBoolean("full")) }
                }.toMap()
            }.orEmpty()
            return FaultLog(faults, reads, freeze, ready?.takeIf { it.sinceClear.isNotEmpty() }, tries, o.optJSONArray("ev").objects().mapNotNull(::ev))
        }

        private fun record(f: JSONObject): FaultRecord? {
            val code = f.optString("code").takeIf { CODE.matches(it) } ?: return null
            val first = f.optLong("first").takeIf { it > 0 } ?: return null
            val kinds = f.optJSONObject("kinds")?.let { ks ->
                ks.keys().asSequence().mapNotNull { k ->
                    val t = ks.optJSONObject(k) ?: return@mapNotNull null
                    val p = Presence.entries.firstOrNull { it.name == t.optString("is") } ?: return@mapNotNull null
                    val e = t.optJSONArray("ecus")
                    FaultKind.of(k)?.let { it to KindTrack(p, if (e == null) emptySet() else (0 until e.length()).map { i -> e.optString(i) }.toSet(), t.optLong("at")) }
                }.toMap()
            }.orEmpty()
            val events = f.optJSONArray("events").objects().mapNotNull { e ->
                FaultEventType.of(e.optString("type"))?.let { FaultEvent(it, e.optLong("at"), e.km("km")) }
            }.ifEmpty { listOf(FaultEvent(FaultEventType.SEEN, first)) }
            return FaultRecord(code, first, maxOf(first, f.optLong("last")), f.km("firstKm"), f.km("lastKm"),
                f.optLong("before").takeIf { it > 0 }, f.optInt("returns").coerceAtLeast(0), kinds, trim(events))
        }

        private fun ev(e: JSONObject): SavedEv? {
            val at = e.optLong("at").takeIf { it > 0 } ?: return null
            fun numbers(k: String) = e.optJSONObject(k)?.let { m -> m.keys().asSequence().associateWith { m.optDouble(it) }.filterValues { it.isFinite() } }.orEmpty()
            return SavedEv(at, numbers("v").filterKeys { it in EV }, numbers("c").mapNotNull { (n, v) -> n.toIntOrNull()?.let { it to v } }.toMap().toSortedMap(), e.km("km"))
        }

        private fun readiness(a: JSONArray?): List<Readiness> = a.objects().map { e ->
            val done = e.optJSONObject("done")
            Readiness(e.optString("ecu"), e.optBoolean("mil"), e.optInt("count"), e.optBoolean("diesel"),
                Monitor.entries.filter { done?.has(it.name) == true }.associateWith { done!!.optBoolean(it.name) })
        }
    }
}
