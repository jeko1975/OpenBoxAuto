package dev.openboxauto

import android.content.Context
import android.content.SharedPreferences
import dev.openboxauto.car.CarTheme
import dev.openboxauto.car.CarWidgetHost
import dev.openboxauto.radio.RadioPrefs
import org.json.JSONObject

/**
 * «Schermata diversa per ogni auto» del garage: di base spenta.
 *
 * Il resto dell'app legge e scrive le chiavi di sempre: quelle sono dell'auto **in uso**. Delle altre
 * auto c'e' una copia, "car_screen_<id>"; cambiando auto si mette da parte quella che si lascia e si
 * applica quella nuova. Copia, configurazione nuova e auto in uso ([Garage.KEY_CURRENT]) stanno nello
 * stesso file di preferenze e si scrivono con una sola modifica: Android la salva tutta o niente, e
 * un'interruzione a meta' non puo' lasciare una configurazione mista.
 *
 * **Per dichiarare per auto una preferenza nuova basta aggiungerla a [PER_CAR]**; gli stili delle
 * schede (chiavi che finiscono in "_style") lo sono gia'. Tutto il resto vale per tutte le auto.
 */
object CarScreens {
    const val KEY_ON = "car_screens_on"
    /** Copia della schermata di un'auto non in uso: segue l'id dell'auto nel garage. */
    const val PREFIX = "car_screen_"

    /**
     * Cio' che e' di ogni auto; un asterisco all'inizio o alla fine vale per qualunque testo.
     *
     * Restano comuni, apposta: destinazioni, navigatore e app di musica scelti, Domotica, contatti delle Chiamate, lingua,
     * unita', permessi, servizio, avvisi, autovelox, messaggi, volante, tastiera, video in movimento, avvio
     * automatico (file suo), nazioni e ultima radio, app recenti, viaggi, guasti e rifornimenti, garage, e quali
     * schede ha la dashboard del telefono, che non e' lo schermo di un'auto (gli stili sono gli stessi).
     */
    val PER_CAR = listOf(
        WidgetPrefs.KEY_ENABLED, WidgetPrefs.KEY_ORDER, WidgetPrefs.KEY_SIZE + "*", WidgetPrefs.KEY_START,
        WidgetPrefs.KEY_CAR_MODE, WidgetPrefs.KEY_CAR_ROWS, WidgetPrefs.KEY_CAR_COLS,
        "*_style", dev.openboxauto.car.FavoritesSize.KEY,
        CarTheme.KEY_BG, CarTheme.KEY_ACCENT, CarTheme.KEY_DAY_NIGHT, CarTheme.KEY_NIGHT_DIM,
        ZoomPrefs.KEY, dev.openboxauto.car.RenderScale.KEY, dev.openboxauto.car.RenderScale.LARGE_KEY, DockPrefs.KEY,
        LauncherPrefs.KEY_FAV, RadioPrefs.KEY_FAVORITES,
        dev.openboxauto.obd.ObdPrefs.KEY_VALUES, dev.openboxauto.car.KittPanel.KEY_P1,
    )

    private fun matches(key: String, rules: List<String>) = !key.startsWith(PREFIX) && rules.any {
        when {
            it.startsWith("*") -> key.endsWith(it.drop(1))
            it.endsWith("*") -> key.startsWith(it.dropLast(1))
            else -> key == it
        }
    }

    fun isPerCar(key: String) = matches(key, PER_CAR)

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    fun on(context: Context): Boolean = prefs(context).getBoolean(KEY_ON, false)

    // ---- la copia ----

    /**
     * Una schermata: i valori, col tipo, e le regole in vigore quando e' stata salvata. Una chiave che manca
     * era al valore di base, e applicando la copia si toglie; ma una diventata per auto dopo ([rules] non
     * la conosce) resta com'e', se no un aggiornamento dell'app azzererebbe una scelta dell'utente.
     */
    internal class Screen(val values: Map<String, JSONObject>, val rules: List<String>) {
        fun toJson(): String = JSONObject()
            .put("rules", org.json.JSONArray(rules))
            .put("values", JSONObject().apply { values.toSortedMap().forEach { (k, v) -> put(k, v) } })
            .toString()

        /** Id dei widget Android che usa. */
        fun androidIds(): List<Int> = listOf(WidgetPrefs.KEY_ENABLED, WidgetPrefs.KEY_ORDER)
            .flatMap { values[it]?.optString("value").orEmpty().split(",") }.mapNotNull { WidgetPrefs.androidId(it.trim()) }

        /** Stesse scelte; le regole non contano. */
        fun same(o: Screen): Boolean = values.keys == o.values.keys && values.all { (k, v) ->
            v.optString("type") == o.values[k]?.optString("type") && v.optString("value") == o.values[k]?.optString("value")
        }

        companion object {
            /** null se manca o e' rovinata: allora non si applica niente. */
            fun parse(raw: String?): Screen? = raw?.let {
                runCatching {
                    val o = JSONObject(it)
                    val r = o.getJSONArray("rules")
                    val v = o.getJSONObject("values")
                    Screen(v.keys().asSequence().associateWith { k -> v.getJSONObject(k) }, (0 until r.length()).map(r::getString))
                }.onFailure { e -> Diag.error("schermata di un'auto illeggibile", e) }.getOrNull()
            }
        }
    }

    /** La misura di un widget della dashboard del telefono, che e' comune. */
    private fun isPhoneSize(key: String, all: Map<String, *>): Boolean {
        if (!key.startsWith(WidgetPrefs.KEY_SIZE)) return false
        val item = WidgetPrefs.androidKey(key.removePrefix(WidgetPrefs.KEY_SIZE).toIntOrNull() ?: return false)
        return listOf(WidgetPrefs.KEY_ENABLED, WidgetPrefs.KEY_ORDER)
            .any { item in (all[WidgetPrefs.PHONE_PREFIX + it] as? String).orEmpty().split(",") }
    }

    /** La schermata dell'auto in uso, dalle chiavi di sempre. */
    private fun live(all: Map<String, *>) = Screen(
        all.filterKeys { isPerCar(it) && !isPhoneSize(it, all) }.mapNotNull { (k, v) -> Backup.encode(v)?.let { k to it } }.toMap(), PER_CAR)

    private fun stored(all: Map<String, *>, id: String) = Screen.parse(all[PREFIX + id] as? String)

    private fun apply(e: SharedPreferences.Editor, all: Map<String, *>, s: Screen) {
        all.keys.filter { matches(it, s.rules) && isPerCar(it) && !isPhoneSize(it, all) && it !in s.values }.forEach { e.remove(it) }
        s.values.forEach { (k, v) -> if (isPerCar(k) && !isPhoneSize(k, all) && Backup.sameType(all[k], v)) Backup.put(e, k, v) }
    }

    // ---- agganci del garage: scrivono nella stessa modifica [e] che cambia il garage ----

    /** Auto in uso da [from] a [to]. Senza una copia (auto nuova, copia rovinata) resta la schermata di adesso. */
    internal fun switching(context: Context, e: SharedPreferences.Editor, from: String?, to: String) {
        if (!on(context) || from == to) return
        val all = prefs(context).all
        if (from != null) e.putString(PREFIX + from, live(all).toJson())
        stored(all, to)?.let { apply(e, all, it) } ?: Diag.log("Schermata per auto: nessuna copia, resta quella di prima")
        e.remove(PREFIX + to)
    }

    /** Auto aggiunta senza usarla: parte dalla schermata di adesso. */
    internal fun added(context: Context, e: SharedPreferences.Editor, id: String) {
        if (on(context)) e.putString(PREFIX + id, live(prefs(context).all).toJson())
    }

    /** Auto tolta; se era quella in uso si passa a [next], con la schermata sua. */
    internal fun removed(context: Context, e: SharedPreferences.Editor, id: String, next: String?) {
        if (next != null) switching(context, e, null, next)
        e.remove(PREFIX + id)
    }

    /** Le radio preferite di adesso, da dare a [changed] dopo il cambio. */
    internal fun radios(context: Context): String? = prefs(context).getString(RadioPrefs.KEY_FAVORITES, null)

    /** Dopo un cambio: cio' che non ascolta le preferenze. [radios] = le radio preferite di prima. */
    internal fun changed(context: Context, radios: String?) {
        if (!on(context)) return
        CarTheme.refreshNight(context)
        // La scheda e la pagina Radio, solo se l'elenco e' un altro: avvisarle azzera il tempo della radio in onda.
        if (radios(context) != radios) runCatching { dev.openboxauto.radio.Radio.changed() }.onFailure { Diag.error("preferiti della radio", it) }
    }

    // ---- comandi dal garage ----

    /** Accende: ogni auto parte dalla schermata di adesso. */
    @Synchronized
    fun turnOn(context: Context) {
        val now = live(prefs(context).all).toJson()
        val current = Garage.current(context)?.id
        val e = prefs(context).edit().putBoolean(KEY_ON, true)
        Garage.cars(context).filter { it.id != current }.forEach { e.putString(PREFIX + it.id, now) }
        e.commit()
        Diag.log("Schermata per auto: accesa")
    }

    /** Auto non in uso con una schermata diversa da quella in uso: spegnendo si perde, e lo si chiede. */
    fun different(context: Context): List<Garage.Car> {
        val all = prefs(context).all
        val now = Screen.parse(live(all).toJson()) ?: return emptyList() // passata dal JSON come le copie: numeri scritti uguale
        val current = Garage.current(context)?.id
        return Garage.cars(context).filter { c -> c.id != current && stored(all, c.id)?.same(now) == false }
    }

    /** Spegne: per tutte resta la schermata dell'auto in uso. */
    @Synchronized
    fun turnOff(context: Context) {
        val e = prefs(context).edit().remove(KEY_ON)
        prefs(context).all.keys.filter { it.startsWith(PREFIX) }.forEach { e.remove(it) }
        e.commit()
        freeWidgets(context)
        Diag.log("Schermata per auto: spenta, resta quella in uso")
    }

    /** La schermata di [to] diventa uguale a quella di [from]. */
    @Synchronized
    fun copy(context: Context, from: String, to: String) {
        if (!on(context) || from == to) return
        val all = prefs(context).all
        val radios = radios(context)
        val current = Garage.current(context)?.id
        val source = if (from == current) live(all) else stored(all, from) ?: live(all)
        val e = prefs(context).edit()
        if (to == current) apply(e, all, source) else e.putString(PREFIX + to, source.toJson())
        e.commit()
        freeWidgets(context)
        changed(context, radios)
        Diag.log("Schermata per auto: copiata da un'auto a un'altra")
    }

    // ---- widget Android ----

    /** Widget Android delle auto non in uso: l'host e' uno solo, e quelli che servono a loro non si liberano. */
    fun androidIds(context: Context): List<Int> = prefs(context).all.let { all ->
        all.keys.filter { it.startsWith(PREFIX) }.flatMap { Screen.parse(all[it] as? String)?.androidIds().orEmpty() }
    }

    /** Libera i widget Android che nessuna schermata usa piu'. */
    internal fun freeWidgets(context: Context) {
        val known = WidgetPrefs.allAndroidIds(context)
        runCatching {
            val host = CarWidgetHost.host(context)
            host.appWidgetIds.filter { it !in known }.forEach { runCatching { host.deleteAppWidgetId(it) } }
        }
    }

    // ---- backup ----

    /** La copia [raw] di un file di backup, con ogni valore corretto da [adjust] (null = toglierlo); null se rovinata. */
    internal fun adjusted(raw: String, adjust: (String, JSONObject) -> JSONObject?): String? = Screen.parse(raw)?.let { s ->
        Screen(s.values.filterKeys(::isPerCar).mapNotNull { (k, v) -> adjust(k, v)?.let { k to it } }.toMap(), s.rules).toJson()
    }

    /** Un testo salvato dentro la copia [raw], per il riepilogo del ripristino. */
    internal fun textIn(raw: String, key: String): String? =
        Screen.parse(raw)?.values?.get(key)?.takeIf { it.optString("type") == "string" }?.optString("value")
}
