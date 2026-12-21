package dev.openboxauto

import android.content.Context
import android.content.SharedPreferences

/**
 * Preferiti e recenti del launcher dell'auto. Le app sono identificate dal componente
 * "pacchetto/classe" dell'activity principale. Condivisi fra i due riquadri e con l'app
 * del telefono (stesso processo, stesse SharedPreferences).
 */
object LauncherPrefs {

    const val PREFS = "openbox"
    private const val KEY_FAV = "favorites"
    private const val KEY_RECENT = "recents"
    private const val MAX_RECENTS = 8
    private const val SEP = "\n"

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun favorites(context: Context): List<String> = read(context, KEY_FAV)

    fun isFavorite(context: Context, component: String) = component in favorites(context)

    fun setFavorites(context: Context, components: List<String>) = write(context, KEY_FAV, components)

    /** Aggiunge o toglie; restituisce true se ora e' preferito. */
    fun toggleFavorite(context: Context, component: String): Boolean {
        val list = favorites(context).toMutableList()
        val now = if (list.remove(component)) false else { list.add(component); true }
        write(context, KEY_FAV, list)
        return now
    }

    fun recents(context: Context): List<String> = read(context, KEY_RECENT)

    fun addRecent(context: Context, component: String) {
        val list = recents(context).toMutableList()
        list.remove(component)
        list.add(0, component)
        write(context, KEY_RECENT, list.take(MAX_RECENTS))
    }

    fun clearRecents(context: Context) = write(context, KEY_RECENT, emptyList())

    private fun read(context: Context, key: String): List<String> =
        prefs(context).getString(key, "").orEmpty().split(SEP).filter { it.isNotBlank() }

    private fun write(context: Context, key: String, list: List<String>) {
        prefs(context).edit().putString(key, list.joinToString(SEP)).apply()
    }
}
