package dev.openboxauto

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaDescription
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.media.MediaBrowserService
import android.view.KeyEvent

/**
 * Tasti del volante per le app che non sono "media" di Android Auto (YouTube, un browser,
 * una radio qualsiasi aperta in un riquadro).
 *
 * Android Auto manda i tasti media dell'auto (e i comandi della sua schermata Musica) solo
 * all'app media scelta in Android Auto, cioe' a un'app con MediaBrowserService. Qui
 * OpenBoxAuto ne espone una sua ([MediaRelayService], «OpenBoxAuto» fra le sorgenti audio):
 * la sua MediaSession copia titolo, copertina e stato della sessione che suona davvero sul
 * telefono (letta con l'accesso alle notifiche, come la scheda Musica) e le inoltra play,
 * pausa, avanti e indietro. Non suona niente e non chiede il focus audio.
 *
 * Le sessioni delle app che sono gia' media per Android Auto (Spotify, YouTube Music...) si
 * ignorano: quelle Android Auto le comanda da se'.
 *
 * Spenta di base: il servizio e' disattivato nel manifest e l'interruttore lo accende
 * ([setEnabled]); spento, Android Auto non vede la sorgente.
 */
object MediaRelay {

    private const val KEY = "media_relay"
    private const val CLAIM_DELAY_MS = 200L
    private const val PULSE_MS = 500L
    private const val CLAIM_WINDOW_MS = 30_000L
    private const val MAX_CLAIMS = 5
    private const val AUTO_META = "com.google.android.gms.car.application"

    fun enabled(context: Context): Boolean = LauncherPrefs.prefs(context).getBoolean(KEY, false)

    fun setEnabled(context: Context, on: Boolean) {
        LauncherPrefs.prefs(context).edit().putBoolean(KEY, on).apply()
        // DONT_KILL_APP: il processo e' anche quello della sessione dell'auto.
        context.packageManager.setComponentEnabledSetting(
            ComponentName(context, MediaRelayService::class.java),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
        Diag.log("Tasti del volante per le altre app: ${if (on) "accesi" else "spenti"}")
        settingChanged(context)
    }

    /**
     * Cambiato un interruttore (questo o [WheelKeys]): la sessione si apre se ne resta acceso
     * almeno uno, si chiude se sono spenti tutti e due.
     */
    fun settingChanged(context: Context) = onMain {
        // Per i riquadri serve l'auto collegata; la sorgente per le altre app si apre comunque.
        if (enabled(context) || WheelKeys.active(context)) {
            acquire(context, "impostazione")
            relay?.refresh()
        } else {
            holders.clear()
            stopNow()
        }
    }

    private fun needed(context: Context) = enabled(context) || WheelKeys.enabled(context)

    // ---- ciclo di vita: la sessione vive finche' qualcuno la tiene (auto collegata o servizio legato) ----

    private val main = Handler(Looper.getMainLooper())
    private val holders = mutableSetOf<String>()
    private var relay: Relay? = null

    /** La sessione per il servizio media (null se la funzione e' spenta). */
    fun token(): MediaSession.Token? = relay?.session?.sessionToken

    fun acquire(context: Context, who: String) = onMain {
        if (!needed(context)) return@onMain
        holders += who
        if (relay == null) relay = runCatching { Relay(context.applicationContext) }
            .onFailure { Diag.error("tasti del volante", it) }.getOrNull()
    }

    fun release(who: String) = onMain {
        holders -= who
        if (holders.isEmpty()) stopNow()
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    private fun stopNow() {
        relay?.close()
        relay = null
    }

    /** Comandi della nostra sessione, come li usa Android Auto (prove di debug). */
    fun controller(): MediaController? = relay?.session?.controller

    /**
     * OpenBoxAuto e' (di nuovo) sullo schermo dell'auto: i tasti possono andare ai riquadri
     * ([WheelKeys]). Se intanto si e' aperta un'app musicale, Android Auto li manda a quella.
     */
    fun onScreen() = onMain { relay?.reclaim() }

    /** Elementi della schermata Musica di Android Auto: le app che suonano, toccabili. */
    fun children(): List<MediaBrowser.MediaItem> = relay?.items().orEmpty()

    /** Il servizio media legato da Android Auto, per avvisarlo che l'elenco e' cambiato. */
    internal var service: MediaRelayService? = null

    // ---- la sessione che fa da ponte ----

    private class Relay(private val ctx: Context) {

        val session = MediaSession(ctx, "OpenBoxAuto")
        private val msm = ctx.getSystemService(MediaSessionManager::class.java)
        private val carApps = HashMap<String, Boolean>()
        private var sessions: List<MediaController> = emptyList()
        private var target: MediaController? = null

        private val listener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
            first = list?.firstOrNull()?.sessionToken == session.sessionToken
            update(list.orEmpty())
        }

        private val targetCallback = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) {
                // Un'altra app che parte va seguita subito: si ripensa il bersaglio.
                if (state?.state == PlaybackState.STATE_PLAYING || target?.playbackState?.state != PlaybackState.STATE_PLAYING) {
                    update(sessions)
                }
                mirror()
            }
            override fun onMetadataChanged(metadata: MediaMetadata?) = mirror()
            override fun onSessionDestroyed() = update(currentSessions())
        }

        // I cambi di stato delle sessioni non bersaglio (una che inizia a suonare) arrivano qui.
        private val othersCallback = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) {
                if (state?.state == PlaybackState.STATE_PLAYING) update(sessions)
            }
        }
        private val watched = mutableListOf<MediaController>()

        init {
            session.setCallback(object : MediaSession.Callback() {
                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    @Suppress("DEPRECATION")
                    val key = mediaButtonIntent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
                        ?: return false
                    if (key.action == KeyEvent.ACTION_DOWN) {
                        Diag.log("Volante: tasto ${KeyEvent.keyCodeToString(key.keyCode)}" +
                            (if (key.repeatCount > 0) " (ripetizione ${key.repeatCount})" else "") +
                            " → ${target?.packageName ?: "nessuna app"}")
                    }
                    // Avanti/indietro per riquadri e schede (WheelKeys), se accesi e l'auto c'e'.
                    if (WheelKeys.onKey(ctx, key) { next -> send(if (next) "avanti" else "indietro") { skip(it, next) } }) return true
                    val t = target ?: return false
                    return t.dispatchMediaButtonEvent(key)
                }
                override fun onPlay() = send("play") { it.transportControls.play() }
                override fun onPause() = send("pausa") { it.transportControls.pause() }
                override fun onStop() = send("stop") { it.transportControls.stop() }
                // Dai pulsanti sullo schermo di Android Auto o a voce: sempre alla musica. Quelli
                // del volante arrivano come tasti (onMediaButtonEvent).
                override fun onSkipToNext() = send("avanti") { skip(it, true) }
                override fun onSkipToPrevious() = send("indietro") { skip(it, false) }
                override fun onSeekTo(pos: Long) = send("posizione") { it.transportControls.seekTo(pos) }
                override fun onFastForward() = send("avanti veloce") { it.transportControls.fastForward() }
                override fun onRewind() = send("indietro veloce") { it.transportControls.rewind() }
                override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
                    // Dalla schermata Musica di Android Auto: l'app toccata diventa il bersaglio.
                    val c = sessions.firstOrNull { it.packageName == mediaId } ?: return
                    setTarget(c)
                    send("play di $mediaId") { it.transportControls.play() }
                }
            })
            session.setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_NONE, 0, 1f).build())
            session.isActive = true
            val listenerComponent = MediaListener.component(ctx)
            if (MediaListener.isEnabled(ctx)) {
                runCatching { msm.addOnActiveSessionsChangedListener(listener, listenerComponent, main) }
                    .onFailure { Diag.error("tasti del volante: sessioni", it) }
                update(currentSessions())
            } else {
                Diag.log("Tasti del volante: manca l'accesso alle notifiche")
            }
            Diag.log("Tasti del volante: sessione pronta")
        }

        fun close() {
            main.removeCallbacks(claim)
            main.removeCallbacks(endPulse)
            runCatching { msm.removeOnActiveSessionsChangedListener(listener) }
            target?.unregisterCallback(targetCallback)
            watched.forEach { it.unregisterCallback(othersCallback) }
            watched.clear()
            session.isActive = false
            session.release()
            Diag.log("Tasti del volante: sessione chiusa")
        }

        fun refresh() = update(currentSessions())

        /** Come [refresh], e se c'e' un'app di musica ci si rimette davanti in ogni caso. */
        fun reclaim() {
            first = false
            refresh()
        }

        private fun currentSessions(): List<MediaController> =
            runCatching { msm.getActiveSessions(MediaListener.component(ctx)) }.getOrNull().orEmpty()

        /** Un'app che Android Auto comanda gia' da se' (ha un MediaBrowserService e il descrittore). */
        private fun isCarMediaApp(pkg: String): Boolean = carApps.getOrPut(pkg) {
            val pm = ctx.packageManager
            val meta = runCatching { pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA).metaData }.getOrNull()
            meta?.containsKey(AUTO_META) == true &&
                pm.queryIntentServices(Intent(MediaBrowserService.SERVICE_INTERFACE).setPackage(pkg), 0).isNotEmpty()
        }

        private fun update(all: List<MediaController>) {
            // Coi tasti per i riquadri (WheelKeys) si copiano anche le app media di Android Auto
            // (Spotify...): solo la sorgente che Android Auto crede in riproduzione riceve i tasti.
            val wheel = WheelKeys.active(ctx)
            val others = enabled(ctx)
            // La radio e' di questa app ma suona davvero, e Android Auto la comanda gia': come Spotify.
            val mine = all.filter {
                if (dev.openboxauto.radio.Radio.owns(it.sessionToken)) wheel
                else RelayRules.follows(it.packageName, ctx.packageName, wheel, others, ::isCarMediaApp)
            }
            if (mine.map { it.sessionToken } != sessions.map { it.sessionToken }) {
                watched.forEach { it.unregisterCallback(othersCallback) }
                watched.clear()
                mine.forEach { it.registerCallback(othersCallback, main); watched += it }
                sessions = mine
                service?.notifyChildrenChanged(MediaRelayService.ROOT)
            }
            val t = target
            setTarget(RelayRules.target(mine, playing = { it.playbackState?.state == PlaybackState.STATE_PLAYING },
                current = { t != null && it.sessionToken == t.sessionToken }))
            if (wheel && !first && target != null) claimLater()
        }

        // ---- primi fra le app in riproduzione (WheelKeys) ----

        /**
         * Fra piu' app in riproduzione Android Auto prende la prima dell'elenco delle sessioni
         * attive (GH.MediaNowPlayingApp). Android mette in cima l'ultima passata da ferma a in
         * riproduzione, ma rimanda l'elenco solo quando una sessione si attiva o si disattiva:
         * per farsi vedere primi servono tutte e due le cose. Da li' in poi si resta primi, anche
         * se l'altra app si ferma e riparte, fino al prossimo elenco ([first] dice com'era l'ultimo).
         */
        private var first = false
        private val claims = ClaimLimit(MAX_CLAIMS, CLAIM_WINDOW_MS)
        private val claim = Runnable { claimNow() }

        /**
         * Con la musica ferma ci si dichiara in riproduzione per un attimo: Android Auto resta
         * sull'ultima app che ha visto suonare. Senza, salendo in auto col brano in pausa il
         * primo tasto andava a Spotify, che cambiava brano e ripartiva.
         */
        private var pulseUntil = 0L
        private val endPulse = Runnable { mirror() }

        private fun claimLater(delay: Long = CLAIM_DELAY_MS) {
            main.removeCallbacks(claim)
            main.postDelayed(claim, delay)
        }

        private fun claimNow() {
            val t = target ?: return
            if (first || !WheelKeys.active(ctx)) return
            val now = SystemClock.elapsedRealtime()
            if (!claims.allow(now)) {
                // Un'app che torna in cima di continuo: non la si rincorre, si riprova piu' tardi.
                Diag.log("Volante: ${t.packageName} resta davanti, riprovo fra un po'")
                return claimLater(CLAIM_WINDOW_MS)
            }
            Diag.log("Volante: sorgente «OpenBoxAuto» davanti a ${t.packageName}")
            session.isActive = false
            session.setPlaybackState(PlaybackState.Builder()
                .setState(PlaybackState.STATE_PAUSED, t.playbackState?.position ?: 0, 0f).build())
            if (t.playbackState?.state != PlaybackState.STATE_PLAYING) {
                pulseUntil = now + PULSE_MS
                main.removeCallbacks(endPulse)
                main.postDelayed(endPulse, PULSE_MS + 20)
            }
            mirror()
            session.isActive = true
        }

        private fun setTarget(c: MediaController?) {
            if (c?.sessionToken == target?.sessionToken) {
                mirror()
                return
            }
            target?.unregisterCallback(targetCallback)
            target = c
            c?.registerCallback(targetCallback, main)
            Diag.log("Tasti del volante: comandano ${c?.packageName ?: "nessuna app"}")
            mirror()
        }

        /** Copia stato e brano del bersaglio nella nostra sessione. */
        private fun mirror() {
            val t = target
            val s = t?.playbackState
            val base = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                PlaybackState.ACTION_PLAY_FROM_MEDIA_ID
            // Con lo spostamento dichiarato Android Auto mostra i pulsanti «10 secondi» al posto del
            // brano precedente e successivo: lo si copia solo da chi non sa cambiare brano.
            val extra = RelayRules.seekActions(s?.actions ?: 0L)
            val state = when {
                t == null -> PlaybackState.STATE_NONE
                SystemClock.elapsedRealtime() < pulseUntil -> PlaybackState.STATE_PLAYING
                s == null -> PlaybackState.STATE_PAUSED
                else -> s.state
            }
            session.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(if (t == null) PlaybackState.ACTION_PLAY_FROM_MEDIA_ID else base or extra)
                    .setState(state, s?.position ?: PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                        s?.playbackSpeed ?: 1f, s?.lastPositionUpdateTime ?: SystemClock.elapsedRealtime())
                    .build()
            )
            session.setMetadata(if (t == null) idleMetadata() else copy(t))
        }

        private fun idleMetadata(): MediaMetadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, tr(R.string.media_relay_idle))
            .build()

        private fun copy(t: MediaController): MediaMetadata {
            val m = t.metadata
            val app = appLabel(t.packageName)
            val b = MediaMetadata.Builder()
            val title = m?.getText(MediaMetadata.METADATA_KEY_TITLE) ?: m?.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            val artist = m?.getText(MediaMetadata.METADATA_KEY_ARTIST) ?: m?.getText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            b.putText(MediaMetadata.METADATA_KEY_TITLE, title ?: app)
            // Sotto il titolo l'artista e l'app che suona: in Android Auto la sorgente e' «OpenBoxAuto».
            b.putText(MediaMetadata.METADATA_KEY_ARTIST, if (artist.isNullOrBlank()) app else "$artist · $app")
            m?.getText(MediaMetadata.METADATA_KEY_ALBUM)?.let { b.putText(MediaMetadata.METADATA_KEY_ALBUM, it) }
            m?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 }
                ?.let { b.putLong(MediaMetadata.METADATA_KEY_DURATION, it) }
            val art = m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: m?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            art?.let { b.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
            return b.build()
        }

        private fun appLabel(pkg: String): String = runCatching {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)

        private fun send(what: String, action: (MediaController) -> Unit) {
            val t = target ?: return Diag.log("Tasti del volante: $what senza app che suoni")
            Diag.log("Volante/Android Auto: $what → ${t.packageName}")
            action(t)
        }

        /** Avanti/indietro: col comando se l'app lo dichiara, se no col tasto media. */
        private fun skip(t: MediaController, next: Boolean) {
            if (RelayRules.skipsByCommand(t.playbackState?.actions ?: 0L, next)) {
                if (next) t.transportControls.skipToNext() else t.transportControls.skipToPrevious()
            } else {
                val code = if (next) KeyEvent.KEYCODE_MEDIA_NEXT else KeyEvent.KEYCODE_MEDIA_PREVIOUS
                t.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                t.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            }
        }

        fun items(): List<MediaBrowser.MediaItem> {
            if (sessions.isEmpty()) {
                val hint = if (MediaListener.isEnabled(ctx)) R.string.media_relay_idle else R.string.media_relay_no_access
                return listOf(MediaBrowser.MediaItem(
                    MediaDescription.Builder().setMediaId("_").setTitle(tr(hint)).build(), 0))
            }
            return sessions.map { c ->
                val m = c.metadata
                MediaBrowser.MediaItem(
                    MediaDescription.Builder()
                        .setMediaId(c.packageName)
                        .setTitle(appLabel(c.packageName))
                        .setSubtitle(m?.getText(MediaMetadata.METADATA_KEY_TITLE))
                        .setIconBitmap(m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART))
                        .build(),
                    MediaBrowser.MediaItem.FLAG_PLAYABLE,
                )
            }
        }
    }
}

/** Le regole di [MediaRelay] senza Android: chi si segue, chi comandano i tasti (test: WheelKeysTest). */
internal object RelayRules {

    /**
     * Si copia la sessione di [pkg]? Mai la nostra; coi tasti per i riquadri ([wheel]) tutte, se no
     * solo ([others]) le app che Android Auto non comanda gia' da se' ([carMedia]).
     */
    fun follows(pkg: String, own: String, wheel: Boolean, others: Boolean, carMedia: (String) -> Boolean): Boolean =
        pkg != own && (wheel || (others && !carMedia(pkg)))

    /** Chi comandano i tasti: la prima che suona, se no quella di prima, se no la prima dell'elenco. */
    fun <T> target(sessions: List<T>, playing: (T) -> Boolean, current: (T) -> Boolean): T? =
        sessions.firstOrNull(playing) ?: sessions.firstOrNull(current) ?: sessions.firstOrNull()

    /** Spostamenti nel brano da dichiarare: solo se l'app non sa passare al brano dopo. */
    fun seekActions(actions: Long): Long = if (actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L) 0L else actions and
        (PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND)

    /** L'app dichiara il comando avanti/indietro; se no le si manda il tasto media. */
    fun skipsByCommand(actions: Long, next: Boolean): Boolean =
        actions and (if (next) PlaybackState.ACTION_SKIP_TO_NEXT else PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0L
}

/** Al massimo [max] volte ogni [windowMs]: per non rincorrere all'infinito un'app che torna in cima. */
internal class ClaimLimit(private val max: Int, private val windowMs: Long) {
    private val times = ArrayDeque<Long>()

    fun allow(now: Long): Boolean {
        while (times.isNotEmpty() && now - times.first() > windowMs) times.removeFirst()
        if (times.size >= max) return false
        times.addLast(now)
        return true
    }
}

/**
 * Sorgente audio «OpenBoxAuto» per Android Auto: espone la sessione di [MediaRelay].
 * Solo Android Auto (e noi stessi) la possono sfogliare: mostra cosa suona sul telefono.
 */
class MediaRelayService : MediaBrowserService() {

    override fun onCreate() {
        super.onCreate()
        MediaRelay.service = this
        MediaRelay.acquire(this, "servizio")
        MediaRelay.token()?.let { sessionToken = it } ?: Diag.log("Tasti del volante: servizio senza sessione")
    }

    override fun onDestroy() {
        MediaRelay.service = null
        MediaRelay.release("servizio")
        super.onDestroy()
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot? {
        val ok = clientPackageName in TRUSTED || clientUid == android.os.Process.myUid() ||
            clientUid == android.os.Process.SYSTEM_UID
        Diag.log("Tasti del volante: $clientPackageName chiede la sorgente${if (ok) "" else " (rifiutato)"}")
        return if (ok) BrowserRoot(ROOT, null) else null
    }

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowser.MediaItem>>) {
        result.sendResult(if (parentId == ROOT) MediaRelay.children().toMutableList() else mutableListOf())
    }

    companion object {
        const val ROOT = "root"
        private val TRUSTED = setOf(
            "com.google.android.projection.gearhead", // Android Auto
            "com.google.android.carassistant",
            "com.google.android.googlequicksearchbox", // Assistente ("metti in pausa")
        )
    }
}
