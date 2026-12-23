package dev.openboxauto

import android.content.Context
import org.json.JSONArray
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.ZoneId

/**
 * Registro dei rifornimenti delle auto del [Garage]: un file JSON per auto in files/refuels/<id auto>.json, fuori dalle
 * preferenze (nel backup entra con la sua casella e al ripristino si unisce). I conti stanno in [RefuelMath].
 *
 * Qui sta anche la correzione della stima dell'OBD: la accende l'utente ([setFix]), il fattore viene da
 * [RefuelCheck] e si rifa' a ogni cambio del registro. Lo applica solo la scheda Consumi
 * ([dev.openboxauto.obd.FuelData]); viaggio dei consumi e diario restano con la stima com'e'.
 */
object Refuels {
    /** Valore di [Garage.Car.fuel] per un'auto elettrica: niente pieni. */
    const val ELECTRIC = "electric"
    /** Correzione accesa dall'utente per l'auto. */
    const val FIX_PREFIX = "refuel_fix_"
    /** Fattore calcolato: stato, fuori dal backup. */
    const val FACTOR_PREFIX = "refuel_factor_"

    private val CAR = Regex("[A-Za-z0-9-]{1,64}")

    private fun dir(context: Context) = File(context.filesDir, "refuels")
    private fun file(context: Context, carId: String) = File(dir(context), "${carId.also { require(CAR.matches(it)) }}.json")

    /** L'auto ha un serbatoio. */
    fun fits(car: Garage.Car): Boolean = car.fuel != ELECTRIC

    // ---- registro ----

    @Synchronized
    fun load(context: Context, carId: String): List<Refuel> {
        val f = file(context, carId)
        if (!f.exists()) return emptyList()
        return runCatching { Refuel.listFromJson(JSONArray(f.readText())) }.getOrElse {
            Diag.error("registro dei rifornimenti illeggibile", it)
            f.renameTo(File(f.path + ".bad")) // non si riscrive sopra
            emptyList()
        }
    }

    fun summary(context: Context, carId: String): RefuelSummary = RefuelSummary.of(load(context, carId), ZoneId.systemDefault())

    private fun write(context: Context, carId: String, list: List<Refuel>) {
        val f = file(context, carId)
        if (list.isEmpty()) { f.delete(); return }
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        tmp.writeText(Refuel.listToJson(list).toString())
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    /** Aggiunge il rifornimento o riscrive quello con lo stesso id. */
    @Synchronized
    fun put(context: Context, carId: String, r: Refuel, now: Long = System.currentTimeMillis()) {
        write(context, carId, load(context, carId).filter { it.id != r.id } + r.copy(edited = now))
        Diag.log("Rifornimenti: uno salvato")
        refreshFactor(context, carId)
    }

    @Synchronized
    fun delete(context: Context, carId: String, id: String) {
        write(context, carId, load(context, carId).filter { it.id != id })
        Diag.log("Rifornimenti: uno eliminato")
        refreshFactor(context, carId)
    }

    /** Auto tolta dal garage. */
    @Synchronized
    fun clear(context: Context, carId: String) {
        if (CAR.matches(carId)) file(context, carId).delete()
        LauncherPrefs.prefs(context).edit().remove(FIX_PREFIX + carId).remove(FACTOR_PREFIX + carId).apply()
        RefuelReminder.forget(context, carId)
    }

    // ---- correzione della stima ----

    fun check(context: Context, carId: String, s: RefuelSummary = summary(context, carId)): RefuelCheck {
        val from = s.good.takeLast(RefuelCheck.MAX_STRETCHES).firstOrNull()?.from?.at ?: return RefuelCheck.of(emptyList(), emptyList())
        // Un giorno prima: un viaggio cominciato prima del pieno conta per la sua parte.
        val trips = runCatching { TripLog.store(context).trips(from = from - 86_400_000L) }
            .onFailure { Diag.error("viaggi per il confronto dei consumi", it) }.getOrDefault(emptyList())
        return RefuelCheck.of(s.stretches, trips.filter { it.carId == carId })
    }

    fun fixOn(context: Context, carId: String): Boolean = LauncherPrefs.prefs(context).getBoolean(FIX_PREFIX + carId, false)

    fun setFix(context: Context, carId: String, on: Boolean) {
        LauncherPrefs.prefs(context).edit().apply { if (on) putBoolean(FIX_PREFIX + carId, true) else remove(FIX_PREFIX + carId) }.apply()
        Diag.log("Consumi: correzione della stima ${if (on) "accesa" else "spenta"}")
        refreshFactor(context, carId)
    }

    /** Fattore da applicare alla stima dell'auto; null = nessuna correzione. */
    fun factor(context: Context, carId: String): Double? =
        LauncherPrefs.prefs(context).getFloat(FACTOR_PREFIX + carId, 0f).toDouble().takeIf { it > 0 }

    fun refreshFactor(context: Context, carId: String, check: RefuelCheck? = null) {
        val f = if (fixOn(context, carId)) (check ?: check(context, carId)).factor else null
        LauncherPrefs.prefs(context).edit().apply { if (f == null) remove(FACTOR_PREFIX + carId) else putFloat(FACTOR_PREFIX + carId, f.toFloat()) }.apply()
    }

    // ---- backup ----

    @Synchronized
    fun all(context: Context): Map<String, List<Refuel>> = dir(context).listFiles().orEmpty().filter { it.name.endsWith(".json") }
        .map { it.name.removeSuffix(".json") }.filter { CAR.matches(it) }.associateWith { load(context, it) }.filterValues { it.isNotEmpty() }

    fun any(context: Context): Boolean = all(context).isNotEmpty()

    /** Le due copie insieme; dello stesso rifornimento resta quella modificata per ultima. */
    fun merge(here: List<Refuel>, saved: List<Refuel>): List<Refuel> =
        (here + saved).groupBy { it.id }.map { (_, l) -> l.maxByOrNull { it.edited }!! }

    /** Unisce i registri di un backup, solo per le auto che nel garage ci sono; restituisce quanti rifornimenti si sono aggiunti. */
    @Synchronized
    fun restore(context: Context, saved: Map<String, List<Refuel>>): Int {
        var added = 0
        val cars = Garage.cars(context).map { it.id }.filter { CAR.matches(it) }
        for (id in cars) {
            saved[id]?.let { list ->
                val here = load(context, id)
                val all = merge(here, list)
                added += all.size - here.size
                write(context, id, all)
            }
            refreshFactor(context, id)
        }
        return added
    }
}
