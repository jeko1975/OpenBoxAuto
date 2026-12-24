package dev.openboxauto.drive

import android.content.Context
import android.location.Geocoder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.openboxauto.BuildConfig
import dev.openboxauto.Diag
import dev.openboxauto.NavInfo
import dev.openboxauto.R
import dev.openboxauto.Weather
import dev.openboxauto.WeatherKeeper
import dev.openboxauto.WeatherSchedule.Place
import dev.openboxauto.car.Eta
import dev.openboxauto.obd.ObdAlert
import dev.openboxauto.obd.ObdAlertKind
import dev.openboxauto.tr
import java.time.ZonedDateTime
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Meteo lungo il percorso: con una destinazione avviata da OpenBoxAuto, dice se si trovera' pioggia forte,
 * neve o rischio di ghiaccio e fra quanto, circa. Il quando e il dove li stima [RoutePlan], il cosa
 * [RouteOutlook], quando chiederlo [RouteSchedule].
 *
 * Spento di base ([DriveAlerts.routeOn]). Acceso, escono dal telefono: a Open-Meteo i punti arrotondati a
 * circa 10 km, tutti in una richiesta; al servizio indirizzi di Android (Google) l'indirizzo scritto nella
 * destinazione, una volta per viaggio, per sapere dov'e'. Nel registro mai indirizzi, posti o coordinate.
 *
 * La destinazione resta solo in memoria. Strada e tempo che mancano si leggono dalla notifica di Google
 * Maps: con Waze, che non li scrive, non si dice niente. Lo guarda [DriveAlerts] ogni pochi secondi; tutto
 * sul thread principale, tranne le richieste.
 */
object RouteWeather {

    /** Navigazione sparita da tanto: il viaggio e' finito. Un attimo senza notifica no. */
    private const val GONE_MS = 2 * 60_000L
    /** Tanto si aspetta che la navigazione parta (percorso scelto a mano, telefono da sbloccare). */
    private const val START_MS = 15 * 60_000L

    private class Trip(val target: String, val at: Long) {
        val schedule = RouteSchedule().apply { settle(at) }
        val memory = RouteMemory()
        /** Ultima volta che si e' vista la navigazione; 0 = mai. */
        var seenAt = 0L
        var place: Place? = coordinates(target)
        /** L'indirizzo non si trova: inutile insistere. */
        var lost = false
        var outlook: RouteOutlook? = null
        var logged: String? = null

        /** Nel registro una volta sola di fila. */
        fun log(text: String) { if (logged != text) Diag.log("Meteo sul percorso: $text"); logged = text }
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker by lazy { Executors.newSingleThreadExecutor { Thread(it, "Meteo percorso").apply { isDaemon = true } } }
    private var trip: Trip? = null
    private var loading = false

    // ---- destinazione ----

    /** E' partita la navigazione verso [address], un indirizzo o "lat,lon". Da qualunque thread. */
    fun destination(address: String) {
        main.post {
            val now = SystemClock.elapsedRealtime()
            // Toccata di nuovo la stessa: resta quello gia' detto e quello gia' scaricato.
            if (trip?.target != address) trip = Trip(address, now)
        }
    }

    fun destination(latitude: Double, longitude: Double) = destination("$latitude,$longitude")

    /** "45.1,9.2": gia' un posto, non serve cercarlo. */
    internal fun coordinates(text: String): Place? {
        val (lat, lon) = COORDINATES.matchEntire(text.trim())?.destructured ?: return null
        return Place(lat.toDouble(), lon.toDouble()).takeIf { it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 }
    }

    private val COORDINATES = Regex("""(-?\d{1,3}(?:\.\d+)?)\s*,\s*(-?\d{1,3}(?:\.\d+)?)""")

    // ---- sessione dell'auto ----

    /** Gli avvisi da dare adesso. [iceHere] come in [RouteMemory.news]. */
    fun onTick(context: Context, now: Long, iceHere: Boolean): List<ObdAlert> {
        val t = trip ?: return emptyList()
        val nav = NavInfo.current
        if (nav == null) {
            if (if (t.seenAt > 0) now - t.seenAt > GONE_MS else now - t.at > START_MS) {
                if (t.seenAt > 0) Diag.log("Meteo sul percorso: viaggio finito, ${t.schedule.requests} richieste")
                trip = null
            }
            return emptyList()
        }
        t.seenAt = now
        if (!loading && !t.lost && t.schedule.due(now)) update(context, t, now, nav)
        val wall = System.currentTimeMillis()
        return t.outlook?.let { t.memory.news(wall, it, iceHere) }.orEmpty().map { alert(it, wall) }
    }

    /** Spento dalle impostazioni: si dimentica quello che si sapeva, la destinazione no. */
    fun off() {
        val t = trip ?: return
        if (t.outlook != null || t.schedule.requests > 0) trip = Trip(t.target, SystemClock.elapsedRealtime())
    }

    private fun update(context: Context, t: Trip, now: Long, nav: NavInfo.State) {
        val time = ZonedDateTime.now()
        val eta = Eta.parse(nav.arrival, time)
        val ms = (eta.seconds ?: eta.arrival?.let { it.toEpochSecond() - time.toEpochSecond() })?.times(1000)
        val km = eta.meters?.div(1000)
        if (ms == null || ms <= 0 || km == null) {
            t.log("il navigatore non dice tempo e distanza")
            return t.schedule.silent(now)
        }
        val from = WeatherKeeper.position(context) ?: return t.schedule.silent(now).also { t.log("manca la posizione") }
        if (!WeatherKeeper.online(context)) return t.log("senza rete, si aspetta")
        loading = true
        val app = context.applicationContext
        worker.execute {
            var lost = false
            var why: RoutePlan.Why? = null
            var asked = true
            val made = System.currentTimeMillis()
            var error: String? = null
            val result = runCatching {
                val to = t.place ?: find(app, t.target).also { if (it == null) lost = true }
                if (to == null) null else {
                    t.place = to
                    val plan = RoutePlan.of(from, to, km, ms)
                    why = plan.why
                    if (plan.why != null) { asked = false; null }
                    else RouteOutlook.of(made, plan.points, (testSkies ?: Weather.source::route)(plan.points.map { it.place }))
                }
            }.onFailure { error = it.javaClass.simpleName } // il messaggio potrebbe contenere l'indirizzo
            main.post {
                loading = false
                if (trip !== t) return@post
                val end = SystemClock.elapsedRealtime()
                t.lost = lost
                val o = result.getOrNull()
                when {
                    error != null -> { t.schedule.result(end, false); t.log("non aggiornato ($error)") }
                    lost -> t.log("destinazione non trovata")
                    !asked -> { t.outlook = null; t.schedule.silent(end); t.log("stima troppo incerta ($why), si tace") }
                    else -> {
                        t.schedule.result(end, true)
                        t.outlook = o
                        t.logged = null
                        t.log(if (o == null) "stima troppo incerta (mare o dati mancanti), si tace"
                            else "aggiornato, " + (o.hits.joinToString { "${it.hazard} ${it.level} fra ${(it.at - made) / 60_000} min" }.ifEmpty { "niente da dire" }) +
                                if (o.mountain) ", con punti in montagna" else "")
                    }
                }
            }
        }
    }

    /** Dov'e' l'indirizzo, col servizio di Android. Null = non lo trova; senza rete lancia un'eccezione. */
    private fun find(context: Context, address: String): Place? {
        if (!Geocoder.isPresent()) return null
        @Suppress("DEPRECATION")
        return Geocoder(context, Locale.getDefault()).getFromLocationName(address, 1)?.firstOrNull()
            ?.takeIf { it.hasLatitude() && it.hasLongitude() }?.let { Place(it.latitude, it.longitude) }
    }

    // ---- testi ----

    private fun alert(hit: RouteOutlook.Hit, now: Long) = ObdAlert(
        when (hit.hazard) {
            Hazard.RAIN -> ObdAlertKind.ROUTE_RAIN
            Hazard.SNOW -> ObdAlertKind.ROUTE_SNOW
            Hazard.ICE -> ObdAlertKind.ROUTE_ICE
        },
        value = RouteOutlook.roughMinutes(hit.at - now).toDouble(),
        // Col tocco si apre la schermata Meteo, dove c'e' il riepilogo.
        source = TempSource.WEATHER,
        celsius = hit.celsius.takeIf { hit.hazard != Hazard.RAIN },
    )

    /** Riga per la schermata Meteo; null se non c'e' niente di certo da dire. */
    fun summary(context: Context): String? {
        if (!DriveAlerts.routeOn(context) || NavInfo.current == null) return null
        val o = trip?.outlook ?: return null
        val now = System.currentTimeMillis()
        if (!o.fresh(now)) return null
        val ahead = o.ahead(now)
        val text = when {
            ahead.isNotEmpty() -> ahead.joinToString(" · ") {
                tr(when (it.hazard) {
                    Hazard.RAIN -> R.string.route_sum_rain
                    Hazard.SNOW -> R.string.route_sum_snow
                    Hazard.ICE -> R.string.route_sum_ice
                }, DriveAlerts.shortTime(RouteOutlook.roughMinutes(it.at - now)))
            }
            o.hits.isNotEmpty() -> return null // ormai ci si e' dentro: si aspetta il prossimo aggiornamento
            o.mountain -> tr(R.string.route_sum_mountain)
            else -> tr(R.string.route_sum_clear)
        }
        return tr(R.string.route_sum, text)
    }

    // ---- prove (solo build di debug, DebugRouteActivity) ----

    private var testSkies: ((List<Place>) -> List<RouteSky>)? = null

    /** Previsioni finte; null = quelle vere. [again]: come se fosse gia' ora di aggiornare. */
    fun test(skies: ((List<Place>) -> List<RouteSky>)?, again: Boolean) {
        if (!BuildConfig.DEBUG) return
        testSkies = skies
        if (again) trip?.schedule?.silent(SystemClock.elapsedRealtime() - RouteSchedule.SILENT_MS)
    }

    fun testEnd() { if (BuildConfig.DEBUG) { testSkies = null; trip = null } }
}
