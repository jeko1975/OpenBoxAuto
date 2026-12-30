package dev.openboxauto.obd

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import dev.openboxauto.Diag
import dev.openboxauto.Garage
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.WidgetPrefs
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream

/**
 * I distributori piu' convenienti vicino a qui, per la scheda «Distributori» e per l'avviso del
 * carburante basso ([ObdAlerts]). I dati sono quelli che [FuelPrices] scarica gia' per il costo
 * del viaggio; qui si legge la copia sul telefono, su un thread a parte, e si tengono in memoria
 * solo i distributori dei dintorni. Le regole sono in [MimitData].
 */
object FuelStops {
    /** Id della scheda ([WidgetPrefs]). */
    const val CARD = "stations"
    private const val KEY_ORDER = "stations_order"
    private const val KEY_RADIUS = "stations_radius"

    /** Raggi proposti, km in linea d'aria. */
    val radii = listOf(5, 10, 20, 50)
    private const val DEFAULT_RADIUS = 10
    /** Quanti distributori al piu' mostra la scheda. */
    const val MAX = 5

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    fun byPrice(context: Context): Boolean = prefs(context).getString(KEY_ORDER, null) != "distance"
    fun setByPrice(context: Context, on: Boolean) = prefs(context).edit().putString(KEY_ORDER, if (on) "price" else "distance").apply()

    fun radius(context: Context): Int = prefs(context).getInt(KEY_RADIUS, DEFAULT_RADIUS).takeIf { it in radii } ?: DEFAULT_RADIUS
    fun setRadius(context: Context, km: Int) = prefs(context).edit().putInt(KEY_RADIUS, km).apply()

    /** Scheda accesa sull'auto o sul telefono. */
    fun cardEnabled(context: Context): Boolean =
        CARD in WidgetPrefs.enabledIds(context, false) || CARD in WidgetPrefs.enabledIds(context, true)

    /**
     * Carburante dell'auto in uso: quello del garage, se no quello che dice l'auto collegata, se no la benzina per
     * le plug-in che si riconoscono dal nome ([Ev.petrolPlugIn]). Null = nessuno l'ha detto: qui non si suppone
     * benzina come per i consumi.
     */
    fun fuel(context: Context): FuelType? =
        Garage.current(context).let { c ->
            FuelType.of(c?.fuel) ?: FuelType.ofSae(Obd.state.fuelType)
                ?: FuelType.PETROL.takeIf { c != null && c.fuel.isEmpty() && Ev.petrolPlugIn(c.make, c.model) }
        }

    /** Il carburante del serbatoio di cui l'auto da' il livello: a benzina e GPL e' la benzina. */
    fun tankFuel(context: Context): FuelType? = if (DualFuel.of(Garage.current(context)?.fuel)?.twoTanks == true) FuelType.PETROL else fuel(context)

    /** I dati servono: scheda accesa e un carburante che c'e' nei prezzi. Se no non si scarica niente. */
    fun wantsData(context: Context): Boolean = cardEnabled(context) && fuel(context)?.let { t -> FuelCountry.entries.any { t in it.fuels } } == true

    // ---- cosa mostrare ----

    /** Cosa c'e', o cosa manca. */
    enum class Status { OK, NO_FUEL, NOT_COVERED, NO_PERMISSION, NO_POSITION, OUTSIDE, NO_NETWORK, DOWNLOADING, NO_DATA, READING, EMPTY }

    data class Result(
        val status: Status,
        val type: FuelType? = null,
        val stops: List<FuelStop> = emptyList(),
        /** Giorno dell'estrazione dei dati. */
        val day: LocalDate? = null,
        /** Paese in cui si e', null dove i prezzi non ci sono. */
        val country: FuelCountry? = null,
    )

    /** [files]: le copie da leggere e di quando sono; [country] e' il paese in cui si e'. */
    private data class Ask(val type: FuelType, val petrol: PetrolChoice, val byPrice: Boolean, val radius: Int, val lat: Double, val lon: Double,
                           val country: FuelCountry?, val files: Map<FuelCountry, Long>, val today: LocalDate) {
        /** Stessa domanda: ferma, o spostata di cosi' poco che la risposta non cambia. */
        fun same(o: Ask?) = o != null && copy(lat = o.lat, lon = o.lon) == o && kmBetween(lat, lon, o.lat, o.lon) < SAME_KM
    }

    /** Distributori intorno a un punto, letti dalle copie [files]: al confine anche quelli dall'altra parte. */
    private class Around(val files: Map<FuelCountry, Long>, val lat: Double, val lon: Double, val data: Map<FuelCountry, FuelStationData>) {
        fun day(c: FuelCountry?) = data[c]?.day ?: data.values.maxOfOrNull { it.day }
        fun stops(a: Ask, km: Double) = data.values.flatMap { MimitData.stops(it.stations, a.type, a.lat, a.lon, km, a.today, a.petrol) }
    }

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "Distributori").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1 } }
    private val main = Handler(Looper.getMainLooper())
    // Solo thread principale.
    private var asked: Ask? = null
    private var answer = Result(Status.READING)
    private var busy = false
    // Solo worker.
    private var around: Around? = null

    /** Una posizione piu' vecchia di cosi' non dice piu' dove si e'. */
    private const val POSITION_MS = 60 * 60_000L
    private const val SAME_KM = 0.05
    /** Dintorni tenuti in memoria (il raggio piu' largo e un margine), e di quanto ci si sposta prima di rileggerli. */
    private const val AROUND_KM = 60.0
    private const val MOVED_KM = 9.0

    private fun kmBetween(lat: Double, lon: Double, lat2: Double, lon2: Double) =
        FuelStation(lat2, lon2, "", false, emptyList()).km(lat, lon)

    /**
     * Dalla scheda visibile, ogni secondo: l'ultima risposta, subito. Se la domanda e' cambiata
     * (strada fatta, dati nuovi, scelte) la ricalcola a parte e poi chiama [changed].
     */
    fun get(context: Context, changed: () -> Unit): Result {
        val type = fuel(context) ?: return Result(Status.NO_FUEL)
        val ask = when (val a = ask(context, type)) { is Ask -> a; is Status -> return Result(a, type); else -> return Result(Status.NO_DATA, type) }
        if (ask.same(asked)) return answer
        if (!busy) {
            busy = true
            val app = context.applicationContext
            worker.execute {
                val r = compute(app, ask)
                main.post { busy = false; asked = ask; answer = r; changed() }
            }
        }
        // Intanto quella di prima, se e' per lo stesso carburante.
        return answer.takeIf { it.type == type } ?: Result(Status.READING, type)
    }

    /** Sul worker. */
    private fun compute(app: Context, ask: Ask): Result = runCatching {
        val near = around(app, ask)
        val all = near.stops(ask, ask.radius.toDouble())
        val status = when {
            all.isNotEmpty() -> Status.OK
            ask.country == null || near.data.values.all { it.stations.isEmpty() } -> Status.OUTSIDE // Tunisi, Zagabria: nel rettangolo ma non in Italia
            else -> Status.EMPTY
        }
        Result(status, ask.type, MimitData.rank(all, ask.byPrice, MAX), near.day(ask.country), ask.country)
    }.getOrElse { Diag.error("distributori", it); Result(Status.NO_DATA, ask.type) }

    /**
     * Chiesto a voce: come la scheda, ma nell'ordine chiesto ([byPrice]), senza toccare quello scelto. Vale anche a scheda
     * spenta, coi dati che ci sono: non scarica niente. [done] sul thread principale.
     */
    fun find(context: Context, byPrice: Boolean, done: (Result) -> Unit) {
        val type = fuel(context) ?: return done(Result(Status.NO_FUEL))
        val ask = when (val a = ask(context, type)) { is Ask -> a.copy(byPrice = byPrice); is Status -> return done(Result(a, type)); else -> return done(Result(Status.NO_DATA, type)) }
        val app = context.applicationContext
        worker.execute { val r = compute(app, ask); main.post { done(r) } }
    }

    /** [Ask], o lo [Status] che dice cosa manca. */
    private fun ask(context: Context, type: FuelType): Any {
        if (FuelCountry.entries.none { type in it.fuels }) return Status.NOT_COVERED
        val pos = FuelPrices.position(context, POSITION_MS)
            ?: return if (FuelPrices.canLocate(context)) Status.NO_POSITION else Status.NO_PERMISSION
        val country = FuelCountries.here(context, pos.first, pos.second)
        if (country != null && type !in country.fuels) return Status.NOT_COVERED
        // Quelle degli altri paesi solo finche' hanno prezzi da mostrare.
        val oldest = System.currentTimeMillis() - MimitData.DROP_DAYS * 24 * 3_600_000L
        val files = FuelCountry.entries.associateWith { FuelPrices.dataFile(context, it).lastModified() }
            .filter { (c, at) -> at > 0L && (c == country || at > oldest) }
        if (country == null && files.isEmpty()) return Status.OUTSIDE
        if (country != null && !FuelPrices.has(context, country, type)) return when {
            FuelPrices.running -> Status.DOWNLOADING
            context.getSystemService(ConnectivityManager::class.java).activeNetwork == null -> Status.NO_NETWORK
            else -> Status.NO_DATA
        }
        return Ask(type, FuelCountries.petrol(context), byPrice(context), radius(context), pos.first, pos.second, country, files, LocalDate.now())
    }

    /** I dintorni: si rileggono i file solo se sono cambiati o se ci si e' spostati di parecchio. */
    private fun around(context: Context, a: Ask): Around {
        around?.let { if (it.files == a.files && kmBetween(it.lat, it.lon, a.lat, a.lon) < MOVED_KM) return it }
        val data = a.files.keys.mapNotNull { c -> read(context, c, a)?.let { c to it } }.toMap()
        if (a.country != null && a.country !in data) throw IOException("copia di ${a.country} illeggibile")
        Diag.log("Distributori: letti i dintorni, " + data.entries.joinToString { (c, d) -> "$c ${d.stations.size} con prezzo (dati del ${d.day})" })
        return Around(a.files, a.lat, a.lon, data).also { around = it }
    }

    /** Copia illeggibile: si toglie, cosi' la prossima volta si scarica di nuovo. */
    private fun read(context: Context, c: FuelCountry, a: Ask): FuelStationData? {
        val file: File = FuelPrices.dataFile(context, c)
        return runCatching { GZIPInputStream(file.inputStream()).bufferedReader().use { MimitData.read(it, a.lat, a.lon, AROUND_KM, c) } }
            .getOrElse { Diag.error("distributori illeggibili", it); file.delete(); null }
    }

    // ---- prezzo per il registro dei rifornimenti ----

    /**
     * I distributori intorno a qui, dal piu' vicino, e il giorno dei dati; lista vuota se manca la posizione o la copia.
     * Risponde sul thread principale. Vale anche a scheda spenta, coi dati che ci sono: non scarica niente.
     */
    fun nearest(context: Context, type: FuelType, done: (List<FuelStop>, LocalDate?) -> Unit) {
        val ask = ask(context, type) as? Ask ?: return done(emptyList(), null)
        val app = context.applicationContext
        worker.execute {
            val r = runCatching {
                around(app, ask).let { MimitData.rank(it.stops(ask, NEAREST_KM), false, MAX) to it.day(ask.country) }
            }.getOrElse { Diag.error("distributori", it); emptyList<FuelStop>() to null }
            main.post { done(r.first, r.second) }
        }
    }
    private const val NEAREST_KM = 5.0

    // ---- carburante basso ----

    /**
     * Il distributore da proporre nell'avviso ([MimitData.forLowFuel]), sul thread principale: null
     * se la scheda e' spenta o manca qualcosa, e allora l'avviso resta quello di sempre.
     */
    fun forLowFuel(context: Context, done: (FuelStop?) -> Unit) {
        val type = if (cardEnabled(context)) tankFuel(context) else null
        val ask = type?.let { ask(context, it) } as? Ask ?: return done(null)
        val app = context.applicationContext
        worker.execute {
            val stop = runCatching {
                MimitData.forLowFuel(around(app, ask).stops(ask, ask.radius.coerceAtLeast(DEFAULT_RADIUS).toDouble()))
            }.getOrElse { Diag.error("distributori", it); null }
            main.post { done(stop) }
        }
    }
}
