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

/**
 * Auto in movimento o ferma, dalla velocita' del GPS del telefono (Android Auto non da' la
 * velocita' alle app non approvate). Con isteresi, per non lampeggiare ai semafori:
 * in movimento da [MOVING_KMH], ferma solo dopo [STOP_MS] sotto [STOPPED_KMH].
 * Senza segnale (gallerie) resta l'ultimo stato.
 */
class MotionMonitor(private val context: Context, private val onChange: (Boolean) -> Unit) {

    @Volatile var moving = false
        private set

    private val handler = Handler(Looper.getMainLooper())
    private var slowSince = 0L
    private var running = false

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (DrivingPrefs.simulatedKmh(context) >= 0) return
            if (location.hasSpeed()) update(location.speed * 3.6f)
        }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    private val simListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == DrivingPrefs.KEY_SIM_KMH) applySimulation()
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        running = true
        LauncherPrefs.prefs(context).registerOnSharedPreferenceChangeListener(simListener)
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
    }

    /** Velocita' finta delle prove; true se attiva. */
    private fun applySimulation(): Boolean {
        val kmh = DrivingPrefs.simulatedKmh(context)
        if (kmh < 0) return false
        Diag.log("Movimento simulato: $kmh km/h")
        slowSince = 0L
        set(kmh >= MOVING_KMH) // in prova niente attesa per fermarsi
        return true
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
        Diag.log(if (value) "Auto in movimento" else "Auto ferma")
        handler.post { onChange(value) }
    }

    companion object {
        const val MOVING_KMH = 10f
        const val STOPPED_KMH = 4f
        const val STOP_MS = 5_000L
    }
}
