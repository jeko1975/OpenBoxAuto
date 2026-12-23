package dev.openboxauto

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Navigatori che OpenBoxAuto sa usare: Google Maps e Waze. Servono a due cose:
 * - le Destinazioni rapide partono nel navigatore preferito (scelto sul telefono, vedi
 *   [preferred]), ciascuno col suo indirizzo di navigazione;
 * - la scheda «Navigazione» legge la manovra dalla notifica di entrambi (NavInfo) e,
 *   toccata, apre quello che sta navigando.
 */
object Navigators {

    enum class App(val pkg: String, val labelRes: Int) {
        MAPS("com.google.android.apps.maps", R.string.nav_app_maps),
        WAZE("com.waze", R.string.nav_app_waze),
    }

    private const val KEY = "nav_app"

    fun of(pkg: String?): App? = App.entries.firstOrNull { it.pkg == pkg }

    fun isInstalled(context: Context, app: App): Boolean =
        context.packageManager.getLaunchIntentForPackage(app.pkg) != null

    fun installed(context: Context): List<App> = App.entries.filter { isInstalled(context, it) }

    /**
     * Navigatore per le Destinazioni: quello scelto, se e' ancora installato; altrimenti il
     * primo installato (Maps prima di Waze); con nessuno dei due, Maps (l'indirizzo
     * google.navigation lo apre chiunque lo gestisca).
     */
    fun preferred(context: Context): App {
        val chosen = App.entries.firstOrNull { it.name == LauncherPrefs.prefs(context).getString(KEY, null) }
        if (chosen != null && isInstalled(context, chosen)) return chosen
        return installed(context).firstOrNull() ?: App.MAPS
    }

    fun setPreferred(context: Context, app: App) {
        LauncherPrefs.prefs(context).edit().putString(KEY, app.name).apply()
        Diag.log("Navigatore preferito: ${app.name}")
    }

    /** Indirizzo che fa partire la navigazione verso [address] nel navigatore [app]. */
    fun navigationUri(app: App, address: String): Uri = when (app) {
        App.MAPS -> Uri.parse("google.navigation:q=" + Uri.encode(address))
        // Indirizzo di Waze: cerca l'indirizzo e parte subito a navigare.
        App.WAZE -> Uri.parse("waze://?q=" + Uri.encode(address) + "&navigate=yes")
    }

    /** Come sopra, verso un punto (i distributori: coordinate pubbliche dei dati del MIMIT). */
    fun navigationUri(app: App, lat: Double, lon: Double): Uri = when (app) {
        App.MAPS -> Uri.parse("google.navigation:q=$lat,$lon")
        App.WAZE -> Uri.parse("waze://?ll=$lat,$lon&navigate=yes")
    }

    /** Intent per il telefono: col pacchetto, cosi' non chiede con quale app aprirlo. */
    fun intent(context: Context, address: String): Intent = intent(context) { navigationUri(it, address) }
    fun intent(context: Context, lat: Double, lon: Double): Intent = intent(context) { navigationUri(it, lat, lon) }

    private fun intent(context: Context, uri: (App) -> Uri): Intent {
        val app = preferred(context)
        return Intent(Intent.ACTION_VIEW, uri(app)).apply {
            if (isInstalled(context, app)) setPackage(app.pkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /** Stesso intent come argomenti di `am start` (auto, nel riquadro della scheda). */
    fun amArgs(context: Context, address: String): List<String> = amArgs(context) { navigationUri(it, address) }
    fun amArgs(context: Context, lat: Double, lon: Double): List<String> = amArgs(context) { navigationUri(it, lat, lon) }

    private fun amArgs(context: Context, uri: (App) -> Uri): List<String> {
        val app = preferred(context)
        val pkg = if (isInstalled(context, app)) listOf("-p", app.pkg) else emptyList()
        return listOf("-a", "android.intent.action.VIEW", "-d", uri(app).toString()) +
            pkg + listOf("-f", "0x10000000")
    }

    /** Risposta di `am start` da scrivere nel registro, senza la destinazione. */
    fun withoutPlace(out: String): String = out.replace(Regex("dat=\\S+"), "dat=...")

    /**
     * App da aprire toccando la scheda «Navigazione»: quella che sta navigando, se si sa,
     * altrimenti la preferita. Null se non e' installata.
     */
    fun launchComponent(context: Context, navigatingPkg: String?): ComponentName? {
        val app = of(navigatingPkg) ?: preferred(context)
        return context.packageManager.getLaunchIntentForPackage(app.pkg)?.component
    }
}
