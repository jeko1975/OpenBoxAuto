package dev.openboxauto

import android.content.Context

/**
 * Quale tastiera si apre sull'auto quando quella del telefono non puo': quella di Android Auto (di serie), a tutto
 * schermo e veloce, o la nostra ([dev.openboxauto.car.CarKeyboard]), che lascia vedere l'app. La nostra perde i tasti
 * premuti in fretta: due tocchi ravvicinati Android Auto li consegna come uno zoom, con la posizione del solo primo.
 */
object KeyboardPrefs {

    private const val KEY = "car_keyboard_own"

    fun own(context: Context): Boolean = LauncherPrefs.prefs(context).getBoolean(KEY, false)

    fun set(context: Context, own: Boolean) {
        LauncherPrefs.prefs(context).edit().putBoolean(KEY, own).apply()
    }
}
