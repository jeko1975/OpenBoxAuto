package dev.openboxauto.car

import android.content.Context
import dev.openboxauto.LauncherPrefs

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
 * Si legge alla creazione del compositore: cambiarla vale dal collegamento successivo.
 */
object RenderScale {

    const val KEY = "car_render_scale"

    /**
     * 1 = come prima (display alla risoluzione dell'auto), 2 o 3 = piu' pixel. Di base 1
     * finche' i tocchi a risoluzione tripla non sono provati dallo schermo dell'auto.
     */
    fun factor(context: Context): Int =
        LauncherPrefs.prefs(context).getInt(KEY, DEFAULT).coerceIn(1, 3)

    private const val DEFAULT = 1
}
