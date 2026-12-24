package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.app.LocaleManager
import android.content.Context
import android.os.Build
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * L'unico formato delle temperature. Dentro l'app sono SEMPRE in gradi Celsius (letture, soglie salvate,
 * registrazioni, storico, CSV, backup, registro): qui si converte solo per mostrarle o dirle.
 *
 * Gli argomenti sono temperature. Una differenza («7 gradi in piu'») non si passa di qui: non ha i 32 da
 * sommare. Oggi nessuna si mostra, i margini degli avvisi restano nel calcolo.
 */
enum class TempUnit(val symbol: String) {
    CELSIUS("°C"), FAHRENHEIT("°F");

    fun from(celsius: Double): Double = if (this == FAHRENHEIT) celsius * 9 / 5 + 32 else celsius

    /**
     * Gradi interi: il piu' vicino, il mezzo grado verso l'alto (-10,5 → -10). E' l'unico arrotondamento
     * agli interi: schede, schermata Meteo, avvisi e voce scrivono lo stesso numero.
     */
    fun whole(celsius: Double): Int = from(celsius).roundToInt()

    /** "212": solo il numero, nel formato della lingua. */
    fun number(celsius: Double, decimals: Int = 0): String {
        if (decimals == 0) return String.format(Locale.getDefault(), "%d", whole(celsius))
        val v = from(celsius)
        // Poco sotto zero si leggerebbe "-0,0".
        return String.format(Locale.getDefault(), "%.${decimals}f", if (abs(v) < 0.5 * 10.0.pow(-decimals)) 0.0 else v)
    }

    /** "212 °F". */
    fun text(celsius: Double, decimals: Int = 0): String = "${number(celsius, decimals)} $symbol"

    /** "72°": per il meteo, dove l'unita' si capisce da sola. */
    fun degrees(celsius: Double): String = "${whole(celsius)}°"

    /**
     * "27°/29°": minima e massima, sempre sulla stessa riga. Android va a capo anche dopo una barra: i due
     * caratteri invisibili (U+2060) attorno glielo vietano, e se non c'e' posto scende tutto insieme.
     */
    fun range(min: Double, max: Double): String = "${degrees(min)}\u2060/\u2060${degrees(max)}"

    /** Gradi da dire a voce, da soli in una frase: "110 gradi", "230 gradi Fahrenheit". */
    fun spoken(celsius: Double): String =
        tr(if (this == FAHRENHEIT) R.string.temp_say_fahrenheit else R.string.temp_say_degrees, whole(celsius))

    /** Una soglia: intera se lo e', se no con un decimale (104,5 °C scelta come 220 °F). */
    fun limit(celsius: Double): String = text(celsius, if (this == CELSIUS && celsius != Math.rint(celsius)) 1 else 0)

    /**
     * Soglie da proporre, in Celsius: [celsius] o, coi Fahrenheit, [fahrenheit] a passi tondi. Quella
     * salvata ([current]) c'e' sempre com'e', e cosi' quella di base: cambiare unita' non sposta niente.
     */
    fun limits(celsius: List<Double>, fahrenheit: List<Int>, default: Double, current: Double): List<Double> =
        if (this == CELSIUS) (celsius + current).distinct().sorted()
        else (listOf(current, default) + fahrenheit.map(::fahrenheitLimit)).distinctBy(::whole).sorted()

    companion object {
        /**
         * Da una soglia in Fahrenheit ai Celsius da salvare, al mezzo grado: cosi' torna indietro uguale, e coi
         * sensori dell'auto, che danno gradi Celsius interi, l'avviso scatta proprio quando si legge quel numero.
         */
        fun fahrenheitLimit(f: Int): Double = Math.round((f - 32) * 5 / 9.0 * 2) / 2.0
    }
}

/** L'unita' scelta, o quella del telefono. */
object Temperature {
    const val KEY = "temp_unit"

    enum class Choice(val key: String, val unit: TempUnit?) {
        AUTO("auto", null), CELSIUS("c", TempUnit.CELSIUS), FAHRENHEIT("f", TempUnit.FAHRENHEIT)
    }

    /** Solo per i test sul PC, dove non c'e' l'applicazione. */
    internal var forTests: TempUnit? = null

    /** L'unita' da usare adesso. */
    val unit: TempUnit get() = forTests ?: OpenBoxApp.orNull?.let(::unit) ?: TempUnit.CELSIUS

    fun unit(context: Context): TempUnit = choice(context).unit ?: automatic(context)

    fun choice(context: Context): Choice =
        LauncherPrefs.prefs(context).getString(KEY, null).let { k -> Choice.entries.firstOrNull { it.key == k } } ?: Choice.AUTO

    fun setChoice(context: Context, choice: Choice) {
        LauncherPrefs.prefs(context).edit().putString(KEY, choice.key).apply()
        Diag.log("Temperature: ${choice.key}")
    }

    /** Dove si usano i Fahrenheit: Stati Uniti e territori, Bahamas, Belize, Cayman, Palau, Micronesia, Marshall, Liberia. */
    private val FAHRENHEIT_COUNTRIES = setOf("US", "PR", "GU", "VI", "AS", "MP", "UM", "BS", "BZ", "KY", "PW", "FM", "MH", "LR")

    /**
     * L'unita' di un telefono impostato cosi': la preferenza di Android (Preferenze regionali, da Android 14;
     * e' il campo «mu» della lingua, lo stesso che legge LocalePreferences), se no il paese. La sola lingua
     * non basta: l'inglese e' anche del Regno Unito, e senza paese restano i Celsius.
     */
    fun of(phone: Locale): TempUnit = when (phone.getUnicodeLocaleType("mu")) {
        "celsius" -> TempUnit.CELSIUS
        "fahrenhe" -> TempUnit.FAHRENHEIT
        else -> if (phone.country.uppercase(Locale.ROOT) in FAHRENHEIT_COUNTRIES) TempUnit.FAHRENHEIT else TempUnit.CELSIUS
    }

    private class Auto(val app: Locale, val at: Long, val unit: TempUnit)
    @Volatile private var auto: Auto? = null

    /** I quadranti la chiedono a ogni fotogramma: la lingua del telefono si rilegge ogni tanto. */
    private fun automatic(context: Context): TempUnit {
        val app = Locale.getDefault()
        val now = System.nanoTime()
        auto?.takeIf { it.app == app && now - it.at < REREAD_NS }?.let { return it.unit }
        return of(phoneLocale(context)).also { auto = Auto(app, now, it) }
    }

    /** La lingua del telefono e non quella data alla sola app (Android 13), che puo' essere di un altro paese. */
    private fun phoneLocale(context: Context): Locale =
        (if (Build.VERSION.SDK_INT >= 33) runCatching {
            context.getSystemService(LocaleManager::class.java)?.systemLocales?.takeIf { !it.isEmpty }?.get(0)
        }.getOrNull() else null) ?: Locale.getDefault()

    private const val REREAD_NS = 30_000_000_000L

    // ---- scelta ----

    fun label(context: Context, choice: Choice = choice(context)): String =
        choice.unit?.symbol ?: context.getString(R.string.temp_unit_auto, automatic(context).symbol)

    fun choose(a: Activity, done: () -> Unit) {
        AlertDialog.Builder(a)
            .setTitle(R.string.temp_unit_title)
            .setSingleChoiceItems(Choice.entries.map { label(a, it) }.toTypedArray(), choice(a).ordinal) { d, which ->
                d.dismiss()
                setChoice(a, Choice.entries[which])
                done()
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }
}
