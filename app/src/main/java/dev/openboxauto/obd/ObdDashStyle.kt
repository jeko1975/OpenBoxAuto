package dev.openboxauto.obd

import android.content.Context
import androidx.annotation.StringRes
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.tr

/**
 * Stili del cruscotto OBD a tutto schermo sull'auto ([dev.openboxauto.car.CarObdActivity]):
 * si scelgono sul telefono (configurazione OBD) o sull'auto, con un tocco sul cruscotto o dalla
 * seconda pagina. Come gli stili del tachimetro e della batteria, valgono per entrambi i riquadri.
 */
object ObdDashStyle {
    const val KEY = "obd_dash_style"

    class Style(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Style("classic", R.string.obd_dash_classic, R.string.obd_dash_classic_hint),
        Style("sport", R.string.obd_dash_sport, R.string.obd_dash_sport_hint),
        Style("digital", R.string.obd_dash_digital, R.string.obd_dash_digital_hint),
        Style("retro", R.string.obd_dash_retro, R.string.obd_dash_retro_hint),
        Style("eighties", R.string.obd_dash_eighties, R.string.obd_dash_eighties_hint),
        Style("night", R.string.obd_dash_night, R.string.obd_dash_night_hint),
    )

    fun get(context: Context): String {
        val id = LauncherPrefs.prefs(context).getString(KEY, null)
        return if (all.any { it.id == id }) id!! else "classic"
    }

    fun set(context: Context, id: String) {
        LauncherPrefs.prefs(context).edit().putString(KEY, id).apply()
    }

    fun style(context: Context): Style = all.first { it.id == get(context) }

    /** Lo stile dopo quello in uso (tocco sul cruscotto). */
    fun next(context: Context): Style {
        val i = all.indexOfFirst { it.id == get(context) }
        return all[(i + 1) % all.size].also { set(context, it.id) }
    }
}
