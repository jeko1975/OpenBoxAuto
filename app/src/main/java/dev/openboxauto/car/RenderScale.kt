package dev.openboxauto.car

import android.content.Context
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R

/**
 * Risoluzione dei display dei riquadri rispetto allo schermo dell'auto: con [factor] 3 un
 * riquadro di 800x400 a 120 dpi diventa un display di 2400x1200 a 360 dpi. Le app vedono gli
 * stessi punti (dp) di prima, quindi s'impaginano uguale, ma disegnano con il triplo dei pixel
 * e il compositore riduce l'immagine allo schermo dell'auto.
 *
 * Serve alle app di ColorOS (Calcolatrice, Meteo): non usano la densita' del display ma le
 * misure del telefono (480 dpi), e su un display a 120 dpi escono 3 volte piu' grandi. A 360
 * dpi la differenza scende a 4/3. Costa piu' lavoro alla GPU (9 volte i pixel dei riquadri).
 *
 * Si sceglie sul telefono (riga «Risoluzione dei riquadri») e vale subito: il compositore
 * ridimensiona buffer e display dei riquadri aperti.
 */
object RenderScale {

    const val KEY = "car_render_scale"

    /** 1 = display alla risoluzione dell'auto (come prima), 2 o 3 = piu' pixel. Di base 3. */
    fun factor(context: Context): Int =
        LauncherPrefs.prefs(context).getInt(KEY, DEFAULT).coerceIn(1, 3)

    private const val DEFAULT = 3

    val choices = listOf(1, 2, 3)

    fun set(context: Context, factor: Int) {
        LauncherPrefs.prefs(context).edit().putInt(KEY, factor.coerceIn(1, 3)).apply()
    }

    fun label(context: Context, factor: Int): String = context.getString(when (factor) {
        1 -> R.string.render_1
        2 -> R.string.render_2
        else -> R.string.render_3
    })
}
