package dev.openboxauto.car

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dev.openboxauto.Diag
import dev.openboxauto.R
import dev.openboxauto.tr
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Effetti sonori dei pulsanti finti dello stile K.I.T.T. del cruscotto OBD
 * ([ObdClusterView]): generati qui, senza file audio. Ogni suono e' un AudioTrack statico,
 * creato al primo uso. La voce e' la sintesi vocale del telefono, nella lingua dell'app.
 *
 * Tutto esce come la voce di un navigatore ([GUIDE]: uso "guida" e focus audio breve che
 * abbassa la musica). Android Auto porta in auto solo la musica e la guida, e apre i loro
 * canali solo per chi chiede il focus: come suono di sistema usciva dal telefono, come musica
 * senza focus si perdeva quando nessuna app suonava. Il focus si chiede al primo suono e si
 * lascia poco dopo l'ultimo; dopo la richiesta si aspetta un attimo che il canale si apra.
 */
class KittSfx(private val context: Context) {

    enum class Fx {
        BLIP, CHIRP, SCAN, TURBO, VOICE, EJECT,
        /** Avvisi OBD alla guida ([ObdAlerts]): grave e normale. */
        ALARM, NOTICE,
    }

    /**
     * Suoni che l'utente puo' sostituire con un file suo (impostazioni OBD): il file si copia
     * nella memoria privata dell'app ([soundFile]) e resta solo su quel telefono.
     */
    enum class Slot(val key: String, @androidx.annotation.StringRes val label: Int) {
        SCANNER("scanner", R.string.kitt_sound_scanner),
        TURBO("turbo", R.string.kitt_sound_turbo),
        EJECT("eject", R.string.kitt_sound_eject),
        MODE("mode", R.string.kitt_sound_mode),
        BUTTON("button", R.string.kitt_sound_button),
    }

    /** C'e' un file scelto per [slot] (allora non si annuncia con la voce, per non coprirlo). */
    fun custom(slot: Slot): Boolean = soundFile(context, slot).exists()

    private val players = ArrayList<MediaPlayer>()

    /** Suona il file scelto per [slot], se c'e'; false se non c'e' o non si legge. */
    private fun playFile(slot: Slot): Boolean {
        val file = soundFile(context, slot)
        if (!file.exists()) return false
        return runCatching {
            val mp = MediaPlayer()
            mp.setAudioAttributes(GUIDE)
            mp.setDataSource(file.path)
            mp.prepare()
            mp.setOnCompletionListener { players.remove(it); runCatching { it.release() } }
            players.add(mp)
            withFocus(mp.duration.toLong().coerceIn(100, 30_000)) { runCatching { mp.start() } }
            true
        }.onFailure { Diag.error("suono scelto ${slot.key}", it) }.getOrDefault(false)
    }

    private val tracks = HashMap<Fx, AudioTrack>()
    private val playsOf = HashMap<AudioTrack, Int>()

    /** Ampiezza della voce ogni [ENV_MS] ms (0..1), per far ballare le barre mentre parla. */
    val voiceEnvelope: FloatArray by lazy { envelope(pcm(Fx.VOICE)) }

    /** Durata in ms del suono. */
    fun duration(fx: Fx): Long = pcm(fx).size * 1000L / RATE

    // ---- focus audio ----

    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(GUIDE)
        .setOnAudioFocusChangeListener { }
        .build()
    private var held = false
    private var focusUntil = 0L
    private val letGo = Runnable {
        if (held) runCatching { audio?.abandonAudioFocusRequest(focus) }
        held = false
    }

    /**
     * Tiene il focus per [ms] ms da adesso (sul thread principale) e fa partire [start]: subito se
     * il focus c'era gia', dopo [OPEN_MS] ms se l'ha appena chiesto, il tempo che Android Auto
     * apra il canale dell'auto.
     */
    private fun withFocus(ms: Long, start: () -> Unit) {
        main.post {
            val now = SystemClock.uptimeMillis()
            focusUntil = max(focusUntil, now + ms + 500)
            main.removeCallbacks(letGo)
            main.postAtTime(letGo, focusUntil)
            if (held) start() else {
                held = runCatching { audio?.requestAudioFocus(focus) }.getOrNull() == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                main.postDelayed({ start() }, OPEN_MS)
            }
        }
    }

    fun play(fx: Fx, pitch: Int = 0) {
        val slot = when (fx) {
            Fx.BLIP -> Slot.BUTTON
            Fx.CHIRP -> Slot.MODE
            Fx.SCAN -> Slot.SCANNER
            Fx.TURBO -> Slot.TURBO
            Fx.EJECT -> Slot.EJECT
            Fx.VOICE, Fx.ALARM, Fx.NOTICE -> null
        }
        if (slot != null && playFile(slot)) return
        runCatching {
            val data = if (fx == Fx.BLIP) blip(pitch) else pcm(fx)
            val t = if (fx == Fx.BLIP) build(data) else tracks.getOrPut(fx) { build(data) }
            withFocus(data.size * 1000L / RATE) {
                runCatching {
                    if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.pause()
                    t.reloadStaticData()
                    t.play()
                }
                // Finito il suono si ferma davvero: un lettore lasciato "in riproduzione" farebbe credere a
                // CarVoice che qualcuno stia parlando. Se intanto e' ripartito, ci pensa l'ultimo.
                val plays = (playsOf[t] ?: 0) + 1
                playsOf[t] = plays
                main.postDelayed({ if (playsOf[t] == plays) { playsOf.remove(t); runCatching { t.stop() } } },
                    data.size * 1000L / RATE + 300)
            }
            if (fx == Fx.BLIP) {
                // Il bip cambia nota a ogni pulsante: si butta via quando ha finito.
                main.postDelayed({ runCatching { t.release() } }, OPEN_MS + 500)
            }
        }.onFailure { Diag.error("suono del cruscotto", it) }
    }

    private var scanTrack: AudioTrack? = null
    private var scanPlayer: MediaPlayer? = null
    private val scanCache = HashMap<Long, ShortArray>()

    /**
     * Il suono della barra dello scanner per [passes] passaggi della luce da [passMs] ms (un ciclo
     * del suono = andata e ritorno). Se l'utente ha scelto un file ([scannerFile]) suona quello in
     * ripetizione, se no quello sintetico. [onStart] parte insieme al suono, per rimettere la luce
     * a sinistra.
     */
    fun playScanner(passMs: Long, passes: Int, onStart: () -> Unit) {
        val total = passMs * passes
        val file = soundFile(context, Slot.SCANNER)
        if (file.exists()) {
            runCatching {
                val mp = MediaPlayer()
                mp.setAudioAttributes(GUIDE)
                mp.setDataSource(file.path)
                mp.isLooping = true
                mp.prepare()
                withFocus(total) {
                    stopScanner()
                    scanPlayer = mp
                    mp.start()
                    onStart()
                    main.postDelayed({ if (scanPlayer === mp) stopScanner() }, total)
                }
                return
            }.onFailure { Diag.error("suono dello scanner scelto", it) }
        }
        runCatching {
            val data = scanCache.getOrPut(passMs * 100 + passes) { scanner(passMs / 1000.0, passes) }
            val t = build(data)
            withFocus(data.size * 1000L / RATE) {
                stopScanner()
                scanTrack = t
                runCatching { t.play() }
                onStart()
            }
        }.onFailure { Diag.error("suono dello scanner", it) }
    }

    private fun stopScanner() {
        scanTrack?.let { runCatching { it.release() } }
        scanTrack = null
        scanPlayer?.let { runCatching { it.stop(); it.release() } }
        scanPlayer = null
    }

    // ---- voce ----

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pending: String? = null
    @Volatile private var preparing = false
    @Volatile private var speech: AudioTrack? = null
    @Volatile private var speechEnv = FloatArray(0)
    @Volatile private var speechStart = -10_000L
    private var fallbackStart = -10_000L
    private var utterance = 0

    /** Due file che si alternano: una frase nuova non riscrive quella che si sta leggendo. */
    private fun wav(id: String?) = java.io.File(context.cacheDir, "kitt_voice_${(id?.removePrefix("kitt")?.toIntOrNull() ?: 0) % 2}.wav")

    /**
     * Dice [text] con la sintesi vocale del telefono: la frase si scrive in un file, passa da un
     * filtro che le da' il timbro "da computer di bordo" e si suona qui, cosi' le barre seguono il
     * volume vero. Senza sintesi vocale fa il borbottio sintetico.
     */
    fun say(text: String) {
        val t = tts
        preparing = true
        if (t == null) {
            pending = text
            tts = TextToSpeech(context.applicationContext) { status -> onTtsInit(status) }
            return
        }
        if (ttsReady) synth(t, text) else pending = text
    }

    private fun onTtsInit(status: Int) {
        val t = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            Diag.log("Cruscotto OBD: sintesi vocale non disponibile ($status)")
            preparing = false
            tts = null
            pending = null
            fallbackStart = SystemClock.uptimeMillis()
            play(Fx.VOICE)
            return
        }
        ttsReady = true
        val locale = Locale.forLanguageTag(tr(R.string.kitt_tts_lang))
        runCatching { t.language = locale }
        // Una voce maschile della lingua: prima quelle note della sintesi di Google (che non dice
        // il genere), poi una che lo dichiari, se no resta quella predefinita.
        runCatching {
            val local = t.voices?.filter { it.locale.language == locale.language && !it.isNetworkConnectionRequired }.orEmpty()
            val known = MALE_VOICES[locale.language].orEmpty()
            val pick = known.firstNotNullOfOrNull { n -> local.firstOrNull { it.name == n } }
                ?: local.firstOrNull { v -> (v.features + v.name).any { it.contains("male", true) && !it.contains("female", true) } }
            pick?.let { t.voice = it }
            Diag.log("Cruscotto OBD: voce ${t.voice?.name}")
        }
        t.setPitch(0.9f)
        t.setSpeechRate(1.0f)
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { Thread { playWav(wav(id)) }.start() }
            @Deprecated("UtteranceProgressListener.onError")
            override fun onError(id: String?) { preparing = false }
        })
        pending?.let { synth(t, it) }
        pending = null
    }

    private fun synth(t: TextToSpeech, text: String) {
        runCatching { speech?.pause() }
        val id = "kitt${++utterance}"
        t.synthesizeToFile(text, null, wav(id), id)
    }

    /** Legge il WAV a 16 bit della sintesi, lo filtra e lo suona. */
    private fun playWav(file: java.io.File) {
        runCatching {
            val b = file.readBytes()
            val bb = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val channels = bb.getShort(22).toInt().coerceAtLeast(1)
            val rate = bb.getInt(24)
            // Cerca il blocco "data" (l'intestazione non e' sempre di 44 byte).
            var off = 12
            var dataOff = 44
            var dataLen = b.size - 44
            while (off + 8 <= b.size) {
                val id = String(b, off, 4, Charsets.US_ASCII)
                val len = bb.getInt(off + 4)
                if (id == "data") { dataOff = off + 8; dataLen = min(len, b.size - dataOff); break }
                off += 8 + len
            }
            val n = dataLen / 2 / channels
            val pcm = FloatArray(n) { i -> bb.getShort(dataOff + i * 2 * channels) / 32768f }
            val out = robot(pcm, rate)
            val env = envelopeOf(out, rate)
            val data = ShortArray(out.size) { (out[it].coerceIn(-1f, 1f) * 0.9f * Short.MAX_VALUE).toInt().toShort() }
            val track = AudioTrack.Builder()
                .setAudioAttributes(GUIDE)
                .setAudioFormat(
                    AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
                )
                .setBufferSizeInBytes(data.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(data, 0, data.size)
            withFocus(data.size * 1000L / rate) {
                speech?.let { old -> runCatching { old.release() } }
                speech = track
                speechEnv = env
                speechStart = SystemClock.uptimeMillis()
                preparing = false
                runCatching { track.play() }
            }
        }.onFailure { preparing = false; Diag.error("voce del cruscotto", it) }
    }

    /** Quanto "apre" la voce adesso (0..1), dal volume vero della frase. */
    fun voiceLevel(now: Long): Float {
        val t = now - speechStart
        val env = speechEnv
        // Radice: anche le sillabe piu' piane accendono qualche LED.
        if (t >= 0 && t / ENV_MS < env.size) return sqrt(env[(t / ENV_MS).toInt()])
        val f = now - fallbackStart
        return if (f >= 0) voiceEnvelope.getOrElse((f / ENV_MS).toInt()) { 0f } else 0f
    }

    /** La voce sta parlando o si sta preparando (per tenere acceso il tasto). */
    fun talking(now: Long): Boolean = preparing || (now - speechStart) / ENV_MS < speechEnv.size ||
        now - fallbackStart in 0..duration(Fx.VOICE)

    fun release() {
        for (t in tracks.values) runCatching { t.release() }
        tracks.clear()
        runCatching { tts?.stop(); tts?.shutdown() }
        tts = null
        stopScanner()
        for (mp in players) runCatching { mp.release() }
        players.clear()
        main.removeCallbacks(letGo)
        letGo.run()
        speech?.let { runCatching { it.release() } }
        speech = null
    }

    private fun build(data: ShortArray): AudioTrack {
        val t = AudioTrack.Builder()
            .setAudioAttributes(GUIDE)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(data.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        t.write(data, 0, data.size)
        return t
    }

    private val cache = HashMap<Fx, ShortArray>()

    private fun pcm(fx: Fx): ShortArray = cache.getOrPut(fx) {
        when (fx) {
            Fx.BLIP -> blip(0)
            Fx.CHIRP -> chirp()
            Fx.SCAN -> scan()
            Fx.TURBO -> turbo()
            Fx.VOICE -> voice()
            Fx.EJECT -> eject()
            Fx.ALARM -> chime(doubleArrayOf(988.0, 784.0, 988.0, 784.0), 0.19)
            Fx.NOTICE -> chime(doubleArrayOf(659.0, 880.0), 0.24)
        }
    }

    companion object {
        const val RATE = 22050
        const val ENV_MS = 20
        /** Attesa dopo la richiesta del focus, perche' Android Auto apra il canale verso l'auto. */
        private const val OPEN_MS = 250L

        /** Come la voce di un navigatore: Android Auto la porta alle casse dell'auto. */
        private val GUIDE: AudioAttributes by lazy {
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        }

        /** Voci maschili locali della sintesi di Google, per lingua, in ordine di preferenza. */
        private val MALE_VOICES = mapOf(
            "it" to listOf("it-it-x-itd-local", "it-it-x-itc-local"),
            "en" to listOf("en-us-x-iom-local", "en-us-x-iol-local", "en-us-x-tpd-local"),
            "fr" to listOf("fr-fr-x-frd-local", "fr-fr-x-vlf-local"),
            "de" to listOf("de-de-x-deg-local", "de-de-x-nfh-local"),
            "es" to listOf("es-es-x-eef-local", "es-es-x-eed-local"),
        )
        private const val VOL = 0.45f

        private fun pack(f: FloatArray): ShortArray =
            ShortArray(f.size) { (f[it].coerceIn(-1f, 1f) * VOL * Short.MAX_VALUE).toInt().toShort() }

        /** Bip corto a onda quadra addolcita, piu' acuto per i pulsanti piu' in basso. */
        private fun blip(pitch: Int): ShortArray {
            val n = RATE * 80 / 1000
            val freq = 880.0 * Math.pow(2.0, (pitch % 12) / 12.0)
            return pack(FloatArray(n) { i ->
                val t = i.toDouble() / RATE
                val s = sin(2 * PI * freq * t) + sin(2 * PI * freq * 3 * t) / 3
                (s * exp(-t * 28) * min(1.0, i / 60.0)).toFloat() * 0.8f
            })
        }

        /** Rintocchi morbidi, uno per nota di [notes] ogni [step] s: gli avvisi alla guida. */
        private fun chime(notes: DoubleArray, step: Double): ShortArray {
            val tail = 0.35
            val f = FloatArray((RATE * (step * notes.size + tail)).toInt())
            notes.forEachIndexed { k, freq ->
                val from = (RATE * step * k).toInt()
                for (i in from until f.size) {
                    val t = (i - from).toDouble() / RATE
                    val s = sin(2 * PI * freq * t) + sin(2 * PI * freq * 2 * t) * 0.25
                    f[i] += (s * exp(-t * 9) * min(1.0, t / 0.004)).toFloat() * 0.75f
                }
            }
            return pack(f)
        }

        /** Cinguettio che sale: cambio di modo. */
        private fun chirp(): ShortArray {
            val n = RATE * 160 / 1000
            var ph = 0.0
            return pack(FloatArray(n) { i ->
                val x = i.toDouble() / n
                ph += 2 * PI * (600 + 1100 * x) / RATE
                (sin(ph) * sin(PI * x)).toFloat() * 0.8f
            })
        }

        /** Il soffio dello scanner: va e viene due volte, come la luce che scorre. */
        private fun scan(): ShortArray {
            val n = RATE * 1300 / 1000
            var ph = 0.0
            val rnd = Random(7)
            var lp = 0.0
            return pack(FloatArray(n) { i ->
                val x = i.toDouble() / n
                val sweep = sin(PI * 2 * x).let { abs(it) }
                ph += 2 * PI * (180 + 260 * sweep) / RATE
                lp += (rnd.nextDouble(-1.0, 1.0) - lp) * 0.08
                val env = sin(PI * x) * (0.55 + 0.45 * sweep)
                ((sin(ph) * 0.7 + sin(ph * 2) * 0.2 + lp * 0.5) * env).toFloat()
            })
        }

        /** Il file scelto dall'utente per [slot] (copiato qui dalle impostazioni OBD). */
        fun soundFile(context: Context, slot: Slot) = java.io.File(context.filesDir, "kitt_sound_${slot.key}")

        /** Durata in s del ciclo misurato dello scanner (andata e ritorno della luce). */
        const val SCAN_CYCLE = 1.24
        private const val SCAN_F0 = 124.6

        /**
         * Curva di un ciclo dello scanner, misurata su una registrazione: tempo nel ciclo (s),
         * centro del filtro (Hz) e volume. Due rigonfiamenti ("ua-UAA"), una coda che scende e
         * quasi un terzo di secondo di silenzio.
         */
        private val SCAN_CURVE = arrayOf(
            doubleArrayOf(0.00, 536.0, 0.066), doubleArrayOf(0.04, 574.0, 0.091), doubleArrayOf(0.10, 622.0, 0.096),
            doubleArrayOf(0.14, 572.0, 0.139), doubleArrayOf(0.20, 553.0, 0.112), doubleArrayOf(0.26, 485.0, 0.060),
            doubleArrayOf(0.32, 470.0, 0.040), doubleArrayOf(0.38, 432.0, 0.073), doubleArrayOf(0.42, 462.0, 0.082),
            doubleArrayOf(0.46, 563.0, 0.122), doubleArrayOf(0.50, 571.0, 0.178), doubleArrayOf(0.56, 569.0, 0.144),
            doubleArrayOf(0.60, 506.0, 0.078), doubleArrayOf(0.64, 463.0, 0.028), doubleArrayOf(0.70, 442.0, 0.028),
            doubleArrayOf(0.76, 380.0, 0.014), doubleArrayOf(0.84, 359.0, 0.008), doubleArrayOf(0.94, 440.0, 0.004),
            doubleArrayOf(1.14, 440.0, 0.002), doubleArrayOf(1.20, 469.0, 0.005), doubleArrayOf(1.24, 536.0, 0.066),
        )

        /**
         * Lo scanner sintetico, rifatto dalle misure (nessun campione della registrazione): una
         * nota fissa a ~125 Hz le cui armoniche sono pesate da un filtro risonante che segue
         * [SCAN_CURVE], stirata sulla durata di due passaggi della luce.
         */
        private fun scanner(passSec: Double, passes: Int): ShortArray {
            val cycleSec = passSec * 2
            val n = (RATE * passSec * passes).toInt()
            val out = FloatArray(n)
            val q = 5.0
            var peak = 1e-6
            var seg = 0
            for (i in 0 until n) {
                val t = i.toDouble() / RATE
                val u = (t % cycleSec) / cycleSec * SCAN_CYCLE
                if (u < SCAN_CURVE[seg][0]) seg = 0
                while (seg < SCAN_CURVE.size - 2 && u > SCAN_CURVE[seg + 1][0]) seg++
                val a = SCAN_CURVE[seg]
                val b = SCAN_CURVE[seg + 1]
                val k = ((u - a[0]) / (b[0] - a[0])).coerceIn(0.0, 1.0)
                val fc = a[1] + (b[1] - a[1]) * k
                val vol = a[2] + (b[2] - a[2]) * k
                var v = 0.0
                for (h in 1..24) {
                    val f = h * SCAN_F0
                    val x = f / fc - fc / f
                    val res = 1 / sqrt(1 + q * q * x * x)
                    v += sin(2 * PI * f * t + h * 0.7) * (res + 0.02 / h) / sqrt(h.toDouble())
                }
                v *= vol * min(1.0, t / 0.02) * min(1.0, (n - i).toDouble() / RATE / 0.05)
                out[i] = v.toFloat()
                peak = max(peak, abs(v))
            }
            for (i in out.indices) out[i] = (out[i] / peak * 0.95).toFloat()
            return pack(out)
        }

        /** Il turbo: un sibilo che sale e si apre. */
        private fun turbo(): ShortArray {
            val n = RATE * 1400 / 1000
            var ph = 0.0
            val rnd = Random(3)
            var lp = 0.0
            return pack(FloatArray(n) { i ->
                val x = i.toDouble() / n
                ph += 2 * PI * (110 + 1700 * x * x) / RATE
                lp += (rnd.nextDouble(-1.0, 1.0) - lp) * (0.05 + 0.4 * x)
                val env = min(1.0, x * 6) * min(1.0, (1 - x) * 8)
                ((sin(ph) * 0.55 + (if (sin(ph) > 0) 0.25 else -0.25) + lp * 0.6 * x) * env).toFloat()
            })
        }

        /** Espulsione: un colpo secco e un soffio che sale e se ne va. */
        private fun eject(): ShortArray {
            val n = RATE * 1500 / 1000
            var ph = 0.0
            val rnd = Random(5)
            var lp = 0.0
            return pack(FloatArray(n) { i ->
                val t = i.toDouble() / RATE
                val thump = sin(2 * PI * 70 * t) * exp(-t * 18) + (if (t < 0.02) rnd.nextDouble(-1.0, 1.0) * (1 - t / 0.02) else 0.0)
                val x = ((t - 0.12) / 1.38).coerceIn(0.0, 1.0)
                ph += 2 * PI * (300 + 2400 * x) / RATE
                lp += (rnd.nextDouble(-1.0, 1.0) - lp) * (0.1 + 0.5 * x)
                val env = if (t < 0.12) 0.0 else min(1.0, x * 5) * (1 - x)
                (thump * 0.9 + (lp * 0.7 + sin(ph) * 0.25) * env).toFloat()
            })
        }

        /** Una "frase" sintetica: sillabe su una voce a dente di sega, senza parole. */
        private fun voice(): ShortArray {
            val n = RATE * 1700 / 1000
            val rnd = Random(11)
            val syll = ArrayList<DoubleArray>() // inizio, durata, altezza
            var t = 0.05
            while (t < 1.55) {
                val d = rnd.nextDouble(0.09, 0.22)
                syll.add(doubleArrayOf(t, d, rnd.nextDouble(115.0, 165.0)))
                t += d + rnd.nextDouble(0.02, 0.09)
            }
            var ph = 0.0
            var f1 = 0.0
            var f2 = 0.0
            return pack(FloatArray(n) { i ->
                val time = i.toDouble() / RATE
                val s = syll.firstOrNull { time >= it[0] && time < it[0] + it[1] }
                if (s == null) 0f else {
                    val x = (time - s[0]) / s[1]
                    val pitch = s[2] * (1.0 + 0.08 * sin(PI * x))
                    ph = (ph + pitch / RATE) % 1.0
                    val saw = ph * 2 - 1
                    // Due filtri passa-basso grezzi per dare un timbro "metallico".
                    f1 += (saw - f1) * 0.35
                    f2 += (f1 - f2) * 0.5
                    val ring = sin(2 * PI * 30 * time)
                    ((f2 * 0.8 + f1 * 0.4) * (0.7 + 0.3 * ring) * sin(PI * x) * 1.4).toFloat()
                }
            })
        }

        /**
         * Timbro "da computer di bordo": un pettine corto (eco metallica di pochi ms), un filo di
         * modulazione ad anello e un compressore morbido che tiene la voce piena e uniforme.
         */
        private fun robot(x: FloatArray, rate: Int): FloatArray {
            val d1 = rate * 6 / 1000
            val d2 = rate * 11 / 1000
            val y = FloatArray(x.size)
            var hp = 0f
            var prev = 0f
            for (i in x.indices) {
                // Passa-alto leggero: toglie il rimbombo, la voce resta chiara anche in auto.
                hp = 0.97f * (hp + x[i] - prev)
                prev = x[i]
                var v = hp
                if (i >= d1) v += 0.45f * y[i - d1]
                if (i >= d2) v += 0.25f * x[i - d2]
                y[i] = v * 0.6f
            }
            var peak = 1e-4f
            for (v in y) peak = max(peak, abs(v))
            for (i in y.indices) {
                val ring = 0.88f + 0.12f * sin(2 * PI * 55 * i / rate).toFloat()
                var v = y[i] / peak * ring * 1.6f
                // Compressore morbido.
                v = (v / (1 + abs(v) * 0.6f)) * 1.25f
                y[i] = v
            }
            return y
        }

        private fun envelopeOf(p: FloatArray, rate: Int): FloatArray {
            val step = rate * ENV_MS / 1000
            val out = FloatArray((p.size + step - 1) / step)
            var peak = 1e-6f
            for (k in out.indices) {
                var sum = 0.0
                val end = min(p.size, (k + 1) * step)
                for (i in k * step until end) sum += p[i].toDouble() * p[i]
                out[k] = sqrt(sum / max(1, end - k * step)).toFloat()
                if (out[k] > peak) peak = out[k]
            }
            for (k in out.indices) out[k] = (out[k] / peak * 1.2f).coerceIn(0f, 1f)
            return out
        }

        private fun envelope(p: ShortArray): FloatArray {
            val step = RATE * ENV_MS / 1000
            val out = FloatArray((p.size + step - 1) / step)
            var peak = 1e-6f
            for (k in out.indices) {
                var sum = 0.0
                val end = min(p.size, (k + 1) * step)
                for (i in k * step until end) sum += p[i].toDouble() * p[i]
                out[k] = sqrt(sum / (end - k * step)).toFloat()
                if (out[k] > peak) peak = out[k]
            }
            for (k in out.indices) out[k] = (out[k] / peak).coerceIn(0f, 1f)
            return out
        }
    }
}
