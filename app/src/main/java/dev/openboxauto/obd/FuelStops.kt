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
     * Carburante dell'auto in uso: quello del garage, se no quello che dice l'auto collegata. Null
     * = nessuno l'ha detto: qui non si suppone benzina come per i consumi.
     */
    fun fuel(context: Context): FuelType? =
        FuelType.of(Garage.current(context)?.fuel) ?: FuelType.ofSae(Obd.state.fuelType)

    /** I dati servono: scheda accesa e un carburante che c'e' nei prezzi. Se no non si scarica niente. */
    fun wantsData(context: Context): Boolean = cardEnabled(context) && fuel(context)?.let { MimitData.covers(it) } == true

    // ---- cosa mostrare ----

    /** Cosa c'e', o cosa manca. */
    enum class Status { OK, NO_FUEL, NOT_COVERED, NO_PERMISSION, NO_POSITION, OUTSIDE, NO_NETWORK, DOWNLOADING, NO_DATA, READING, EMPTY }

    data class Result(
        val status: Status,
        val type: FuelType? = null,
        val stops: List<FuelStop> = emptyList(),
        /** Giorno dell'estrazione dei dati. */
        val day: LocalDate? = null,
    )

    private data class Ask(val type: FuelType, val byPrice: Boolean, val radius: Int, val lat: Double, val lon: Double, val stamp: Long, val today: LocalDate) {
        /** Stessa domanda: ferma, o spostata di cosi' poco che la risposta non cambia. */
        fun same(o: Ask?) = o != null && copy(lat = o.lat, lon = o.lon) == o && kmBetween(lat, lon, o.lat, o.lon) < SAME_KM
    }

    /** Distributori intorno a un punto, letti dalla copia [stamp]. */
    private class Around(val stamp: Long, val lat: Double, val lon: Double, val data: FuelStationData)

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
                val r = runCatching {
                    val near = around(app, ask)
                    val all = MimitData.stops(near.stations, type, ask.lat, ask.lon, ask.radius.toDouble(), ask.today)
                    val status = when {
                        all.isNotEmpty() -> Status.OK
                        near.stations.isEmpty() -> Status.OUTSIDE // Tunisi, Nizza, Zagabria: nel rettangolo ma non in Italia
                        else -> Status.EMPTY
                    }
                    Result(status, type, MimitData.rank(all, ask.byPrice, MAX), near.day)
                }.getOrElse { broken(app, it); Result(Status.NO_DATA, type) }
                main.post { busy = false; asked = ask; answer = r; changed() }
            }
        }
        // Intanto quella di prima, se e' per lo stesso carburante.
        return answer.takeIf { it.type == type } ?: Result(Status.READING, type)
    }

    /** [Ask], o lo [Status] che dice cosa manca. */
    private fun ask(context: Context, type: FuelType): Any {
        if (!MimitData.covers(type)) return Status.NOT_COVERED
        val pos = FuelPrices.position(context, POSITION_MS)
            ?: return if (FuelPrices.canLocate(context)) Status.NO_POSITION else Status.NO_PERMISSION
        if (!FuelPrices.inItaly(pos.first, pos.second)) return Status.OUTSIDE
        val stamp = FuelPrices.dataFile(context).lastModified()
        if (stamp == 0L) return when {
            FuelPrices.running -> Status.DOWNLOADING
            context.getSystemService(ConnectivityManager::class.java).activeNetwork == null -> Status.NO_NETWORK
            else -> Status.NO_DATA
        }
        return Ask(type, byPrice(context), radius(context), pos.first, pos.second, stamp, LocalDate.now())
    }

    /** I dintorni: si rilegge il file solo se e' cambiato o se ci si e' spostati di parecchio. */
    private fun around(context: Context, a: Ask): FuelStationData {
        around?.let { if (it.stamp == a.stamp && kmBetween(it.lat, it.lon, a.lat, a.lon) < MOVED_KM) return it.data }
        val data = GZIPInputStream(FuelPrices.dataFile(context).inputStream()).bufferedReader().use { MimitData.read(it, a.lat, a.lon, AROUND_KM) }
        around = Around(a.stamp, a.lat, a.lon, data)
        Diag.log("Distributori: letti i dintorni, ${data.stations.size} con prezzo (dati del ${data.day})")
        return data
    }

    /** Copia illeggibile: si toglie, cosi' la prossima volta si scarica di nuovo. */
    private fun broken(context: Context, e: Throwable) {
        Diag.error("distributori illeggibili", e)
        val file: File = FuelPrices.dataFile(context)
        file.delete()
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
                around(app, ask).let { MimitData.rank(MimitData.stops(it.stations, type, ask.lat, ask.lon, NEAREST_KM, ask.today), false, MAX) to it.day }
            }.getOrElse { broken(app, it); emptyList<FuelStop>() to null }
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
        val type = if (cardEnabled(context)) fuel(context) else null
        val ask = type?.let { ask(context, it) } as? Ask ?: return done(null)
        val app = context.applicationContext
        worker.execute {
            val stop = runCatching {
                MimitData.forLowFuel(MimitData.stops(around(app, ask).stations, ask.type, ask.lat, ask.lon,
                    ask.radius.coerceAtLeast(DEFAULT_RADIUS).toDouble(), ask.today))
            }.getOrElse { broken(app, it); null }
            main.post { done(stop) }
        }
    }
}
