package dev.openboxauto

import android.content.Context
import androidx.annotation.StringRes

/**
 * Widget della schermata dell'auto: quali mostrare, in che ordine, e se e' la schermata iniziale.
 *
 * Le schede sono le nostre ([all]) e i widget veri di Android, indicati come "aw:<appWidgetId>"
 * (id allocato dall'host di CarWidgetHost). Salvataggio:
 * - "widgets": schede attive, nell'ordine, separate da virgola (formato di sempre: i valori
 *   salvati dalle versioni precedenti contengono solo le nostre schede e restano validi);
 * - "widgets_order": tutte le schede note, anche quelle spente, per ricordarne la posizione e
 *   per non perdere gli id dei widget Android tolti dalla schermata ma non rimossi;
 * - "widget_size_<id>": misura scelta per un widget Android (vedi [sizes]).
 */
object WidgetPrefs {

    /** Scheda «Domotica» (smarthome/). */
    const val SMART_HOME = "smarthome"
    /** Scheda «Chiamate» (calls/). */
    const val CALLS = "calls"

    /** [id] stabile (salvato nelle preferenze), [label] tradotto a ogni lettura. */
    data class Widget(val id: String, @StringRes val labelRes: Int) {
        val label: String get() = tr(labelRes)
    }

    /** Ordine di presentazione. */
    val all = listOf(
        Widget("clock", R.string.dash_widget_clock),
        Widget("weather", R.string.dash_widget_weather),
        Widget("media", R.string.dash_widget_media),
        Widget("speed", R.string.dash_widget_speed),
        Widget("trip", R.string.dash_widget_trip),
        Widget("favorites", R.string.dash_widget_favorites),
        Widget("phone", R.string.dash_widget_phone),
        Widget("status", R.string.dash_widget_status),
        Widget("calendar", R.string.dash_widget_calendar),
        Widget("nav", R.string.dash_widget_nav),
        Widget("navinfo", R.string.dash_widget_navinfo),
        Widget("parking", R.string.park_widget),
        Widget("obd", R.string.obd_widget),
        Widget("fuel", R.string.fuel_widget),
        Widget("stations", R.string.stations_widget),
        Widget("radio", R.string.radio_widget),
        Widget(SMART_HOME, R.string.smart_widget),
        Widget(CALLS, R.string.calls_widget),
    )

    /**
     * Schede spente finche' non le si accende: OBD e Consumi servono solo a chi ha un adattatore,
     * Distributori solo in Italia (e scarica 7,5 MB al giorno), Radio a chi la ascolta (e' comunque fra le app),
     * Domotica solo a chi ha messo dei pulsanti, Chiamate a chi ha scelto dei contatti.
     */
    internal val defaultOff = setOf("obd", "fuel", "stations", "radio", SMART_HOME, CALLS)

    const val KEY_ENABLED = "widgets"
    const val KEY_ORDER = "widgets_order"
    /** Prefisso delle chiavi della dashboard del telefono (elenco e ordine propri). */
    const val PHONE_PREFIX = "phone_"

    /** Schede di partenza della dashboard del telefono: a coppie, le larghe da sole. */
    private val phoneDefaults = listOf("clock", "weather", "media", "phone", "speed", "favorites", "status", "parking")

    /**
     * Schede di partenza dell'auto: tutte, tranne «Parcheggio» (in auto la distanza e' zero;
     * serve soprattutto sul telefono). Si aggiunge comunque dal centro widget o da «＋ Aggiungi».
     */
    internal val carDefaults get() = all.map { it.id } - "parking" - defaultOff

    private fun keyEnabled(phone: Boolean) = if (phone) PHONE_PREFIX + KEY_ENABLED else KEY_ENABLED
    private fun keyOrder(phone: Boolean) = if (phone) PHONE_PREFIX + KEY_ORDER else KEY_ORDER
    const val KEY_SIZE = "widget_size_"
    const val KEY_START = "start_with_widgets"
    private const val ANDROID_PREFIX = "aw:"

    /** Misure di un widget Android: celle in larghezza x altezza, "auto" = dal provider. */
    val sizes = listOf("auto", "1x1", "2x1", "1x2", "2x2")

    fun sizeLabel(size: String) = when (size) {
        "1x1" -> tr(R.string.dash_size_small)
        "2x1" -> tr(R.string.dash_size_wide)
        "1x2" -> tr(R.string.dash_size_tall)
        "2x2" -> tr(R.string.dash_size_large)
        else -> tr(R.string.dash_size_auto)
    }

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    fun androidKey(appWidgetId: Int) = "$ANDROID_PREFIX$appWidgetId"

    /** Id del widget Android per una voce "aw:<id>", null per le nostre schede. */
    fun androidId(key: String): Int? =
        if (key.startsWith(ANDROID_PREFIX)) key.removePrefix(ANDROID_PREFIX).toIntOrNull() else null

    private fun known(id: String) = all.any { it.id == id } || androidId(id) != null

    private fun split(value: String?): List<String> =
        value.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() && known(it) }.distinct()

    /** Schede attive nell'ordine scelto. */
    fun enabledIds(context: Context, phone: Boolean = false): List<String> {
        val saved = prefs(context).getString(keyEnabled(phone), null)
            ?: return if (phone) phoneDefaults else carDefaults
        return split(saved)
    }

    fun enabled(context: Context, phone: Boolean = false): List<Widget> = enabledIds(context, phone).map { id ->
        all.firstOrNull { it.id == id } ?: Widget(id, R.string.dash_widget_android)
    }

    fun setEnabled(context: Context, ids: List<String>, phone: Boolean = false) {
        prefs(context).edit().putString(keyEnabled(phone), ids.joinToString(",")).apply()
    }

    /** Tutte le schede note, nell'ordine, con lo stato acceso/spento (per il centro widget). */
    fun layout(context: Context, phone: Boolean = false): List<Pair<String, Boolean>> {
        val enabled = enabledIds(context, phone)
        val order = split(prefs(context).getString(keyOrder(phone), null))
        val ids = (order + enabled + all.map { it.id }).distinct()
        return ids.map { it to (it in enabled) }
    }

    fun setLayout(context: Context, items: List<Pair<String, Boolean>>, phone: Boolean = false) {
        prefs(context).edit()
            .putString(keyOrder(phone), items.joinToString(",") { it.first })
            .putString(keyEnabled(phone), items.filter { it.second }.joinToString(",") { it.first })
            .apply()
    }

    /** Id dei widget Android registrati (accesi o spenti) di una dashboard. */
    fun androidIds(context: Context, phone: Boolean = false): List<Int> =
        layout(context, phone).mapNotNull { androidId(it.first) }

    /** Id dei widget Android di tutte e due le dashboard e delle altre auto ([CarScreens]): l'host e' uno solo. */
    fun allAndroidIds(context: Context): Set<Int> =
        (androidIds(context, false) + androidIds(context, true) + CarScreens.androidIds(context)).toSet()

    /** Nuovo widget Android in fondo, gia' acceso. */
    fun addAndroid(context: Context, appWidgetId: Int, phone: Boolean = false) {
        val key = androidKey(appWidgetId)
        setLayout(context, layout(context, phone).filter { it.first != key } + (key to true), phone)
    }

    fun removeAndroid(context: Context, appWidgetId: Int, phone: Boolean = false) {
        val key = androidKey(appWidgetId)
        setLayout(context, layout(context, phone).filter { it.first != key }, phone)
        prefs(context).edit().remove("$KEY_SIZE$appWidgetId").apply()
    }

    fun androidSize(context: Context, appWidgetId: Int): String =
        prefs(context).getString("$KEY_SIZE$appWidgetId", null)?.takeIf { it in sizes } ?: "auto"

    fun setAndroidSize(context: Context, appWidgetId: Int, size: String) {
        prefs(context).edit().putString("$KEY_SIZE$appWidgetId", size).apply()
    }

    // ---- disposizione delle schede sull'auto ----
    // Solo il cruscotto dell'auto: quello del telefono scorre in verticale come sempre.

    /** Modalita' del cruscotto dell'auto: "scroll" (colonna che scorre, di sempre) o "pages". */
    const val KEY_CAR_MODE = "car_layout_mode"
    /** Righe di schede visibili senza scorrere, 0 = automatiche (riempiono l'altezza). */
    const val KEY_CAR_ROWS = "car_layout_rows"
    /** Colonne di schede, 0 = automatiche (secondo la larghezza del riquadro, 1-3). */
    const val KEY_CAR_COLS = "car_layout_cols"
    const val MODE_SCROLL = "scroll"
    const val MODE_PAGES = "pages"
    /** Righe e colonne sceglibili (0 = automatiche). */
    const val MAX_CELLS = 4

    fun isCarLayoutKey(key: String?) = key == KEY_CAR_MODE || key == KEY_CAR_ROWS || key == KEY_CAR_COLS

    fun carMode(context: Context): String =
        prefs(context).getString(KEY_CAR_MODE, null)?.takeIf { it == MODE_PAGES } ?: MODE_SCROLL

    fun setCarMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_CAR_MODE, if (mode == MODE_PAGES) MODE_PAGES else MODE_SCROLL).apply()
    }

    fun carRows(context: Context): Int = prefs(context).getInt(KEY_CAR_ROWS, 0).coerceIn(0, MAX_CELLS)

    fun carCols(context: Context): Int = prefs(context).getInt(KEY_CAR_COLS, 0).coerceIn(0, MAX_CELLS)

    fun setCarRows(context: Context, rows: Int) {
        prefs(context).edit().putInt(KEY_CAR_ROWS, rows.coerceIn(0, MAX_CELLS)).apply()
    }

    fun setCarCols(context: Context, cols: Int) {
        prefs(context).edit().putInt(KEY_CAR_COLS, cols.coerceIn(0, MAX_CELLS)).apply()
    }

    /** All'avvio in auto il primo riquadro mostra i widget invece della griglia delle app. */
    fun startWithWidgets(context: Context): Boolean = prefs(context).getBoolean(KEY_START, true)

    fun setStartWithWidgets(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_START, on).apply()
    }
}
