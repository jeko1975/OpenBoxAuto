package dev.openboxauto.radio

import android.content.Context
import android.content.res.Resources
import android.text.format.DateUtils
import dev.openboxauto.Diag
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import java.text.Collator
import java.util.Locale

/** Nazioni degli elenchi, preferiti e ultima radio ascoltata. */
object RadioPrefs {
    const val KEY_COUNTRY = "radio_country"
    const val KEY_FAVORITES = "radio_favorites"
    /** Quella che si sta guardando, se sono piu' di una. */
    private const val KEY_NOW = "radio_country_now"
    private const val KEY_LAST = "radio_last"

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    /**
     * Il paese impostato in Android (Impostazioni → Lingua e regione). Dalle risorse di sistema: la lingua
     * scelta per la sola OpenBoxAuto (Android 13) non conta.
     */
    fun systemCountry(): String {
        val locales = Resources.getSystem().configuration.locales
        return (0 until locales.size()).map { locales[it].country }.firstOrNull { it.length == 2 } ?: ""
    }

    /** Le scelte, separate da virgole ([RadioRules.AUTO] compreso); fino alla 0.30.0 era una sola, si legge uguale. */
    private fun chosen(context: Context): List<String> = (prefs(context).getString(KEY_COUNTRY, null) ?: RadioRules.AUTO).split(',')

    /** Le nazioni scelte: codici, "" = tutto il mondo. Mai vuoto. */
    fun countries(context: Context): List<String> = RadioRules.countries(chosen(context), systemCountry())

    /** Quella che si guarda adesso. */
    fun country(context: Context): String = countries(context).let { l -> prefs(context).getString(KEY_NOW, null)?.takeIf { it in l } ?: l.first() }

    fun setCountries(context: Context, values: List<String>) {
        val v = values.joinToString(",")
        prefs(context).edit().apply { if (v == RadioRules.AUTO) remove(KEY_COUNTRY) else putString(KEY_COUNTRY, v) }.apply()
        Diag.log("Radio: nazioni ${values.joinToString { it.ifEmpty { "di Android" } }}")
        Radio.changed()
    }

    fun show(context: Context, code: String) { prefs(context).edit().putString(KEY_NOW, code).apply(); Radio.changed() }

    fun countryName(code: String): String =
        if (code.isEmpty()) dev.openboxauto.tr(R.string.radio_world) else Locale("", code).getDisplayCountry(Locale.getDefault())

    /** La scelta in vigore, per le impostazioni; con la data dell'elenco, se c'e', o la prova in corso. */
    fun countryLabel(context: Context): String = if (RadioCheck.running) context.getString(R.string.radio_check_running, RadioCheck.done, RadioCheck.total, RadioCheck.mute)
        else listOfNotNull(choices(context).let { (list, on) -> list.filterIndexed { i, _ -> on[i] }.joinToString { it.second } },
        listDate(context)?.let { context.getString(R.string.radio_list_of, it) }).joinToString(" · ")

    /** Il giorno in cui e' stato scaricato l'elenco in uso. */
    fun listDate(context: Context): String? = RadioDirectory.date(context, country(context))?.let {
        DateUtils.formatDateTime(context, it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NUMERIC_DATE or DateUtils.FORMAT_NO_YEAR) }

    /** I paesi delle lingue dell'app: in cima alla scelta. */
    private val MAIN = listOf("IT", "GB", "US", "FR", "DE", "ES")

    /** Le scelte: come Android, i paesi delle lingue dell'app, tutti, poi gli altri per nome. Con quelle in vigore. */
    fun choices(context: Context): Pair<List<Pair<String, String>>, BooleanArray> {
        val order = Collator.getInstance()
        val auto = RadioRules.country(RadioRules.AUTO, systemCountry())
        val list = listOf(RadioRules.AUTO to context.getString(R.string.radio_country_auto, countryName(auto))) +
            MAIN.map { it to countryName(it) } +
            (RadioRules.WORLD to context.getString(R.string.radio_world)) +
            (Locale.getISOCountries().toList() - MAIN).map { it to countryName(it) }.sortedWith { a, b -> order.compare(a.second, b.second) }
        val now = chosen(context)
        return list to BooleanArray(list.size) { list[it].first in now }
    }

    // Letti ogni secondo dalla scheda: il JSON si rilegge solo se cambia.
    private var cached: Pair<String?, List<Station>>? = null

    @Synchronized
    fun favorites(context: Context): List<Station> {
        val s = prefs(context).getString(KEY_FAVORITES, null)
        cached?.let { if (it.first == s) return it.second }
        return Station.list(s).also { cached = s to it }
    }

    fun isFavorite(context: Context, s: Station) = favorites(context).any { it.id == s.id }

    fun toggleFavorite(context: Context, s: Station) {
        val list = favorites(context)
        save(context, if (list.any { it.id == s.id }) list.filter { it.id != s.id } else list + s)
    }

    /** I preferiti nell'ordine di [ids]; se sono solo una parte (un gruppo) gli altri restano dove sono. */
    fun order(context: Context, ids: List<String>) {
        val list = favorites(context)
        Station.placed(list, ids).let { if (it != list) save(context, it) }
    }

    /** Dati nuovi di una radio salvata (indirizzo cambiato). */
    fun refresh(context: Context, s: Station) {
        val list = favorites(context)
        if (list.any { it.id == s.id && it != s }) save(context, list.map { if (it.id == s.id) s else it })
    }

    private fun save(context: Context, list: List<Station>) {
        prefs(context).edit().putString(KEY_FAVORITES, Station.write(list)).apply()
        Radio.changed()
    }

    fun last(context: Context): Station? = Station.list(prefs(context).getString(KEY_LAST, null)).firstOrNull()

    fun setLast(context: Context, s: Station) = prefs(context).edit().putString(KEY_LAST, Station.write(listOf(s))).apply()
}
