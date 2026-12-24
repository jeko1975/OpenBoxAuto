package dev.openboxauto.radio

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaDescription
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.metadata.icy.IcyInfo
import dev.openboxauto.Diag
import dev.openboxauto.OpenBoxApp
import dev.openboxauto.R
import dev.openboxauto.tr
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.concurrent.thread

/**
 * La radio via internet: suona una [Station], con Media3 (dentro l'app, non serve altro). Per il resto del telefono e per
 * Android Auto e' un'app di musica: ha la sua MediaSession ([token]) e il suo servizio ([RadioService]), quindi rispondono
 * i tasti del volante, la scheda Musica, l'autoradio Bluetooth e l'assistente.
 *
 * E' una diretta: in pausa si stacca (niente dati consumati) e ripartendo riprende da adesso. Se cade la rete finisce
 * quello che ha gia' ricevuto e intanto riprova, per [GIVE_UP_MS]. Si usa dal thread principale.
 */
@OptIn(UnstableApi::class)
object Radio {
    enum class State { OFF, CONNECTING, PLAYING, PAUSED, FAILED }

    /** Chi l'ha fermata: un tocco nell'app, un comando da fuori (volante, Android Auto), le casse staccate, un'altra app, l'auto scollegata. */
    enum class By { USER, SESSION, NOISY, OTHER_APP, CAR }

    private const val GIVE_UP_MS = 5 * 60_000L
    /** Se la radio non e' mai partita si rinuncia prima: quasi sempre e' lei che non trasmette. */
    private const val GIVE_UP_START_MS = 25_000L

    var state = State.OFF
        private set
    var station: Station? = null
        private set
    /** Brano in onda, "" se la radio non lo dice. */
    var song = ""
        private set
    @StringRes var problem: Int? = null
        private set

    /** Chi l'ha fermata l'ultima volta e quando; null mentre suona. */
    var pausedBy: By? = null
        private set
    var pausedAt = 0L
        private set

    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    private val main = Handler(Looper.getMainLooper())
    private val app: Context get() = OpenBoxApp.instance
    private var player: ExoPlayer? = null
    private var session: MediaSession? = null
    /** L'elenco da cui e' stata scelta: avanti e indietro girano li' dentro. */
    private var queue: List<Station> = emptyList()
    /** Da quando non arriva niente, e quante volte si e' gia' riprovato; 0 = va tutto bene. */
    private var silentSince = 0L
    private var tries = 0
    private var everPlayed = false
    private var refreshed = false
    /** L'elenco ha risposto mentre la radio no: internet c'e', e' lei che non va. */
    private var netWorks = false
    private val retry = Runnable { connect() }

    val on: Boolean get() = state == State.PLAYING || state == State.CONNECTING

    // ---- comandi ----

    fun play(s: Station, from: List<Station> = emptyList()) {
        queue = from.ifEmpty { queue.takeIf { q -> q.any { it.id == s.id } } ?: emptyList() }
        if (s.id != station?.id) song = ""
        station = s
        RadioPrefs.setLast(app, s)
        silentSince = SystemClock.elapsedRealtime()
        tries = 0
        everPlayed = false
        refreshed = false
        netWorks = false
        problem = null
        pausedBy = null
        main.removeCallbacks(retry)
        Diag.log("Radio: ${s.name} (${if (s.hls) "HLS" else s.quality})")
        set(State.CONNECTING)
        openSession().isActive = true
        RadioService.start(app)
        connect()
    }

    /** Riparte la radio di adesso o l'ultima ascoltata; false se non ce n'e' nessuna. */
    fun resume(): Boolean {
        if (on) return true
        play(station ?: RadioPrefs.last(app) ?: RadioPrefs.favorites(app).firstOrNull() ?: return false)
        return true
    }

    fun pause(by: By = By.USER) {
        if (!on) return
        pausedBy = by
        pausedAt = SystemClock.elapsedRealtime()
        main.removeCallbacks(retry)
        song = ""
        player?.stop()
        set(State.PAUSED)
    }

    fun toggle() { if (on) pause() else resume() }

    /** Avanti (1) e indietro (-1): fra i preferiti se la radio e' un preferito, se no nell'elenco da cui viene. */
    fun step(by: Int) {
        val fav = RadioPrefs.favorites(app)
        val list = if (fav.size > 1 && (queue.isEmpty() || fav.any { it.id == station?.id })) fav else queue.ifEmpty { fav }
        // Le mute si saltano: si riprovano toccandole.
        val now = station ?: RadioPrefs.last(app)
        RadioRules.neighbour(list.filter { it.id == now?.id || !RadioHealth.muted(it) }, now, by)?.let { play(it, list) }
    }

    /** Chiude tutto: niente piu' sessione ne' notifica. L'ultima radio resta nelle preferenze. */
    fun stop(why: String) {
        if (state == State.OFF) return
        Diag.log("Radio: spenta ($why)")
        if (on) { pausedBy = By.USER; pausedAt = SystemClock.elapsedRealtime() }
        main.removeCallbacks(retry)
        player?.release()
        player = null
        song = ""
        problem = null
        set(State.OFF)
        session?.isActive = false
    }

    /** Una parola cercata a voce («metti Radio Deejay»): prima fra i preferiti, poi nell'elenco. */
    fun playNamed(text: String) {
        if (text.isBlank()) { resume(); return }
        val wanted = RadioRules.plain(text)
        val fav = RadioPrefs.favorites(app)
        fav.firstOrNull { val n = RadioRules.plain(it.name); n.contains(wanted) || wanted.contains(n) }?.let { return play(it, fav) }
        RadioDirectory.search(app, RadioPrefs.countries(app), text) { found -> found?.firstOrNull()?.let { play(it, found) } }
    }

    // ---- riproduttore ----

    internal fun sources() = DefaultMediaSourceFactory(DefaultHttpDataSource.Factory()
        .setUserAgent(RadioDirectory.agent).setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(10_000).setReadTimeoutMs(10_000))

    internal fun item(s: Station): MediaItem =
        MediaItem.Builder().setUri(Uri.parse(s.url)).apply { if (s.hls) setMimeType(MimeTypes.APPLICATION_M3U8) }.build()

    private fun openPlayer(): ExoPlayer = player ?: ExoPlayer.Builder(app, WithBeat(app))
        .setMediaSourceFactory(sources())
        // Mezzo minuto da parte: passa sopra a una galleria corta, se la radio lo manda.
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(30_000, 60_000, 1_500, 3_000)
            .setPrioritizeTimeOverSizeThresholds(true).build())
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build().also { it.addListener(events); player = it }

    /** Il suono passa anche da [RadioBeat], per gli effetti. */
    private class WithBeat(context: Context) : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
            DefaultAudioSink.Builder(context).setEnableFloatOutput(enableFloatOutput).setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(TeeAudioProcessor(RadioBeat))).build()
    }

    private fun connect() {
        val s = station ?: return
        val p = openPlayer()
        p.setMediaItem(item(s))
        p.prepare()
        p.play()
    }

    private val events = object : Player.Listener {
        override fun onPlaybackStateChanged(s: Int) {
            if (!on) return
            when (s) {
                Player.STATE_BUFFERING -> { if (silentSince == 0L) silentSince = SystemClock.elapsedRealtime(); set(State.CONNECTING) }
                Player.STATE_READY -> { silentSince = 0L; tries = 0; everPlayed = true; station?.let(RadioHealth::works); set(State.PLAYING) }
                Player.STATE_ENDED -> again("flusso finito")
            }
        }

        override fun onPlayerError(e: PlaybackException) { if (on) again(e.errorCodeName + (e.cause?.message?.let { ", ${it.take(120)}" } ?: "")) }

        /** Un'altra app si e' presa l'audio per restarci, o si sono staccate le casse. Le pause brevi (navigatore) no. */
        override fun onPlayWhenReadyChanged(play: Boolean, reason: Int) {
            if (!play && (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS ||
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)) {
                val other = reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS
                Diag.log("Radio: in pausa (${if (other) "audio a un'altra app" else "casse staccate"})")
                pause(if (other) By.OTHER_APP else By.NOISY)
            }
        }

        override fun onMetadata(metadata: Metadata) {
            for (i in 0 until metadata.length()) (metadata[i] as? IcyInfo)?.let { info ->
                val t = RadioRules.song(info.title)
                if (t != song && on) { song = t; publish() }
            }
        }
    }

    private fun again(why: String) {
        val now = SystemClock.elapsedRealtime()
        if (silentSince == 0L) silentSince = now
        tries++
        Diag.log("Radio: $why, riprovo ($tries)")
        if (now - silentSince > if (everPlayed) GIVE_UP_MS else GIVE_UP_START_MS) return fail()
        set(State.CONNECTING)
        main.removeCallbacks(retry)
        val wait = RadioRules.retryMs(tries)
        // L'indirizzo salvato puo' essere vecchio: una volta sola si chiede quello di adesso.
        if (!everPlayed && !refreshed) { refreshed = true; refreshAddress(wait) } else main.postDelayed(retry, wait)
    }

    private fun refreshAddress(wait: Long) {
        val old = station ?: return
        thread(name = "radio-indirizzo") {
            val answer = runCatching { RadioDirectory.byId(old.id) }
            val now = answer.getOrNull()
            main.post {
                if (station?.id != old.id || !on) return@post
                netWorks = answer.isSuccess
                if (now != null && now.url != old.url) {
                    Diag.log("Radio: indirizzo nuovo per ${old.name}")
                    station = now
                    RadioPrefs.refresh(app, now)
                    RadioPrefs.setLast(app, now)
                }
                main.removeCallbacks(retry)
                main.postDelayed(retry, wait)
            }
        }
    }

    private fun fail() {
        val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
        problem = if (cm?.activeNetwork == null) R.string.radio_no_network else R.string.radio_not_answering
        // Mai partita, e internet c'era: ce lo si ricorda, nell'elenco si vede.
        if (!everPlayed && netWorks) station?.let(RadioHealth::failed)
        player?.stop()
        song = ""
        set(State.FAILED)
    }

    private fun set(s: State) {
        val was = state
        state = s
        if (was != s) { RadioService.stateChanged(); RadioResume.radioChanged() }
        publish()
    }

    // ---- sessione ----

    /** La sessione, per il servizio: c'e' da quando serve, resta finche' vive il processo. */
    fun token(): MediaSession.Token = openSession().sessionToken

    /** La sessione [t] e' la radio? Le altre di questa app (MediaRelay) solo copiano. */
    fun owns(t: MediaSession.Token): Boolean = session?.sessionToken == t

    private fun openSession(): MediaSession = session ?: MediaSession(app, "OpenBoxRadio").also { m ->
        session = m
        m.setCallback(object : MediaSession.Callback() {
            override fun onPlay() { resume() }
            override fun onPause() {
                Diag.log("Radio: pausa da ${runCatching { m.currentControllerInfo.packageName }.getOrNull()}")
                pause(By.SESSION)
            }
            override fun onStop() = stop("comando")
            override fun onSkipToNext() = step(1)
            override fun onSkipToPrevious() = step(-1)
            override fun onPlayFromSearch(query: String?, extras: Bundle?) = playNamed(query.orEmpty())
            override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
                val fav = RadioPrefs.favorites(app)
                fav.firstOrNull { it.id == mediaId }?.let { play(it, fav) }
            }
        }, main)
        publish()
    }

    /** La radio e' cambiata, o sono cambiati i preferiti: lo si dice a chi guarda. */
    internal fun changed() { main.post { RadioService.favoritesChanged(); publish() } }

    /** Solo per chi guarda (prova delle radio in corso): sessione e notifica non cambiano. */
    internal fun repaint() { if (!painting) { painting = true; main.postDelayed({ painting = false; listeners.forEach { it() } }, 300) } }
    @Volatile private var painting = false

    private fun publish() {
        session?.let { m ->
            m.setPlaybackState(PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                    PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                    PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or PlaybackState.ACTION_PLAY_FROM_SEARCH)
                .setState(when (state) {
                    State.OFF -> PlaybackState.STATE_NONE
                    State.CONNECTING -> PlaybackState.STATE_BUFFERING
                    State.PLAYING -> PlaybackState.STATE_PLAYING
                    State.PAUSED -> PlaybackState.STATE_PAUSED
                    State.FAILED -> PlaybackState.STATE_ERROR
                }, PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (state == State.PLAYING) 1f else 0f)
                .apply { problem?.let { setErrorMessage(tr(it)) } }
                .build())
            m.setMetadata(station?.takeIf { state != State.OFF }?.let(::metadata))
        }
        RadioService.refresh()
        listeners.forEach { it() }
    }

    private fun metadata(s: Station): MediaMetadata = MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_TITLE, song.ifEmpty { s.name })
        .putString(MediaMetadata.METADATA_KEY_ARTIST, if (song.isEmpty()) tr(R.string.radio_name) else s.name)
        .apply { logo(s)?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) } }
        .build()

    /** Il logo se c'e' gia'; se no lo chiede, e quando arriva ripubblica. */
    internal fun logo(s: Station): Bitmap? = RadioLogos.get(app, s) { if (station?.id == s.id) publish() }

    /** Il logo per una vista: null finche' non c'e', e [ready] quando arriva. */
    fun art(s: Station, ready: () -> Unit): Bitmap? = RadioLogos.get(app, s, ready)

    // ---- per chi sfoglia le app di musica ----

    const val ROOT = "radio"

    /** Solo i preferiti: Android Auto, con un'app che ha anche la sua schermata, apre quella e non un elenco. */
    internal fun children(): List<MediaBrowser.MediaItem> = RadioPrefs.favorites(app).map { s ->
        MediaBrowser.MediaItem(MediaDescription.Builder().setMediaId(s.id).setTitle(s.name).setSubtitle(s.place).build(),
            MediaBrowser.MediaItem.FLAG_PLAYABLE)
    }

    internal fun openPage(context: Context): Intent = Intent(context, dev.openboxauto.car.PhoneRadioActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
}
