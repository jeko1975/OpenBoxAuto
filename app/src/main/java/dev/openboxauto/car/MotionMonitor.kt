package dev.openboxauto.car

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.openboxauto.Diag
import dev.openboxauto.DrivingPrefs
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.Garage
import dev.openboxauto.RefuelReminder
import dev.openboxauto.Trip
import dev.openboxauto.TripLog
import dev.openboxauto.WeatherKeeper
import dev.openboxauto.WidgetPrefs
import dev.openboxauto.drive.DriveAlerts
import dev.openboxauto.obd.BatteryHistory
import dev.openboxauto.cams.SpeedCams
import dev.openboxauto.obd.FuelCalc
import dev.openboxauto.obd.FuelPrefs
import dev.openboxauto.obd.FuelTrip
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdAlerts
import dev.openboxauto.obd.ObdPid
import dev.openboxauto.obd.ObdPrefs
import dev.openboxauto.obd.ObdRecorder
import dev.openboxauto.smarthome.HomeNear

/**
 * Auto in movimento o ferma, dalla velocita' del GPS del telefono (Android Auto non da' la
 * velocita' alle app non approvate). Con isteresi, per non lampeggiare ai semafori:
 * in movimento da [MOVING_KMH], ferma solo dopo [STOP_MS] sotto [STOPPED_KMH].
 * Senza segnale (gallerie) resta l'ultimo stato.
 *
 * Vive quanto la sessione dell'auto e alimenta anche il viaggio ([Trip]): stesso GPS, nessun
 * altro ascoltatore. Con un adattatore OBD scelto lo tiene collegato per la sessione e la
 * velocita' dell'auto ([Obd.speedKmh]) vale al posto di quella del GPS finche' arriva; con la
 * scheda Consumi accesa legge anche i valori del consumo e alimenta [FuelTrip]. Con gli avvisi alla
 * guida accesi ([ObdAlerts]) aggiunge le loro letture lente. Le stesse posizioni servono agli avvisi
 * autovelox ([SpeedCams]), al meteo ([WeatherKeeper]) e al pulsante vicino a casa ([HomeNear]).
 * In prova ([DrivingPrefs.KEY_SIM_ROUTE]) finge un percorso alla velocita'
 * simulata, con qualche posizione imprecisa e qualche salto per provare i filtri del viaggio.
 */
class MotionMonitor(private val context: Context, private val onChange: (Boolean) -> Unit) {

    @Volatile var moving = false
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var slowSince = 0L
    private var running = false
    private val movingNow = { moving }

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (DrivingPrefs.simulatedKmh(context) >= 0) return
            if (location.hasSpeed() && Obd.speedKmh() == null) update(location.speed * 3.6f)
            Trip.onLocation(context, location)
            SpeedCams.onLocation(context, location)
            WeatherKeeper.onLocation(location)
            HomeNear.onLocation(location)
        }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    private val simListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == DrivingPrefs.KEY_SIM_KMH || key == DrivingPrefs.KEY_SIM_ROUTE) applySimulation()
        if (key == ObdPrefs.KEY_SOURCE) syncObd()
        // Scheda Consumi o diario accesi o spenti, o cilindrata cambiata nel garage: altri valori da leggere.
        if (key == TripLog.KEY_ON || key == WidgetPrefs.KEY_ENABLED || key == WidgetPrefs.PHONE_PREFIX + WidgetPrefs.KEY_ENABLED || key == Garage.KEY_CARS) refreshPids()
        if (key == BatteryHistory.KEY_ON || key == RefuelReminder.KEY_ON) refreshPids()
        if (key?.startsWith(ObdAlerts.KEY_PREFIX) == true) { ObdAlerts.settingsChanged(); refreshPids() }
        if (key?.startsWith(DriveAlerts.KEY_PREFIX) == true) refreshPids()
    }

    /** Ogni lettura dell'OBD (sul thread principale): movimento, viaggio e consumi. */
    private val obdListener: () -> Unit = {
        val kmh = Obd.speedKmh()
        if (running && kmh != null && DrivingPrefs.simulatedKmh(context) < 0) {
            update(kmh.toFloat())
            Trip.onObdSpeed(context, kmh)
        }
        if (running) {
            // Saputo cosa da' l'auto, si leggono solo i valori del metodo del consumo.
            if (Obd.state.supported != pidsFor || (BatteryHistory.enabled(context) && BatteryHistory.waitingStart) != quickFor) refreshPids()
            FuelTrip.onObd(context)
            RefuelReminder.onObd(context)
            ObdAlerts.onObd(context)
        }
    }
    private var obdHeld = false
    /** PID supportati con cui si e' deciso cosa leggere (null = non ancora noti). */
    private var pidsFor: Set<Int>? = null

    /** Valori da leggere per la sessione: la velocita' e, con la scheda Consumi o il diario accesi, quelli del consumo. */
    private fun sessionPids(): Set<ObdPid> {
        pidsFor = Obd.state.supported
        val fuel = if (FuelPrefs.cardEnabled(context) || TripLog.enabled(context)) FuelCalc.wantedPids(context, pidsFor) else emptySet()
        val start = if (quickStart()) setOf(ObdPid.RPM, ObdPid.VOLTAGE) else emptySet()
        val level = if (RefuelReminder.enabled(context)) setOf(ObdPid.FUEL) else emptySet()
        return setOf(ObdPid.SPEED) + fuel + start + level
    }

    /** Motore non ancora partito: giri e tensione a ogni giro, per lo storico della batteria. */
    private fun quickStart() = (BatteryHistory.enabled(context) && BatteryHistory.waitingStart).also { quickFor = it }
    private var quickFor = false

    private fun refreshPids() {
        if (obdHeld) Obd.acquire(OBD_TAG, pids = sessionPids(), watch = ObdAlerts.watch(context))
    }

    /** Adattatore scelto e sessione aperta: OBD collegato per la velocita'; altrimenti lasciato. */
    private fun syncObd() {
        val want = running && Obd.configured(context)
        if (want == obdHeld) return
        obdHeld = want
        if (want) {
            Obd.addListener(obdListener)
            Obd.acquire(OBD_TAG, pids = sessionPids(), watch = ObdAlerts.watch(context))
            Diag.log("Movimento: velocita' anche dall'OBD")
        } else {
            Obd.removeListener(obdListener)
            Obd.release(OBD_TAG)
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        running = true
        Trip.start(context)
        SpeedCams.start(context)
        DriveAlerts.start(context, movingNow)
        WeatherKeeper.start(context, this)
        HomeNear.start(context)
        FuelTrip.onSessionStart(context)
        RefuelReminder.onSessionStart()
        LauncherPrefs.prefs(context).registerOnSharedPreferenceChangeListener(simListener)
        syncObd()
        ObdRecorder.onSessionStart(context)
        if (applySimulation()) return
        val granted = context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            Diag.log("Movimento: manca il permesso di posizione, l'auto risulta ferma")
            return
        }
        runCatching {
            context.getSystemService(LocationManager::class.java)
                .requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
        }.onFailure { Diag.error("GPS per il movimento", it) }
    }

    fun stop() {
        if (!running) return
        running = false
        LauncherPrefs.prefs(context).unregisterOnSharedPreferenceChangeListener(simListener)
        runCatching { context.getSystemService(LocationManager::class.java).removeUpdates(listener) }
        handler.removeCallbacks(routeTick)
        syncObd()
        ObdRecorder.onSessionStop()
        Trip.stop(context)
        SpeedCams.stop(context)
        DriveAlerts.stop(movingNow)
        WeatherKeeper.stop(this)
        HomeNear.stop()
        FuelTrip.onSessionStop(context)
        RefuelReminder.onSessionStop(context)
    }

    /** Velocita' finta delle prove; true se attiva. */
    private fun applySimulation(): Boolean {
        val kmh = DrivingPrefs.simulatedKmh(context)
        handler.removeCallbacks(routeTick)
        if (kmh < 0) return false
        TripLog.markSimulated()
        val route = DrivingPrefs.simulatedRoute(context)
        Diag.log("Movimento simulato: $kmh km/h${if (route) ", con percorso finto" else ""}")
        slowSince = 0L
        set(kmh >= MOVING_KMH) // in prova niente attesa per fermarsi
        if (route) handler.post(routeTick)
        return true
    }

    // ---- percorso finto (solo prove) ----

    private var routeLat = 45.4642
    private var routeLon = 9.1900
    private var routeHeading = 0.0
    private var routeN = 0

    /** Una posizione al secondo, in curva larga (3 gradi al secondo). */
    private val routeTick = object : Runnable {
        override fun run() {
            val kmh = DrivingPrefs.simulatedKmh(context)
            if (!running || kmh < 0 || !DrivingPrefs.simulatedRoute(context)) return
            val mps = kmh / 3.6
            routeHeading += 3.0
            val rad = Math.toRadians(routeHeading)
            routeLat += mps * Math.cos(rad) / 111_320.0
            routeLon += mps * Math.sin(rad) / (111_320.0 * Math.cos(Math.toRadians(routeLat)))
            routeN++
            val fix = Location(LocationManager.GPS_PROVIDER).apply {
                latitude = routeLat; longitude = routeLon
                accuracy = 6f; speed = mps.toFloat()
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                when {
                    routeN % 30 == 0 -> latitude += 0.03 // salto di ~3 km: da scartare
                    routeN % 20 == 0 -> accuracy = 80f   // posizione imprecisa: da scartare
                }
            }
            Trip.onLocation(context, fix)
            handler.postDelayed(this, 1000L)
        }
    }

    private fun update(kmh: Float) {
        val now = SystemClock.elapsedRealtime()
        when {
            kmh >= MOVING_KMH -> { slowSince = 0L; set(true) }
            kmh < STOPPED_KMH -> {
                if (slowSince == 0L) slowSince = now
                if (now - slowSince >= STOP_MS) set(false)
            }
            else -> slowSince = 0L
        }
    }

    private fun set(value: Boolean) {
        if (value == moving) return
        moving = value
        Trip.setMoving(value)
        Diag.log(if (value) "Auto in movimento" else "Auto ferma")
        handler.post { onChange(value) }
    }

    companion object {
        const val MOVING_KMH = 10f
        const val STOPPED_KMH = 4f
        const val STOP_MS = 5_000L
        private const val OBD_TAG = "movimento"
    }
}
