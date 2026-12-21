package dev.openboxauto

import android.content.Context

/**
 * Zoom delle app sullo schermo dell'auto. I display dei riquadri restano alla risoluzione dello
 * schermo, ma con densita' minore: le app vedono uno schermo piu' grande (piu' punti) e
 * disegnano tutto piu' piccolo. Serve alle app del telefono pensate per schermi alti, che in un
 * riquadro di 400 punti si impaginano male (Calcolatrice di ColorOS).
 */
object ZoomPrefs {

    const val KEY = "car_zoom"

    /** Percentuale della densita' dello schermo dell'auto. */
    val choices = listOf(100, 85, 75, 65)

    fun label(percent: Int) = when (percent) {
        100 -> "100% (normale)"
        85 -> "85%"
        75 -> "75%"
        else -> "$percent% (piu' spazio)"
    }

    fun percent(context: Context): Int =
        LauncherPrefs.prefs(context).getInt(KEY, 100).takeIf { it in choices } ?: 100

    fun set(context: Context, percent: Int) {
        LauncherPrefs.prefs(context).edit().putInt(KEY, percent).apply()
    }

    /** Densita' dei display dei riquadri per uno schermo dell'auto a [surfaceDpi]. */
    fun dpi(context: Context, surfaceDpi: Int): Int =
        (surfaceDpi * percent(context) / 100).coerceAtLeast(80)
}
