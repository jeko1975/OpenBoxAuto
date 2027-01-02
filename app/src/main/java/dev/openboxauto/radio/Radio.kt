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
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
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
 * quello che ha gia' ricevuto e intanto riprova sotto ([RadioRetry]), per [GIVE_UP_MS]; se la rete non regge passa alla
 * versione leggera della stessa stazione ([RadioLight]), se si vuole e se c'e'. Con [RadioShift] la pausa tiene il segno e si
 * torna indietro: il suono sta nella memoria del lettore, fino a [ShiftRules.SPAN_MS], e sparisce cambiando stazione o
 * spegnendo. Si usa dal thread principale.
 */
@OptIn(UnstableApi::class)
object Radio {
    enum class State { OFF, CONNECTING, PLAYING, PAUSED, FAILED }

    /** Chi l'ha fermata: un tocco nell'app, un comando da fuori (volante, Android Auto), le casse staccate, un'altra app, l'auto scollegata. */
    enum class By { USER, SESSION, NOISY, OTHER_APP, CAR }

    private const val GIVE_UP_MS = 5 * 60_000L
    /** Se la radio non e' mai partita si rinuncia prima: quasi sempre e' lei che non trasmette. */
    private const val GIVE_UP_START_MS = 25_000L
    /** Se la versione leggera non parte in tanto, si torna alla solita. */
    private const val LIGHT_START_MS = 15_000L
    private const val NOTE_MS = 10_000L
    /** Uno spostamento in memoria dura molto meno. */
    private const val SOUGHT_MS = 1_500L
    private const val ACTION_BACK = "dev.openboxauto.radio.BACK30"
    private const val ACTION_LIVE = "dev.openboxauto.radio.LIVE"
    private const val ACTION_STAR = "dev.openboxauto.radio.STAR"
    /** Le HLS hanno gia' pronti gli ultimi pezzi: si parte da cosi' indietro e la scorta c'e' subito. */
    private const val HLS_BEHIND_MS = 45_000L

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

    /** Da dove arriva davvero il suono: la stazione, o la sua versione leggera. */
    private var source: Station? = null
    private var sourceSince = 0L
    /** La versione leggera in uso, se la rete non regge quella scelta. */
    val light: Station? get() = source?.takeIf { on && it.url != station?.url }
    /** Questo collegamento ha gia' suonato: da qui in poi se cade si riprende in coda. Letto anche da chi scarica. */
    @Volatile private var fed = false
    /** Collegamento numero: un titolo arrivato tardi non e' di quello dopo. */
    private var turn = 0
    private var judge = NetJudge()
    @Volatile private var stalls = 0
    private var noLight = false
    private var asking = false
    /** La partenza da indietro di una HLS non e' andata: si parte dal bordo, come fa Media3. */
    private var edge = false
    private val titles = TitleLine()
    /** Che cosa e' appena successo alla rete, da dire a schermo per un po'. */
    private var note: Int? = null
    private var noteUntil = 0L
    private val tick = Runnable { tick() }

    /** In pausa col segno: riprendendo continua da li'. */
    var held = false
        private set
    /** In pausa si sta ancora scaricando (il servizio resta in primo piano): fino a quando la memoria e' piena. */
    val filling: Boolean get() = held && !full
    private var full = false
    private var load: RadioLoad? = null
    private val shift = ShiftClock()
    /** Da dove si ascolta questo collegamento, e il punto piu' avanti sentito. */
    private var first = 0L
    private var peak = 0L
    private var soughtAt = 0L
    private val forgetLater = Runnable { forget("pausa lunga") }
    private val awake by lazy { app.getSystemService(android.os.PowerManager::class.java).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "OpenBoxAuto:radio").apply { setReferenceCounted(false) } }

    val on: Boolean get() = state == State.PLAYING || state == State.CONNECTING

    fun play(s: Station, from: List<Station> = emptyList()) {
        RadioGroups.playing = null
        queue = from.ifEmpty { queue.takeIf { q -> q.any { it.id == s.id } } ?: emptyList() }
        if (s.id != station?.id) song = ""
        station = s
        RadioPrefs.setLast(app, s)
        RadioHistory.played(app, s)
        silentSince = SystemClock.elapsedRealtime()
        tries = 0
        everPlayed = false
        refreshed = false
        netWorks = false
        problem = null
        source = s
        judge = NetJudge()
        stalls = 0
        noLight = RadioCast.on
        edge = false
        note = null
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
        if (held && goOn()) return true
        play(station ?: RadioPrefs.last(app) ?: RadioPrefs.favorites(app).firstOrNull() ?: return false)
        return true
    }

    fun pause(by: By = By.USER) {
        if (!on) return
        pausedBy = by
        pausedAt = SystemClock.elapsedRealtime()
        main.removeCallbacks(retry)
        RadioCast.pause()
        // Solo la pausa chiesta da chi ascolta tiene il segno: con le casse staccate o un'altra app non si scarica per niente.
        if ((by == By.USER || by == By.SESSION) && fed && (load?.span ?: 0) > 0 && RadioShift.enabled(app)) hold() else { song = ""; player?.stop() }
        set(State.PAUSED)
    }

    private fun hold() {
        val p = player ?: return
        shift.hold(SystemClock.elapsedRealtime(), at())
        held = true
        full = false
        p.pause()
        awake.acquire(ShiftRules.SPAN_MS + 30_000)
        main.postDelayed(forgetLater, ShiftRules.FORGET_MS)
        Diag.log("Radio: in pausa col segno, scorta ${reserve() / 1000} s")
    }

    /** Riprende da dove si era; false se il lettore non ha piu' niente. */
    private fun goOn(): Boolean {
        val p = player ?: return false
        letGo()
        if (p.playbackState != Player.STATE_READY && p.playbackState != Player.STATE_BUFFERING) return false
        pausedBy = null
        problem = null
        val ready = p.playbackState == Player.STATE_READY
        silentSince = if (ready) 0L else SystemClock.elapsedRealtime()
        val now = SystemClock.elapsedRealtime()
        if (shift.lag(now, at()) < ShiftRules.NEAR_MS) shift.live(now, at())
        Diag.log("Radio: riprende da ${ShiftRules.clock(lag())} fa, scorta ${reserve() / 1000} s, ${(load?.bytes ?: 0) / 1000} KB")
        set(if (ready) State.PLAYING else State.CONNECTING)
        RadioService.start(app)
        p.play()
        return true
    }

    private fun letGo() {
        held = false
        main.removeCallbacks(forgetLater)
        if (awake.isHeld) awake.release()
    }

    /** In pausa, butta quello che si teneva: riprendendo e' la diretta. */
    internal fun forget(why: String) {
        if (!held) return
        Diag.log("Radio: non tengo piu' il segno ($why)")
        letGo()
        song = ""
        player?.stop()
        RadioService.stateChanged()
        publish()
    }

    /** L'interruttore e' cambiato: vale dal prossimo collegamento, ma quello che si tiene si butta subito. */
    internal fun shiftChanged() { if (!RadioShift.enabled(app)) { forget("spento"); shift.live(SystemClock.elapsedRealtime(), at()) }; changed() }

    /** Si puo' tornare indietro in questo momento? */
    val canRewind: Boolean get() = !RadioCast.on && (load?.span ?: 0) > 0 && RadioShift.enabled(app) && (held || state == State.PLAYING)

    /** Indietro rispetto alla diretta, in ms; 0 = in diretta. */
    fun lag(): Long {
        if (!canRewind) return 0
        return minOf(shift.lag(SystemClock.elapsedRealtime(), at()), reserve()).let { if (it < ShiftRules.NEAR_MS) 0 else it }
    }

    /** Indietro di 30 secondi, o di quello che c'e'. Dalla pausa riparte. */
    fun rewind() {
        if (!canRewind) return
        val from = at()
        val to = ShiftRules.back(from, first, maxOf(peak, from), load?.span ?: 0)
        Diag.log("Radio: indietro ${if (to == null) "no, e' l'inizio" else "di ${(from - to) / 1000} s"}")
        if (to != null) { shift.hold(SystemClock.elapsedRealtime(), from); seek(to) }
        if (held) goOn() else publish()
    }

    /** Di nuovo in diretta: avanti fin dove e' arrivato il suono, o un collegamento nuovo se la memoria era piena. */
    fun goLive() {
        if (!canRewind) return
        val now = SystemClock.elapsedRealtime()
        val behind = shift.lag(now, at())
        val inside = !full && behind <= reserve() - 1_000
        Diag.log("Radio: in diretta, ero a ${ShiftRules.clock(behind)}${if (inside) "" else ", mi ricollego"}")
        if (!inside) { val s = source ?: return; letGo(); pausedBy = null; RadioService.start(app); return use(s, null) }
        val to = at() + behind
        seek(to)
        shift.live(now, to)
        if (held) goOn() else publish()
    }

    /** Punto del suono, contato dall'inizio del collegamento: nelle HLS la finestra scorre, questo no. */
    private fun at(): Long = (player?.currentPosition ?: 0) + slid()

    private fun slid(): Long = player?.currentTimeline?.takeIf { !it.isEmpty }?.getWindow(0, Timeline.Window())?.positionInFirstPeriodMs ?: 0

    private fun seek(to: Long) {
        soughtAt = SystemClock.elapsedRealtime()
        player?.seekTo(to - slid())
        showTitle()
    }

    fun toggle() { if (on) pause() else resume() }

    /** Avanti (1) e indietro (-1): fra i preferiti se la radio e' un preferito, se no nell'elenco da cui viene. */
    fun step(by: Int) {
        val fav = RadioPrefs.favorites(app)
        val group = RadioGroups.playing?.takeIf { g -> RadioGroups.stations(app, g).any { it.id == station?.id } }
        val list = if (group != null) RadioGroups.stations(app, group) else if (fav.size > 1 && (queue.isEmpty() || fav.any { it.id == station?.id })) fav else queue.ifEmpty { fav }
        // Le mute si saltano: si riprovano toccandole.
        val now = station ?: RadioPrefs.last(app)
        RadioRules.neighbour(list.filter { it.id == now?.id || !RadioHealth.muted(it) }, now, by)?.let { play(it, list); RadioGroups.playing = group }
    }

    /** Chiude tutto: niente piu' sessione ne' notifica. L'ultima radio resta nelle preferenze. */
    fun stop(why: String) {
        if (state == State.OFF) return
        Diag.log("Radio: spenta ($why)")
        if (on) { pausedBy = By.USER; pausedAt = SystemClock.elapsedRealtime() }
        main.removeCallbacks(retry)
        letGo()
        player?.release()
        player = null
        load = null
        song = ""
        problem = null
        RadioCast.drop()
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

    private val http = DefaultHttpDataSource.Factory().setUserAgent(RadioDirectory.agent).setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(10_000).setReadTimeoutMs(10_000).setTransferListener(RadioData.listener)

    /** Per la prova delle stazioni: il lettore com'e'. */
    internal fun sources() = DefaultMediaSourceFactory(http)

    internal fun item(s: Station): MediaItem =
        MediaItem.Builder().setUri(Uri.parse(s.url)).apply { if (s.hls) setMimeType(MimeTypes.APPLICATION_M3U8) }.build()

    private fun stream(s: Station): MediaSource {
        val policy = RadioRetry(s.hls) { fed }
        val n = ++turn
        if (s.hls) return HlsMediaSource.Factory(http).setLoadErrorHandlingPolicy(policy).createMediaSource(
            if (edge) item(s) else item(s).buildUpon().setLiveConfiguration(MediaItem.LiveConfiguration.Builder()
                .setTargetOffsetMs(HLS_BEHIND_MS).setMinPlaybackSpeed(1f).setMaxPlaybackSpeed(1f).build()).build())
        return ProgressiveMediaSource.Factory({ LiveSource(http.createDataSource()) { t -> main.post { if (n == turn) heard(t) } } }, LiveExtractors)
            .setLoadErrorHandlingPolicy(policy).createMediaSource(item(s))
    }

    /** Quanto tenere per la stazione di adesso; il lettore lo vuole sapere quando nasce. */
    /** Solo per le prove (DebugRadioActivity): una memoria piu' corta, per vedere subito cosa succede quando e' piena. */
    internal var testSpan = 0L
    private fun span(): Long = if (!RadioShift.enabled(app)) 0 else if (testSpan > 0) testSpan else
        ShiftRules.span(source?.bitrate ?: 0, source?.codec.orEmpty(), app.getSystemService(android.app.ActivityManager::class.java).isLowRamDevice)

    private fun openPlayer(): ExoPlayer {
        val span = span()
        if (load?.span != span) { player?.release(); player = null }
        return player ?: RadioLoad(span) { stalls }.let { load = it; newPlayer(it) }
    }

    private fun newPlayer(load: RadioLoad): ExoPlayer = ExoPlayer.Builder(app, WithBeat(app))
        .setLoadControl(load)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build().also { it.addListener(events); player = it }

    /** Il suono passa anche da [RadioBeat], per gli effetti. */
    private class WithBeat(context: Context) : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
            DefaultAudioSink.Builder(context).setEnableFloatOutput(enableFloatOutput).setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(TeeAudioProcessor(RadioBeat), EqProcessor({ RadioEq.sound(context) }) { RadioEq.gains(context) })).build()
    }

    private fun connect() {
        val s = source ?: return
        fed = false
        letGo()
        full = false
        soughtAt = 0
        sourceSince = SystemClock.elapsedRealtime()
        titles.clear()
        if (RadioCast.on) { turn++; player?.stop(); return RadioCast.load(s) }
        val p = openPlayer()
        p.setMediaSource(stream(s))
        p.prepare()
        p.play()
    }

    // ---- su una cassa o un televisore ----

    /** Si e' cambiato dove si ascolta: quello che suonava passa di la', o torna qui. */
    internal fun moved() {
        letGo()
        noLight = RadioCast.on
        source = station
        if (!on) { player?.stop(); return publish() }
        note = null
        silentSince = SystemClock.elapsedRealtime()
        tries = 0
        everPlayed = false
        song = ""
        main.removeCallbacks(retry)
        set(State.CONNECTING)
        connect()
    }

    /** Che cosa dice il dispositivo. Puo' comandarlo anche qualcun altro: in pausa e di nuovo in onda le seguiamo. */
    internal fun cast(n: CastWire.Now) {
        Diag.log("Radio: di la' dice $n")
        when (n) {
            CastWire.Now.PLAYING -> {
                silentSince = 0L; tries = 0; everPlayed = true; pausedBy = null; problem = null
                station?.let(RadioHealth::works)
                if (!on) RadioService.start(app)
                set(State.PLAYING)
            }
            CastWire.Now.WAITING -> if (on) { if (silentSince == 0L) silentSince = SystemClock.elapsedRealtime(); set(State.CONNECTING) }
            CastWire.Now.PAUSED -> if (on) { pausedBy = By.SESSION; pausedAt = SystemClock.elapsedRealtime(); main.removeCallbacks(retry); set(State.PAUSED) }
            CastWire.Now.ENDED, CastWire.Now.FAILED -> if (on) again("di la' non la suona")
        }
    }

    /** Il collegamento e' caduto: qui non si parte da soli, magari si e' in un'altra stanza. */
    internal fun castLost() {
        if (on) { pausedBy = By.SESSION; pausedAt = SystemClock.elapsedRealtime(); main.removeCallbacks(retry); set(State.PAUSED) } else publish()
    }

    internal fun volumeThere(v: android.media.VolumeProvider) { session?.setPlaybackToRemote(v) }
    internal fun volumeHere() { session?.setPlaybackToLocal(RadioCast.here) }

    private val events = object : Player.Listener {
        /** In pausa la memoria e' piena (o il flusso e' caduto): non si scarica piu' niente. */
        override fun onIsLoadingChanged(isLoading: Boolean) {
            if (!held || isLoading || full) return
            full = true
            if (awake.isHeld) awake.release()
            Diag.log("Radio: in pausa ho ${reserve() / 1000} s da parte, ${(load?.bytes ?: 0) / 1000} KB; non scarico piu'")
            RadioService.stateChanged()
        }

        override fun onPlaybackStateChanged(s: Int) {
            if (!on) return
            // Uno spostamento dentro la memoria: un attimo, non un vuoto.
            if (s == Player.STATE_BUFFERING && fed && SystemClock.elapsedRealtime() - soughtAt < SOUGHT_MS) return
            when (s) {
                Player.STATE_BUFFERING -> {
                    if (silentSince == 0L) silentSince = SystemClock.elapsedRealtime()
                    if (fed) stall()
                    set(State.CONNECTING)
                }
                Player.STATE_READY -> {
                    if (fed && silentSince > 0) Diag.log("Radio: riparte dopo ${(SystemClock.elapsedRealtime() - silentSince) / 1000} s, scorta ${reserve() / 1000} s")
                    val now = SystemClock.elapsedRealtime()
                    if (!fed) { first = at(); peak = first; shift.live(now, first) } else if (!shift.shifted) shift.live(now, at())
                    silentSince = 0L; tries = 0; everPlayed = true; fed = true
                    if (light == null) station?.let(RadioHealth::works)
                    set(State.PLAYING)
                }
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
    }

    /** Prove: lo stato nel registro. */
    fun debug() = Diag.log("Radio stato: $state held=$held full=$full a=${at() / 1000}s indietro=${lag() / 1000}s scorta=${reserve() / 1000}s memoria=${(load?.bytes ?: 0) / 1000}KB tiene=${(load?.span ?: 0) / 1000}s vuoti=$stalls leggera=${light?.bitrate} brano=$song · ${RadioData.label(app)}")

    /** Un titolo appena scaricato: si mostra quando ci arriva il suono. */
    private fun heard(raw: String) {
        titles.add(player?.bufferedPosition ?: return, RadioRules.song(raw))
        showTitle()
    }

    private fun showTitle() {
        val t = titles.at(player?.currentPosition ?: return) ?: return
        if (t != song && on) { song = t; station?.let { RadioHistory.song(app, it, t) }; publish() }
    }

    /** Suono gia' ricevuto e non ancora uscito, in ms. */
    private fun reserve() = player?.let { it.bufferedPosition - it.currentPosition } ?: 0

    // ---- rete debole ----

    private fun stall() {
        val now = SystemClock.elapsedRealtime()
        val down = judge.stall(now)
        stalls = judge.recent(now)
        Diag.log("Radio: scorta finita ($stalls)")
        if (down) goLight()
    }

    /** Una connessione caduta mentre suona (dal thread che scarica). */
    internal fun dropped(e: Exception, n: Int) {
        if (n == 1 || n % 5 == 0) Diag.log("Radio: connessione caduta (${e.message?.take(80)}), riprovo sotto ($n)")
    }

    /** Ogni secondo, solo finche' suona. */
    private fun tick() {
        main.removeCallbacks(tick)
        if (!on) return
        main.postDelayed(tick, 1000)
        val now = SystemClock.elapsedRealtime()
        stalls = judge.recent(now)
        showTitle()
        val p = player
        if (state == State.PLAYING && p != null) {
            val was = shift.shifted
            peak = maxOf(peak, at())
            shift.tick(now, at(), p.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE)
            if (shift.shifted && now - soughtAt > SOUGHT_MS && lag() == 0L) shift.live(now, at())
            if (full && reserve() < (load?.span ?: 0) - 30_000) full = false // si e' ricominciato a scaricare
            if (was != shift.shifted) publish()
            if (p.playbackState == Player.STATE_BUFFERING && now - soughtAt > SOUGHT_MS) { silentSince = now; set(State.CONNECTING) }
        }
        if (note != null && now > noteUntil) { note = null; publish() }
        if (everPlayed && silentSince > 0 && now - silentSince > GIVE_UP_MS) return fail()
        if (light != null) {
            if (!fed && now - sourceSince > LIGHT_START_MS) { Diag.log("Radio: la versione leggera non parte"); noLight = true; use(station ?: return, null) }
            else if (state == State.PLAYING && !shift.shifted && judge.steady(now)) goBest()
        } else if (state == State.PLAYING) judge.fine(now)
        else if (everPlayed && !noLight && !asking && silentSince > 0 && judge.long(now - silentSince, true) && RadioCheck.online()) goLight()
    }

    private fun goLight() {
        val s = station ?: return
        if (noLight || asking || light != null || !RadioLight.enabled(app)) return
        asking = true
        RadioLight.find(app, s) { found ->
            asking = false
            if (station?.id != s.id || !on) return@find
            if (found == null) { noLight = true; Diag.log("Radio: nessuna versione leggera di ${s.name}"); return@find }
            Diag.log("Radio: rete debole, da ${s.bitrate} a ${found.bitrate} kbit/s (${found.name})")
            judge.light(SystemClock.elapsedRealtime())
            use(found, R.string.radio_net_weak)
        }
    }

    private fun goBest() {
        val s = station ?: return
        if (asking) return
        asking = true
        RadioLight.probe(s) { ok ->
            asking = false
            if (station?.id != s.id || light == null) return@probe
            val now = SystemClock.elapsedRealtime()
            if (!ok) { judge.notYet(now); return@probe }
            Diag.log("Radio: la rete regge, torno a ${s.bitrate} kbit/s")
            judge.best(now)
            use(s, R.string.radio_net_good)
        }
    }

    /** Cambia versione della stazione che suona, e lo dice. */
    private fun use(s: Station, say: Int?) {
        source = s
        note = say
        noteUntil = SystemClock.elapsedRealtime() + NOTE_MS
        if (silentSince == 0L) silentSince = SystemClock.elapsedRealtime()
        tries = 0
        main.removeCallbacks(retry)
        set(State.CONNECTING)
        connect()
    }

    /** Il brano, e se la rete e' debole con che versione si ascolta. */
    fun text(context: Context): String {
        val kbit = source?.bitrate ?: 0
        note?.let { return context.getString(it, kbit) }
        val behind = lag()
        return listOfNotNull(
            RadioCast.device?.name,
            if (behind > 0) "\u2212" + ShiftRules.clock(behind) else null, // −1:20
            if (light != null) context.getString(R.string.radio_kbit, kbit) else null,
            song.ifEmpty { if (behind > 0) null else context.getString(R.string.radio_on_air) },
        ).joinToString(" · ")
    }

    private fun again(why: String) {
        val now = SystemClock.elapsedRealtime()
        if (silentSince == 0L) silentSince = now
        tries++
        if (!fed && source?.hls == true) edge = true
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
                    if (source?.url == old.url) source = now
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
        problem = if (RadioCast.on) R.string.radio_cast_refused else if (cm?.activeNetwork == null) R.string.radio_no_network else R.string.radio_not_answering
        // Mai partita, e internet c'era: ce lo si ricorda, nell'elenco si vede.
        if (!everPlayed && netWorks && !RadioCast.on) station?.let(RadioHealth::failed)
        player?.stop()
        RadioCast.pause()
        song = ""
        set(State.FAILED)
    }

    private fun set(s: State) {
        val was = state
        state = s
        main.removeCallbacks(tick)
        if (on) main.postDelayed(tick, 1000)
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
            override fun onRewind() = rewind()
            override fun onCustomAction(action: String, extras: Bundle?) { if (action == ACTION_BACK) rewind() else if (action == ACTION_LIVE) goLive()
                else if (action == ACTION_STAR) station?.let { RadioPrefs.toggleFavorite(app, it) } }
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
                    PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or PlaybackState.ACTION_PLAY_FROM_SEARCH or
                    if (canRewind) PlaybackState.ACTION_REWIND else 0)
                .apply {
                    station?.let { s ->
                        val on = RadioPrefs.isFavorite(app, s)
                        addCustomAction(ACTION_STAR, tr(R.string.radio_star), if (on) R.drawable.ic_star else R.drawable.ic_star_border)
                    }
                    if (canRewind) addCustomAction(ACTION_BACK, tr(R.string.radio_back30), R.drawable.ic_radio_back30)
                    if (lag() > 0) addCustomAction(ACTION_LIVE, tr(R.string.radio_live), R.drawable.ic_radio_live)
                }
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
