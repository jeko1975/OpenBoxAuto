package dev.openboxauto.car

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import dev.openboxauto.AiAssistants
import dev.openboxauto.AutoStartPrefs
import dev.openboxauto.Destinations
import dev.openboxauto.Diag
import dev.openboxauto.Garage
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.MediaListener
import dev.openboxauto.MusicApp
import dev.openboxauto.NavInfo
import dev.openboxauto.Navigators
import dev.openboxauto.R
import dev.openboxauto.Temperature
import dev.openboxauto.cams.SpeedCamEngine
import dev.openboxauto.cams.SpeedCams
import dev.openboxauto.obd.FuelData
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdAlerts
import dev.openboxauto.obd.ObdLimits
import dev.openboxauto.obd.ObdPid
import dev.openboxauto.tr
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt

/** Tasti dello stile K.I.T.T., nell'ordine in cui li dispone [ObdClusterView]. */
enum class KittKey {
    ALT, OIL_PRESS, OIL_TEMP, EGT, FUEL, P1,
    AUX, SAT_COMM, SCAN, RADAR, TURBO, EJECT,
    AUTO, NORMAL, PURSUIT,
    AM, FM, CB,
}

/**
 * Cosa fanno davvero i tasti dello stile K.I.T.T.: a sinistra dicono un dato dell'auto (e la luce
 * ne segue lo stato: accesa = a posto, lampeggia = da guardare, spenta = l'auto non lo da'), a
 * destra e sotto comandano musica, navigatore, assistente e schermo. EJECT resta scenografico.
 *
 * I modi cambiano solo lo schermo, mai la guida; con l'auto si legge e basta. Un dato che manca si
 * dice che manca, non si inventa. Sul telefono ([phone]) non c'e' una sessione dell'auto: le app
 * si aprono sul telefono e lo schermo non si divide.
 */
class KittPanel(private val activity: Activity, private val pane: Int, private val phone: Boolean) {

    enum class Lamp { OFF, ON, BLINK }

    private val main = Handler(Looper.getMainLooper())
    private val lamps = Array(KittKey.entries.size) { Lamp.OFF }
    private var st = Obd.State()
    private var scanAsked = 0L
    private var listenUntil = 0L

    /** Sovrappressione massima del turbo da quando si e' aperto il cruscotto, in kPa. */
    private var boostPeak: Double? = null

    var mode = KittKey.NORMAL
        private set

    /** Chiamato quando cambia una luce o la riga in basso. */
    var onChange: () -> Unit = {}
    var sfx: () -> KittSfx? = { null }

    fun lamp(k: KittKey): Lamp = lamps[k.ordinal]

    // ---- riga in basso ----

    private var noteUntil = 0L
    private var noteText: () -> String = { "" }

    /** Testo breve sulla riga in basso; si ricalcola mentre si vede, cosi' il turbo resta vivo. */
    private fun note(ms: Long = NOTE_MS, t: () -> String) {
        noteText = t
        noteUntil = SystemClock.uptimeMillis() + ms
        onChange()
    }

    fun note(now: Long): String? = if (now < noteUntil) noteText() else null

    private fun say(t: String) {
        sfx()?.say(t)
        onChange()
    }

    // ---- vita ----

    private val tick = object : Runnable {
        override fun run() {
            finishScan()
            refreshLamps()
            main.postDelayed(this, 1000)
        }
    }

    fun start() {
        main.removeCallbacks(tick)
        tick.run()
        pursuitShown = !phone && mode == KittKey.PURSUIT
    }

    fun stop() {
        main.removeCallbacks(tick)
        main.removeCallbacks(listen)
        main.removeCallbacks(sayTurbo)
        scanAsked = 0L
        pursuitShown = false
    }

    fun update(s: Obd.State) {
        st = s
        boost()?.let { b -> boostPeak = maxOf(boostPeak ?: b, b) }
        finishScan()
    }

    private val connected get() = st.status == Obd.Status.CONNECTED
    private fun value(p: ObdPid): Double? = if (connected) st.values[p.pid] else null
    private fun shown(p: ObdPid, v: Double) = p.text(v)

    private fun level(p: ObdPid): ObdLimits.Level? =
        value(p)?.let { ObdAlerts.limits(activity).level(p, it, value(ObdPid.RPM)) }

    private fun lampOf(ok: Boolean?): Lamp = when (ok) { null -> Lamp.OFF; true -> Lamp.ON; false -> Lamp.BLINK }

    private fun refreshLamps() {
        fun set(k: KittKey, l: Lamp) { lamps[k.ordinal] = l }
        set(KittKey.ALT, lampOf(level(ObdPid.VOLTAGE)?.let { it != ObdLimits.Level.ALARM }))
        set(KittKey.OIL_PRESS, lampOf(serviceFine()))
        val oil = value(ObdPid.OIL)
        set(KittKey.OIL_TEMP, lampOf(if (oil != null) oil < OIL_HOT else level(ObdPid.COOLANT)?.let { it == ObdLimits.Level.NORMAL }))
        set(KittKey.EGT, lampOf(value(ObdPid.CATALYST)?.let { it < CATALYST_HOT }))
        set(KittKey.FUEL, lampOf(level(ObdPid.FUEL)?.let { it == ObdLimits.Level.NORMAL }))
        set(KittKey.P1, if (p1App(activity) != null) Lamp.ON else Lamp.OFF)
        set(KittKey.AUX, if (MusicApp.get(activity) != null) Lamp.ON else Lamp.OFF)
        set(KittKey.SAT_COMM, if (AiAssistants.component(activity, AiAssistants.selected(activity)) != null) Lamp.ON else Lamp.OFF)
        val codes = st.dtcs.takeIf { connected }
        set(KittKey.SCAN, when {
            st.mil == true || !codes.isNullOrEmpty() -> Lamp.BLINK
            codes != null -> Lamp.ON
            else -> Lamp.OFF
        })
        // Avvisi autovelox: accesa quando guardano la strada, lampeggia vicino a una postazione.
        set(KittKey.RADAR, when {
            phone || SpeedCams.status(activity) != SpeedCams.Status.READY -> Lamp.OFF
            SpeedCams.near != null -> Lamp.BLINK
            else -> Lamp.ON
        })
        set(KittKey.TURBO, if ((boost() ?: 0.0) > BOOST_ON) Lamp.ON else Lamp.OFF)
        for (m in MODES) set(m, if (m == mode) Lamp.ON else Lamp.OFF)
        set(KittKey.FM, if (isPlaying(music())) Lamp.ON else Lamp.OFF)
        set(KittKey.CB, if (SystemClock.uptimeMillis() < listenUntil) Lamp.BLINK else Lamp.OFF)
        onChange()
    }

    // ---- tasti ----

    /** Il tasto [k] premuto; suoni ed effetti dei tasti scenografici li fa gia' [ObdClusterView]. */
    fun press(k: KittKey) {
        Diag.log("K.I.T.T.: tasto $k")
        when (k) {
            KittKey.ALT -> voltage()
            KittKey.OIL_PRESS -> service()
            KittKey.OIL_TEMP -> oil()
            KittKey.EGT -> catalyst()
            KittKey.FUEL -> fuel()
            KittKey.P1 -> openP1()
            KittKey.AUX -> openMusic()
            KittKey.SAT_COMM -> openAssistant()
            KittKey.SCAN -> scan()
            KittKey.RADAR -> radar()
            KittKey.TURBO -> turbo()
            KittKey.EJECT -> Unit
            KittKey.AUTO, KittKey.NORMAL, KittKey.PURSUIT -> setMode(k)
            KittKey.AM -> previous()
            KittKey.FM -> playPause()
            KittKey.CB -> talk()
        }
        refreshLamps()
    }

    /** Dato che l'auto non da' (o adattatore scollegato): si dice, e basta. */
    private fun missing(what: String) {
        if (!connected) {
            say(tr(R.string.kitt_say_no_obd))
            note { "OBD --" }
        } else {
            say(tr(R.string.kitt_say_missing, what))
            note { "$what: --" }
        }
    }

    private fun voltage() {
        val v = value(ObdPid.VOLTAGE) ?: return missing(ObdPid.VOLTAGE.label)
        val n = ObdPid.VOLTAGE.format(v)
        say(tr(when {
            level(ObdPid.VOLTAGE) == ObdLimits.Level.ALARM -> R.string.kitt_say_volt_bad
            !ObdLimits.engineOn(value(ObdPid.RPM)) -> R.string.kitt_say_volt_off
            v >= CHARGING_V -> R.string.kitt_say_volt_charging
            else -> R.string.kitt_say_volt
        }, n))
        note { value(ObdPid.VOLTAGE)?.let { "ALT ${shown(ObdPid.VOLTAGE, it)}" } ?: "ALT --" }
    }

    private fun serviceDate() = Garage.current(activity)?.deadlines?.get(Garage.Deadline.SERVICE)
    /** Tagliando a data e, da fermi, quello a chilometri (o il cambio olio): mentre si guida non lampeggia per questi. */
    private fun serviceFine(): Boolean? {
        val date = serviceDays()?.let { it > Garage.WARN_DAYS }
        val km = dev.openboxauto.Upkeep.serviceNow(activity)?.let { it.due.state == dev.openboxauto.Upkeep.State.FAR || (Obd.speedKmh() ?: 0.0) >= 1.0 }
        return if (date == null && km == null) null else date != false && km != false
    }
    private fun serviceDays(): Long? = serviceDate()?.let { Garage.daysLeft(it) }

    /** La pressione dell'olio non e' fra i dati standard dell'OBD: qui il tagliando del garage. */
    private fun service() {
        val date = serviceDate()
        val days = serviceDays()
        dev.openboxauto.Upkeep.serviceNow(activity)?.takeIf { it.due.kmLeft != null }?.let { i ->
            val what = i.upkeep.title(activity)
            say(tr(R.string.kitt_say_service_km, what, dev.openboxauto.UpkeepUi.dueText(activity, i)))
            note { "$what: ${dev.openboxauto.UpkeepUi.kmText(activity, i.due.kmLeft!!, i.km?.origin == dev.openboxauto.CarKm.Origin.ESTIMATE)}" }
            return
        }
        if (date == null || days == null) {
            say(tr(R.string.kitt_say_service_unset))
            note { "${tr(R.string.garage_service)}: --" }
            return
        }
        val locale = Locale.forLanguageTag(tr(R.string.kitt_tts_lang))
        val spoken = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale))
        say(if (days < 0) tr(R.string.kitt_say_service_late, spoken) else tr(R.string.kitt_say_service, spoken, days.toInt()))
        val short = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT))
        note { "${tr(R.string.garage_service)}: $short" }
    }

    private fun oil() {
        val v = value(ObdPid.OIL)
        if (v != null) {
            say(tr(R.string.kitt_say_oil, Temperature.unit.spoken(v)))
            note { value(ObdPid.OIL)?.let { "OIL ${shown(ObdPid.OIL, it)}" } ?: "OIL --" }
            return
        }
        val c = value(ObdPid.COOLANT) ?: return missing(ObdPid.OIL.label)
        say(tr(R.string.kitt_say_oil_coolant, Temperature.unit.spoken(c)))
        note { "OIL -- · ${ObdPid.COOLANT.label} ${shown(ObdPid.COOLANT, value(ObdPid.COOLANT) ?: c)}" }
    }

    private fun catalyst() {
        val v = value(ObdPid.CATALYST) ?: return missing(ObdPid.CATALYST.label)
        say(tr(R.string.kitt_say_catalyst, Temperature.unit.spoken(v)))
        note { value(ObdPid.CATALYST)?.let { "EGT ${shown(ObdPid.CATALYST, it)}" } ?: "EGT --" }
    }

    /** Livello, autonomia, consumo medio e costo del viaggio: solo quelli che si sanno. */
    private fun fuel() {
        val f = FuelData.of(activity, st)
        val spoken = ArrayList<String>()
        val short = ArrayList<String>()
        f.levelPct?.let {
            spoken += tr(R.string.kitt_say_fuel_level, it.roundToInt())
            short += "${it.roundToInt()}%"
        }
        f.rangeKm?.let {
            val d = "${f.unit.distance(it).roundToInt()} ${f.unit.distanceLabel}"
            spoken += tr(R.string.kitt_say_fuel_range, d)
            short += d
        }
        f.trip.avgL100?.let {
            val e = "%.1f".format(f.unit.economy(it)) + " " + f.unit.economyLabel
            spoken += tr(R.string.kitt_say_fuel_avg, e)
            short += e
        }
        f.cost?.takeIf { f.trip.liters > 0 }?.let {
            val m = dev.openboxauto.obd.FuelPrefs.money(it, f.priceDay != null)
            spoken += tr(R.string.kitt_say_fuel_cost, m)
            short += m
        }
        if (spoken.isEmpty()) return missing(ObdPid.FUEL.label)
        say(spoken.joinToString(" "))
        note { "FUEL " + short.joinToString(" · ") }
    }

    /** Quanto il collettore supera la pressione dell'aria fuori, in kPa; serve averle tutte e due. */
    private fun boost(): Double? {
        val map = value(ObdPid.MAP) ?: return null
        return map - (value(ObdPid.BARO) ?: return null)
    }

    private fun bar(kpa: Double) = "%.1f".format(kpa.coerceAtLeast(0.0) / 100)

    private val sayTurbo = Runnable {
        val b = boost() ?: return@Runnable
        val peak = boostPeak ?: b
        say(if (peak < BOOST_ON) tr(R.string.kitt_say_boost_none) else tr(R.string.kitt_say_boost, bar(b), bar(peak)))
    }

    private fun turbo() {
        val b = boost()
        if (b == null) {
            if (connected) return missing(tr(R.string.kitt_turbo_pressure))
            // Senza auto resta l'effetto di scena.
            if (sfx()?.custom(KittSfx.Slot.TURBO) == false) say(tr(R.string.kitt_say_turbo))
            return note { "TURBO --" }
        }
        // Dopo il suono del turbo, per non coprirlo.
        main.removeCallbacks(sayTurbo)
        main.postDelayed(sayTurbo, 1_300)
        note(TURBO_NOTE_MS) { "TURBO ${bar(boost() ?: 0.0)} bar · MAX ${bar(boostPeak ?: 0.0)} bar" }
    }

    // ---- SCAN: codici di errore, in sola lettura ----

    private fun scan() {
        if (!connected) return missing("")
        scanAsked = SystemClock.uptimeMillis()
        Obd.requestDtcs()
        note(SCAN_TIMEOUT_MS) { tr(R.string.obd_dtc_reading) }
    }

    private fun finishScan() {
        if (scanAsked == 0L) return
        val waited = SystemClock.uptimeMillis() - scanAsked
        // Il suono dello scanner fa almeno un paio di passaggi prima della risposta.
        if ((connected && st.dtcReading && waited < SCAN_TIMEOUT_MS) || waited < SCAN_MIN_MS) return
        scanAsked = 0L
        val codes = st.dtcs
        when {
            !connected -> missing("")
            codes == null || st.dtcFailed || st.dtcReading -> {
                say(tr(R.string.kitt_say_scan_failed))
                note { tr(R.string.obd_dtc_failed) }
            }
            codes.isEmpty() -> {
                say(tr(if (st.mil == true) R.string.kitt_say_scan_mil else R.string.kitt_say_scan_none))
                note { tr(R.string.obd_dtc_none) }
            }
            else -> {
                say(activity.resources.getQuantityString(R.plurals.kitt_say_scan_found, codes.size, codes.size))
                note(SCAN_NOTE_MS) { codes.joinToString(" ") }
            }
        }
        refreshLamps()
    }

    // ---- app: sull'auto nell'altro riquadro se lo schermo e' diviso, sul telefono sul telefono ----

    private fun openMusic() {
        val pkg = MusicApp.get(activity) ?: return unset(R.string.kitt_say_music_unset, "AUX --")
        val comp = activity.packageManager.getLaunchIntentForPackage(pkg)?.component ?: return
        open(comp, MusicApp.appLabel(activity, pkg))
    }

    private fun openP1() {
        val comp = p1App(activity)?.let { ComponentName.unflattenFromString(it) }
            ?: return unset(R.string.kitt_say_p1_unset, "P1 --")
        open(comp, AutoStartPrefs.label(activity, comp.flattenToString()))
    }

    private fun openAssistant() {
        val choice = AiAssistants.selected(activity)
        val comp = AiAssistants.component(activity, choice)?.let { ComponentName.unflattenFromString(it) }
            ?: return unset(R.string.kitt_say_assistant_unset, "SAT COMM --")
        open(comp, choice.label)
    }

    /** Il prossimo autovelox davanti, se gli avvisi sono accesi; e comunque il navigatore accanto. */
    private fun radar() {
        val status = if (phone) SpeedCams.Status.OFF else SpeedCams.status(activity)
        val a = SpeedCams.ahead()
        val spoken = when {
            status == SpeedCams.Status.OFF -> null
            status == SpeedCams.Status.SUSPENDED -> tr(R.string.cam_say_suspended)
            status == SpeedCams.Status.NO_DATA -> tr(R.string.cam_say_no_data)
            !SpeedCams.located() -> tr(R.string.cam_say_no_position)
            a == null -> tr(R.string.cam_say_none, SpeedCams.distance(SpeedCamEngine.LOOK_M))
            else -> tr(if (a.cam.average) R.string.cam_say_average else R.string.cam_say_ahead, SpeedCams.distance(a.meters)) + " " +
                (a.cam.limit?.let { tr(R.string.cam_say_limit, SpeedCams.limitText(it)) } ?: tr(R.string.cam_say_limit_unknown))
        }
        if (spoken == null) return openNavigator()
        // Senza navigatore la frase e' comunque quella dell'autovelox.
        if (Navigators.launch(activity) != null) openNavigator()
        say(spoken)
        if (a == null || status != SpeedCams.Status.READY) note { spoken.trimEnd('.') }
        else note { SpeedCams.ahead()?.let { "RADAR ${SpeedCams.distance(it.meters)} · " + (it.cam.limit?.let(SpeedCams::limitText) ?: "--") } ?: "RADAR --" }
    }

    /** Accanto, il navigatore scelto; con [running] quello del viaggio in corso, per mostrarlo. */
    private fun openNavigator(running: String? = null) {
        val nav = Navigators.launch(activity, running) ?: return unset(R.string.kitt_say_nav_unset, "RADAR --")
        Diag.log("K.I.T.T.: apro ${nav.component.packageName} (${nav.how})")
        val label = MusicApp.appLabel(activity, nav.component.packageName)
        note { "> $label" }
        if (phone) return onPhone(nav.intent)
        val r = SurfaceRenderer.current ?: return notReady()
        r.openBeside(pane, nav)
    }

    private fun unset(phrase: Int, short: String) {
        say(tr(phrase))
        note { short }
    }

    private fun open(comp: ComponentName, label: String) {
        note { "> $label" }
        if (phone) {
            onPhone(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(comp))
            return
        }
        val r = SurfaceRenderer.current ?: return notReady()
        r.openBeside(pane, comp.flattenToString(), split = false)
    }

    private fun onPhone(i: Intent) {
        runCatching { activity.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Diag.error("K.I.T.T.: apertura sul telefono", it) }
    }

    private fun notReady() {
        Diag.log("K.I.T.T.: nessuna sessione dell'auto")
        note { tr(R.string.kitt_only_car) }
    }

    // ---- modi: solo lo schermo ----

    /** Il modo sulla riga in basso, quando nessun tasto ha qualcosa da dire. */
    fun modeText(): String = when (mode) {
        KittKey.AUTO -> tr(R.string.kitt_mode_auto)
        // Gli avvisi dei messaggi stanno sull'auto: sul telefono non c'e' niente da silenziare.
        KittKey.PURSUIT -> if (phone) tr(R.string.kitt_say_pursuit).trimEnd('.') else tr(R.string.kitt_mode_pursuit)
        else -> tr(R.string.kitt_mode_normal)
    }

    private fun setMode(k: KittKey) {
        mode = k
        pursuitShown = !phone && k == KittKey.PURSUIT
        if (k == KittKey.AUTO) autoCruise()
        if (k == KittKey.NORMAL && !phone) SurfaceRenderer.current?.fullScreen(pane, CarObdActivity.component(0))
    }

    /** Navigatore accanto, verso Casa; un viaggio gia' in corso non si tocca, si mostra e basta. */
    private fun autoCruise() {
        val home = Destinations.set(activity).firstOrNull { it.id == "home" }
        if (NavInfo.current != null || home == null) {
            openNavigator(NavInfo.current?.pkg)
            if (NavInfo.current == null) note { tr(R.string.kitt_home_unset) }
            return
        }
        note { "> ${home.label}" }
        dev.openboxauto.drive.RouteWeather.destination(home.address)
        // Senza posizione il navigatore si apre ma non parte, e non dice perche'.
        val nav = Navigators.preferred(activity).pkg
        val located = LOCATION.any { activity.packageManager.checkPermission(it, nav) == PackageManager.PERMISSION_GRANTED }
        if (!located && activity.packageManager.getLaunchIntentForPackage(nav) != null) {
            val t = tr(R.string.kitt_say_nav_location, MusicApp.appLabel(activity, nav))
            // Dopo l'annuncio del modo, se no lo interrompe.
            main.postDelayed({ say(t) }, 1_800)
            note(SCAN_NOTE_MS) { t.substringBefore(':').trim() }
        }
        if (phone) return onPhone(Navigators.intent(activity, home.address))
        val r = SurfaceRenderer.current ?: return notReady()
        r.startBeside(pane, Navigators.amArgs(activity, home.address))
    }

    // ---- radio: la musica che c'e' ----

    private fun isPlaying(c: MediaController?) = c?.playbackState?.state == PlaybackState.STATE_PLAYING

    /** La sessione che suona, se no quella dell'app predefinita, se no la prima; mai la nostra. */
    private fun music(): MediaController? {
        if (!MediaListener.isEnabled(activity)) return null
        val msm = activity.getSystemService(MediaSessionManager::class.java) ?: return null
        val all = runCatching { msm.getActiveSessions(MediaListener.component(activity)) }.getOrNull().orEmpty()
            .filter { it.packageName != activity.packageName || dev.openboxauto.radio.Radio.owns(it.sessionToken) }
        val def = MusicApp.get(activity)
        return all.firstOrNull { isPlaying(it) } ?: all.firstOrNull { it.packageName == def } ?: all.firstOrNull()
    }

    private fun previous() {
        val c = music() ?: return unset(R.string.kitt_say_no_music, "AM --")
        if ((c.playbackState?.actions ?: 0L) and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L) c.transportControls.skipToPrevious()
        else for (a in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP))
            c.dispatchMediaButtonEvent(KeyEvent(a, KeyEvent.KEYCODE_MEDIA_PREVIOUS))
        note { "|<< ${MusicApp.appLabel(activity, c.packageName)}" }
    }

    private fun playPause() {
        val c = music()
        if (c != null && c.playbackState != null) {
            if (isPlaying(c)) c.transportControls.pause() else c.transportControls.play()
        } else if (MusicApp.get(activity) != null) {
            MusicApp.play(activity)
        } else return unset(R.string.kitt_say_music_unset, "FM --")
        main.postDelayed({ refreshLamps() }, 400)
    }

    // ---- CB: comando vocale ----

    private val listen = Runnable { SurfaceRenderer.current?.listen() }

    private fun talk() {
        if (phone || SurfaceRenderer.current == null) return notReady()
        listenUntil = SystemClock.uptimeMillis() + LISTEN_MS
        note(LISTEN_MS) { tr(R.string.car_voice_listening) }
        // Dopo il suono del tasto, se no il microfono sente quello.
        main.postDelayed(listen, 350)
    }

    companion object {
        /** App del tasto P1 (componente), scelta nelle impostazioni OBD. */
        const val KEY_P1 = "kitt_p1_app"

        private val MODES = listOf(KittKey.AUTO, KittKey.NORMAL, KittKey.PURSUIT)
        private val LOCATION = listOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)
        private const val NOTE_MS = 7_000L
        private const val TURBO_NOTE_MS = 15_000L
        private const val SCAN_NOTE_MS = 12_000L
        private const val SCAN_MIN_MS = 2_200L
        private const val SCAN_TIMEOUT_MS = 15_000L
        private const val LISTEN_MS = 6_000L
        private const val CHARGING_V = 13.2
        private const val OIL_HOT = 130.0
        private const val CATALYST_HOT = 950.0
        /** Sotto questa sovrappressione (kPa) il turbo non spinge: e' l'errore dei due sensori. */
        private const val BOOST_ON = 5.0

        /** Inseguimento sullo schermo: gli avvisi dei messaggi tacciono, quelli dei guasti no. */
        @Volatile
        var pursuitShown = false
            private set

        fun p1App(context: Context): String? {
            val c = LauncherPrefs.prefs(context).getString(KEY_P1, null) ?: return null
            val cn = ComponentName.unflattenFromString(c) ?: return null
            return c.takeIf { runCatching { context.packageManager.getActivityInfo(cn, 0) }.isSuccess }
        }

        fun setP1App(context: Context, component: String?) {
            LauncherPrefs.prefs(context).edit()
                .apply { if (component == null) remove(KEY_P1) else putString(KEY_P1, component) }.apply()
        }
    }
}
