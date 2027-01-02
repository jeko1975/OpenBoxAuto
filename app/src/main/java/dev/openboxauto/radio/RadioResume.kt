package dev.openboxauto.radio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.openboxauto.Diag
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.OpenBoxApp

/** Quando la radio riparte da sola in auto, senza Android (test: RadioResumeTest). */
internal object ResumeRules {
    /** L'auto deve restare collegata tanto prima di partire: se la connessione balla non parte e si ferma. */
    const val SETTLE_MS = 4_000L
    /** Quanto si aspetta la rete, o la fine di una telefonata. */
    const val WAIT_MS = 15 * 60_000L
    /** Fra le casse che si staccano, o Android Auto che si prende l'audio, e «scollegata» passa poco. */
    private const val LEAVING_MS = 10_000L
    /** Android Auto, chiudendosi, puo' mettere in pausa lui. */
    private const val SESSION_MS = 1_500L

    /**
     * Suonava quando l'auto si e' scollegata? [on] adesso; se no, chi l'ha messa in pausa e [agoMs] fa.
     * Ferma perche' mancava la rete ([failed]) vale come accesa, se lo era ([before]): nessuno l'ha spenta. Lo stesso se in
     * questo collegamento non e' successo niente: la connessione balla. Chiudendosi Android Auto si prende l'audio per far
     * tacere la musica: da qui sembra un'altra app, ma non suona niente ([music]).
     */
    fun wasPlaying(on: Boolean, failed: Boolean, before: Boolean, by: Radio.By?, agoMs: Long, music: Boolean): Boolean = when {
        on -> true
        failed -> before
        by == Radio.By.NOISY -> agoMs <= LEAVING_MS
        by == Radio.By.OTHER_APP -> agoMs <= LEAVING_MS && !music
        by == Radio.By.SESSION -> agoMs <= SESSION_MS
        by == null || by == Radio.By.CAR -> before
        else -> false
    }

    enum class Next { GO, WAIT, DROP }

    /** Che fare adesso. [music]: suona gia' altro; [call]: telefonata in corso o in arrivo; [net]: internet c'e'. */
    fun next(car: Boolean, radioOn: Boolean, sinceMs: Long, music: Boolean, call: Boolean, net: Boolean): Next = when {
        !car || radioOn -> Next.DROP
        sinceMs < SETTLE_MS -> Next.WAIT
        call -> if (sinceMs > WAIT_MS) Next.DROP else Next.WAIT
        music -> Next.DROP
        !net -> if (sinceMs > WAIT_MS) Next.DROP else Next.WAIT
        else -> Next.GO
    }
}

/**
 * La radio e l'auto. Scollegandosi va in pausa (se no continua dal telefono in tasca); ricollegandosi, se l'interruttore
 * e' acceso (di base no), riparte da sola, ma solo se suonava quando l'auto si e' scollegata. Se intanto suona altro lascia
 * stare; se manca la rete o c'e' una telefonata aspetta, senza mettersi a provare.
 */
object RadioResume {
    private const val KEY = "radio_auto_resume"
    /** Suonava in auto: stato, non impostazione (fuori dal backup). Salvato: Android puo' chiudere l'app fra un viaggio e l'altro. */
    const val KEY_WAS_ON = "radio_was_playing"
    private const val CALL_EVERY_MS = 5_000L

    private val main = Handler(Looper.getMainLooper())
    private val app: Context get() = OpenBoxApp.instance
    private var car = false
    /** Android Auto, e il Bluetooth scelto: basta uno dei due. */
    private var auto = false
    private var bluetooth = false
    private var since = 0L
    private var netWatch: ConnectivityManager.NetworkCallback? = null
    private val look = Runnable { look() }

    /** Aspetta la rete per ripartire: la scheda e la pagina lo dicono. */
    var waiting = false
        private set

    fun enabled(context: Context) = LauncherPrefs.prefs(context).getBoolean(KEY, false)
    fun enable(context: Context, on: Boolean) {
        LauncherPrefs.prefs(context).edit().putBoolean(KEY, on).apply()
        Diag.log("Radio: riparte da sola in auto ${if (on) "si'" else "no"}")
        if (!on) quit()
    }

    private var wasOn: Boolean
        get() = LauncherPrefs.prefs(app).getBoolean(KEY_WAS_ON, false)
        set(v) { if (v != wasOn) LauncherPrefs.prefs(app).edit().putBoolean(KEY_WAS_ON, v).apply() }

    /** Lo stato di Android Auto, a ogni cambio (Parking.init). */
    fun onConnection(connected: Boolean) { auto = connected; changed(enabled(app)) }

    /** Il Bluetooth dell'auto ([RadioBluetooth]): chi l'ha scelto vuole che riparta. */
    internal fun onBluetooth(connected: Boolean) { bluetooth = connected; changed(true) }

    /** [resume]: con questo collegamento si puo' ripartire. */
    private fun changed(resume: Boolean) {
        val connected = auto || bluetooth
        if (connected == car) { if (car && resume && !Radio.on && wasOn && since == 0L) settle(); return }
        car = connected
        quit()
        if (!connected) {
            wasOn = ResumeRules.wasPlaying(Radio.on, Radio.state == Radio.State.FAILED, wasOn, Radio.pausedBy,
                SystemClock.elapsedRealtime() - Radio.pausedAt, music())
            Diag.log("Radio: auto scollegata, ${if (wasOn) "suonava" else "non suonava"} (${Radio.pausedBy})")
            if (!RadioCast.on) Radio.pause(Radio.By.CAR)
            Radio.forget("auto scollegata")
        } else if (Radio.on) wasOn = true
        else if (resume && wasOn) settle()
        else if (!enabled(app) && !RadioBluetooth.enabled(app)) wasOn = false
    }

    private fun settle() {
        since = SystemClock.elapsedRealtime()
        main.postDelayed(look, ResumeRules.SETTLE_MS)
    }

    /** La radio e' partita, o qualcuno l'ha fermata: da qui si sa se al prossimo viaggio la si rivuole. */
    internal fun radioChanged() {
        if (Radio.on) { if (car) wasOn = true; quit() }
        else if (Radio.state != Radio.State.FAILED && Radio.pausedBy != null && Radio.pausedBy != Radio.By.CAR && Radio.pausedBy != Radio.By.NOISY) wasOn = false
    }

    /** Suona altro. */
    private fun music() = app.getSystemService(AudioManager::class.java).activePlaybackConfigurations.any { it.audioAttributes.usage in MUSIC }

    private fun look() {
        main.removeCallbacks(look)
        val audio = app.getSystemService(AudioManager::class.java)
        val call = audio.mode != AudioManager.MODE_NORMAL
        val music = music()
        val net = RadioCheck.online()
        when (ResumeRules.next(car, Radio.on, SystemClock.elapsedRealtime() - since, music, call, net)) {
            ResumeRules.Next.GO -> { quit(); Diag.log("Radio: riparte da sola"); Radio.resume() }
            ResumeRules.Next.DROP -> { Diag.log("Radio: non riparte da sola (${if (music) "suona altro" else if (Radio.on) "suona gia'" else "attesa finita"})"); if (!Radio.on) wasOn = false; quit() }
            ResumeRules.Next.WAIT -> if (call) main.postDelayed(look, CALL_EVERY_MS) else if (!net) waitNet() else main.postDelayed(look, 500)
        }
    }

    /** La rete la dice Android quando arriva: intanto non si fa niente. */
    private fun waitNet() {
        if (netWatch == null) {
            Diag.log("Radio: aspetto la rete per ripartire")
            netWatch = object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) {
                    if (c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) { main.removeCallbacks(look); main.postDelayed(look, 500) }
                }
            }.also { w -> runCatching { app.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(w) }
                .onFailure { Diag.error("radio: attesa della rete", it) } }
        }
        main.postDelayed(look, (since + ResumeRules.WAIT_MS + 1_000 - SystemClock.elapsedRealtime()).coerceAtLeast(1_000))
        if (!waiting) { waiting = true; Radio.repaint() }
    }

    /** Non si aspetta piu' niente. */
    private fun quit() {
        since = 0
        main.removeCallbacks(look)
        netWatch?.let { w -> runCatching { app.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(w) } }
        netWatch = null
        if (waiting) { waiting = false; Radio.repaint() }
    }

    /** La voce del navigatore e gli avvisi non contano. */
    private val MUSIC = setOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_GAME, AudioAttributes.USAGE_UNKNOWN)
}
