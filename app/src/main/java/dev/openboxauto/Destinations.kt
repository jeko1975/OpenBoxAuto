package dev.openboxauto

import android.content.Context
import android.net.Uri

/**
 * Destinazioni rapide della scheda "Destinazioni": Casa, Lavoro e una a scelta, con
 * l'indirizzo scritto sul telefono. Toccandole parte la navigazione di Google Maps
 * (`google.navigation:q=`), che sull'auto si apre nel riquadro della scheda.
 */
object Destinations {

    class Place(val id: String, val label: String, val address: String)

    private val slots = listOf("home" to "Casa", "work" to "Lavoro", "fav" to "Preferito")

    private fun key(id: String) = "dest_$id"
    private fun labelKey(id: String) = "dest_${id}_label"

    /** Tutte e tre, anche vuote (per la configurazione). */
    fun all(context: Context): List<Place> = slots.map { (id, default) ->
        val p = LauncherPrefs.prefs(context)
        Place(id, p.getString(labelKey(id), null)?.takeIf { it.isNotBlank() } ?: default, p.getString(key(id), "") ?: "")
    }

    /** Solo quelle con un indirizzo (per la scheda). */
    fun set(context: Context): List<Place> = all(context).filter { it.address.isNotBlank() }

    fun save(context: Context, id: String, label: String?, address: String) {
        LauncherPrefs.prefs(context).edit()
            .putString(key(id), address.trim())
            .apply { if (label != null) putString(labelKey(id), label.trim()) }
            .apply()
    }

    /** Intent di navigazione: argomenti per `am start` (auto) e Uri (telefono). */
    fun navigationUri(address: String): Uri = Uri.parse("google.navigation:q=" + Uri.encode(address))

    fun amArgs(address: String): List<String> = listOf(
        "-a", "android.intent.action.VIEW", "-d", navigationUri(address).toString(), "-f", "0x10000000",
    )
}
