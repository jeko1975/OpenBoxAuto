package dev.openboxauto

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.SystemClock

/**
 * Navigatori che OpenBoxAuto sa usare: Google Maps e Waze. Servono a due cose:
 * - le Destinazioni rapide partono nel navigatore preferito (scelto sul telefono, vedi
 *   [preferred]), ciascuno col suo indirizzo di navigazione;
 * - la scheda «Navigazione» legge la manovra dalla notifica di entrambi (NavInfo) e,
 *   toccata, apre il preferito, con Maps centrato su dove si e' ([opening]).
 */
object Navigators {

    enum class App(val pkg: String, val labelRes: Int) {
        MAPS("com.google.android.apps.maps", R.string.nav_app_maps),
        WAZE("com.waze", R.string.nav_app_waze),
    }

    const val KEY = "nav_app"

    fun of(pkg: String?): App? = App.entries.firstOrNull { it.pkg == pkg }

    fun isInstalled(context: Context, app: App): Boolean =
        context.packageManager.getLaunchIntentForPackage(app.pkg) != null

    fun installed(context: Context): List<App> = App.entries.filter { isInstalled(context, it) }

    /**
     * Navigatore per le Destinazioni: quello scelto, se e' ancora installato; altrimenti il
     * primo installato (Maps prima di Waze); con nessuno dei due, Maps (il suo
     * indirizzo web si apre nel browser).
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

    /**
     * Navigazione di Google Maps verso [destination], un indirizzo o "lat,lon" (Maps URLs,
     * documentato da Google). A schermo del telefono spento Maps 26.50 ignora
     * `google.navigation:q=`, questo no. Se non sa da dove si parte mostra il percorso, col tasto Avvia.
     */
    fun mapsDirections(destination: String, walking: Boolean = false): String =
        "https://www.google.com/maps/dir/?api=1&destination=" +
            java.net.URLEncoder.encode(destination, "UTF-8").replace("+", "%20") +
            "&travelmode=" + (if (walking) "walking" else "driving") + "&dir_action=navigate"

    /** Indirizzo che fa partire la navigazione verso [address] nel navigatore [app]. */
    fun navigationUri(app: App, address: String): Uri = when (app) {
        App.MAPS -> Uri.parse(mapsDirections(address))
        // Indirizzo di Waze: cerca l'indirizzo e parte subito a navigare.
        App.WAZE -> Uri.parse("waze://?q=" + Uri.encode(address) + "&navigate=yes")
    }

    /** Come sopra, verso un punto (i distributori: coordinate pubbliche dei dati del MIMIT). */
    fun navigationUri(app: App, lat: Double, lon: Double): Uri = when (app) {
        App.MAPS -> Uri.parse(mapsDirections("$lat,$lon"))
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

    /** Risposta di `am start` da scrivere nel registro, senza la destinazione (che puo' avere spazi). */
    fun withoutPlace(out: String): String =
        out.replace(Regex("""dat=.*?(?= (?:typ|flg|pkg|cmp|clip)=| \(has | \}|$)""", RegexOption.MULTILINE), "dat=...")

    // ---- apertura dalla scheda «Navigazione» e dal tasto RADAR di K.I.T.T. ----

    /** Un navigatore pronto da aprire ([launch]): sull'auto con [start], sul telefono con [intent]. */
    class Launch(val component: ComponentName, val how: Opening, private val url: String?) {
        val intent: Intent get() = openIntent(component, how, url)

        /** Nel display [displayId], fuori dal thread principale; se Maps rifiuta l'indirizzo, come dall'icona. */
        fun start(service: IOpenBoxService, displayId: Int) {
            val name = component.flattenToString()
            val out = runCatching { service.start(displayId, openArgs(name, how, url)) }.getOrElse { "Error: ${it.message}" }
            if (how == Opening.RESUME || out.lineSequence().none { it.startsWith("Error") }) return
            Diag.log("Apertura del navigatore: ${withoutPlace(out)}")
            runCatching { service.launch(displayId, name) }
        }
    }

    /**
     * Il navigatore scelto, o [running] per mostrare il viaggio in corso, con Maps centrato su dove
     * si e'. Null se non e' installato.
     */
    fun launch(context: Context, running: String? = null): Launch? {
        val app = of(running) ?: preferred(context)
        val component = context.packageManager.getLaunchIntentForPackage(app.pkg)?.component ?: return null
        val here = position(context)
        val how = opening(app, NavInfo.current?.pkg, MediaListener.isEnabled(context), here != null)
        return Launch(component, how, here?.let { mapUrl(it.latitude, it.longitude) })
    }

    /** Ultima posizione nota al telefono, solo se e' ancora quella attuale. */
    @SuppressLint("MissingPermission")
    private fun position(context: Context): Location? {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        // Senza permesso getLastKnownLocation rifiuta: vale come posizione che manca.
        return lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.elapsedRealtimeNanos }
            ?.takeIf { isCurrent((SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1_000_000L) }
    }

    /** Come si apre il navigatore ([opening]). */
    enum class Opening {
        /** Come dall'icona: torna avanti com'era. */
        RESUME,
        /** Sulla mappa centrata sulla posizione attuale ([mapUrl]). */
        CENTER,
        /** Da capo, senza coordinate: Maps riparte da dove crede di essere, non dall'ultima mappa guardata. */
        RESTART,
    }

    /**
     * Google Maps gia' in memoria torna avanti con l'ultima mappa guardata, anche di un'altra
     * citta': qui la si centra su dove si e'. Mai mentre Maps naviga: chiederebbe se uscire
     * dalla navigazione. Senza accesso alle notifiche ([navKnown] falso) non si sa se naviga, e
     * da capo non riparte: la navigazione andrebbe persa. Waze segue gia' la posizione da solo.
     */
    fun opening(app: App, navigatingPkg: String?, navKnown: Boolean, hasPosition: Boolean): Opening = when {
        app != App.MAPS || navigatingPkg == app.pkg -> Opening.RESUME
        hasPosition -> Opening.CENTER
        navKnown -> Opening.RESTART
        else -> Opening.RESUME
    }

    private const val POSITION_MAX_AGE_MS = 10 * 60_000L

    /** Posizione abbastanza recente da dire «qui»: una piu' vecchia puo' essere di un altro posto. */
    fun isCurrent(ageMs: Long): Boolean = ageMs in 0..POSITION_MAX_AGE_MS

    /**
     * Mappa centrata su un punto, senza segnaposto (Maps URLs, documentato da Google). Un
     * `geo:lat,lon` non basta: a schermo del telefono spento Maps 26.50 lo ignora.
     */
    fun mapUrl(lat: Double, lon: Double): String =
        String.format(java.util.Locale.ROOT, "https://www.google.com/maps/@?api=1&map_action=map&center=%.5f,%.5f&zoom=15", lat, lon)

    /** Argomenti di `am start` per aprire [component] come dice [how]; [url] solo con CENTER. */
    fun openArgs(component: String, how: Opening, url: String?): List<String> =
        if (how == Opening.CENTER && url != null)
            listOf("-a", Intent.ACTION_VIEW, "-d", url, "-p", component.substringBefore('/'), "-f", "0x10000000")
        else listOf("-a", Intent.ACTION_MAIN, "-c", Intent.CATEGORY_LAUNCHER,
            // NEW_TASK, piu' CLEAR_TASK da capo o RESET_TASK_IF_NEEDED come OpenBoxService.launch.
            "-f", if (how == Opening.RESTART) "0x10008000" else "0x10200000", "-n", component)

    /** Lo stesso come intent, per il telefono. */
    fun openIntent(component: ComponentName, how: Opening, url: String?): Intent =
        if (how == Opening.CENTER && url != null)
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(component.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        else Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(component).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or if (how == Opening.RESTART) Intent.FLAG_ACTIVITY_CLEAR_TASK else 0)
}
