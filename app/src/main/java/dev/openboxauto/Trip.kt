package dev.openboxauto

import android.content.Context
import android.location.Location
import android.os.SystemClock
import java.util.Locale

/**
 * Viaggio della sessione dell'auto (scheda «Viaggio»): tempo di guida (solo in movimento) e
 * totale, chilometri, velocita' media in movimento e massima.
 *
 * Non apre un GPS suo: lo alimenta [dev.openboxauto.car.MotionMonitor], che ascolta gia' il GPS
 * (e l'OBD, se c'e') per tutta la sessione (posizioni con [onLocation], fermo/in movimento con
 * [setMoving]).
 * Riparte a ogni nuova sessione dell'auto ([start]); alla fine ([stop]) e ogni minuto si salva,
 * cosi' dopo lo scollegamento (anche dopo un riavvio dell'app) la scheda mostra l'ultimo viaggio.
 *
 * Chilometri: somma delle distanze fra posizioni buone. Si scartano le posizioni imprecise
 * (oltre [MAX_ACCURACY_M]) e i salti (velocita' implicita oltre [MAX_MPS]); da fermi non si
 * somma il tremolio del GPS, e i passi sotto [MIN_STEP_M] si accumulano finche' non lo superano.
 *
 * Con un adattatore OBD collegato ([onObdSpeed]) vale la velocita' dell'auto: chilometri come
 * velocita' per tempo (anche in galleria, senza tagliare le curve) e massima letta direttamente.
 * Il GPS intanto sposta solo il punto di partenza, per riprendere da li' se l'OBD tace.
 * Tutto sul thread principale (gli ascoltatori di MotionMonitor ci girano gia').
 */
object Trip {

    data class Snapshot(
        val active: Boolean,
        val startWall: Long,
        val endWall: Long,
        val totalMs: Long,
        val drivingMs: Long,
        val meters: Double,
        val maxKmh: Float,
    ) {
        /** Media in movimento, solo quando ha senso (almeno un minuto e 200 m). */
        val avgKmh: Float?
            get() = if (drivingMs >= 60_000L && meters >= 200.0) (meters / (drivingMs / 1000.0) * 3.6).toFloat() else null
    }

    private const val KEY = "trip_last"
    private const val SAVE_EVERY_MS = 60_000L
    const val MAX_ACCURACY_M = 25f
    const val MIN_STEP_M = 8f
    /** Oltre ~250 km/h fra due posizioni e' un salto del GPS, non l'auto. */
    const val MAX_MPS = 70f
    /** Sotto questa velocita' (dal GPS) l'auto e' ferma: niente distanza dal tremolio. */
    private const val STILL_MPS = 0.8f
    /** Tre salti di fila d'accordo fra loro: era la posizione vecchia a essere sbagliata. */
    private const val MAX_REJECTS = 3
    /** Due letture OBD piu' distanti di cosi': il tratto in mezzo non si stima. */
    private const val OBD_GAP_MS = 3000L

    private var active = false
    private var startElapsed = 0L
    private var startWall = 0L
    private var drivingMs = 0L
    private var movingSince = 0L
    /** Ora della prima partenza e dell'ultimo arresto, per il diario ([TripLog]); 0 = mai partiti. */
    private var firstMove = 0L
    private var lastMove = 0L
    /** Auto collegata: sessione in corso, anche ferma. */
    val running: Boolean @Synchronized get() = active
    /** Viaggio in corso e gia' partito. */
    val departed: Boolean @Synchronized get() = active && firstMove != 0L
    /** Adesso in marcia, secondo [setMoving]. */
    val moving: Boolean @Synchronized get() = active && movingSince != 0L
    private var meters = 0.0
    private var maxKmh = 0f
    private var anchor: Location? = null
    private var lastSpeedAt = 0L
    private var lastSpeed = -1f
    private var rejects = 0
    private var discarded = 0
    private var lastSave = 0L
    private var obdAt = 0L
    private var obdKmh = 0.0
    private var obdMeters = 0.0
    /** Ultimo viaggio salvato, letto una volta sola. */
    private var saved: Snapshot? = null
    private var savedLoaded = false

    @Synchronized
    fun start(context: Context) {
        active = true
        startElapsed = SystemClock.elapsedRealtime()
        startWall = System.currentTimeMillis()
        drivingMs = 0L; movingSince = 0L; meters = 0.0; maxKmh = 0f
        firstMove = 0L; lastMove = 0L
        TripLog.begin(context)
        anchor = null; lastSpeed = -1f; lastSpeedAt = 0L; rejects = 0; discarded = 0
        obdAt = 0L; obdKmh = 0.0; obdMeters = 0.0
        save(context)
        Diag.log("Viaggio: nuovo")
    }

    @Synchronized
    fun stop(context: Context) {
        if (!active) return
        setMoving(false)
        val s = live()
        active = false
        saved = s.copy(active = false); savedLoaded = true
        write(context, saved!!)
        TripLog.onTrip(context, s, firstMove, lastMove, ended = true)
        Diag.log("Viaggio finito: %.2f km (%.2f dall'OBD), guida %d min, totale %d min, max %.0f km/h, posizioni scartate %d".format(
            Locale.ROOT, s.meters / 1000, obdMeters / 1000, s.drivingMs / 60_000, s.totalMs / 60_000, s.maxKmh, discarded))
    }

    /** Fermo/in movimento, con l'isteresi di MotionMonitor: conta il tempo di guida. */
    @Synchronized
    fun setMoving(moving: Boolean) {
        if (!active) return
        val now = SystemClock.elapsedRealtime()
        if (moving && movingSince == 0L) {
            movingSince = now
            if (firstMove == 0L) firstMove = System.currentTimeMillis()
        }
        if (!moving && movingSince != 0L) {
            drivingMs += now - movingSince
            movingSince = 0L
            lastMove = System.currentTimeMillis()
        }
    }

    /** Ultima velocita' del GPS (km/h) e quando: la scheda Consumi la usa se l'OBD non la da'. */
    @Volatile private var gpsKmh = -1f
    @Volatile private var gpsAt = 0L

    /** Velocita' del GPS letta da poco (3 s), null se non ce n'e'. */
    fun gpsKmh(): Double? =
        if (gpsAt != 0L && gpsKmh >= 0 && SystemClock.elapsedRealtime() - gpsAt <= OBD_GAP_MS) gpsKmh.toDouble() else null

    /** Una posizione del GPS (o del percorso finto delle prove). */
    @Synchronized
    fun onLocation(context: Context, loc: Location) {
        if (loc.hasSpeed()) { gpsKmh = loc.speed * 3.6f; gpsAt = SystemClock.elapsedRealtime() }
        if (!active) return
        if (!loc.hasAccuracy() || loc.accuracy > MAX_ACCURACY_M) { discarded++; return }
        if (obdLive()) { TripLog.onPosition(context, loc); anchor = loc; rejects = 0; lastSpeed = -1f; return } // conta l'OBD
        val a = anchor
        if (a == null) { TripLog.onPosition(context, loc); anchor = loc; return }
        val dt = (loc.elapsedRealtimeNanos - a.elapsedRealtimeNanos) / 1e9
        if (dt <= 0) return
        val d = a.distanceTo(loc)
        if (d / dt > MAX_MPS) {
            discarded++
            if (++rejects >= MAX_REJECTS) { anchor = loc; rejects = 0 }
            return
        }
        rejects = 0
        TripLog.onPosition(context, loc) // un salto scartato non e' un luogo
        trackMax(loc)
        if (loc.hasSpeed() && loc.speed < STILL_MPS) {
            anchor = loc // fermi: si riparte da qui, il tremolio non conta
        } else if (d >= MIN_STEP_M) {
            meters += d
            anchor = loc
        }
        if (SystemClock.elapsedRealtime() - lastSave >= SAVE_EVERY_MS) save(context)
    }

    /**
     * Una lettura della velocita' dall'OBD (km/h, circa una al secondo). Il tratto dalla lettura
     * prima si somma con la media delle due velocita'; dopo una pausa lunga si riparte da qui.
     */
    @Synchronized
    fun onObdSpeed(context: Context, kmh: Double) {
        if (!active || kmh < 0 || kmh > MAX_MPS * 3.6) return
        val now = SystemClock.elapsedRealtime()
        val dt = now - obdAt
        if (obdAt != 0L && dt in 1..OBD_GAP_MS) {
            val d = (obdKmh + kmh) / 2 / 3.6 * dt / 1000.0
            meters += d
            obdMeters += d
        }
        obdAt = now
        obdKmh = kmh
        if (kmh > maxKmh) maxKmh = kmh.toFloat()
        if (now - lastSave >= SAVE_EVERY_MS) save(context)
    }

    private fun obdLive() = obdAt != 0L && SystemClock.elapsedRealtime() - obdAt <= OBD_GAP_MS

    /** Massima confermata da due posizioni buone vicine: un picco isolato non conta. */
    private fun trackMax(loc: Location) {
        if (!loc.hasSpeed() || (loc.hasSpeedAccuracy() && loc.speedAccuracyMetersPerSecond > 3f)) { lastSpeed = -1f; return }
        val now = loc.elapsedRealtimeNanos / 1_000_000
        if (lastSpeed >= 0 && now - lastSpeedAt <= 3_000L) {
            val kmh = minOf(lastSpeed, loc.speed) * 3.6f
            if (kmh > maxKmh && kmh < MAX_MPS * 3.6f) maxKmh = kmh
        }
        lastSpeed = loc.speed
        lastSpeedAt = now
    }

    /** Il viaggio in corso, o l'ultimo salvato; null se non ce n'e' mai stato uno. */
    @Synchronized
    fun snapshot(context: Context): Snapshot? {
        if (active) return live()
        if (!savedLoaded) { saved = read(context); savedLoaded = true }
        return saved
    }

    private fun live(): Snapshot {
        val now = SystemClock.elapsedRealtime()
        val driving = drivingMs + if (movingSince != 0L) now - movingSince else 0L
        return Snapshot(active, startWall, System.currentTimeMillis(), now - startElapsed, driving, meters, maxKmh)
    }

    private fun save(context: Context) {
        lastSave = SystemClock.elapsedRealtime()
        val s = live()
        write(context, s)
        TripLog.onTrip(context, s, firstMove, if (movingSince != 0L) s.endWall else lastMove, ended = false)
    }

    private fun write(context: Context, s: Snapshot) {
        val v = listOf(1, s.startWall, s.endWall, s.totalMs, s.drivingMs, s.meters.toLong(), Math.round(s.maxKmh)).joinToString(";")
        LauncherPrefs.prefs(context).edit().putString(KEY, v).apply()
    }

    private fun read(context: Context): Snapshot? = runCatching {
        val p = LauncherPrefs.prefs(context).getString(KEY, null)?.split(";") ?: return null
        if (p.size < 7 || p[0] != "1") return null
        Snapshot(false, p[1].toLong(), p[2].toLong(), p[3].toLong(), p[4].toLong(), p[5].toDouble(), p[6].toFloat())
    }.getOrNull()

    // ---- unita' ----

    /** Miglia nei paesi che le usano su strada (Stati Uniti, Regno Unito, Liberia, Myanmar). */
    fun miles(context: Context): Boolean =
        LauncherPrefs.prefs(context).getBoolean(DrivingPrefs.KEY_SIM_MILES, false) ||
            Locale.getDefault().country.uppercase(Locale.ROOT) in setOf("US", "GB", "LR", "MM")

    const val KM_PER_MILE = 1.609344f
}
