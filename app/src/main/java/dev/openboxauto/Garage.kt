package dev.openboxauto

import android.content.Context
import android.content.SharedPreferences
import dev.openboxauto.obd.ObdPrefs
import dev.openboxauto.obd.ObdSource
import dev.openboxauto.obd.Vin
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * Garage: le auto dell'utente, una "in uso". Per ogni auto nome, targa, marca, modello, anno,
 * numero di telaio, adattatore OBD, scadenze (bollo, assicurazione, revisione, tagliando) e, per
 * la scheda Consumi, carburante, serbatoio e cilindrata.
 *
 * L'auto in uso da' marca e modello alla ricerca dei codici di errore e il suo adattatore OBD
 * alla scheda: cambiare auto cambia anche adattatore (se l'auto ne ha uno). Se l'adattatore
 * legge il telaio di un'altra auto del garage, si passa a quella da soli.
 *
 * Tutto in un JSON nelle preferenze ([KEY_CARS]): cosi' entra nel backup delle impostazioni.
 * Targa e telaio restano sul telefono.
 */
object Garage {
    const val KEY_CARS = "garage_cars"
    const val KEY_CURRENT = "garage_current"
    /** Giorni prima di una scadenza da cui la si segnala. */
    const val WARN_DAYS = 30L

    enum class Deadline(val json: String, val labelRes: Int) {
        TAX("tax", R.string.garage_tax),
        INSURANCE("insurance", R.string.garage_insurance),
        INSPECTION("inspection", R.string.garage_inspection),
        SERVICE("service", R.string.garage_service),
    }

    data class Car(
        val id: String = UUID.randomUUID().toString(),
        val name: String = "",
        val plate: String = "",
        val make: String = "",
        val model: String = "",
        val year: Int = 0,
        val vin: String = "",
        /** Adattatore OBD di quest'auto ([ObdSource.key]) e il suo nome; "" = quello attuale. */
        val obdSource: String = "",
        val obdName: String = "",
        val deadlines: Map<Deadline, LocalDate> = emptyMap(),
        /** Carburante per la scheda Consumi ([dev.openboxauto.obd.FuelType.key]); "" = quello detto dall'auto, [Refuels.ELECTRIC] = nessuno, o due insieme ([dev.openboxauto.obd.DualFuel.key]). */
        val fuel: String = "",
        /** Capacita' del serbatoio in litri (autonomia della scheda Consumi), 0 = non detta. */
        val tankL: Int = 0,
        /** Cilindrata in cm³: serve al consumo solo se l'auto non da' ne' consumo ne' flusso d'aria. */
        val engineCc: Int = 0,
        /** Manutenzione a chilometri e a tempo, oltre alle scadenze a data. */
        val upkeep: List<Upkeep> = emptyList(),
    ) {
        /** Nome da mostrare: quello dato, se no marca e modello, se no la targa. */
        fun title(context: Context): String = name.ifBlank {
            listOf(make.ifEmpty { Vin.decode(vin)?.make.orEmpty() }, model).filter { it.isNotEmpty() }.joinToString(" ")
                .ifEmpty { plate.ifEmpty { context.getString(R.string.garage_unnamed) } }
        }

        /** Marca e anno: quelli scritti, se no quelli del telaio. */
        val effectiveMake: String get() = make.ifEmpty { Vin.decode(vin)?.make.orEmpty() }
        val effectiveYear: Int get() = year.takeIf { it > 0 } ?: Vin.decode(vin)?.year ?: 0

        fun toJson(): JSONObject = JSONObject().apply {
            put("id", id); put("name", name); put("plate", plate); put("make", make); put("model", model)
            put("year", year); put("vin", vin); put("obd", obdSource); put("obdName", obdName)
            put("deadlines", JSONObject().apply { deadlines.forEach { (k, v) -> put(k.json, v.toString()) } })
            put("fuel", fuel); put("tank", tankL); put("cc", engineCc)
            put("upkeep", JSONArray().apply { upkeep.forEach { put(it.toJson()) } })
        }

        companion object {
            fun fromJson(o: JSONObject): Car {
                val dl = o.optJSONObject("deadlines")
                val deadlines = Deadline.entries.mapNotNull { d ->
                    dl?.optString(d.json)?.takeIf { it.isNotEmpty() }
                        ?.let { runCatching { d to LocalDate.parse(it) }.getOrNull() }
                }.toMap()
                return Car(
                    id = o.optString("id").ifEmpty { UUID.randomUUID().toString() },
                    name = o.optString("name"), plate = o.optString("plate"), make = o.optString("make"),
                    model = o.optString("model"), year = o.optInt("year"), vin = o.optString("vin"),
                    obdSource = o.optString("obd"), obdName = o.optString("obdName"), deadlines = deadlines,
                    fuel = o.optString("fuel"), tankL = o.optInt("tank"), engineCc = o.optInt("cc"),
                    upkeep = Upkeep.fromJson(o.optJSONArray("upkeep")),
                )
            }
        }
    }

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    fun cars(context: Context): List<Car> {
        migrate(context)
        val raw = prefs(context).getString(KEY_CARS, null) ?: return emptyList()
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(Car::fromJson) }
        }.getOrElse {
            Diag.error("garage illeggibile", it)
            emptyList()
        }
    }

    /** [also] scrive nella stessa modifica: garage e schermate per auto ([CarScreens]) cambiano insieme o per niente. */
    private fun save(context: Context, cars: List<Car>, current: String? = null, also: (SharedPreferences.Editor) -> Unit = {}) {
        val e = prefs(context).edit().putString(KEY_CARS, JSONArray().apply { cars.forEach { put(it.toJson()) } }.toString())
        if (current != null) e.putString(KEY_CURRENT, current)
        also(e)
        e.apply()
    }

    /** Auto in uso, con la sua schermata se ognuna ha la propria. */
    private fun use(context: Context, id: String) = synchronized(CarScreens) {
        val radios = CarScreens.radios(context)
        val e = prefs(context).edit().putString(KEY_CURRENT, id)
        CarScreens.switching(context, e, current(context)?.id, id)
        e.commit()
        CarScreens.changed(context, radios)
    }

    fun current(context: Context): Car? {
        val all = cars(context)
        val id = prefs(context).getString(KEY_CURRENT, null)
        return all.firstOrNull { it.id == id } ?: all.firstOrNull()
    }

    fun get(context: Context, id: String): Car? = cars(context).firstOrNull { it.id == id }

    /** Salva l'auto (nuova o cambiata). La prima auto diventa quella in uso. */
    fun put(context: Context, car: Car) {
        val all = cars(context)
        val list = if (all.any { it.id == car.id }) all.map { if (it.id == car.id) car else it } else all + car
        save(context, list, if (all.isEmpty()) car.id else null) { e ->
            if (all.isNotEmpty() && all.none { it.id == car.id }) CarScreens.added(context, e, car.id)
        }
    }

    fun remove(context: Context, id: String) {
        val list = cars(context).filter { it.id != id }
        synchronized(CarScreens) {
            val radios = CarScreens.radios(context)
            val current = current(context)?.id
            val next = list.firstOrNull()?.id
            save(context, list, if (current == id) next.orEmpty() else null) { e -> CarScreens.removed(context, e, id, next.takeIf { current == id }) }
            if (CarScreens.on(context)) CarScreens.freeWidgets(context)
            CarScreens.changed(context, radios)
        }
        dev.openboxauto.obd.BatteryHistory.clear(context, id, sim = false)
        CarKm.clear(context, id)
        Refuels.clear(context, id)
        dev.openboxauto.obd.FaultHistory.clear(context, id, sim = false)
        Diag.log("Garage: auto tolta, ne restano ${list.size}")
    }

    /** Cambia l'auto in uso; se ha un adattatore OBD suo, la scheda passa a quello. */
    fun switchTo(context: Context, id: String) {
        val car = get(context, id) ?: return
        use(context, id)
        Diag.log("Garage: auto in uso ${car.title(context)}")
        if (car.obdSource.isNotEmpty() && car.obdSource != ObdPrefs.source(context).key) {
            ObdPrefs.setSource(context, ObdSource.parse(car.obdSource), car.obdName)
        }
    }

    /** Cambia l'auto in uso (creandone una se il garage e' vuoto). */
    fun updateCurrent(context: Context, change: (Car) -> Car) {
        val car = current(context) ?: Car()
        put(context, change(car))
        if (prefs(context).getString(KEY_CURRENT, null).isNullOrEmpty()) prefs(context).edit().putString(KEY_CURRENT, car.id).apply()
    }

    /** Adattatore scelto nella configurazione OBD: e' quello dell'auto in uso. */
    fun onObdSourceChosen(context: Context, source: ObdSource, name: String) {
        if (cars(context).isEmpty()) return // senza garage nulla da ricordare
        updateCurrent(context) { it.copy(obdSource = source.key, obdName = name) }
    }

    /**
     * Telaio letto dall'adattatore: se e' di un'altra auto del garage si passa a quella; se
     * l'auto in uso non ne ha ancora uno, e' il suo; se no (garage vuoto o auto in uso con un
     * altro telaio) si aggiunge un'auto nuova e la si usa. Il telaio del simulatore non entra nel
     * garage: resterebbe sull'auto vera, che al primo collegamento sembrerebbe un'altra.
     */
    fun onVinRead(context: Context, vin: String, source: ObdSource) {
        if (source.kind == ObdSource.Kind.SIMULATOR) return
        val all = cars(context)
        val match = all.firstOrNull { it.vin == vin }
        val cur = current(context)
        when {
            match != null && match.id != cur?.id -> {
                Diag.log("Garage: telaio di ${match.title(context)}, passo a quell'auto")
                use(context, match.id)
            }
            match != null -> Unit
            cur == null -> {
                val d = Vin.decode(vin)
                put(context, Car(vin = vin, make = d?.make.orEmpty(), year = d?.year ?: 0,
                    obdSource = ObdPrefs.source(context).key, obdName = ObdPrefs.sourceName(context)))
                Diag.log("Garage: prima auto creata dal telaio (${d?.make ?: "costruttore ?"})")
            }
            cur.vin.isEmpty() -> put(context, cur.copy(vin = vin))
            else -> {
                // Telaio nuovo con un'auto in uso che ne ha un altro: e' un'altra auto, la si
                // aggiunge (con marca e anno del telaio e l'adattatore di adesso) e la si usa.
                val d = Vin.decode(vin)
                val car = Car(vin = vin, make = d?.make.orEmpty(), year = d?.year ?: 0,
                    obdSource = ObdPrefs.source(context).key, obdName = ObdPrefs.sourceName(context))
                put(context, car)
                use(context, car.id)
                Diag.log("Garage: telaio di un'auto nuova (${d?.make ?: "costruttore ?"}), aggiunta e in uso")
            }
        }
    }

    /** Giorni da oggi alla scadenza (negativi = scaduta). */
    fun daysLeft(date: LocalDate): Long = ChronoUnit.DAYS.between(LocalDate.now(), date)

    /** Scadenze passate o entro [WARN_DAYS] giorni, di tutte le auto: (auto, scadenza, data). */
    fun upcoming(context: Context): List<Triple<Car, Deadline, LocalDate>> =
        cars(context).flatMap { car -> car.deadlines.map { (d, date) -> Triple(car, d, date) } }
            .filter { daysLeft(it.third) <= WARN_DAYS }
            .sortedBy { it.third }

    /**
     * Prima versione: marca, modello, anno e telaio stavano in chiavi sole (una sola auto).
     * Diventano la prima auto del garage, una volta.
     */
    private fun migrate(context: Context) {
        val p = prefs(context)
        val keys = listOf("obd_make", "obd_model", "obd_year", "obd_vin")
        if (keys.none { p.contains(it) }) return
        if (!p.contains(KEY_CARS)) {
            val car = Car(make = p.getString("obd_make", null).orEmpty(), model = p.getString("obd_model", null).orEmpty(),
                year = p.getInt("obd_year", 0), vin = p.getString("obd_vin", null).orEmpty(),
                obdSource = p.getString(ObdPrefs.KEY_SOURCE, null).orEmpty(), obdName = p.getString(ObdPrefs.KEY_NAME, null).orEmpty())
            p.edit().putString(KEY_CARS, JSONArray().put(car.toJson()).toString()).putString(KEY_CURRENT, car.id).apply()
            Diag.log("Garage: auto della scheda OBD spostata nel garage")
        }
        p.edit().apply { keys.forEach { remove(it) } }.apply()
    }
}
