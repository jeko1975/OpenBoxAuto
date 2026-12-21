package dev.openboxauto

import android.content.Context

/**
 * Dock dei comandi sullo schermo dell'auto, in stile Ottocast: una colonna stretta sempre
 * visibile sul bordo destro, al posto della linguetta che si apre e si chiude. Il dock non
 * copre le app: i riquadri si stringono per lasciargli il posto. Spento di default.
 */
object DockPrefs {

    const val KEY = "car_dock"

    fun enabled(context: Context): Boolean =
        LauncherPrefs.prefs(context).getBoolean(KEY, false)

    fun set(context: Context, on: Boolean) {
        LauncherPrefs.prefs(context).edit().putBoolean(KEY, on).apply()
    }
}
