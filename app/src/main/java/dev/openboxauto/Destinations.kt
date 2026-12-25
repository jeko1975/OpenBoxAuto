package dev.openboxauto

import android.content.Context

/**
 * Destinazioni rapide della scheda "Destinazioni": Casa, Lavoro e una a scelta, con
 * l'indirizzo scritto sul telefono. Toccandole parte la navigazione nel navigatore preferito
 * (Google Maps o Waze, vedi [Navigators]), che sull'auto si apre nel riquadro della scheda.
 */
object Destinations {

    class Place(val id: String, val label: String, val address: String)

    // Il nome predefinito si traduce alla lettura; si salva solo un nome scelto dall'utente.
    private val slots = listOf(
        "home" to R.string.setup_dest_home, "work" to R.string.setup_dest_work, "fav" to R.string.setup_dest_fav,
    )

    private fun key(id: String) = "dest_$id"
    private fun labelKey(id: String) = "dest_${id}_label"

    /** Tutte e tre, anche vuote (per la configurazione). */
    fun all(context: Context): List<Place> = slots.map { (id, default) ->
        val p = LauncherPrefs.prefs(context)
        Place(id, p.getString(labelKey(id), null)?.takeIf { it.isNotBlank() } ?: context.getString(default),
            p.getString(key(id), "") ?: "")
    }

    /** Il nome scritto dall'utente, null se e' quello di sempre. */
    fun ownLabel(context: Context, id: String): String? = LauncherPrefs.prefs(context).getString(labelKey(id), null)?.takeIf { it.isNotBlank() }

    /** Solo quelle con un indirizzo (per la scheda). */
    fun set(context: Context): List<Place> = all(context).filter { it.address.isNotBlank() }

    fun save(context: Context, id: String, label: String?, address: String) {
        LauncherPrefs.prefs(context).edit()
            .putString(key(id), address.trim())
            .apply {
                // Il nome predefinito (gia' tradotto nel campo) non si salva: resta nella lingua del sistema.
                val default = slots.firstOrNull { it.first == id }?.let { context.getString(it.second) }
                if (label != null) putString(labelKey(id), label.trim().takeIf { it != default } ?: "")
            }
            .apply()
    }
}
