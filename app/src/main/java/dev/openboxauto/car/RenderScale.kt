package dev.openboxauto.car

import android.content.Context
import android.os.Build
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

    // ---- riquadri «grandi» ----

    const val LARGE_KEY = "car_large_panes"

    /**
     * Da Android 16 il sistema ignora il blocco in verticale (e la misura fissa) delle app sugli
     * schermi con il lato corto di almeno 600 dp; da Android 17 anche per le app che se ne
     * escludevano. Un riquadro di 800x400 ne ha 400: Instagram restava verticale con le bande
     * ai lati. Con i riquadri grandi la densita' scende finche' il lato corto arriva a 600 dp
     * (2400x1200 a 320 dpi invece di 480): le app vanno a tutta larghezza in orizzontale, ma
     * tutto si vede un terzo piu' piccolo. Provato sul Pixel 7 (Android 17) il 22/12/2026.
     */
    val largeAvailable: Boolean get() = Build.VERSION.SDK_INT >= 36

    fun large(context: Context): Boolean =
        largeAvailable && LauncherPrefs.prefs(context).getBoolean(LARGE_KEY, false)

    fun setLarge(context: Context, on: Boolean) {
        LauncherPrefs.prefs(context).edit().putBoolean(LARGE_KEY, on).apply()
    }

    /**
     * Densita' di un display con lato corto [shortSidePx]: [dpi] di solito; con [large] quanto
     * basta perche' il lato corto sia almeno [LARGE_SW_DP], mai sotto la meta' di [dpi] (un
     * riquadro stretto dello schermo diviso non arriva comunque a 600 dp: resta leggibile).
     */
    fun displayDpi(dpi: Int, shortSidePx: Int, large: Boolean): Int {
        if (!large || shortSidePx <= 0) return dpi
        return minOf(dpi, maxOf(shortSidePx * 160 / LARGE_SW_DP, dpi / 2))
    }

    private const val LARGE_SW_DP = 600
}
