package dev.openboxauto.smarthome

import android.content.Context
import android.location.Location
import android.os.SystemClock
import dev.openboxauto.BuildConfig
import dev.openboxauto.Diag
import dev.openboxauto.cams.SpeedCamEngine

/**
 * Arrivo a casa ([HomeRule]) durante la sessione dell'auto: dice alla striscia ([dev.openboxauto.car.HomeStrip]) quale
 * pulsante proporre. Qui non parte nessun comando. Il GPS e' quello di [dev.openboxauto.car.MotionMonitor], nessun
 * ascoltatore in piu'; nel registro mai dove ne' a che distanza. Tutto sul thread principale.
 */
object HomeNear {

    /** Sessione ripresa entro questo tempo (spesa vicino a casa, cavo staccato): si ricorda di venire da lontano. */
    private const val SAME_TRIP_MS = 30 * 60_000L

    private var app: Context? = null
    private var active = false
    private var stoppedAt = 0L
    private var near = SmartNear()
    private var rule: HomeRule? = null
    private var testing = false

    /** Il pulsante da proporre, o null quando non serve piu'. */
    private val listeners = LinkedHashSet<(SmartAction?) -> Unit>()
    fun addListener(l: (SmartAction?) -> Unit) { listeners += l }
    fun removeListener(l: (SmartAction?) -> Unit) { listeners -= l }
    private fun tell(a: SmartAction?) =
        listeners.toList().forEach { l -> runCatching { l(a) }.onFailure { Diag.log("Vicino a casa: striscia (${it.javaClass.simpleName})") } }

    fun settings(context: Context): SmartNear = SmartStore.near(context)

    /** Salva e, con l'auto collegata, riparte da capo: cambiando il punto da casa la striscia non deve comparire. */
    fun save(context: Context, s: SmartNear): Boolean = SmartStore.saveNear(context, s).also {
        if (it && active && !testing) { load(context, keep = false); tell(null) }
    }

    fun start(context: Context) {
        app = context.applicationContext
        active = true
        if (!testing) load(context, keep = SystemClock.elapsedRealtime() - stoppedAt < SAME_TRIP_MS)
    }

    fun stop() {
        active = false
        stoppedAt = SystemClock.elapsedRealtime()
        tell(null)
    }

    private fun load(context: Context, keep: Boolean) {
        near = settings(context)
        rule = if (!near.on || !near.hasPlace) null else rule?.takeIf { keep }?.also { it.resume() } ?: HomeRule(near.radius)
    }

    /** Ogni posizione del GPS durante la sessione dell'auto. */
    fun onLocation(loc: Location) {
        if (!testing) onFix(loc)
    }

    private fun onFix(loc: Location) {
        val r = rule ?: return
        val c = app ?: return
        if (!active || !loc.hasAccuracy()) return
        val meters = SpeedCamEngine.meters(loc.latitude, loc.longitude, near.lat ?: return, near.lng ?: return)
        when (r.onFix(meters, loc.accuracy)) {
            HomeRule.Step.ARRIVED -> {
                val a = SmartHome.actions(c).firstOrNull { it.id == near.actionId }
                Diag.log("Domotica: striscia del pulsante" + if (a == null) ", ma il pulsante non c'e' piu'" else "")
                if (a != null) tell(a)
            }
            HomeRule.Step.LEFT -> tell(null)
            HomeRule.Step.NOTHING -> Unit
        }
    }

    // ---- prove (solo build di debug, DebugHomeNearActivity) ----

    /** Impostazioni e posizioni finte, non salvate, al posto di quelle vere; null torna alle vere. */
    fun test(context: Context, s: SmartNear?) {
        if (!BuildConfig.DEBUG) return
        app = context.applicationContext
        testing = s != null
        tell(null)
        if (s != null) { near = s; rule = HomeRule(s.radius) } else { rule = null; load(context, keep = false) }
    }

    fun testFix(loc: Location) {
        if (testing) onFix(loc)
    }
}
