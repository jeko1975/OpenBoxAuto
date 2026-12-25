package dev.openboxauto

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.StringRes
import dev.openboxauto.drive.DriveAlerts
import dev.openboxauto.obd.ObdAlerts
import org.json.JSONObject

/** Avvisi che un profilo puo' accendere: solo quelli gia' accesi in un'installazione nuova. */
enum class ProfileAlert(
    @StringRes val label: Int,
    internal val isOn: (Context) -> Boolean,
    internal val set: (Context, Boolean) -> Unit,
) {
    ICE(R.string.drive_alert_ice, DriveAlerts::iceOn, DriveAlerts::setIce),
    HEAT(R.string.drive_alert_heat, DriveAlerts::heatOn, DriveAlerts::setHeat),
    BREAK(R.string.drive_alert_break_set, DriveAlerts::breakOn, DriveAlerts::setBreak),
    FAULTS(R.string.obd_alert_set_faults, ObdAlerts::faultsOn, ObdAlerts::setFaults),
}

/** Permessi e accessi che servono alle schede di un profilo; li chiede il passo dei permessi. */
enum class ProfilePermission(@StringRes val label: Int, private val cards: Set<String>) {
    LOCATION(R.string.guide_perm_location_title, setOf("weather", "speed", "trip", "parking")),
    NOTIFICATIONS(R.string.guide_perm_notif_title, setOf("media", "navinfo")),
    NEARBY(R.string.profile_perm_nearby, setOf("obd", "fuel"));

    companion object {
        /** [nearby]: il telefono chiede il permesso dei dispositivi vicini (da Android 12). */
        fun of(p: SetupProfile, nearby: Boolean) = entries.filter { e -> p.cards.any { it in e.cards } && (e != NEARBY || nearby) }
    }
}

/**
 * Profili del primo avvio: quali schede si vedono sullo schermo dell'auto e quali avvisi restano accesi.
 * Ogni profilo contiene quello prima. Le schede sono nell'ordine in cui compaiono: davanti
 * quelle che servono di piu', le altre scorrendo.
 */
enum class SetupProfile(@StringRes val title: Int, @StringRes val sub: Int, val cards: List<String>, val alerts: Set<ProfileAlert>) {
    ESSENTIAL(R.string.profile_essential, R.string.profile_essential_sub,
        listOf("clock", "weather", "media", "navinfo", "nav", "favorites"), emptySet()),
    TRAVEL(R.string.profile_travel, R.string.profile_travel_sub,
        listOf("clock", "weather", "media", "navinfo", "speed", "trip", "nav", "favorites", "radio", "parking"),
        setOf(ProfileAlert.ICE, ProfileAlert.HEAT, ProfileAlert.BREAK)),
    CAR_OBD(R.string.profile_obd, R.string.profile_obd_sub,
        listOf("clock", "obd", "fuel", "navinfo", "speed", "trip", "weather", "media", "nav", "favorites", "radio", "parking"),
        setOf(ProfileAlert.ICE, ProfileAlert.HEAT, ProfileAlert.BREAK, ProfileAlert.FAULTS)),
}

/** Cio' che un profilo puo' cambiare, e nient'altro. [layout] come in [WidgetPrefs.layout]. */
data class ProfileState(val layout: List<Pair<String, Boolean>>, val alerts: Set<ProfileAlert>) {
    val visible: List<String> get() = layout.filter { it.second }.map { it.first }
}

/** Differenze fra adesso e dopo, da mostrare prima della conferma. */
class ProfileChange(val before: ProfileState, val after: ProfileState) {
    val shown = after.visible - before.visible.toSet()
    val hidden = before.visible - after.visible.toSet()
    val alertsOn = after.alerts - before.alerts
    val alertsOff = before.alerts - after.alerts
    /** Le stesse schede in un altro ordine. */
    val moved = shown.isEmpty() && hidden.isEmpty() && before.visible != after.visible
    val none get() = shown.isEmpty() && hidden.isEmpty() && alertsOn.isEmpty() && alertsOff.isEmpty() && !moved
}

/** Le regole, senza Android: vedi `SetupProfileTest`. */
object ProfileRules {
    private val inProfiles = SetupProfile.entries.flatMap { it.cards }.toSet()

    /**
     * Schede che un profilo non accende e non spegne: i widget Android e quelle spente di base che nessun
     * profilo usa (Domotica, Distributori, Chiamate). Se si vedono, le ha volute l'utente.
     */
    fun personal(id: String) = WidgetPrefs.androidId(id) != null || (id in WidgetPrefs.defaultOff && id !in inProfiles)

    /**
     * L'elenco con le schede accese nell'ordine di [shown], quello dello schermo: puo' essere diverso da quello
     * dell'elenco, e l'annullamento deve rimettere proprio quello.
     */
    fun onScreen(layout: List<Pair<String, Boolean>>, shown: List<String>): List<Pair<String, Boolean>> {
        val next = shown.distinct().filter { id -> layout.any { it.first == id && it.second } }.iterator()
        return layout.map { if (it.second && next.hasNext()) next.next() to true else it }
    }

    /**
     * [fresh]: schede mai toccate, vale l'ordine del profilo. Altrimenti resta quello dell'utente e le schede nuove
     * vanno in fondo, come con «＋ Aggiungi». Gli avvisi si accendono soltanto.
     */
    fun apply(now: ProfileState, p: SetupProfile, fresh: Boolean): ProfileState {
        val on = now.visible.filter { it in p.cards || personal(it) }
        val visible = if (fresh) p.cards + (on - p.cards.toSet()) else on + (p.cards - on.toSet())
        val layout = if (fresh) visible.map { it to true } + now.layout.filter { it.first !in visible }.map { it.first to false }
        else {
            val added = visible - on.toSet()
            now.layout.filter { it.first !in added }.map { it.first to (it.first in on) } + added.map { it to true }
        }
        return ProfileState(layout, now.alerts + p.alerts)
    }

    /** Il profilo a cui corrisponde cio' che si vede adesso, in qualunque ordine; null = schede scelte a mano. */
    fun current(now: ProfileState): SetupProfile? = SetupProfile.entries.firstOrNull { p ->
        now.visible.filterNot(::personal).toSet() == p.cards.toSet() && now.alerts.containsAll(p.alerts)
    }

    /**
     * Torna a [undo], tranne i widget Android: quelli rimossi nel frattempo non ci sono piu', quelli aggiunti
     * restano. Degli avvisi si rispengono solo quelli accesi dal profilo.
     */
    fun undo(now: ProfileState, undo: ProfileUndo): ProfileState {
        val here = now.layout.map { it.first }.toSet()
        val back = undo.layout.filter { WidgetPrefs.androidId(it.first) == null || it.first in here }
        val known = back.map { it.first }.toSet()
        return ProfileState(back + now.layout.filter { it.first !in known }, now.alerts - undo.alertsOn)
    }
}

/**
 * Com'era prima di un profilo. [visible]: le schede lasciate dal profilo, per capire se poi sono state cambiate a mano.
 * [car]: l'auto di cui era la schermata, con «Schermata diversa per ogni auto»; null = una per tutte.
 */
data class ProfileUndo(
    val profile: SetupProfile, val layout: List<Pair<String, Boolean>>, val alertsOn: Set<ProfileAlert>,
    val visible: List<String>, val at: Long, val car: String?,
) {
    fun toJson(): String = JSONObject().put("profile", profile.name).put("at", at).put("car", car.orEmpty())
        .put("layout", layout.joinToString(",") { (id, on) -> if (on) "+$id" else "-$id" })
        .put("alerts", alertsOn.joinToString(",") { it.name }).put("visible", visible.joinToString(",")).toString()

    companion object {
        /** Null se illeggibile: allora non c'e' niente da annullare. */
        fun fromJson(raw: String?): ProfileUndo? = raw?.let {
            runCatching {
                val o = JSONObject(it)
                fun list(key: String) = o.getString(key).split(",").filter { s -> s.isNotEmpty() }
                ProfileUndo(SetupProfile.valueOf(o.getString("profile")), list("layout").map { s -> s.drop(1) to (s[0] == '+') },
                    list("alerts").map { s -> ProfileAlert.valueOf(s) }.toSet(), list("visible"), o.getLong("at"),
                    o.optString("car").ifEmpty { null })
            }.getOrNull()
        }
    }
}

/**
 * Legge e scrive cio' che i profili cambiano: le schede dell'auto e quattro avvisi. Nient'altro: destinazioni,
 * preferiti, garage, storici, stili e dashboard del telefono non si toccano. L'annullamento sta nelle preferenze
 * della guida, fuori dal backup: vale solo per questo telefono.
 */
object SetupProfiles {
    private const val KEY_UNDO = "profile_undo"

    private fun prefs(context: Context): SharedPreferences = SetupGuideActivity.prefs(context)

    /** L'auto di cui e' la schermata che si vede ([CarScreens]); null = una per tutte le auto. */
    fun screenOf(context: Context): String? = if (CarScreens.on(context)) Garage.current(context)?.id else null

    fun state(context: Context) = ProfileState(ProfileRules.onScreen(WidgetPrefs.layout(context), WidgetPrefs.enabledIds(context)),
        ProfileAlert.entries.filter { it.isOn(context) }.toSet())

    fun current(context: Context) = ProfileRules.current(state(context))

    /**
     * Ultimo profilo applicato, se si puo' annullare: solo sulla schermata a cui era stato applicato, mai su quella
     * di un'altra auto. Se nel frattempo «Schermata diversa per ogni auto» e' stata accesa o spenta, la schermata
     * e' la stessa solo se si vedono ancora le schede del profilo.
     */
    fun undo(context: Context): ProfileUndo? = ProfileUndo.fromJson(prefs(context).getString(KEY_UNDO, null))?.takeIf {
        val now = screenOf(context)
        it.car == now || ((it.car == null || (now == null && it.car == Garage.current(context)?.id)) &&
            it.visible == WidgetPrefs.enabledIds(context))
    }

    /** Primo avvio e schede ancora di partenza, o lasciate cosi' da un profilo provato poco prima. */
    fun fresh(context: Context): Boolean = SetupGuideActivity.firstRun(context) &&
        WidgetPrefs.enabledIds(context).let { it == WidgetPrefs.carDefaults || it == undo(context)?.visible }

    fun change(context: Context, p: SetupProfile): ProfileChange =
        state(context).let { ProfileChange(it, ProfileRules.apply(it, p, fresh(context))) }

    fun undoChange(context: Context, undo: ProfileUndo): ProfileChange =
        state(context).let { ProfileChange(it, ProfileRules.undo(it, undo)) }

    /** Senza chiedere solo al primo avvio, e solo se non riaccende qualcosa di spento a mano. */
    fun mustAsk(context: Context, change: ProfileChange) = !fresh(context) || change.alertsOn.isNotEmpty()

    fun apply(context: Context, p: SetupProfile, change: ProfileChange) {
        // Al primo avvio, provandone piu' d'uno, si annulla fino a com'era prima del primo.
        val first = undo(context)?.takeIf { fresh(context) && it.visible == change.before.visible }
        val undo = ProfileUndo(p, first?.layout ?: change.before.layout, first?.alertsOn.orEmpty() + change.alertsOn,
            change.after.visible, System.currentTimeMillis(), screenOf(context))
        prefs(context).edit().putString(KEY_UNDO, undo.toJson()).apply()
        write(context, change)
        Diag.log("Profilo ${p.name}: schede ${change.after.visible.joinToString()}, avvisi accesi ${change.alertsOn.joinToString().ifEmpty { "nessuno" }}")
    }

    fun undo(context: Context, change: ProfileChange) {
        write(context, change)
        forget(context)
        Diag.log("Profilo annullato: schede ${change.after.visible.joinToString()}")
    }

    /** Dopo un ripristino dal backup le schede sono altre: tornare indietro le rovinerebbe. */
    fun forget(context: Context) { prefs(context).edit().remove(KEY_UNDO).apply() }

    private fun write(context: Context, change: ProfileChange) {
        if (change.after.layout != change.before.layout) WidgetPrefs.setLayout(context, change.after.layout)
        change.alertsOn.forEach { it.set(context, true) }
        change.alertsOff.forEach { it.set(context, false) }
    }
}
