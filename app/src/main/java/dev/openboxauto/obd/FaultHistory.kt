package dev.openboxauto.obd

import android.content.Context
import dev.openboxauto.CarKm
import dev.openboxauto.Diag
import dev.openboxauto.Garage
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Callable
import kotlin.math.roundToInt

/**
 * Storico dei guasti per auto del garage: un file JSON ciascuna in obd_history/auto/faults/<id auto>.json,
 * quello del simulatore in obd_history/sim/faults/. Le regole stanno in [FaultLog]; qui l'aggancio alle
 * letture di [Obd] e i file, sul thread di [ObdHistory]. Dentro ci sono codici, date e valori del
 * motore: ne' telaio ne' targa.
 */
object FaultHistory {
    const val KEY_ON = "obd_fault_history"
    /** «Visto l'ultima volta» cambia a ogni lettura: senza novita' si scrive ogni tanto. */
    private const val SAVE_MS = 60_000L
    private const val KM_FRESH_MS = 12 * 3_600_000L
    private val CAR = Regex("[A-Za-z0-9-]{1,64}")

    fun enabled(context: Context) = ObdHistory.prefs(context).getBoolean(KEY_ON, true)
    fun setEnabled(context: Context, on: Boolean) {
        ObdHistory.prefs(context).edit().putBoolean(KEY_ON, on).apply()
        if (!on) live = null
        Diag.log("Storico dei guasti: ${if (on) "acceso" else "spento"}")
    }

    // Solo sul thread di ObdHistory.
    private var log = FaultLog()
    private var key = ""
    private var simulated = false
    private var savedAt = 0L
    private var dirty = false

    /** Storico dell'auto collegata, per la pagina delle anomalie; null finche' non se ne leggono i codici. */
    @Volatile
    var live: FaultLog? = null
        private set

    /** Collegamento nuovo: potrebbe essere un'altra auto. */
    internal fun onLink() { live = null }

    /** Codici letti in uno stesso giro; [declared] = quanti ne dichiara il PID 01. */
    internal fun onRead(context: Context, car: String, sim: Boolean, lists: Map<FaultKind, CodeList>, declared: Int? = null) {
        change(context, car, sim) { it.onRead(lists, now(), km(context, car, sim), declared) }
    }

    internal fun onClear(context: Context, car: String, sim: Boolean) = change(context, car, sim) { it.onClear(now(), km(context, car, sim)) }

    /** Il resto della diagnosi: serve al rapporto anche quando l'auto non e' collegata. */
    internal fun onDiagnosis(context: Context, car: String, sim: Boolean, freeze: FreezeFrames, clear: ReadinessList, trip: ReadinessList) =
        change(context, car, sim) { it.onFreeze(freeze, now()).onReadiness(clear, trip, now()) }

    /** Batteria di trazione: [values] come in [Obd.State], [cells] le ultime celle lette. */
    internal fun onEv(context: Context, car: String, sim: Boolean, values: Map<Int, Double>, cells: Map<Int, Double>) =
        change(context, car, sim) { l -> l.onEv(ObdPid.entries.mapNotNull { p -> values[p.pid]?.let { p.name to it } }.toMap(), cells, now(), km(context, car, sim)) }

    private fun now() = System.currentTimeMillis()

    /** Chilometri dell'auto adesso, null se non si sanno. Una lettura non di oggi vale solo come indicazione. */
    private fun km(context: Context, car: String, sim: Boolean): Odometer? =
        CarKm.of(context, if (sim) CarKm.SIM else car)?.let { Odometer(it.km.roundToInt(), it.origin != CarKm.Origin.CAR || now() - it.at > KM_FRESH_MS) }

    private fun change(context: Context, car: String, sim: Boolean, edit: (FaultLog) -> FaultLog) {
        if (!enabled(context)) return
        val app = context.applicationContext
        ObdHistory.run("storico dei guasti") {
            use(app, car, sim)
            val old = log
            log = edit(old)
            live = log
            if (log == old) return@run
            dirty = true
            val news = log.faults.size != old.faults.size || log.reads.keys != old.reads.keys || log.freeze.keys != old.freeze.keys ||
                (log.readiness == null) != (old.readiness == null) || log.ev != old.ev ||
                log.tries.mapValues { it.value.copy(at = 0) } != old.tries.mapValues { it.value.copy(at = 0) } || log.faults.any { (c, r) -> old.faults[c]?.events != r.events }
            if (news) log.faults.values.filter { old.faults[it.code]?.events != it.events }.forEach { r ->
                Diag.log("OBD: storico dei guasti: ${r.code} ${r.events.last().type.key}")
            }
            if (news || now() - savedAt >= SAVE_MS) save(app)
        }
    }

    /** Passa allo storico di [car], scrivendo prima quello aperto. */
    private fun use(context: Context, car: String, sim: Boolean) {
        if (car == key && sim == simulated) return
        save(context)
        log = read(file(context, car, sim))
        key = car; simulated = sim; savedAt = 0L; dirty = false
    }

    private fun save(context: Context) {
        if (!dirty || key.isEmpty()) return
        write(file(context, key, simulated), log)
        dirty = false
        savedAt = now()
    }

    private fun write(f: File, l: FaultLog) {
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        tmp.writeText(l.toJson().toString())
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private fun dir(context: Context, sim: Boolean) = File(ObdHistory.root(context, sim), "faults")
    private fun file(context: Context, car: String, sim: Boolean) = File(dir(context, sim), "${car.also { require(CAR.matches(it)) }}.json")

    private fun read(f: File): FaultLog {
        if (!f.exists()) return FaultLog()
        return runCatching { FaultLog.fromJson(JSONObject(f.readText())) }.getOrElse {
            Diag.error("storico dei guasti illeggibile", it)
            f.renameTo(File(f.path + ".bad")) // non si riscrive sopra
            FaultLog()
        }
    }

    /** Legge lo storico di un'auto e lo passa a [done] sul thread di [ObdHistory]. */
    fun load(context: Context, car: String, sim: Boolean, done: (FaultLog) -> Unit) {
        val app = context.applicationContext
        ObdHistory.run("storico dei guasti") {
            done(if (car == key && sim == simulated) log.also { save(app) } else read(file(app, car, sim)))
        }
    }

    /** Cancella lo storico di un'auto (dopo la conferma nella schermata, o auto tolta dal garage). */
    fun clear(context: Context, car: String, sim: Boolean, done: () -> Unit = {}) {
        val app = context.applicationContext
        ObdHistory.run("storico dei guasti") {
            if (car == key && sim == simulated) { log = FaultLog(); key = ""; dirty = false; live = null }
            file(app, car, sim).delete()
            Diag.log("Storico dei guasti cancellato")
            done()
        }
    }

    // ---- backup ----

    fun any(context: Context): Boolean = dir(context, false).listFiles().orEmpty().any { it.name.endsWith(".json") }

    /** Gli storici delle auto vere, per id; aspetta le scritture in corso (non dal thread principale). */
    fun all(context: Context): Map<String, FaultLog> = ObdHistory.io.submit(Callable {
        save(context)
        dir(context, false).listFiles().orEmpty().filter { it.name.endsWith(".json") }
            .associate { it.name.removeSuffix(".json") to read(it) }.filter { (id, l) -> CAR.matches(id) && (l.faults.isNotEmpty() || l.ev.isNotEmpty()) }
    }).get()

    /** Unisce gli storici di un backup a quelli del telefono, solo per le auto che nel garage ci sono; restituisce quante. */
    fun restore(context: Context, logs: Map<String, FaultLog>): Int {
        val cars = Garage.cars(context).map { it.id }.toSet()
        return ObdHistory.io.submit(Callable {
            save(context)
            val mine = logs.filterKeys { it in cars && CAR.matches(it) }
            for ((id, l) in mine) file(context, id, false).let { write(it, read(it).merge(l)) }
            key = "" // quello aperto si rilegge
            live = null
            mine.size
        }).get()
    }
}
