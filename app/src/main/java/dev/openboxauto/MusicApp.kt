package dev.openboxauto

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.media.MediaBrowserService
import android.view.KeyEvent

/**
 * App musicale predefinita della scheda Musica, scelta nelle impostazioni del telefono o in
 * Configura sulla scheda.
 *
 * Quando non suona niente la scheda la mostra (icona, nome, «Tocca per aprire»): il tocco la
 * apre nel riquadro, il play prova ad avviarne la riproduzione ([play]). Quando piu' app hanno
 * una sessione, la scheda preferisce la sua ([MediaListener.activeController]).
 * Senza una predefinita la scheda resta com'era.
 */
object MusicApp {

    const val KEY = "music_app"
    private const val KEY_SEEN = "music_apps_seen"
    /** Dichiarazione delle app per Android Auto (come in [MediaRelay]). */
    private const val AUTO_META = "com.google.android.gms.car.application"

    /** Pacchetto scelto, se e' ancora installato e si puo' aprire; null = nessuna. */
    fun get(context: Context): String? {
        val pkg = LauncherPrefs.prefs(context).getString(KEY, null) ?: return null
        return pkg.takeIf { opens.get(it, SystemClock.elapsedRealtime()) { context.packageManager.getLaunchIntentForPackage(it) != null } }
    }

    /**
     * «Si puo' aprire?» per l'app scelta: il cruscotto lo chiede due volte al secondo e ogni volta era
     * una ricerca del sistema. Vale mezzo minuto: tanto ci mette ad accorgersi di un'app messa o tolta.
     */
    private val opens = Remembered<String, Boolean>(30_000L)

    /** L'ultima risposta, tenuta per [ttlMs]; con un'altra chiave si richiede subito. */
    internal class Remembered<K, V>(private val ttlMs: Long) {
        private class Entry<K, V>(val key: K, val at: Long, val value: V)
        @Volatile private var last: Entry<K, V>? = null

        fun get(key: K, now: Long, read: () -> V): V {
            last?.let { if (it.key == key && now - it.at in 0 until ttlMs) return it.value }
            return read().also { last = Entry(key, now, it) }
        }
    }

    fun set(context: Context, pkg: String?) {
        LauncherPrefs.prefs(context).edit().apply { if (pkg == null) remove(KEY) else putString(KEY, pkg) }.apply()
        Diag.log("Musica: app predefinita ${pkg ?: "nessuna"}")
    }

    fun appLabel(context: Context, pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /** Nome della scelta, per le impostazioni. */
    fun label(context: Context): String =
        get(context)?.let { appLabel(context, it) } ?: context.getString(R.string.dash_music_app_none)

    /** Un'app vista suonare (con un brano): entra fra le candidate anche se non si dichiara musicale. */
    fun noteSeen(context: Context, pkg: String) {
        if (pkg == context.packageName) return
        val p = LauncherPrefs.prefs(context)
        val seen = p.getStringSet(KEY_SEEN, emptySet()) ?: emptySet()
        if (pkg in seen) return
        p.edit().putStringSet(KEY_SEEN, seen + pkg).apply()
    }

    /**
     * App musicali installate: le app media di Android Auto (un MediaBrowserService e la
     * dichiarazione per l'auto: senza, anche lettori PDF, browser e Tasker ne hanno uno), quelle
     * della categoria APP_MUSIC e quelle gia' viste suonare. Solo app che si aprono, esclusa
     * OpenBoxAuto; ordinate per nome.
     */
    fun candidates(context: Context): List<Pair<String, String>> {
        val pm = context.packageManager
        val pkgs = linkedSetOf<String>()
        runCatching {
            pm.queryIntentServices(Intent(MediaBrowserService.SERVICE_INTERFACE), 0)
                .map { it.serviceInfo.packageName }.distinct()
                .filterTo(pkgs) { pkg ->
                    runCatching { pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA).metaData }
                        .getOrNull()?.containsKey(AUTO_META) == true
                }
        }
        runCatching {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC), 0)
                .mapTo(pkgs) { it.activityInfo.packageName }
        }
        pkgs += LauncherPrefs.prefs(context).getStringSet(KEY_SEEN, emptySet()) ?: emptySet()
        LauncherPrefs.prefs(context).getString(KEY, null)?.let { pkgs += it }
        return pkgs.filter { it != context.packageName && pm.getLaunchIntentForPackage(it) != null }
            .map { it to appLabel(context, it) }
            .sortedBy { it.second.lowercase() }
    }

    /** Sessione dell'app [pkg] fra quelle attive (serve l'accesso alle notifiche). */
    private fun session(context: Context, pkg: String): MediaController? {
        if (!MediaListener.isEnabled(context)) return null
        val msm = context.getSystemService(MediaSessionManager::class.java) ?: return null
        return runCatching { msm.getActiveSessions(MediaListener.component(context)) }.getOrNull()
            ?.firstOrNull { it.packageName == pkg }
    }

    private fun hasTitle(c: MediaController?) =
        !c?.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank()

    /**
     * Avvia la riproduzione nell'app predefinita, senza aprirla: con la sua sessione se ce l'ha
     * gia' (ferma o in pausa), altrimenti col suo MediaBrowserService (come fa Android Auto) e,
     * se l'app non accetta il collegamento, con un tasto PLAY mandato solo a lei.
     * [done] riceve true se il comando e' partito (non che suoni davvero).
     */
    fun play(context: Context, done: (Boolean) -> Unit = {}) {
        val app = context.applicationContext
        val pkg = get(app) ?: return done(false)
        session(app, pkg)?.let { c ->
            if (hasTitle(c) || c.playbackState != null) {
                Diag.log("Musica: play nella sessione di $pkg")
                runCatching { c.transportControls.play() }.onFailure { Diag.error("play di $pkg", it) }
                return done(true)
            }
        }
        val svc = runCatching {
            app.packageManager.queryIntentServices(Intent(MediaBrowserService.SERVICE_INTERFACE).setPackage(pkg), 0)
                .firstOrNull()?.serviceInfo
        }.getOrNull()
        if (svc == null) { sendPlayKey(app, pkg); return done(true) }
        browse(app, pkg, ComponentName(svc.packageName, svc.name), done)
    }

    /** Collegamento al MediaBrowserService di [pkg]: play sulla sua sessione, poi si stacca. */
    private fun browse(app: Context, pkg: String, cn: ComponentName, done: (Boolean) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        main.post {
            var finished = false
            var browser: MediaBrowser? = null
            fun finish(viaBrowser: Boolean) {
                if (finished) return
                finished = true
                if (!viaBrowser) sendPlayKey(app, pkg)
                // Staccati un po' dopo: alcune app fermano la sessione se il client sparisce subito.
                main.postDelayed({ runCatching { browser?.disconnect() } }, 5_000)
                done(true)
            }
            browser = MediaBrowser(app, cn, object : MediaBrowser.ConnectionCallback() {
                override fun onConnected() {
                    val b = browser ?: return
                    runCatching {
                        MediaController(app, b.sessionToken).transportControls.play()
                        Diag.log("Musica: play con il MediaBrowser di $pkg")
                    }.onFailure { Diag.error("play col MediaBrowser di $pkg", it) }
                    finish(true)
                }
                override fun onConnectionFailed() {
                    Diag.log("Musica: $pkg rifiuta il MediaBrowser, provo il tasto PLAY")
                    finish(false)
                }
                override fun onConnectionSuspended() = Unit
            }, null)
            runCatching { browser?.connect() }.onFailure { Diag.error("MediaBrowser di $pkg", it); finish(false) }
            // Un'app che non risponde: dopo 4 s il tasto PLAY.
            main.postDelayed({ if (!finished) { Diag.log("Musica: $pkg non risponde al MediaBrowser"); finish(false) } }, 4_000)
        }
    }

    /** Tasto PLAY (giu' e su) mandato al ricevitore dei tasti media dell'app [pkg], e a nessun altro. */
    private fun sendPlayKey(app: Context, pkg: String) {
        val t = SystemClock.uptimeMillis()
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            runCatching {
                app.sendBroadcast(Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(pkg)
                    .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(t, t, action, KeyEvent.KEYCODE_MEDIA_PLAY, 0)))
            }.onFailure { Diag.error("tasto PLAY per $pkg", it) }
        }
        Diag.log("Musica: tasto PLAY mandato a $pkg")
    }
}
