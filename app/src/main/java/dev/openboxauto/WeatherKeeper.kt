package dev.openboxauto

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.openboxauto.drive.DriveAlerts
import java.util.concurrent.Executors

/**
 * Tiene fresco il meteo: l'unico che lo scarica ([Weather.download]), quando lo dice [WeatherSchedule].
 *
 * - Con l'auto collegata ([start], [stop]: li chiama [dev.openboxauto.car.MotionMonitor]) anche se sullo
 *   schermo c'e' un'altra app, se la scheda Meteo e' fra quelle dell'auto o se serve all'avviso del ghiaccio.
 *   La posizione e' quella del viaggio ([onLocation]): nessun ascolto del GPS in piu'.
 * - Cruscotto e schermata Meteo, mentre si vedono, chiedono con [request]: stesso dato e stesse regole.
 *
 * Tutto sul thread principale, tranne lo scaricamento. Nel registro mai le coordinate.
 */
object WeatherKeeper {

    private const val TICK_MS = 30_000L
    /** La prima volta si lascia partire la sessione. */
    private const val FIRST_MS = 5_000L
    /** Prima del GPS vale l'ultima posizione nota, se non e' piu' vecchia di cosi'. */
    private const val LAST_KNOWN_MS = 60 * 60_000L

    private val main = Handler(Looper.getMainLooper())
    private val worker by lazy { Executors.newSingleThreadExecutor { Thread(it, "Meteo").apply { isDaemon = true } } }
    private val schedule = WeatherSchedule()
    private val listeners = mutableSetOf<() -> Unit>()

    private var app: Context? = null
    private var here: Location? = null
    private var downloads = 0

    /** Si sta scaricando. */
    var loading = false
        private set
    /** L'ultimo tentativo e' andato male. */
    var failed = false
        private set

    /** Chiamati quando arriva un dato nuovo, e quando non arriva. */
    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    // ---- sessione dell'auto ----

    private val tick = object : Runnable {
        override fun run() {
            val c = app ?: return
            runCatching { onTick(c) }.onFailure { Diag.error("aggiornamento del meteo", it) }
            main.postDelayed(this, TICK_MS)
        }
    }

    fun start(context: Context, session: Any) {
        if (!schedule.open(session)) return
        app = context.applicationContext
        downloads = 0
        main.removeCallbacks(tick)
        main.postDelayed(tick, FIRST_MS)
    }

    fun stop(session: Any) {
        if (!schedule.close(session)) return
        main.removeCallbacks(tick)
        Diag.log("Meteo: fine sessione, scaricato $downloads volte")
        app = null
        here = null
    }

    /** Ogni posizione del viaggio: qui si tiene solo l'ultima. */
    fun onLocation(location: Location) {
        if (schedule.active) here = location
    }

    private fun onTick(context: Context) {
        val now = SystemClock.elapsedRealtime()
        val wanted = "weather" in WidgetPrefs.enabledIds(context) || DriveAlerts.wantsWeather(context, now)
        if (loading || !wanted) return
        val place = testPlace ?: place(here ?: lastKnown(context) ?: return)
        if (schedule.inSession(now, wanted, { network(context) }, Weather.data(), place)) download(context, place, air = false)
    }

    @SuppressLint("MissingPermission")
    private fun lastKnown(context: Context): Location? {
        val ok = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (!ok) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        return lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.elapsedRealtimeNanos }
            ?.takeIf { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < LAST_KNOWN_MS * 1_000_000 }
    }

    /** Dove si e', senza un altro ascolto del GPS: per il meteo lungo il percorso. */
    fun position(context: Context): WeatherSchedule.Place? = testPlace ?: (here ?: lastKnown(context))?.let(::place)

    /** C'e' rete, e il risparmio dati non chiede di stare fermi. */
    fun online(context: Context): Boolean = network(context) == WeatherSchedule.Net.OK

    // ---- schermate che lo mostrano ----

    /**
     * Da una schermata che si vede: scarica solo se e' ora. [force]: l'ha chiesto chi guida con un tocco.
     * [air]: serve anche la qualita' dell'aria; se manca solo quella, si scarica solo quella.
     */
    fun request(context: Context, location: Location, force: Boolean = false, air: Boolean = false) {
        if (loading) return
        val now = SystemClock.elapsedRealtime()
        val place = testPlace ?: place(location)
        val c = context.applicationContext
        val online = { network(c) != WeatherSchedule.Net.NONE }
        when {
            force && online() || schedule.onScreen(now, { network(c) }, Weather.data(), place) -> download(c, place, air)
            air && Weather.airMissing() && online() -> download(c, place, air, onlyAir = true)
            Weather.cached() == null && !failed && !online() -> { failed = true; changed() }
        }
    }

    // ---- scaricamento ----

    private fun place(l: Location) = WeatherSchedule.Place(l.latitude, l.longitude, if (l.hasAltitude()) l.altitude else null)

    private fun network(context: Context): WeatherSchedule.Net {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return WeatherSchedule.Net.NONE
        val caps = runCatching { cm.getNetworkCapabilities(cm.activeNetwork) }.getOrNull()
        return when {
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != true -> WeatherSchedule.Net.NONE
            cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED && cm.isActiveNetworkMetered ->
                WeatherSchedule.Net.SAVER
            else -> WeatherSchedule.Net.OK
        }
    }

    private fun download(context: Context, place: WeatherSchedule.Place, air: Boolean, onlyAir: Boolean = false) {
        loading = true
        worker.execute {
            val ok = if (onlyAir) { Weather.downloadAir(); true } else Weather.download(context, place.rounded(), air)
            main.post {
                loading = false
                if (!onlyAir) {
                    failed = !ok
                    if (ok) downloads++
                    schedule.result(SystemClock.elapsedRealtime(), ok)
                }
                changed()
            }
        }
    }

    private fun changed() = listeners.toList().forEach { it() }

    // ---- prove (solo build di debug, DebugWeatherActivity) ----

    private var testPlace: WeatherSchedule.Place? = null

    /** Come se l'auto fosse in un altro posto; null = quello vero. */
    fun testPlace(latitude: Double?, longitude: Double?) {
        if (BuildConfig.DEBUG) testPlace = if (latitude == null || longitude == null) null else WeatherSchedule.Place(latitude, longitude)
    }
}
