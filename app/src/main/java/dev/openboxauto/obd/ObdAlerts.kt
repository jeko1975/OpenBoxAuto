package dev.openboxauto.obd

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.StringRes
import dev.openboxauto.Diag
import dev.openboxauto.Garage
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.TempUnit
import dev.openboxauto.Temperature
import dev.openboxauto.car.KittSfx
import dev.openboxauto.drive.DriveAlerts
import dev.openboxauto.tr

/**
 * Avvisi OBD alla guida: liquido caldo, tensione bassa o alta, poco carburante, codice guasto nuovo
 * o spia motore appena accesa. Vive con la sessione dell'auto: [dev.openboxauto.car.MotionMonitor]
 * tiene collegato l'adattatore con le letture lente di [watch] e passa qui ogni pubblicazione;
 * le regole sono in [ObdAlertEngine], la striscia e' quella dei messaggi
 * ([dev.openboxauto.car.MessageBanner]). Dicono il valore letto, non cosa e' rotto ne' cosa fare.
 */
object ObdAlerts {

    /** Avviso con una soglia da scegliere: valori proposti (il primo della lista non e' speciale). */
    enum class Setting(
        val key: String, @StringRes val label: Int, @StringRes val summary: Int,
        val pid: ObdPid, val default: Double, val choices: List<Double>,
    ) {
        COOLANT("obd_alert_coolant", R.string.obd_alert_set_coolant, R.string.obd_alert_from,
            ObdPid.COOLANT, 110.0, listOf(100.0, 105.0, 110.0, 115.0, 120.0)),
        VOLT_OFF("obd_alert_volt_off", R.string.obd_alert_set_volt_off, R.string.obd_alert_below,
            ObdPid.VOLTAGE, 11.8, listOf(11.4, 11.6, 11.8, 12.0, 12.2)),
        VOLT_ON("obd_alert_volt_on", R.string.obd_alert_set_volt_on, R.string.obd_alert_below,
            ObdPid.VOLTAGE, 12.0, listOf(11.6, 11.8, 12.0, 12.4, 12.8, 13.2)),
        VOLT_HIGH("obd_alert_volt_high", R.string.obd_alert_set_volt_high, R.string.obd_alert_from,
            ObdPid.VOLTAGE, 15.2, listOf(14.8, 15.0, 15.2, 15.5, 16.0)),
        FUEL("obd_alert_fuel", R.string.obd_alert_set_fuel, R.string.obd_alert_below,
            ObdPid.FUEL, 10.0, listOf(5.0, 8.0, 10.0, 15.0, 20.0)),
    }

    /** Inizio di tutte le impostazioni degli avvisi (non dello stato, [SEEN_PREFIX]). */
    const val KEY_PREFIX = "obd_alert_"
    private const val KEY_FAULTS = "obd_alert_faults"
    private const val KEY_SOUND = "obd_alert_sound"
    /** Codici gia' visti per auto (id del garage): stato, non impostazione, fuori dal backup. */
    const val SEEN_PREFIX = "obd_seen_faults_"
    private const val MIL_MARK = "MIL"

    /** Sessione ripresa entro questo tempo: stesso viaggio, gli avvisi gia' dati non si ripetono. */
    private const val SAME_TRIP_MS = 30 * 60_000L

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    // ---- impostazioni ----

    fun on(context: Context, s: Setting): Boolean = prefs(context).getBoolean(s.key + "_on", true)

    fun limit(context: Context, s: Setting): Double =
        // I float della preferenza (11.8f = 11.80000019) tornano ai valori proposti.
        prefs(context).getFloat(s.key, s.default.toFloat()).let { Math.round(it * 10) / 10.0 }

    /** Soglie da proporre per [s], in Celsius per il liquido; quella in uso c'e' sempre, anche se viene da un altro backup. */
    fun choices(context: Context, s: Setting): List<Double> =
        if (s.pid.temperature) Temperature.unit(context).limits(s.choices, COOLANT_FAHRENHEIT, s.default, limit(context, s))
        else (s.choices + limit(context, s)).distinct().sorted()

    private val COOLANT_FAHRENHEIT = listOf(210, 220, 230, 240, 250)

    /** [limit] null = avviso spento; la soglia resta, perche' vale anche per i colori. */
    fun set(context: Context, s: Setting, limit: Double?) {
        prefs(context).edit().putBoolean(s.key + "_on", limit != null)
            .apply { if (limit != null) putFloat(s.key, limit.toFloat()) }.apply()
        Diag.log("Avvisi OBD: ${s.name} ${limit ?: "spento"}")
    }

    fun faultsOn(context: Context): Boolean = prefs(context).getBoolean(KEY_FAULTS, true)
    fun setFaults(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_FAULTS, on).apply()

    fun soundOn(context: Context): Boolean = prefs(context).getBoolean(KEY_SOUND, true)
    fun setSound(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_SOUND, on).apply()

    /** Soglie in vigore, anche per i colori di scheda e cruscotto. */
    fun limits(context: Context) = ObdLimits(
        coolant = limit(context, Setting.COOLANT),
        voltLowOff = limit(context, Setting.VOLT_OFF),
        voltLowOn = limit(context, Setting.VOLT_ON),
        voltHigh = limit(context, Setting.VOLT_HIGH),
        fuel = limit(context, Setting.FUEL),
    )

    private fun enabled(context: Context, kind: ObdAlertKind): Boolean = when (kind) {
        ObdAlertKind.COOLANT -> on(context, Setting.COOLANT)
        ObdAlertKind.VOLT_LOW_OFF -> on(context, Setting.VOLT_OFF)
        ObdAlertKind.VOLT_LOW_ON -> on(context, Setting.VOLT_ON)
        ObdAlertKind.VOLT_HIGH -> on(context, Setting.VOLT_HIGH)
        ObdAlertKind.FUEL -> on(context, Setting.FUEL)
        ObdAlertKind.DTC, ObdAlertKind.MIL -> faultsOn(context)
        else -> false // gli avvisi di viaggio non nascono qui (DriveAlerts)
    }

    /**
     * Cosa leggere per gli avvisi accesi, a turno: il liquido una volta su due (4 s), il resto
     * ogni 8. I giri insieme alla tensione, per sapere se il motore gira. Servono anche allo
     * storico della batteria ([BatteryHistory]). Null = tutto spento.
     */
    fun watch(context: Context): Obd.Watch? {
        val coolant = setOf(ObdPid.COOLANT).takeIf { on(context, Setting.COOLANT) }
        val volts = setOf(ObdPid.RPM, ObdPid.VOLTAGE)
            .takeIf { on(context, Setting.VOLT_OFF) || on(context, Setting.VOLT_ON) || on(context, Setting.VOLT_HIGH) ||
                BatteryHistory.enabled(context) }
        // La temperatura esterna, per il ghiaccio, nello stesso turno del carburante.
        val fuel = ((if (on(context, Setting.FUEL)) setOf(ObdPid.FUEL) else emptySet()) + DriveAlerts.pids(context)).takeIf { it.isNotEmpty() }
        // Quelli scelti dall'utente, tre per turno.
        val others = ValueAlerts.limits(context).keys.chunked(3).map { it.toSet() }
        val steps = listOfNotNull(coolant, volts, coolant, fuel) + others
        val faults = faultsOn(context)
        return if (steps.isEmpty() && !faults) null else Obd.Watch(steps, faults)
    }

    // ---- sessione dell'auto (thread principale) ----

    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<(ObdAlert) -> Unit>()
    private var engine: ObdAlertEngine? = null
    private var engineCar = ""
    private var gate = AlertGate()
    private var news = NewReadings()
    private var lastAt = 0L

    /** Ora dell'ultimo avviso mostrato: gli altri suoni aspettano (autovelox). */
    var lastAlertAt = Long.MIN_VALUE / 2
        private set
    /** Ultima lettura dei codici gia' guardata (auto, codici, spia, numero). */
    private var lastFaults: Any? = null

    fun addListener(l: (ObdAlert) -> Unit) { listeners += l }
    fun removeListener(l: (ObdAlert) -> Unit) { listeners -= l }

    /** Impostazioni cambiate: si riparte da capo con le soglie nuove. */
    fun settingsChanged() {
        engine = null
        gate = AlertGate()
        lastFaults = null
    }

    /** Ogni pubblicazione di [Obd] durante la sessione dell'auto. */
    fun onObd(context: Context) {
        val s = Obd.state
        if (s.status != Obd.Status.CONNECTED || listeners.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        val car = Garage.current(context)?.id ?: "none"
        val e = engine?.takeIf { engineCar == car && now - lastAt < SAME_TRIP_MS }
            ?: ObdAlertEngine(limits(context)).also { engine = it; engineCar = car; gate = AlertGate(); news = NewReadings() }
        lastAt = now
        val alerts = e.onValues(s.values, s.readAt).filter { enabled(context, it.kind) } +
            listOfNotNull(if (faultsOn(context)) faults(context, car, s) else null) +
            gate.feed(news.of(s), ValueAlerts.limits(context)).map { ObdAlert(ObdAlertKind.VALUE, it.value, pid = it.pid, limit = it.limit, low = it.low) }
        if (alerts.isEmpty()) return
        lastAlertAt = now
        // Il piu' grave per primo.
        alerts.sortedByDescending { it.kind.severe }.forEach(::post)
        if (soundOn(context)) play(context, alerts.any { it.kind.severe })
    }

    /** Manda un avviso alla striscia, senza suono. */
    fun post(a: ObdAlert) {
        Diag.log("Avviso ${if (a.kind.car) "OBD" else "di viaggio"}: ${title(a)} ${value(a, TempUnit.CELSIUS)} (${detail(a)})")
        listeners.toList().forEach { l -> runCatching { l(a) }.onFailure { Diag.error("avviso OBD", it) } }
    }

    private fun faults(context: Context, car: String, s: Obd.State): ObdAlert? {
        // Auto che non da' i codici (niente mode 03) ma dice la spia: si avvisa almeno di quella.
        val codes = s.dtcs ?: if (s.mil != null) emptyList() else return null
        val now = listOf(car, codes, s.mil, s.dtcCount)
        if (now == lastFaults) return null
        lastFaults = now
        val saved = prefs(context).getStringSet(SEEN_PREFIX + car, emptySet()).orEmpty()
        val memory = ObdFaultMemory(saved - MIL_MARK, MIL_MARK in saved)
        val (next, alert) = memory.onRead(codes, s.mil, s.dtcCount, cleared = s.clear == Obd.Clear.DONE)
        if (next != memory) prefs(context).edit()
            .putStringSet(SEEN_PREFIX + car, next.seen + if (next.mil) setOf(MIL_MARK) else emptySet()).apply()
        return alert
    }

    // ---- testi della striscia ----

    fun title(a: ObdAlert): String = if (!a.kind.car) DriveAlerts.title(a) else if (a.kind == ObdAlertKind.VALUE) a.pid!!.label else tr(when (a.kind) {
        ObdAlertKind.COOLANT -> R.string.obd_alert_coolant
        ObdAlertKind.VOLT_LOW_OFF, ObdAlertKind.VOLT_LOW_ON -> R.string.obd_alert_volt_low
        ObdAlertKind.VOLT_HIGH -> R.string.obd_alert_volt_high
        ObdAlertKind.FUEL -> R.string.obd_alert_fuel
        ObdAlertKind.DTC -> R.string.obd_alert_dtc
        else -> R.string.obd_alert_mil
    })

    /** Seconda riga, piccola: in che condizione. */
    fun detail(a: ObdAlert): String = if (!a.kind.car) DriveAlerts.detail(a)
        else if (a.kind == ObdAlertKind.VALUE) tr(if (a.low) R.string.alerts_under else R.string.alerts_over, a.pid!!.text(a.limit)) else tr(when (a.kind) {
        ObdAlertKind.VOLT_LOW_OFF -> R.string.obd_alert_engine_off
        ObdAlertKind.VOLT_LOW_ON, ObdAlertKind.VOLT_HIGH -> R.string.obd_alert_battery
        ObdAlertKind.DTC -> if (a.mil) R.string.obd_alert_mil else R.string.obd_alert_tap
        else -> R.string.obd_alert_tap
    })

    /** Il valore in grande: "113 °C", "11,6 V", "P0420 +1"; vuoto per la spia. */
    fun value(a: ObdAlert, temp: TempUnit = Temperature.unit): String {
        if (!a.kind.car) return DriveAlerts.value(a, temp)
        val pid = when (a.kind) {
            ObdAlertKind.COOLANT -> ObdPid.COOLANT
            ObdAlertKind.VOLT_LOW_OFF, ObdAlertKind.VOLT_LOW_ON, ObdAlertKind.VOLT_HIGH -> ObdPid.VOLTAGE
            ObdAlertKind.FUEL -> ObdPid.FUEL
            ObdAlertKind.VALUE -> a.pid!!
            ObdAlertKind.DTC -> return a.codes.first() + if (a.codes.size > 1) " +${a.codes.size - 1}" else ""
            else -> return ""
        }
        return a.value?.let { pid.text(it, temp) }.orEmpty()
    }

    fun icon(a: ObdAlert): Int = when (a.kind) {
        ObdAlertKind.COOLANT -> R.drawable.ic_thermo
        ObdAlertKind.VOLT_LOW_OFF, ObdAlertKind.VOLT_LOW_ON, ObdAlertKind.VOLT_HIGH -> R.drawable.ic_battery
        ObdAlertKind.FUEL -> R.drawable.ic_fuel
        ObdAlertKind.DTC, ObdAlertKind.MIL, ObdAlertKind.VALUE -> R.drawable.ic_obd
        else -> DriveAlerts.icon(a)
    }

    // ---- suono ----

    private var sfx: KittSfx? = null
    private val sfxOff = Runnable { sfx?.release(); sfx = null }

    /** Il rintocco degli avvisi non gravi, per chi decide da se' quando suonare ([DriveAlerts]). */
    fun playNotice(context: Context) = play(context, severe = false)

    /** Un rintocco nelle casse dell'auto, come la voce di un navigatore ([KittSfx]). */
    private fun play(context: Context, severe: Boolean) {
        main.removeCallbacks(sfxOff)
        val k = sfx ?: KittSfx(context.applicationContext).also { sfx = it }
        k.play(if (severe) KittSfx.Fx.ALARM else KittSfx.Fx.NOTICE)
        main.postDelayed(sfxOff, 5_000)
    }
}
