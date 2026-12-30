package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import androidx.annotation.StringRes
import java.util.Locale

/**
 * Miglia, psi e galloni al posto di km, kPa e litri. Dentro l'app i valori sono SEMPRE metrici (letture, soglie,
 * registrazioni, CSV): qui si converte solo per mostrarli. Le temperature hanno la loro scelta, [Temperature], e
 * il consumo la sua, [dev.openboxauto.obd.FuelPrefs], che se automatica segue questa.
 */
object Units {
    const val KEY = "units"

    /** [more]: un decimale in piu', perche' l'unita' e' piu' grande. */
    class Other(@StringRes val unitRes: Int, val factor: Double, val more: Boolean = false)

    private val MPH = Other(R.string.val_unit_mph, 1.0 / Trip.KM_PER_MILE)
    private val MILES = Other(R.string.val_unit_mile, 1.0 / Trip.KM_PER_MILE)
    private val PSI = Other(R.string.val_unit_psi, 0.1450377, more = true)
    private val PSI_BAR = Other(R.string.val_unit_psi, 14.50377)
    private val GALLONS = Other(R.string.val_unit_galh, 1 / 3.785411784, more = true)

    fun of(@StringRes unit: Int): Other? = when (unit) {
        R.string.obd_unit_kmh -> MPH
        R.string.psa_unit_km -> MILES
        R.string.obd_unit_kpa -> PSI
        R.string.val_unit_bar -> PSI_BAR
        R.string.fuel_unit_lh -> GALLONS
        else -> null
    }

    /** "12,4 km" */
    fun far(km: Double): String {
        val v = if (imperial) km / Trip.KM_PER_MILE else km
        return String.format(Locale.getDefault(), if (v < 100) "%.1f " else "%.0f ", v) + tr(if (imperial) R.string.val_unit_mile else R.string.psa_unit_km)
    }

    /** Elettriche: kWh per 100 km, o per 100 miglia. */
    fun energyUse(per100: Double): String = String.format(Locale.getDefault(), "%.1f", if (imperial) per100 * Trip.KM_PER_MILE else per100) + if (imperial) " kWh/100 mi" else " kWh/100 km"

    /** "1 h 05 min", "3 min 20 s" */
    fun lasting(seconds: Double): String {
        val s = Math.round(seconds)
        return when {
            s >= 3600 -> "%d h %02d min".format(s / 3600, s / 60 % 60)
            s >= 60 -> "%d min %02d s".format(s / 60, s % 60)
            else -> "$s s"
        }
    }

    /** "03:20", "1:03:20" */
    fun clock(ms: Long): String = (ms / 1000).let { s -> if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60) }

    enum class Choice(val key: String) { AUTO("auto"), METRIC("metric"), IMPERIAL("imperial") }

    /** Per chi non ha un contesto (i valori OBD); nei test unitari sempre metrico. */
    val imperial: Boolean get() = OpenBoxApp.orNull?.let(Trip::miles) ?: false

    fun choice(context: Context): Choice =
        LauncherPrefs.prefs(context).getString(KEY, null).let { k -> Choice.entries.firstOrNull { it.key == k } } ?: Choice.AUTO

    fun imperial(context: Context): Boolean = when (choice(context)) {
        Choice.AUTO -> Locale.getDefault().country.uppercase(Locale.ROOT) in COUNTRIES
        Choice.METRIC -> false
        Choice.IMPERIAL -> true
    }

    /** Dove i cartelli stradali sono in miglia. */
    private val COUNTRIES = setOf("US", "GB", "LR", "MM", "PR", "GU", "VI", "AS", "MP")

    fun label(context: Context, choice: Choice = choice(context)): String = context.getString(when (choice) {
        Choice.AUTO -> R.string.units_auto
        Choice.METRIC -> R.string.units_metric
        Choice.IMPERIAL -> R.string.units_imperial
    })

    fun choose(a: Activity, done: () -> Unit) {
        AlertDialog.Builder(a)
            .setTitle(R.string.units_title)
            .setSingleChoiceItems(Choice.entries.map { label(a, it) }.toTypedArray(), choice(a).ordinal) { d, which ->
                d.dismiss()
                LauncherPrefs.prefs(a).edit().putString(KEY, Choice.entries[which].key).apply()
                done()
            }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }
}
