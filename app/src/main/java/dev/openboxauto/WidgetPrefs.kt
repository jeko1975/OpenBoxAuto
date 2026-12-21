package dev.openboxauto

import android.content.Context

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

    data class Widget(val id: String, val label: String)

    /** Ordine di presentazione. */
    val all = listOf(
        Widget("clock", "Ora e data"),
        Widget("weather", "Meteo"),
        Widget("media", "Musica in riproduzione"),
        Widget("speed", "Velocita' (GPS)"),
        Widget("favorites", "App preferite"),
        Widget("phone", "Telefono (batteria)"),
        Widget("status", "Stato del telefono"),
    )

    const val KEY_ENABLED = "widgets"
    const val KEY_ORDER = "widgets_order"
    const val KEY_SIZE = "widget_size_"
    private const val KEY_START = "start_with_widgets"
    private const val ANDROID_PREFIX = "aw:"

    /** Misure di un widget Android: celle in larghezza x altezza, "auto" = dal provider. */
    val sizes = listOf("auto", "1x1", "2x1", "1x2", "2x2")

    fun sizeLabel(size: String) = when (size) {
        "1x1" -> "Piccola"
        "2x1" -> "Larga"
        "1x2" -> "Alta"
        "2x2" -> "Grande"
        else -> "Automatica"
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
    fun enabledIds(context: Context): List<String> {
        val saved = prefs(context).getString(KEY_ENABLED, null) ?: return all.map { it.id }
        return split(saved)
    }

    fun enabled(context: Context): List<Widget> = enabledIds(context).map { id ->
        all.firstOrNull { it.id == id } ?: Widget(id, "Widget Android")
    }

    fun setEnabled(context: Context, ids: List<String>) {
        prefs(context).edit().putString(KEY_ENABLED, ids.joinToString(",")).apply()
    }

    /** Tutte le schede note, nell'ordine, con lo stato acceso/spento (per il centro widget). */
    fun layout(context: Context): List<Pair<String, Boolean>> {
        val enabled = enabledIds(context)
        val order = split(prefs(context).getString(KEY_ORDER, null))
        val ids = (order + enabled + all.map { it.id }).distinct()
        return ids.map { it to (it in enabled) }
    }

    fun setLayout(context: Context, items: List<Pair<String, Boolean>>) {
        prefs(context).edit()
            .putString(KEY_ORDER, items.joinToString(",") { it.first })
            .putString(KEY_ENABLED, items.filter { it.second }.joinToString(",") { it.first })
            .apply()
    }

    /** Id dei widget Android registrati (accesi o spenti). */
    fun androidIds(context: Context): List<Int> = layout(context).mapNotNull { androidId(it.first) }

    /** Nuovo widget Android in fondo, gia' acceso. */
    fun addAndroid(context: Context, appWidgetId: Int) {
        val key = androidKey(appWidgetId)
        setLayout(context, layout(context).filter { it.first != key } + (key to true))
    }

    fun removeAndroid(context: Context, appWidgetId: Int) {
        val key = androidKey(appWidgetId)
        setLayout(context, layout(context).filter { it.first != key })
        prefs(context).edit().remove("$KEY_SIZE$appWidgetId").apply()
    }

    fun androidSize(context: Context, appWidgetId: Int): String =
        prefs(context).getString("$KEY_SIZE$appWidgetId", null)?.takeIf { it in sizes } ?: "auto"

    fun setAndroidSize(context: Context, appWidgetId: Int, size: String) {
        prefs(context).edit().putString("$KEY_SIZE$appWidgetId", size).apply()
    }

    /** All'avvio in auto il primo riquadro mostra i widget invece della griglia delle app. */
    fun startWithWidgets(context: Context): Boolean = prefs(context).getBoolean(KEY_START, true)

    fun setStartWithWidgets(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_START, on).apply()
    }
}
