package dev.openboxauto.obd

import android.content.Context
import androidx.annotation.StringRes
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.tr

/**
 * Stili del cruscotto OBD a tutto schermo sull'auto ([dev.openboxauto.car.CarObdActivity]):
 * si scelgono sul telefono (configurazione OBD) o sull'auto, dalla seconda pagina del cruscotto. Come gli stili del tachimetro e della batteria, valgono per entrambi i riquadri.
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
        // Descritti in cruscotti.json: i primi dieci ispirati ad auto vere.
        Style("stuttgart", R.string.obd_dash_stuttgart, R.string.obd_dash_stuttgart_hint),
        Style("maranello", R.string.obd_dash_maranello, R.string.obd_dash_maranello_hint),
        Style("torino", R.string.obd_dash_torino, R.string.obd_dash_torino_hint),
        Style("oxford", R.string.obd_dash_oxford, R.string.obd_dash_oxford_hint),
        Style("monaco", R.string.obd_dash_monaco, R.string.obd_dash_monaco_hint),
        Style("dearborn", R.string.obd_dash_dearborn, R.string.obd_dash_dearborn_hint),
        Style("kentucky", R.string.obd_dash_kentucky, R.string.obd_dash_kentucky_hint),
        Style("suzuka", R.string.obd_dash_suzuka, R.string.obd_dash_suzuka_hint),
        Style("parigi", R.string.obd_dash_parigi, R.string.obd_dash_parigi_hint),
        Style("chivasso", R.string.obd_dash_chivasso, R.string.obd_dash_chivasso_hint),
        Style("neon", R.string.obd_dash_neon, R.string.obd_dash_neon_hint),
        Style("aviator", R.string.obd_dash_aviator, R.string.obd_dash_aviator_hint),
        Style("nixie", R.string.obd_dash_nixie, R.string.obd_dash_nixie_hint),
        Style("terminal", R.string.obd_dash_terminal, R.string.obd_dash_terminal_hint),
        Style("blueprint", R.string.obd_dash_blueprint, R.string.obd_dash_blueprint_hint),
        Style("rally", R.string.obd_dash_rally, R.string.obd_dash_rally_hint),
        Style("endurance", R.string.obd_dash_endurance, R.string.obd_dash_endurance_hint),
        Style("walnut", R.string.obd_dash_walnut, R.string.obd_dash_walnut_hint),
        Style("paper", R.string.obd_dash_paper, R.string.obd_dash_paper_hint),
        Style("aurora", R.string.obd_dash_aurora, R.string.obd_dash_aurora_hint),
    )

    fun get(context: Context): String {
        val id = LauncherPrefs.prefs(context).getString(KEY, null)
        return if (all.any { it.id == id }) id!! else "classic"
    }

    fun set(context: Context, id: String) {
        LauncherPrefs.prefs(context).edit().putString(KEY, id).apply()
    }

    fun style(context: Context): Style = all.first { it.id == get(context) }
}
