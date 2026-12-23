package dev.openboxauto.cams

import android.content.Context
import android.content.SharedPreferences
import android.location.Location
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telephony.TelephonyManager
import dev.openboxauto.BuildConfig
import dev.openboxauto.Diag
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.Trip
import dev.openboxauto.UpdateCheck
import dev.openboxauto.car.KittSfx
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdAlerts
import dev.openboxauto.tr
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Avvisi degli autovelox fissi segnati su OpenStreetMap, sopra qualsiasi app dell'auto. Spenti di
 * base: i dati sono incompleti e in alcuni paesi questi avvisi sono vietati ([SpeedCamCountries]).
 *
 * La posizione non esce dal telefono: si scarica l'elenco di un paese intero (`data/speedcams/` del
 * repository, preparato da `tools/speedcams.py`) e il confronto si fa qui. Il GPS e' quello di
 * [dev.openboxauto.car.MotionMonitor], nessun ascoltatore in piu'. Le regole sono in
 * [SpeedCamEngine], la striscia e' quella dei messaggi ([dev.openboxauto.car.MessageBanner]).
 *
 * Nel registro mai dove: solo distanza e limite. Tutto sul thread principale, tranne file e rete.
 */
object SpeedCams {

    const val KEY_ON = "cam_on"
    private const val KEY_SOUND = "cam_sound"
    const val KEY_COUNTRY = "cam_country"
    /** Stato, fuori dal backup: prossimo scaricamento, data dei dati per paese, ultimo paese visto dalla rete. */
    const val KEY_NEXT = "cam_next"
    const val KEY_DAY = "cam_day"
    const val KEY_SEEN_ISO = "cam_seen_iso"

    private const val BASE = "https://raw.githubusercontent.com/${UpdateCheck.REPO}/main/data/speedcams/"
    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 24 * HOUR_MS
    /** L'elenco cambia poco: si riguarda una volta alla settimana, in Wi-Fi. */
    private const val REFRESH_MS = 7 * DAY_MS
    private const val MAX_BYTES = 8 * 1024 * 1024
    /** Subito dopo un avviso OBD il suono resta suo. */
    private const val OBD_SOUND_MS = 4_000L

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    // ---- impostazioni ----

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ON, false)

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ON, on).apply()
        Diag.log("Avvisi autovelox: ${if (on) "accesi" else "spenti"}")
    }

    fun soundOn(context: Context): Boolean = prefs(context).getBoolean(KEY_SOUND, true)
    fun setSound(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_SOUND, on).apply()

    /** Paese scelto; di base quello della SIM, se c'e' il suo elenco, se no l'Italia. */
    fun country(context: Context): String {
        prefs(context).getString(KEY_COUNTRY, null)?.takeIf { it in SpeedCamCountries.AVAILABLE }?.let { return it }
        val sim = context.getSystemService(TelephonyManager::class.java)?.simCountryIso.orEmpty().uppercase(Locale.ROOT)
        return if (sim in SpeedCamCountries.AVAILABLE) sim else "IT"
    }

    fun setCountry(context: Context, iso: String) {
        prefs(context).edit().putString(KEY_COUNTRY, iso).remove(KEY_NEXT).apply()
        Diag.log("Avvisi autovelox: paese $iso")
    }

    /** Data dei dati di OpenStreetMap scaricati per il paese scelto, null se non ci sono. */
    fun dataDay(context: Context): Instant? {
        val iso = country(context)
        if (!file(context, iso).exists()) return null
        return prefs(context).getString(KEY_DAY + "_" + iso, null)?.let { runCatching { Instant.parse(it) }.getOrNull() }
    }

    /**
     * Paese in cui si e' secondo la rete dell'operatore, se li' gli avvisi sono vietati. Senza campo
     * vale l'ultimo visto: in galleria al confine non si riaccendono da soli.
     */
    fun suspendedIn(context: Context): String? {
        val net = context.getSystemService(TelephonyManager::class.java)?.networkCountryIso.orEmpty().uppercase(Locale.ROOT)
        val p = prefs(context)
        val last = p.getString(KEY_SEEN_ISO, null)
        if (net.isNotEmpty() && net != last) p.edit().putString(KEY_SEEN_ISO, net).apply()
        return net.ifEmpty { last }?.takeIf { SpeedCamCountries.banned(it) }
    }

    // ---- dati ----

    private fun file(context: Context, iso: String) = File(File(context.filesDir, "speedcams"), "$iso.tsv")

    @Volatile private var downloading = false

    /**
     * Scarica se e' ora: una volta alla settimana e solo in Wi-Fi; se l'elenco manca subito, su
     * qualsiasi rete (qualche decina di KB). Dopo un errore si riprova dopo un'ora.
     */
    fun refreshIfDue(context: Context) {
        if (!enabled(context) || downloading) return
        val net = context.getSystemService(ConnectivityManager::class.java)
        if (net.activeNetwork == null) return
        val now = System.currentTimeMillis()
        val next = prefs(context).getLong(KEY_NEXT, 0L)
        val waiting = now < next && next - now <= REFRESH_MS // oltre: orologio spostato indietro
        if (waiting) return
        if (file(context, country(context)).exists() && net.isActiveNetworkMetered) return
        download(context) {}
    }

    /** Scarica adesso l'elenco del paese scelto; [done] sul thread principale. */
    fun download(context: Context, done: (Boolean) -> Unit) {
        if (downloading) return
        downloading = true
        val app = context.applicationContext
        val iso = country(app)
        Thread({
            val ok = try {
                val l = fetch(app, iso)
                prefs(app).edit().putString(KEY_DAY + "_" + iso, l.day.toString()).apply()
                Diag.log("Autovelox $iso: ${l.cams.size} postazioni, dati di OpenStreetMap del ${l.day}")
                true
            } catch (e: Exception) {
                Diag.log("Autovelox $iso: elenco non scaricato (${e.javaClass.simpleName}: ${e.message})")
                false
            }
            main.post {
                downloading = false
                // Paese cambiato intanto: il prossimo tentativo resta libero.
                if (iso == country(app)) prefs(app).edit().putLong(KEY_NEXT, System.currentTimeMillis() + if (ok) REFRESH_MS else HOUR_MS).apply()
                if (ok && active) reload()
                done(ok)
            }
        }, "Autovelox").apply { isDaemon = true }.start()
    }

    /** Scarica, controlla e solo dopo sostituisce il file di prima. Bloccante. */
    private fun fetch(context: Context, iso: String): SpeedCamList {
        val c = URL("$BASE$iso.tsv").openConnection() as HttpURLConnection
        val bytes = try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "OpenBoxAuto/${BuildConfig.VERSION_NAME}")
            if (c.responseCode != 200) throw IOException("risposta ${c.responseCode}")
            c.inputStream.use { s ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = s.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_BYTES) throw IOException("file troppo grande")
                }
                out.toByteArray()
            }
        } finally {
            c.disconnect()
        }
        val list = SpeedCamList.parse(bytes.inputStream().bufferedReader().lineSequence())
        if (list?.country != iso) throw IOException("file non riconosciuto")
        val f = file(context, iso)
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(f)) throw IOException("file non salvato")
        return list
    }

    // ---- sessione dell'auto (thread principale) ----

    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var active = false
    private var engine: SpeedCamEngine? = null
    private var loads = 0
    private var suspended: String? = null
    private var suspendedAt = 0L
    private var lastFixAt = 0L

    /** Postazione alla distanza dell'avviso, null se non ce n'e' (per la striscia e per la luce di RADAR). */
    var near: CamAhead? = null
        private set
    /** La prima davanti, entro [SpeedCamEngine.LOOK_M]. */
    private var next: CamAhead? = null

    /** Avviso nuovo (true) o distanza cambiata (false); con [near] null la postazione e' passata. */
    private val listeners = mutableListOf<(Boolean) -> Unit>()

    fun addListener(l: (Boolean) -> Unit) { listeners += l }
    fun removeListener(l: (Boolean) -> Unit) { listeners -= l }

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == KEY_ON || key == KEY_COUNTRY) reload()
    }

    /** Sessione dell'auto aperta. */
    fun start(context: Context) {
        app = context.applicationContext
        active = true
        prefs(context).registerOnSharedPreferenceChangeListener(prefListener)
        reload()
        refreshIfDue(context)
    }

    fun stop(context: Context) {
        active = false
        prefs(context).unregisterOnSharedPreferenceChangeListener(prefListener)
        engine = null
        clear()
    }

    /** Rilegge il file fuori dal thread principale; l'elenco sta in memoria solo con l'auto e gli avvisi accesi. */
    private fun reload() {
        val c = app ?: return
        val n = ++loads
        if (!active || !enabled(c)) {
            engine = null
            clear()
            return
        }
        if (testing) return
        val f = file(c, country(c))
        Thread({
            val list = runCatching { if (f.exists()) f.bufferedReader().useLines { SpeedCamList.parse(it) } else null }
                .onFailure { Diag.error("elenco degli autovelox", it) }.getOrNull()
            main.post {
                if (n != loads || !active || testing) return@post
                engine = list?.let { SpeedCamEngine(it) }
                clear()
                if (list == null) refreshIfDue(c)
            }
        }, "AutoveloxFile").apply { isDaemon = true }.start()
    }

    private fun clear() {
        next = null
        if (near != null) {
            near = null
            tell(false)
        }
    }

    private fun tell(alert: Boolean) =
        listeners.toList().forEach { l -> runCatching { l(alert) }.onFailure { Diag.error("avviso autovelox", it) } }

    /** Ogni posizione del GPS durante la sessione dell'auto. */
    fun onLocation(context: Context, loc: Location) {
        if (testing) return
        onFix(context, loc)
    }

    private fun onFix(context: Context, loc: Location) {
        val e = engine ?: return
        if (!loc.hasAccuracy() || loc.accuracy > MAX_ACCURACY_M) return
        val now = SystemClock.elapsedRealtime()
        if (now - suspendedAt > 10_000L || suspendedAt == 0L) {
            suspendedAt = now
            val was = suspended
            suspended = if (testing) testIso?.takeIf { SpeedCamCountries.banned(it) } else suspendedIn(context)
            if (was != suspended) Diag.log("Avvisi autovelox: " + (suspended?.let { "sospesi, paese $it" } ?: "ripresi"))
        }
        if (suspended != null) return clear()
        lastFixAt = now
        val kmh = (if (testing) null else Obd.speedKmh()) ?: if (loc.hasSpeed()) loc.speed * 3.6 else return
        val r = e.onFix(CamFix(loc.latitude, loc.longitude, kmh, if (loc.hasBearing()) loc.bearing.toDouble() else null, now))
        next = r.next
        val was = near
        near = r.next?.takeIf { r.near }
        if (r.alert) {
            Diag.log("Avviso autovelox: ${distance(r.next!!.meters)}, limite ${r.next.cam.limit?.value ?: "non noto"}")
            // I guasti hanno la precedenza anche nel suono.
            if (soundOn(context) && now - ObdAlerts.lastAlertAt > OBD_SOUND_MS) play(context)
        }
        if (r.alert || was != null || near != null) tell(r.alert)
        main.removeCallbacks(lost)
        main.postDelayed(lost, LOST_MS)
    }

    /** GPS perso (galleria): la distanza sarebbe inventata, si toglie. */
    private val lost = Runnable { clear() }

    const val MAX_ACCURACY_M = 50f
    private const val LOST_MS = 6_000L

    // ---- tasto RADAR ----

    enum class Status { OFF, SUSPENDED, NO_DATA, READY }

    fun status(context: Context): Status = when {
        !enabled(context) -> Status.OFF
        !active -> Status.OFF // sul telefono, senza l'auto, non si guarda la strada
        suspended != null -> Status.SUSPENDED
        engine == null -> Status.NO_DATA
        else -> Status.READY
    }

    /** La prima postazione davanti, se il GPS e' di adesso. */
    fun ahead(): CamAhead? = next?.takeIf { SystemClock.elapsedRealtime() - lastFixAt <= LOST_MS }

    /** Il GPS da' la posizione: se no «nessuna davanti» sarebbe inventato. */
    fun located(): Boolean = lastFixAt != 0L && SystemClock.elapsedRealtime() - lastFixAt <= LOST_MS

    // ---- testi ----

    /** Distanza arrotondata come la direbbe un navigatore: "350 m", "1,2 km", "400 yd", "0,8 mi". */
    fun distance(meters: Double): String {
        fun step(v: Double) = if (v < 100) (v / 10).roundToInt() * 10 else (v / 50).roundToInt() * 50
        val c = app
        if (c != null && Trip.miles(c)) {
            val mi = meters / 1609.344
            return if (mi < 0.5) "${step(meters / 0.9144)} yd" else "%.1f mi".format(mi)
        }
        return if (meters < 975) "${step(meters)} m" else "%.1f km".format(meters / 1000)
    }

    fun title(a: CamAhead): String = tr(if (a.cam.average) R.string.cam_banner_average else R.string.cam_banner_title)

    fun detail(a: CamAhead): String = tr(if (a.cam.limit == null) R.string.cam_banner_no_limit else R.string.cam_banner_source)

    fun limitText(l: SpeedLimit): String = "${l.value} ${if (l.mph) "mph" else "km/h"}"

    // ---- suono ----

    private var sfx: KittSfx? = null
    private val sfxOff = Runnable { sfx?.release(); sfx = null }

    /** Il rintocco degli avvisi non gravi, sullo stesso canale ([KittSfx]). */
    private fun play(context: Context) {
        main.removeCallbacks(sfxOff)
        val k = sfx ?: KittSfx(context.applicationContext).also { sfx = it }
        k.play(KittSfx.Fx.NOTICE)
        main.postDelayed(sfxOff, 5_000)
    }

    // ---- prove (solo build di debug, DebugCameraActivity) ----

    private var testing = false
    private var testIso: String? = null

    /** Elenco finto e posizioni finte al posto di quelli veri; null torna ai veri. [iso]: paese finto della rete. */
    fun test(context: Context, list: SpeedCamList?, iso: String? = null) {
        if (!BuildConfig.DEBUG) return
        app = context.applicationContext
        testing = list != null
        testIso = iso
        suspended = null
        suspendedAt = 0L
        clear()
        if (list != null) engine = SpeedCamEngine(list) else reload()
    }

    fun testFix(context: Context, loc: Location) {
        if (testing) onFix(context, loc)
    }
}
