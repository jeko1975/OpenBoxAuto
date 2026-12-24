package dev.openboxauto

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.format.DateUtils
import androidx.car.app.connection.CarConnection
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import java.util.Date
import java.util.Locale

/**
 * «Dove ho parcheggiato»: quando l'auto si scollega si salva la posizione del telefono, con
 * l'ora e l'indirizzo, per la scheda «Parcheggio» del cruscotto (soprattutto quello del telefono).
 *
 * Come si prende la posizione:
 * - durante la sessione di Android Auto si seguono GPS e rete ([sessionObserver]): l'app e' in
 *   primo piano (i riquadri sull'auto sono attivita' visibili), quindi gli aggiornamenti
 *   arrivano. L'ultimo fix al momento dello scollegamento e' dove l'auto si e' fermata;
 * - allo scollegamento (fine della sessione, o la connessione che non e' piu' proiettata, vedi
 *   [init]) si prende il fix migliore fra quello seguito e gli ultimi noti; se e' vecchio o
 *   impreciso se ne chiede uno fresco per [FRESH_MS]. Android lascia la posizione all'app per
 *   qualche secondo dopo l'uscita dal primo piano; dopo, senza permesso in background, niente.
 *
 * Privacy: posizione e indirizzo restano solo nelle preferenze dell'app sul telefono; l'unico
 * scambio e' il Geocoder di sistema, come per il nome del luogo del meteo. Il registro non
 * scrive le coordinate.
 */
object Parking {

    class Spot(val lat: Double, val lng: Double, val accuracy: Float, val time: Long, val address: String?)

    /** Prefisso di tutte le chiavi: il cruscotto si ridisegna quando cambiano. */
    const val KEY_PREFIX = "park_"
    private const val KEY_LAT = "park_lat"
    private const val KEY_LNG = "park_lng"
    private const val KEY_ACC = "park_acc"
    private const val KEY_TIME = "park_time"
    private const val KEY_ADDR = "park_addr"

    /** Fix buono senza cercarne un altro: recente e preciso. */
    private const val GOOD_AGE_MS = 2 * 60_000L
    private const val GOOD_ACC_M = 50f
    /** Oltre questa eta', senza un fix fresco, non si salva nulla (sarebbe un posto sbagliato). */
    private const val MAX_AGE_MS = 15 * 60_000L
    /** Attesa massima di un fix fresco allo scollegamento. */
    private const val FRESH_MS = 8_000L
    /** Fine sessione e fine connessione arrivano insieme: si salva una volta sola. */
    private const val DEDUP_MS = 60_000L
    private const val MAPS = "com.google.android.apps.maps"
    const val CHANNEL = "parking"
    private const val NOTIFICATION_ID = 0x9A4C

    private val handler = Handler(Looper.getMainLooper())
    private var best: Location? = null
    private var tracking = false
    private var lastCapture = 0L
    private var lastGeocodeTry = 0L

    private val trackListener = object : LocationListener {
        override fun onLocationChanged(location: Location) { best = better(best, location) }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    // ---- agganci ----

    /** Dall'Application: lo scollegamento si vede anche se la sessione non e' mai partita. */
    fun init(app: Context) {
        var previous: Int? = null
        runCatching {
            CarConnection(app).type.observeForever { type ->
                val was = previous
                previous = type
                val connected = { t: Int? -> t == CarConnection.CONNECTION_TYPE_PROJECTION || t == CarConnection.CONNECTION_TYPE_NATIVE }
                if (connected(was) && !connected(type)) {
                    carDisconnected(app, "connessione chiusa")
                    dev.openboxauto.radio.Radio.pause() // se no continua dal telefono in tasca
                }
                ParkTimer.onConnection(app, connected(type)) // l'auto riparte: la sosta e' finita
            }
        }.onFailure { Diag.error("parcheggio: stato della connessione", it) }
    }

    /** Ciclo di vita della sessione di Android Auto (OpenBoxSession). */
    val sessionObserver = object : DefaultLifecycleObserver {
        override fun onCreate(owner: LifecycleOwner) = startTracking(OpenBoxApp.instance)
        override fun onDestroy(owner: LifecycleOwner) = carDisconnected(OpenBoxApp.instance, "sessione chiusa")
    }

    // ---- lettura ----

    fun get(context: Context): Spot? {
        val p = LauncherPrefs.prefs(context)
        val lat = p.getString(KEY_LAT, null)?.toDoubleOrNull() ?: return null
        val lng = p.getString(KEY_LNG, null)?.toDoubleOrNull() ?: return null
        return Spot(lat, lng, p.getFloat(KEY_ACC, 0f), p.getLong(KEY_TIME, 0L), p.getString(KEY_ADDR, null))
    }

    fun clear(context: Context) {
        LauncherPrefs.prefs(context).edit()
            .remove(KEY_LAT).remove(KEY_LNG).remove(KEY_ACC).remove(KEY_TIME).remove(KEY_ADDR).apply()
        cancelNotification(context)
        Diag.log("Parcheggio cancellato")
    }

    fun cancelNotification(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    /** Ultima posizione gia' nota al sistema, senza cercarne una (null dallo sfondo o senza permesso). */
    fun lastSeen(context: Context): Location? = if (hasPermission(context)) lastKnown(context) else null

    fun hasPermission(context: Context) =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Indirizzo, o le coordinate se il Geocoder non ha risposto. */
    fun label(spot: Spot): String = spot.address ?: String.format(Locale.US, "%.5f, %.5f", spot.lat, spot.lng)

    /** "350 m", "1,2 km", "15 km" (numeri nella lingua del sistema). */
    fun distanceText(meters: Float): String = when {
        meters < 1000 -> "${(Math.round(meters / 10f) * 10).coerceAtLeast(10)} m"
        meters < 10_000 -> String.format(Locale.getDefault(), "%.1f km", meters / 1000f)
        else -> "${Math.round(meters / 1000f)} km"
    }

    fun distanceFrom(spot: Spot, here: Location): Float {
        val out = FloatArray(1)
        Location.distanceBetween(here.latitude, here.longitude, spot.lat, spot.lng, out)
        return out[0]
    }

    /** "12 min fa · 18:30" (o "Adesso · 18:30"), nella lingua del sistema. */
    fun whenText(context: Context, spot: Spot): String {
        val now = System.currentTimeMillis()
        val ago = if (now - spot.time < 60_000L) context.getString(R.string.park_just_now)
        else DateUtils.getRelativeTimeSpanString(spot.time, now, DateUtils.MINUTE_IN_MILLIS,
            DateUtils.FORMAT_ABBREV_RELATIVE).toString()
        val clock = android.text.format.DateFormat.getTimeFormat(context).format(Date(spot.time))
        return "$ago · $clock"
    }

    // ---- verso l'auto, a piedi ----

    private fun mapsInstalled(context: Context) = context.packageManager.getLaunchIntentForPackage(MAPS) != null

    /** Google Maps a piedi verso l'auto; senza Maps un geo: per qualsiasi app di mappe. */
    fun walkUri(context: Context, spot: Spot): Uri =
        if (mapsInstalled(context)) Uri.parse(Navigators.mapsDirections("${spot.lat},${spot.lng}", walking = true))
        else Uri.parse("geo:${spot.lat},${spot.lng}?q=${spot.lat},${spot.lng}(${Uri.encode(context.getString(R.string.park_marker))})")

    fun walkIntent(context: Context, spot: Spot): Intent =
        Intent(Intent.ACTION_VIEW, walkUri(context, spot)).apply {
            if (mapsInstalled(context)) setPackage(MAPS)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    /** Stesso intent per `am start` (sull'auto, nel riquadro della scheda). */
    fun walkAmArgs(context: Context, spot: Spot): List<String> =
        listOf("-a", "android.intent.action.VIEW", "-d", walkUri(context, spot).toString()) +
            (if (mapsInstalled(context)) listOf("-p", MAPS) else emptyList()) + listOf("-f", "0x10000000")

    // ---- presa della posizione ----

    @SuppressLint("MissingPermission")
    private fun startTracking(context: Context) {
        if (tracking || !hasPermission(context)) return
        val lm = context.getSystemService(LocationManager::class.java) ?: return
        tracking = true
        best = null
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)) {
                runCatching { lm.requestLocationUpdates(provider, 2000L, 0f, trackListener, Looper.getMainLooper()) }
            }
        }
    }

    private fun stopTracking(context: Context) {
        if (!tracking) return
        tracking = false
        runCatching { context.getSystemService(LocationManager::class.java)?.removeUpdates(trackListener) }
    }

    private fun ageMs(l: Location) = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000L

    private fun accuracy(l: Location) = if (l.hasAccuracy()) l.accuracy else 999f

    private fun isGood(l: Location) = ageMs(l) <= GOOD_AGE_MS && accuracy(l) <= GOOD_ACC_M

    /** Il piu' recente, salvo che sia molto meno preciso di uno di pochi secondi prima. */
    private fun better(a: Location?, b: Location?): Location? {
        if (a == null) return b
        if (b == null) return a
        val newer = if (b.elapsedRealtimeNanos >= a.elapsedRealtimeNanos) b else a
        val older = if (newer === b) a else b
        val gapMs = (newer.elapsedRealtimeNanos - older.elapsedRealtimeNanos) / 1_000_000L
        return if (gapMs < 30_000L && accuracy(older) + 20f < accuracy(newer)) older else newer
    }

    @SuppressLint("MissingPermission")
    private fun lastKnown(context: Context): Location? {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        return lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .fold(null as Location?) { acc, l -> better(acc, l) }
    }

    /** Prove (build di debug): salva subito, come a uno scollegamento, anche se ne e' appena avvenuto uno. */
    fun captureNow(context: Context) {
        lastCapture = 0L
        carDisconnected(context, "prova")
    }

    /** Auto scollegata: salva dove si trova il telefono adesso. */
    fun carDisconnected(context: Context, why: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) { handler.post { carDisconnected(context, why) }; return }
        val app = context.applicationContext
        val now = SystemClock.elapsedRealtime()
        if (lastCapture != 0L && now - lastCapture < DEDUP_MS) return
        lastCapture = now
        stopTracking(app)
        if (!hasPermission(app)) { Diag.log("Parcheggio ($why): manca il permesso di posizione"); return }
        val time = System.currentTimeMillis()
        val candidate = better(best, lastKnown(app))
        best = null
        if (candidate != null && isGood(candidate)) { save(app, candidate, time, why); return }
        Diag.log("Parcheggio ($why): fix ${candidate?.let { "di ${ageMs(it) / 1000} s, ±${accuracy(it).toInt()} m" } ?: "assente"}, ne cerco uno fresco")
        FreshFix(app, candidate) { c ->
            if (c != null && ageMs(c) <= MAX_AGE_MS) save(app, c, time, why)
            else Diag.log("Parcheggio ($why): nessuna posizione recente, non salvo")
        }.start()
    }

    /**
     * Dove si trova adesso il telefono, cercato apposta con l'app aperta: per [maxMs] al massimo, o finche' non si sa entro
     * [goodM] metri. [onDone] riceve il meglio trovato, null se niente. Non si salva e non si segna niente.
     */
    fun locate(context: Context, maxMs: Long, goodM: Float, onDone: (Location?) -> Unit) =
        FreshFix(context.applicationContext, null, maxMs, goodM, onDone).start()

    /**
     * Fix fresco da GPS e rete, per [FRESH_MS] al massimo o finche' non ne arriva uno buono;
     * poi [onDone] col migliore visto (anche quello di partenza).
     */
    private class FreshFix(
        private val context: Context,
        private var candidate: Location?,
        private val maxMs: Long = FRESH_MS,
        private val goodM: Float = GOOD_ACC_M,
        private val onDone: (Location?) -> Unit,
    ) : LocationListener {
        private var done = false
        private val lm = context.getSystemService(LocationManager::class.java)
        private val timeout = Runnable { finish() }

        @SuppressLint("MissingPermission")
        fun start() {
            for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                if (runCatching { lm?.isProviderEnabled(provider) == true }.getOrDefault(false)) {
                    runCatching { lm?.requestLocationUpdates(provider, 500L, 0f, this, Looper.getMainLooper()) }
                        .onFailure { Diag.error("parcheggio: posizione da $provider", it) }
                }
            }
            handler.postDelayed(timeout, maxMs)
        }

        override fun onLocationChanged(location: Location) {
            candidate = better(candidate, location)
            if (candidate?.let { isGood(it) && accuracy(it) <= goodM } == true) finish()
        }

        private fun finish() {
            if (done) return
            done = true
            handler.removeCallbacks(timeout)
            runCatching { lm?.removeUpdates(this) }
            onDone(candidate)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    private fun save(context: Context, loc: Location, time: Long, why: String) {
        LauncherPrefs.prefs(context).edit()
            .putString(KEY_LAT, loc.latitude.toString())
            .putString(KEY_LNG, loc.longitude.toString())
            .putFloat(KEY_ACC, accuracy(loc))
            .putLong(KEY_TIME, time)
            .remove(KEY_ADDR)
            .apply()
        Diag.log("Parcheggio salvato ($why): fix ${loc.provider} di ${ageMs(loc) / 1000} s, ±${accuracy(loc).toInt()} m")
        lastGeocodeTry = SystemClock.elapsedRealtime()
        Thread {
            val address = geocode(context, loc.latitude, loc.longitude)
            if (address != null) LauncherPrefs.prefs(context).edit().putString(KEY_ADDR, address).apply()
            else Diag.log("Parcheggio: indirizzo non trovato (rete?), lo riprovo dalla scheda")
            handler.post { get(context)?.let { notify(context, it) } }
        }.start()
    }

    /** Dalla scheda: se l'indirizzo manca (Geocoder senza rete) lo si riprova, al massimo ogni 5 minuti. */
    fun ensureAddress(context: Context) {
        val spot = get(context) ?: return
        if (spot.address != null) return
        val now = SystemClock.elapsedRealtime()
        if (lastGeocodeTry != 0L && now - lastGeocodeTry < 5 * 60_000L) return
        lastGeocodeTry = now
        val app = context.applicationContext
        Thread {
            val address = geocode(app, spot.lat, spot.lng) ?: return@Thread
            // Solo se nel frattempo il parcheggio non e' cambiato.
            if (get(app)?.time == spot.time) LauncherPrefs.prefs(app).edit().putString(KEY_ADDR, address).apply()
        }.start()
    }

    /** "Via Roma 12, Milano": via e numero, poi la citta'; altrimenti la prima riga completa. */
    private fun geocode(context: Context, lat: Double, lng: Double): String? = runCatching {
        if (!Geocoder.isPresent()) return null
        @Suppress("DEPRECATION")
        val a = Geocoder(context, Locale.getDefault()).getFromLocation(lat, lng, 1)?.firstOrNull() ?: return null
        val street = listOfNotNull(a.thoroughfare, a.subThoroughfare).joinToString(" ").ifBlank { null }
        val town = a.locality ?: a.subAdminArea
        listOfNotNull(street, town).joinToString(", ").ifBlank { null } ?: a.getAddressLine(0)
    }.getOrNull()

    // ---- notifica discreta ----

    fun channel(context: Context): NotificationManager = context.getSystemService(NotificationManager::class.java).apply {
        createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.park_channel),
            NotificationManager.IMPORTANCE_LOW))
    }

    /** Rifa' la notifica dopo un tocco sui suoi pulsanti ([TripTagActions]). */
    fun renotify(context: Context) { get(context)?.let { notify(context, it) } }

    private fun notify(context: Context, spot: Spot) {
        // Scadenza gia' impostata (dallo schermo dell'auto): una notifica sola, col conto alla rovescia.
        if (ParkTimer.get(context) != null) { ParkTimer.showStatus(context); return }
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        // ColorOS spegne di serie le notifiche delle app installate fuori dal Play Store.
        if (!nm.areNotificationsEnabled()) { Diag.log("Parcheggio: notifiche dell'app spente, niente avviso"); return }
        runCatching {
            channel(context)
            val tap = PendingIntent.getActivity(context, 0, walkIntent(context, spot),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = android.app.Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_parking)
                .setContentTitle(context.getString(R.string.park_notif_title))
                .setContentText(label(spot))
                .setSubText(context.getString(R.string.park_notif_tap))
                .setContentIntent(tap)
                .addAction(ParkTimer.setAction(context))
                .setAutoCancel(true)
                .setShowWhen(true)
                .setWhen(spot.time)
                .also { TripTagActions.add(context, it, spot.time) }
                .build()
            nm.notify(NOTIFICATION_ID, n)
        }.onFailure { Diag.error("notifica del parcheggio", it) }
    }
}
