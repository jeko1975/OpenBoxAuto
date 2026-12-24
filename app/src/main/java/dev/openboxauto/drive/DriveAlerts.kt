package dev.openboxauto.drive

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.StringRes
import dev.openboxauto.BuildConfig
import dev.openboxauto.Diag
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.TempUnit
import dev.openboxauto.Temperature
import dev.openboxauto.Weather
import dev.openboxauto.car.AnimationSaver
import dev.openboxauto.car.CarVoice
import dev.openboxauto.car.VoiceEnd
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdAlert
import dev.openboxauto.obd.ObdAlertKind
import dev.openboxauto.obd.ObdAlerts
import dev.openboxauto.obd.ObdPid
import dev.openboxauto.tr
import java.util.Locale

/**
 * Avvisi di viaggio che non sono guasti dell'auto: possibile ghiaccio ([IceRule]), telefono caldo
 * ([HeatRule], che intanto ferma le animazioni con [AnimationSaver]), pausa ([BreakRule]) e meteo lungo il
 * percorso ([RouteWeather], spento di base). Usano la striscia
 * degli avvisi OBD ([ObdAlerts.post]) ma vengono dopo i guasti e dopo gli autovelox, aspettano la fine di
 * una telefonata e non coprono la voce del navigatore. Si fanno sentire con la voce dell'app
 * ([CarVoice]) o con un rintocco ([How]).
 *
 * Vive con la sessione dell'auto: lo accende e lo spegne [dev.openboxauto.car.MotionMonitor], che sa se
 * l'auto si muove. Funziona anche senza adattatore OBD. Tutto sul thread principale.
 */
object DriveAlerts {

    /** Inizio di tutte le impostazioni di questi avvisi. */
    const val KEY_PREFIX = "drive_alert_"
    private const val KEY_ICE_ON = "drive_alert_ice_on"
    private const val KEY_ICE = "drive_alert_ice"
    private const val KEY_ROUTE_ON = "drive_alert_route_on"
    private const val KEY_HEAT_ON = "drive_alert_heat_on"
    private const val KEY_BREAK_ON = "drive_alert_break_on"
    private const val KEY_BREAK = "drive_alert_break_min"
    /** Stato, non impostazione: fuori dal backup e senza il prefisso. */
    const val KEY_BREAK_STATE = "drive_break_state"
    private const val KEY_SOUND = "drive_alert_sound"

    const val ICE_DEFAULT = 3.0
    private val ICE_CHOICES = listOf(0.0, 1.0, 2.0, 3.0, 4.0, 5.0)
    private val ICE_FAHRENHEIT = listOf(32, 34, 36, 38, 40)

    const val BREAK_DEFAULT = 120
    /** Minuti di guida. */
    val BREAK_CHOICES = listOf(60, 90, 120, 150, 180, 240)
    private const val SAVE_MS = 60_000L

    private const val TICK_MS = 5_000L
    /** Sessione ripresa entro questo tempo: stesso viaggio, il ghiaccio gia' detto non si ripete. */
    private const val SAME_TRIP_MS = 30 * 60_000L
    /** Quanto si aspetta che l'adattatore si colleghi e dica se l'auto ha il sensore, prima di usare il meteo. */
    private const val WAIT_CAR_MS = 90_000L
    /** Un guasto ha appena suonato: due rintocchi insieme non si capiscono. */
    private const val AFTER_FAULT_MS = 10_000L
    /** Passata la striscia da un po', la frase non serve piu'. */
    private const val VOICE_WAIT_MS = 30_000L
    private const val SOUND_RETRY_MS = 2_000L
    private const val SOUND_TRIES = 6
    /** «Possibile ghiaccio» detto da poco: quello previsto sul percorso aspetta. */
    private const val ICE_SAID_MS = 30 * 60_000L

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    // ---- impostazioni ----

    fun iceOn(context: Context) = prefs(context).getBoolean(KEY_ICE_ON, true)
    fun setIce(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_ICE_ON, on).apply()
    fun iceLimit(context: Context): Double = prefs(context).getFloat(KEY_ICE, ICE_DEFAULT.toFloat()).toDouble()
    fun setIceLimit(context: Context, celsius: Double) = prefs(context).edit().putFloat(KEY_ICE, celsius.toFloat()).apply()
    /** Soglie da proporre, in Celsius, nell'unita' scelta; quella in uso c'e' sempre. */
    fun iceChoices(context: Context): List<Double> =
        Temperature.unit(context).limits(ICE_CHOICES, ICE_FAHRENHEIT, ICE_DEFAULT, iceLimit(context))

    /** Spento finche' non lo si accende: manda fuori alcuni punti del percorso ([RouteWeather]). */
    fun routeOn(context: Context) = prefs(context).getBoolean(KEY_ROUTE_ON, false)
    fun setRoute(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_ROUTE_ON, on).apply()

    fun heatOn(context: Context) = prefs(context).getBoolean(KEY_HEAT_ON, true)
    fun setHeat(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_HEAT_ON, on).apply()

    fun breakOn(context: Context) = prefs(context).getBoolean(KEY_BREAK_ON, true)
    fun setBreak(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_BREAK_ON, on).apply()
    fun breakMinutes(context: Context): Int = prefs(context).getInt(KEY_BREAK, BREAK_DEFAULT).coerceAtLeast(1)
    fun setBreakMinutes(context: Context, minutes: Int) = prefs(context).edit().putInt(KEY_BREAK, minutes).apply()

    /** Come si fanno sentire, oltre alla striscia. */
    enum class How(val key: String, @StringRes val label: Int) {
        VOICE("voice", R.string.drive_alert_how_voice),
        CHIME("chime", R.string.drive_alert_how_chime),
        SILENT("off", R.string.drive_alert_how_off),
    }

    /** Finche' non si sceglie: a voce, o niente se il suono degli avvisi OBD e' spento. */
    fun how(context: Context): How = prefs(context).getString(KEY_SOUND, null).let { k -> How.entries.firstOrNull { it.key == k } }
        ?: if (ObdAlerts.soundOn(context)) How.VOICE else How.SILENT
    fun setHow(context: Context, how: How) = prefs(context).edit().putString(KEY_SOUND, how.key).apply()

    /** Valori dell'auto da leggere ogni tanto, insieme a quelli degli avvisi OBD. */
    fun pids(context: Context): Set<ObdPid> = if (iceOn(context)) setOf(ObdPid.AMBIENT) else emptySet()

    // ---- sessione dell'auto ----

    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var moving: () -> Boolean = { false }
    private var startedAt = 0L
    private var lastTick = 0L
    private var ice: IceRule? = null
    private var iceSaidAt: Long? = null
    private var heat = HeatRule()
    private var pause = BreakRule()
    private var pauseSavedAt = 0L
    private val queue = AlertQueue()

    private val tick = object : Runnable {
        override fun run() {
            val c = app ?: return
            runCatching { onTick(c, SystemClock.elapsedRealtime()) }.onFailure { Diag.error("avvisi di viaggio", it) }
            main.postDelayed(this, TICK_MS)
        }
    }

    fun start(context: Context, moving: () -> Boolean) {
        app = context.applicationContext
        this.moving = moving
        startedAt = SystemClock.elapsedRealtime()
        if (startedAt - lastTick > SAME_TRIP_MS) ice = null
        pause = BreakRule(BreakRule.State.decode(prefs(context).getString(KEY_BREAK_STATE, null)))
        main.removeCallbacks(tick)
        main.postDelayed(tick, TICK_MS)
    }

    private fun savePause(context: Context) =
        prefs(context).edit().putString(KEY_BREAK_STATE, pause.state.encode()).apply()

    /** [moving] lo stesso di [start]: se intanto e' partita un'altra sessione, gli avvisi sono suoi e restano. */
    fun stop(moving: () -> Boolean) {
        if (moving !== this.moving) return
        main.removeCallbacks(tick)
        main.removeCallbacks(chime)
        queue.clear()
        app?.let(::savePause)
        heat = HeatRule()
        AnimationSaver.on = false
        app = null
        this.moving = { false }
    }

    private fun onTick(context: Context, now: Long) {
        lastTick = now
        if (iceOn(context)) {
            val rule = ice?.takeIf { it.limit == iceLimit(context) } ?: IceRule(iceLimit(context)).also { ice = it }
            rule.onTick(now, carTemperature(), waitingCar(context, now), weather(), moving())?.let {
                iceSaidAt = now
                queue.add(now, it)
            }
        } else queue.remove(ObdAlertKind.ICE)

        if (routeOn(context)) RouteWeather.onTick(context, now, iceHere(context, now)).forEach { queue.add(now, it) }
        else {
            RouteWeather.off()
            ROUTE.forEach(queue::remove)
        }

        if (heatOn(context)) {
            heat.onTick(now, thermalStatus(context), batteryCelsius(context))?.let {
                if (it.kind == ObdAlertKind.PHONE_HOTTER) queue.remove(ObdAlertKind.PHONE_HOT)
                queue.add(now, it)
            }
        } else {
            heat = HeatRule()
            queue.remove(ObdAlertKind.PHONE_HOT)
            queue.remove(ObdAlertKind.PHONE_HOTTER)
        }
        if (AnimationSaver.on != heat.saving) {
            AnimationSaver.on = heat.saving
            Diag.log("Telefono ${if (heat.saving) "caldo: animazioni ferme" else "raffreddato: animazioni come prima"}")
        }

        val on = breakOn(context)
        val before = pause.state
        pause.onTick(System.currentTimeMillis(), moving(), if (on) breakMinutes(context) * 60_000L else null)?.let { queue.add(now, it) }
        if (!on) queue.remove(ObdAlertKind.BREAK)
        // Android puo' chiudere l'app senza avvisare: al massimo si perde un minuto.
        if (pause.state != before && (now - pauseSavedAt >= SAVE_MS || pause.state.toldMs != before.toldMs)) {
            pauseSavedAt = now
            savePause(context)
        }

        val due = queue.due(now, inCall(context))
        if (due.isEmpty()) return
        due.forEach(ObdAlerts::post)
        when (how(context)) {
            How.VOICE -> CarVoice.say(context, due.joinToString(" ", transform = ::spoken), waitMs = VOICE_WAIT_MS) {
                if (it == VoiceEnd.FAILED) startChime() // telefono senza sintesi vocale
            }
            How.CHIME -> startChime()
            How.SILENT -> Unit
        }
    }

    /** «Possibile ghiaccio» vale gia' qui, detto da poco o sul punto di dirlo. */
    private fun iceHere(context: Context, now: Long): Boolean {
        if (!iceOn(context)) return false
        if (iceSaidAt?.let { now - it < ICE_SAID_MS } == true) return true
        val celsius = (carTemperature() ?: weather()?.takeIf { now - it.at <= IceRule.WEATHER_FRESH_MS })?.celsius
        return celsius != null && celsius <= iceLimit(context)
    }

    private val ROUTE = listOf(ObdAlertKind.ROUTE_RAIN, ObdAlertKind.ROUTE_SNOW, ObdAlertKind.ROUTE_ICE)

    private fun startChime() {
        soundTries = 0
        main.removeCallbacks(chime)
        chime.run()
    }

    private fun carTemperature(): IceRule.Reading? {
        val s = Obd.state
        if (s.status != Obd.Status.CONNECTED) return null
        return IceRule.Reading(s.values[ObdPid.AMBIENT.pid] ?: return null, s.readAt[ObdPid.AMBIENT.pid] ?: return null)
    }

    private fun waitingCar(context: Context, now: Long): Boolean =
        now - startedAt < WAIT_CAR_MS && Obd.configured(context) &&
            Obd.state.supported?.contains(ObdPid.AMBIENT.pid) != false

    /** Il meteo gia' in memoria: lo tiene fresco [dev.openboxauto.WeatherKeeper], qui non si scarica niente. */
    private fun weather(): IceRule.Reading? = Weather.cached()?.let { IceRule.Reading(it.temperature, it.at) }

    /** L'avviso del ghiaccio e' acceso e gli serve il meteo, perche' l'auto non da' la temperatura. */
    fun wantsWeather(context: Context, now: Long): Boolean =
        app != null && iceOn(context) && IceRule.needsWeather(now, carTemperature(), waitingCar(context, now))

    /** Quanto il telefono sta rallentando per il caldo, da 0 a 6. */
    private fun thermalStatus(context: Context): Int? =
        runCatching { context.getSystemService(PowerManager::class.java)?.currentThermalStatus }.getOrNull()

    private fun batteryCelsius(context: Context): Double? =
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }?.let { it / 10.0 }

    // ---- telefonate, navigatore e suono ----

    /** Telefonata che squilla o in corso, anche di WhatsApp e simili: si capisce dall'audio, senza permessi. */
    private fun inCall(context: Context): Boolean = when (context.getSystemService(AudioManager::class.java)?.mode) {
        null, AudioManager.MODE_NORMAL, AudioManager.MODE_INVALID, AudioManager.MODE_CURRENT -> false
        else -> true
    }

    private var soundTries = 0
    /** Il rintocco aspetta che il navigatore finisca la frase; se non finisce, resta solo la striscia. */
    private val chime = object : Runnable {
        override fun run() {
            val c = app ?: return
            if (inCall(c) || SystemClock.elapsedRealtime() - ObdAlerts.lastAlertAt < AFTER_FAULT_MS) return
            if (!CarVoice.busy && !CarVoice.othersTalking(c)) ObdAlerts.playNotice(c)
            else if (++soundTries < SOUND_TRIES) main.postDelayed(this, SOUND_RETRY_MS)
            else Diag.log("Avviso di viaggio senza suono: parla il navigatore")
        }
    }

    // ---- testi della striscia ----

    fun title(a: ObdAlert): String = tr(when (a.kind) {
        ObdAlertKind.PHONE_HOT -> R.string.drive_alert_heat
        ObdAlertKind.PHONE_HOTTER -> R.string.drive_alert_hotter
        ObdAlertKind.BREAK -> R.string.drive_alert_break
        ObdAlertKind.ROUTE_RAIN -> R.string.route_rain
        ObdAlertKind.ROUTE_SNOW -> R.string.route_snow
        ObdAlertKind.ROUTE_ICE -> R.string.route_ice
        else -> R.string.drive_alert_ice
    })

    fun detail(a: ObdAlert): String = if (a.kind in ROUTE) {
        a.celsius?.let { tr(R.string.route_detail_temp, Temperature.unit.text(it)) } ?: tr(R.string.route_detail)
    } else tr(when {
        a.kind == ObdAlertKind.PHONE_HOT -> R.string.drive_alert_heat_detail
        a.kind == ObdAlertKind.PHONE_HOTTER -> R.string.drive_alert_hotter_detail
        a.kind == ObdAlertKind.BREAK -> R.string.drive_alert_break_detail
        a.source == TempSource.CAR -> R.string.drive_alert_ice_car
        else -> R.string.drive_alert_ice_weather
    })

    fun value(a: ObdAlert, temp: TempUnit = Temperature.unit): String = if (a.kind == ObdAlertKind.BREAK) {
        val min = a.value?.toInt() ?: 0
        if (min % 60 == 0) "${min / 60} h" else tr(R.string.trip_hm, min / 60, min % 60)
    } else if (a.kind in ROUTE) shortTime(a.value?.toInt() ?: 0)
    else a.value?.let { ObdPid.AMBIENT.text(it, temp) }.orEmpty()

    /** "~40 min", "~1 h 30": i minuti del meteo lungo il percorso, una stima. */
    fun shortTime(minutes: Int): String = "~" + when {
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0 -> "${minutes / 60} h"
        else -> tr(R.string.trip_hm, minutes / 60, minutes % 60)
    }

    /** La frase detta a voce. */
    private fun spoken(a: ObdAlert): String = when (a.kind) {
        ObdAlertKind.ICE -> tr(if (a.source == TempSource.CAR) R.string.drive_alert_ice_say_car else R.string.drive_alert_ice_say_weather,
            // «3 °C» le voci lo leggono bene; i Fahrenheit si scrivono per esteso.
            a.value?.takeIf { Temperature.unit == TempUnit.FAHRENHEIT }?.let(TempUnit.FAHRENHEIT::spoken) ?: value(a))
        ObdAlertKind.BREAK -> tr(R.string.drive_alert_break_say, duration(a.value?.toInt() ?: 0))
        ObdAlertKind.ROUTE_RAIN -> tr(R.string.route_say_rain, duration(a.value?.toInt() ?: 0))
        ObdAlertKind.ROUTE_SNOW -> tr(R.string.route_say_snow, duration(a.value?.toInt() ?: 0))
        ObdAlertKind.ROUTE_ICE -> tr(R.string.route_say_ice, duration(a.value?.toInt() ?: 0))
        else -> "${title(a)}. ${detail(a)}."
    }

    /** "2 ore", "1 ora e 30 minuti", nella lingua dell'app. */
    fun duration(minutes: Int): String = MeasureFormat.getInstance(Locale.getDefault(), MeasureFormat.FormatWidth.WIDE).formatMeasures(
        *listOfNotNull(
            Measure(minutes / 60, MeasureUnit.HOUR).takeIf { minutes >= 60 },
            Measure(minutes % 60, MeasureUnit.MINUTE).takeIf { minutes % 60 != 0 || minutes < 60 },
        ).toTypedArray())

    fun icon(a: ObdAlert): Int = when (a.kind) {
        ObdAlertKind.ICE, ObdAlertKind.ROUTE_SNOW, ObdAlertKind.ROUTE_ICE -> R.drawable.ic_snow
        ObdAlertKind.ROUTE_RAIN -> R.drawable.ic_rain
        ObdAlertKind.BREAK -> R.drawable.ic_break
        else -> R.drawable.ic_phone_hot
    }

    // ---- prove (solo build di debug, DebugDriveAlertsActivity) ----

    /** Come se si guidasse gia' da [minutes] senza una sosta lunga. */
    fun testDriven(minutes: Int) {
        if (BuildConfig.DEBUG) pause = BreakRule(BreakRule.State(minutes * 60_000L, System.currentTimeMillis()))
    }
}
