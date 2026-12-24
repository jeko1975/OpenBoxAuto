package dev.openboxauto.obd

import android.content.Context
import android.telephony.TelephonyManager
import dev.openboxauto.LauncherPrefs
import java.util.Locale

/**
 * Paesi con i prezzi dei distributori da una fonte ufficiale che ne permette l'uso (viste il
 * 24/12/2026, dettagli nel README). In tutti si scarica un file nazionale e le distanze si
 * calcolano sul telefono: la posizione non esce mai.
 *
 * Fuori la Germania: Tankerkönig (dati MTS-K) vuole una chiave personale e vieta le richieste non
 * avviate dall'utente e il filtro dei risultati, cioe' quello che fa la scheda.
 *
 * [source] va mostrata: tutte e tre le licenze chiedono di citare la fonte.
 */
enum class FuelCountry(val source: String, val fuels: Set<FuelType>) {
    IT("MIMIT", setOf(FuelType.PETROL, FuelType.DIESEL, FuelType.LPG)),
    FR("prix-carburants.gouv.fr", setOf(FuelType.PETROL, FuelType.DIESEL, FuelType.LPG, FuelType.ETHANOL)),
    ES("MITECO", setOf(FuelType.PETROL, FuelType.DIESEL, FuelType.LPG));

    /** Dentro il rettangolo che contiene il paese (per la Spagna anche quello delle Canarie). */
    fun around(lat: Double, lon: Double): Boolean = when (this) {
        IT -> lat in 35.0..47.5 && lon in 6.5..18.8
        FR -> lat in 41.3..51.2 && lon in -5.3..9.7
        ES -> lat in 35.1..43.9 && lon in -9.4..4.5 || lat in 27.5..29.5 && lon in -18.3..-13.3
    }

    companion object {
        fun of(iso: String?): FuelCountry? = entries.firstOrNull { it.name == iso }
    }
}

/**
 * La benzina dove i dati distinguono i tipi (Francia e Spagna; in Italia e' una sola). L'E10 non va
 * bene per tutte le auto: chi non la puo' usare la toglie, e la scheda scrive sempre quale e'.
 */
enum class PetrolChoice(val key: String) { ANY95("95"), NO_E10("95e5"), OCTANE98("98") }

object FuelCountries {
    const val KEY_PETROL = "fuel_petrol"
    /** Prefisso dello stato dei paesi diversi dall'Italia: fuori dal backup. */
    const val STATE_PREFIX = "fuel_abroad_"
    private const val KEY_SEEN = STATE_PREFIX + "seen_iso"

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    fun petrol(context: Context): PetrolChoice =
        prefs(context).getString(KEY_PETROL, null).let { k -> PetrolChoice.entries.firstOrNull { it.key == k } } ?: PetrolChoice.ANY95

    fun setPetrol(context: Context, c: PetrolChoice) = prefs(context).edit().putString(KEY_PETROL, c.key).apply()

    /** Paese inventato per le prove (DebugObdActivity), con [FuelPrices.testPosition]. */
    @Volatile var testIso: String? = null

    /** Il paese di un punto, chiedendo anche alla rete del telefono; null = li' i prezzi non ci sono. */
    fun here(context: Context, lat: Double, lon: Double): FuelCountry? {
        if (FuelPrices.testPosition != null) return at(lat, lon, testIso)
        val net = context.getSystemService(TelephonyManager::class.java)?.networkCountryIso.orEmpty().uppercase(Locale.ROOT)
        val last = prefs(context).getString(KEY_SEEN, null)
        if (net.isNotEmpty() && net != last) prefs(context).edit().putString(KEY_SEEN, net).apply()
        // Senza campo (galleria al confine) vale l'ultimo visto.
        return at(lat, lon, net.ifEmpty { last })
    }

    /**
     * [iso] e' il paese della rete dell'operatore, creduto solo se il punto gli sta intorno (l'ultimo
     * visto puo' essere di un altro viaggio). Se no il rettangolo dell'Italia, come prima degli altri
     * paesi; poi Francia e Spagna solo se la rete non dice niente, divise dalla linea dei Pirenei.
     */
    fun at(lat: Double, lon: Double, iso: String?): FuelCountry? {
        val said = when (iso) { "SM", "VA" -> "IT"; "MC" -> "FR"; else -> iso }?.takeIf { it.isNotEmpty() }
        val known = FuelCountry.of(said)
        if (known?.around(lat, lon) == true) return known
        if (FuelCountry.IT.around(lat, lon)) return FuelCountry.IT
        if (said != null && known == null) return null // Portogallo, Germania...
        val spain = FuelCountry.ES.around(lat, lon)
        val france = FuelCountry.FR.around(lat, lon)
        return when {
            spain && france -> if (lat > 43.36 - (lon + 1.79) * 0.1875) FuelCountry.FR else FuelCountry.ES
            spain -> FuelCountry.ES
            france -> FuelCountry.FR
            else -> null
        }
    }
}
