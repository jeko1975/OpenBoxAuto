package dev.openboxauto

import android.content.Context

/** Widget della schermata dell'auto: quali mostrare, in che ordine, e se e' la schermata iniziale. */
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

    private const val KEY_ENABLED = "widgets"
    private const val KEY_START = "start_with_widgets"

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    fun enabled(context: Context): List<Widget> {
        val saved = prefs(context).getString(KEY_ENABLED, null)
            ?: return all
        val ids = saved.split(",").toSet()
        return all.filter { it.id in ids }
    }

    fun setEnabled(context: Context, ids: List<String>) {
        prefs(context).edit().putString(KEY_ENABLED, ids.joinToString(",")).apply()
    }

    /** All'avvio in auto il primo riquadro mostra i widget invece della griglia delle app. */
    fun startWithWidgets(context: Context): Boolean = prefs(context).getBoolean(KEY_START, true)

    fun setStartWithWidgets(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_START, on).apply()
    }
}
