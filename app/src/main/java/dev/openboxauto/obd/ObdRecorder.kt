package dev.openboxauto.obd

import android.content.Context
import android.os.SystemClock
import dev.openboxauto.Diag
import dev.openboxauto.OpenBoxApp
import dev.openboxauto.RecordService
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ScheduledFuture

/**
 * Registrazione dei valori OBD con il loro orario ([ObdRecFile]), a mano o a ogni viaggio. Scrive cio' che
 * [Obd] legge comunque; in piu' chiede i giri e, a turno, gli altri valori solo nel tempo che avanza
 * in ogni giro ([Obd.spare]), quindi velocita' e lancette vanno come prima. Conti e scritture stanno sul
 * thread di [ObdHistory]; quello che arriva qui dal principale sono solo gli avvii e gli arresti.
 *
 * Spazio: oltre il limite scelto si cancellano le registrazioni piu' vecchie non segnate «da tenere»
 * ([ObdRecRetention]); la regola e' scritta nella schermata ([dev.openboxauto.ObdRecordingsActivity]).
 */
object ObdRecorder {
    const val KEY_AUTO = "obd_rec_auto"
    const val KEY_LIMIT = "obd_rec_limit_mb"
    val LIMITS_MB = listOf(50, 100, 250, 500)
    private const val DEFAULT_LIMIT_MB = 100
    private const val TAG = "registrazione"
    private const val TICK_MS = 5_000L
    private const val PRUNE_MS = 60_000L
    /** A mano e senza dati da cosi' tanto (auto spenta, telefono lontano): si ferma da sola. */
    private const val IDLE_MS = 3 * 60_000L
    /** Piu' corta di cosi' non serve a niente. */
    private const val MIN_MS = 5_000L
    /** Sotto questo spazio libero sul telefono non si scrive. */
    private const val MIN_FREE = 200L * 1024 * 1024

    enum class Problem { NONE, FULL, NO_SPACE, WRITE }

    data class Status(
        val recording: Boolean = false,
        val manual: Boolean = false,
        /** Ora di inizio, 0 finche' non arriva la prima lettura. */
        val start: Long = 0,
        val values: Int = 0,
        val bytes: Long = 0,
        val problem: Problem = Problem.NONE,
    )

    @Volatile var status = Status()
        private set
    val active: Boolean get() = status.recording

    /** Riga dell'elenco. [seconds100]: il miglior 0-100 e il suo errore, null se non c'e'. */
    data class Entry(
        val name: String, val start: Long, val car: String, val bytes: Long, val keep: Boolean, val open: Boolean,
        val durationMs: Long, val values: Int, val newCodes: Int, val best100: Pair<Double, Double>?,
    )

    fun auto(context: Context) = ObdHistory.prefs(context).getBoolean(KEY_AUTO, false)

    fun setAuto(context: Context, on: Boolean) {
        ObdHistory.prefs(context).edit().putBoolean(KEY_AUTO, on).apply()
        Diag.log("Registrazione OBD a ogni viaggio: ${if (on) "accesa" else "spenta"}")
        if (on && session && !active) start(context, manual = false)
    }

    fun limitMb(context: Context) = ObdHistory.prefs(context).getInt(KEY_LIMIT, DEFAULT_LIMIT_MB)

    fun setLimitMb(context: Context, mb: Int) {
        ObdHistory.prefs(context).edit().putInt(KEY_LIMIT, mb).apply()
        val app = context.applicationContext
        ObdHistory.run("spazio delle registrazioni") { for (sim in listOf(false, true)) prune(app, sim) }
    }

    // ---- avvio e arresto (thread principale) ----

    private var session = false
    /** [status] cambia dal principale e dal thread di scrittura. */
    private val lock = Any()

    fun onSessionStart(context: Context) {
        session = true
        if (auto(context) && !active && Obd.configured(context)) start(context, manual = false)
    }

    /** Fine del viaggio: quella automatica finisce, quella a mano quando smettono i dati. */
    fun onSessionStop() {
        session = false
        if (active && !status.manual) stop()
    }

    fun start(context: Context, manual: Boolean) {
        val app = context.applicationContext
        synchronized(lock) {
            if (active) return
            status = Status(recording = true, manual = manual)
        }
        Obd.spare = RINGS
        Obd.acquire(TAG, pids = setOf(ObdPid.SPEED), watch = Obd.Watch(emptyList(), faults = true))
        // Con Android Auto ci pensa lui a tenere viva l'app.
        if (manual) RecordService.start(app)
        Diag.log("Registrazione OBD: avviata ${if (manual) "a mano" else "col viaggio"}")
        ObdHistory.run("registrazione OBD") {
            dataAt = SystemClock.elapsedRealtime()
            tick?.cancel(false)
            tick = ObdHistory.every(TICK_MS, "registrazione OBD") { onTick(app) }
        }
    }

    fun stop(problem: Problem = Problem.NONE) {
        synchronized(lock) {
            if (!active) return
            status = Status(problem = problem)
        }
        Obd.spare = emptyList()
        Obd.release(TAG)
        RecordService.stop()
        val app = OpenBoxApp.instance
        ObdHistory.run("registrazione OBD") {
            // Fermata e riavviata subito: il controllo ormai e' di quella nuova.
            if (!active) { tick?.cancel(false); tick = null }
            close(app)
        }
    }

    /**
     * Anelli delle letture in piu': i giri sempre, uno a turno fra quelli che cambiano in fretta, uno
     * a turno fra gli altri.
     */
    private val RINGS = listOf(
        listOf(ObdPid.RPM),
        listOf(ObdPid.LOAD, ObdPid.THROTTLE, ObdPid.MAP),
        // Senza questi, spessi, il consumo del viaggio non si puo' calcolare.
        listOf(ObdPid.FUEL_RATE, ObdPid.FUEL_MASS, ObdPid.MAF),
    ) + (ObdPid.entries - setOf(ObdPid.SPEED, ObdPid.RPM, ObdPid.LOAD, ObdPid.THROTTLE, ObdPid.MAP, ObdPid.FUEL_RATE, ObdPid.FUEL_MASS, ObdPid.MAF))
        // Due alla volta: le auto recenti ne danno decine.
        .withIndex().groupBy({ it.index % 2 }, { it.value }).values

    // ---- scrittura (thread di ObdHistory) ----

    private class Open(val file: File, val sim: Boolean, val car: String, val out: BufferedOutputStream,
        val writer: ObdRecFile.Writer, val startElapsed: Long, val start: Long) {
        val seen = HashMap<Int, Long>()
        var values = 0
        var lastT = 0L
        var gap = false
        /** Codici gia' scritti; null = non ancora letti. */
        var codes: Set<String>? = null
    }

    private var open: Open? = null
    private var tick: ScheduledFuture<*>? = null
    private var dataAt = 0L
    private var prunedAt = 0L

    internal fun onState(context: Context, s: Obd.State, sim: Boolean, clock: Long) {
        if (!active) return
        if (s.status != Obd.Status.CONNECTED) {
            open?.let { o ->
                if (!o.gap && o.values > 0) {
                    o.gap = true
                    write { o.writer.gap(o.lastT) }
                }
            }
            return
        }
        val car = ObdHistory.carKey(context, sim)
        open?.let { if (it.sim != sim || it.car != car) close(context) } // altra auto, altra registrazione
        val o = open ?: run {
            // Solo letture fatte da quando si registra, non quelle rimaste dallo stato di prima.
            val from = s.readAt.values.filter { it >= dataAt }.minOrNull() ?: return
            open(context, sim, car, FuelType.ofSae(s.fuelType)?.key.orEmpty(), from, from + clock) ?: return
        }
        val fresh = s.readAt.filter { (pid, at) -> at >= o.startElapsed && at > (o.seen[pid] ?: 0L) && pid in s.values }
        if (fresh.isNotEmpty()) {
            dataAt = SystemClock.elapsedRealtime()
            o.gap = false
            write {
                for ((pid, at) in fresh.entries.sortedBy { it.value }) {
                    o.seen[pid] = at
                    o.lastT = at - o.startElapsed
                    o.writer.value(o.lastT, pid, s.values.getValue(pid))
                    o.values++
                }
            }
        }
        val codes = s.dtcs?.toSet()
        if (codes != null) {
            val known = o.codes
            val add = codes - known.orEmpty()
            if (add.isNotEmpty()) {
                val t = SystemClock.elapsedRealtime() - o.startElapsed
                write { add.sorted().forEach { o.writer.code(t, it, isNew = known != null) } }
                o.lastT = maxOf(o.lastT, t)
            }
            o.codes = known.orEmpty() + codes
        }
        synchronized(lock) { if (status.recording) status = status.copy(start = o.start, values = o.values, bytes = o.writer.bytes) }
    }

    private fun write(block: () -> Unit) {
        try { block() } catch (e: java.io.IOException) {
            Diag.error("registrazione OBD", e)
            stop(Problem.WRITE)
        }
    }

    private fun open(context: Context, sim: Boolean, car: String, fuel: String, elapsed: Long, start: Long): Open? {
        val dir = dir(context, sim).apply { mkdirs() }
        if (dir.usableSpace < MIN_FREE) { stop(Problem.NO_SPACE); return null }
        if (ObdRecRetention.full(items(dir), limit(context))) { stop(Problem.FULL); return null }
        prune(context, sim)
        val f = File(dir, "$start.ocs")
        return try {
            val out = BufferedOutputStream(FileOutputStream(f), 8192)
            Open(f, sim, car, out, ObdRecFile.Writer(out, ObdRecFile.Header(start, car, fuel)), elapsed, start).also { open = it }
        } catch (e: java.io.IOException) {
            Diag.error("registrazione OBD", e)
            stop(Problem.WRITE)
            null
        }
    }

    private fun onTick(context: Context) {
        val now = SystemClock.elapsedRealtime()
        open?.let { o -> write { o.out.flush() } }
        if (!active) return
        if (status.manual && now - dataAt > IDLE_MS) {
            Diag.log("Registrazione OBD: nessun dato da ${IDLE_MS / 60_000} minuti, fermata")
            stop()
            return
        }
        val o = open ?: return
        if (now - prunedAt < PRUNE_MS) return
        prunedAt = now
        prune(context, o.sim)
        val items = items(o.file.parentFile!!)
        when {
            o.file.usableSpace < MIN_FREE -> stop(Problem.NO_SPACE)
            // Non resta niente da cancellare: ci sono solo quelle da tenere e questa.
            items.sumOf { it.bytes } > limit(context) -> stop(Problem.FULL)
        }
    }

    private fun close(context: Context) {
        val o = open ?: return
        open = null
        runCatching { o.out.close() }.onFailure { Diag.error("registrazione OBD", it) }
        if (o.lastT < MIN_MS) {
            o.file.delete()
            Diag.log("Registrazione OBD: troppo corta, non salvata")
            return
        }
        summarize(o.file)
        prune(context, o.sim)
        Diag.log("Registrazione OBD: ${o.lastT / 1000} s, ${o.values} valori, ${o.file.length() / 1024} KB")
    }

    private fun limit(context: Context) = limitMb(context) * 1024L * 1024

    // ---- file ----

    private fun dir(context: Context, sim: Boolean) = File(ObdHistory.root(context, sim), "rec")
    private fun keepMark(f: File) = File(f.path.dropLast(4) + ".keep")
    private fun summaryFile(f: File) = File(f.path.dropLast(4) + ".txt")

    private fun files(dir: File) = dir.listFiles { f -> f.name.matches(NAME) }.orEmpty().sortedByDescending { startOf(it) }
    private fun startOf(f: File) = f.name.dropLast(4).toLong()

    private fun items(dir: File) = files(dir).map {
        ObdRecRetention.Item(it.name, startOf(it), it.length(), keepMark(it).exists(), it == open?.file)
    }

    private fun prune(context: Context, sim: Boolean) {
        val dir = dir(context, sim)
        for (i in ObdRecRetention.toDelete(items(dir), limit(context))) {
            remove(File(dir, i.name))
            Diag.log("Registrazione OBD: cancellata la piu' vecchia (${i.bytes / 1024} KB) per il limite di spazio")
        }
    }

    private fun remove(f: File) {
        f.delete()
        summaryFile(f).delete()
        keepMark(f).delete()
    }

    /** Riassunto accanto al file, per non rileggerlo a ogni apertura dell'elenco. */
    private fun summarize(f: File): List<String> {
        val r = f.inputStream().use { ObdRecFile.read(it) }
        val best = ZeroTo100Calc.find(r).minByOrNull { it.seconds }
        val s = listOf("1", r.durationMs, r.series.values.sumOf { it.size }, r.codes.count { it.isNew },
            best?.seconds ?: "", best?.error ?: "").map { it.toString() }
        summaryFile(f).writeText(s.joinToString(";"))
        return s
    }

    fun list(context: Context, sim: Boolean, done: (List<Entry>) -> Unit) {
        val app = context.applicationContext
        ObdHistory.run("elenco delle registrazioni") {
            done(files(dir(app, sim)).mapNotNull { f ->
                runCatching {
                    val car = f.inputStream().use { ObdRecFile.header(it) }.car
                    val isOpen = f == open?.file
                    val s = if (isOpen) null
                        else summaryFile(f).takeIf { it.exists() }?.readText()?.split(";")?.takeIf { it.size == 6 && it[0] == "1" } ?: summarize(f)
                    Entry(f.name, startOf(f), car, f.length(), keepMark(f).exists(), isOpen,
                        s?.get(1)?.toLong() ?: 0, s?.get(2)?.toInt() ?: 0, s?.get(3)?.toInt() ?: 0,
                        s?.get(4)?.toDoubleOrNull()?.let { sec -> s[5].toDoubleOrNull()?.let { sec to it } })
                }.onFailure { Diag.log("Registrazione OBD illeggibile: ${it.message}") }.getOrNull()
            })
        }
    }

    fun load(context: Context, sim: Boolean, name: String, done: (ObdRecFile.Recording?) -> Unit) {
        val app = context.applicationContext
        ObdHistory.run("registrazione OBD") {
            done(runCatching { File(dir(app, sim), safe(name)).inputStream().use { ObdRecFile.read(it) } }
                .onFailure { Diag.error("lettura della registrazione", it) }.getOrNull())
        }
    }

    fun setKeep(context: Context, sim: Boolean, name: String, keep: Boolean) {
        val app = context.applicationContext
        ObdHistory.run("registrazione da tenere") {
            val m = keepMark(File(dir(app, sim), safe(name)))
            if (keep) m.createNewFile() else m.delete()
        }
    }

    fun delete(context: Context, sim: Boolean, name: String, done: () -> Unit) {
        val app = context.applicationContext
        ObdHistory.run("registrazione cancellata") {
            val f = File(dir(app, sim), safe(name))
            if (f != open?.file) remove(f)
            done()
        }
    }

    /** Il file da mandare a un altro dispositivo, in [to]. */
    fun export(context: Context, sim: Boolean, name: String, to: File, done: (Boolean) -> Unit) {
        val app = context.applicationContext
        ObdHistory.run("registrazione da mandare") {
            done(runCatching { to.writeBytes(ObdRecFile.toOcs(File(dir(app, sim), safe(name)).readBytes())) }
                .onFailure { Diag.error("registrazione da mandare", it) }.isSuccess)
        }
    }

    enum class Import { DONE, ALREADY, BAD }

    /** Viaggi arrivati da un altro dispositivo, null se non si leggono. L'inizio, al millesimo, dice se ci sono gia'. */
    fun import(context: Context, sim: Boolean, files: List<ByteArray?>, done: (List<Import>) -> Unit) {
        val app = context.applicationContext
        ObdHistory.run("importazione delle registrazioni") { done(files.map { b -> import(dir(app, sim), b) }) }
    }

    private fun import(dir: File, bytes: ByteArray?): Import {
        val r = runCatching { ObdRecFile.read(bytes!!.inputStream()) }.getOrNull()
        if (r == null || r.series.isEmpty() || r.header.start !in 1..99_999_999_999_999L) return Import.BAD
        dir.mkdirs()
        if (files(dir).any { startOf(it) == r.header.start }) return Import.ALREADY
        val f = File(dir, "${r.header.start}.ocs")
        val part = File(f.path + ".parte")
        return try {
            part.writeBytes(ObdRecFile.toOcs(bytes!!))
            if (part.renameTo(f)) { summarize(f); Import.DONE } else Import.BAD
        } catch (e: java.io.IOException) {
            Diag.error("importazione", e)
            Import.BAD
        } finally { part.delete() }
    }

    private fun safe(name: String) = name.also { require(it.matches(NAME)) }
    private val NAME = Regex("[0-9]{1,15}\\.(ocs|obr)")
}
