package dev.openboxauto.car

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dev.openboxauto.Diag
import dev.openboxauto.R
import dev.openboxauto.tr
import java.util.Locale

/**
 * La voce dell'app in auto, una sola per tutti: messaggi, avvisi alla guida, sosta. Chi ha qualcosa da
 * dire chiama [say]; ordine, attese e interruzioni sono di [VoiceQueue].
 *
 *     CarVoice.say(context, tr(R.string.x))                         // un avviso
 *     CarVoice.say(context, testo, VoiceLevel.SEVERE)               // un pericolo: passa davanti
 *     val id = CarVoice.say(context, testo) { fine -> ... } ; CarVoice.cancel(id)
 *
 * Esce come la voce di un navigatore (uso guida, che Android Auto porta alle casse) e abbassa la musica.
 * La sintesi e' quella del telefono, nella lingua dell'app, con una voce che non usa Internet se c'e'.
 * Nel registro non finisce mai il testo. Si chiama da qualsiasi thread; le risposte arrivano sul principale.
 */
object CarVoice {

    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private val queue: VoiceQueue by lazy {
        VoiceQueue(Speaker, SystemClock::elapsedRealtime) { ms, run -> main.postDelayed({ run() }, ms) }
    }

    /** Dice [text] appena si puo'; dopo [waitMs] di attesa lo salta. [onEnd] dice com'e' finita. */
    fun say(context: Context, text: String, level: VoiceLevel = VoiceLevel.NOTICE, waitMs: Long = VoiceQueue.WAIT_MS, onEnd: (VoiceEnd) -> Unit = {}): Ticket {
        val ticket = Ticket()
        onMain {
            app = context.applicationContext
            if (ticket.cancelled) onEnd(VoiceEnd.CANCELLED) else ticket.id = queue.say(text, level, waitMs, onEnd = onEnd)
        }
        return ticket
    }

    /** Una frase in fila o che si sta dicendo. */
    class Ticket internal constructor() {
        internal var id = 0
        internal var cancelled = false
    }

    fun cancel(ticket: Ticket) = onMain {
        ticket.cancelled = true
        if (ticket.id > 0) queue.cancel(ticket.id)
    }

    /** Una frase in corso o una conversazione aperta: i suoni che possono aspettare aspettino. */
    val busy: Boolean get() = queue.speaking || queue.dialogue != null

    /** Navigatore, assistente o telefonata in corso adesso. */
    fun othersTalking(context: Context): Boolean {
        app = context.applicationContext
        return Speaker.busy()
    }

    // ---- conversazione (risposta dettata), solo dal thread principale ----

    fun beginDialogue(context: Context, onPreempted: () -> Unit): VoiceQueue.Dialogue? {
        app = context.applicationContext
        return queue.beginDialogue(onPreempted)
    }

    fun sayIn(d: VoiceQueue.Dialogue, text: String, onEnd: (VoiceEnd) -> Unit) {
        queue.say(text, VoiceLevel.MESSAGE, dialogue = d, onEnd = onEnd)
    }

    /** Smette la frase della conversazione, che resta aperta. */
    fun hushIn(d: VoiceQueue.Dialogue) = queue.hush(d)

    fun endDialogue(d: VoiceQueue.Dialogue) = queue.endDialogue(d)

    /** Telefonata (anche via app) in corso o che squilla. */
    fun inCall(context: Context): Boolean =
        (context.getSystemService(AudioManager::class.java)?.mode ?: AudioManager.MODE_NORMAL) > AudioManager.MODE_NORMAL

    private fun onMain(run: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) run() else main.post { run() }
    }

    /** Come la voce di un navigatore: Android Auto la porta alle casse dell'auto. */
    private val GUIDE: AudioAttributes by lazy {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }

    private val TALKING = setOf(
        AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, AudioAttributes.USAGE_ASSISTANT,
        AudioAttributes.USAGE_VOICE_COMMUNICATION, AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING,
        AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
    )

    private object Speaker : VoiceQueue.Output {
        private val audio: AudioManager? get() = app?.getSystemService(AudioManager::class.java)
        private var tts: TextToSpeech? = null
        private var ready = false
        /** Frase in attesa della sintesi, o che si sta dicendo. */
        private var text: String? = null
        private var done: ((Boolean) -> Unit)? = null
        private var turn = 0
        private var inDialogue = false
        private var focus: AudioFocusRequest? = null

        private val letGo = Runnable { dropFocus() }
        private val sleep = Runnable { shutdown() }

        /** Dopo le nostre stesse frasi il lettore resta attivo un attimo: la fila riprova da sola. */
        override fun busy(): Boolean {
            val a = audio ?: return false
            if (a.mode > AudioManager.MODE_NORMAL) return true
            return runCatching { a.activePlaybackConfigurations.any { it.audioAttributes.usage in TALKING } }.getOrDefault(false)
        }

        override fun speak(text: String, done: (Boolean) -> Unit): Boolean {
            val fresh = focus == null
            if (!takeFocus()) return false
            main.removeCallbacks(letGo)
            main.removeCallbacks(sleep)
            this.text = text
            this.done = done
            val mine = ++turn
            // Una sintesi che non risponde non deve bloccare la fila.
            main.postDelayed({ if (turn == mine) { Diag.log("Voce: la sintesi non risponde"); end(mine, false) } }, 10_000L + text.length * 150L)
            // Focus appena preso: il tempo che Android Auto apra il canale.
            main.postDelayed({ if (turn == mine) start(mine) }, if (fresh) OPEN_MS else 0)
            return true
        }

        private fun start(mine: Int) {
            val t = tts
            if (t == null) {
                val c = app ?: return end(mine, false)
                tts = TextToSpeech(c) { status -> main.post { onInit(status) } }
                return
            }
            if (!ready) return // parte da onInit
            val params = Bundle()
            val ok = runCatching { t.speak(text.orEmpty(), TextToSpeech.QUEUE_FLUSH, params, "obx$mine") }.getOrDefault(TextToSpeech.ERROR)
            if (ok != TextToSpeech.SUCCESS) {
                // Il motore si e' chiuso (aggiornato, fermato dal sistema): la prossima frase lo riapre.
                runCatching { t.shutdown() }
                tts = null
                ready = false
                end(mine, false)
            }
        }

        private fun onInit(status: Int) {
            val t = tts ?: return
            if (status != TextToSpeech.SUCCESS) {
                Diag.log("Voce: sintesi vocale non disponibile ($status)")
                tts = null
                if (done != null) end(turn, false)
                return
            }
            ready = true
            val locale = Locale.forLanguageTag(tr(R.string.kitt_tts_lang))
            runCatching { t.language = locale }
            // Una voce che resta sul telefono, se quella predefinita usa Internet.
            runCatching {
                if (t.voice?.isNetworkConnectionRequired == true)
                    t.voices?.firstOrNull { it.locale == locale && !it.isNetworkConnectionRequired }?.let { t.voice = it }
            }
            t.setAudioAttributes(GUIDE)
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) = over(id, true)
                @Deprecated("UtteranceProgressListener.onError")
                override fun onError(id: String?) = over(id, false)
                override fun onError(id: String?, code: Int) = over(id, false)
                private fun over(id: String?, ok: Boolean) {
                    main.post { id?.removePrefix("obx")?.toIntOrNull()?.let { end(it, ok) } }
                }
            })
            if (done != null) start(turn)
        }

        private fun end(which: Int, ok: Boolean) {
            if (which != turn) return
            val d = done ?: return
            turn++
            done = null
            text = null
            rest()
            d(ok)
        }

        override fun stop() {
            turn++
            done = null
            text = null
            runCatching { tts?.stop() }
            rest()
        }

        /** Finita una frase: l'audio si lascia fra un attimo, che non pompi la musica fra due frasi vicine. */
        private fun rest() {
            main.removeCallbacks(letGo)
            if (!inDialogue) main.postDelayed(letGo, 500)
            main.removeCallbacks(sleep)
            main.postDelayed(sleep, SLEEP_MS)
        }

        override fun dialogue(on: Boolean) {
            inDialogue = on
            // Altro tipo di focus: nella conversazione la musica sta in pausa, se no il microfono sente lei.
            dropFocus()
            if (on) takeFocus() else rest()
        }

        private fun takeFocus(): Boolean {
            if (focus != null) return true
            val a = audio ?: return true
            val r = AudioFocusRequest.Builder(if (inDialogue) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(GUIDE)
                // Navigatore sopra di noi: ci fermiamo, non basta abbassarsi.
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener({ change -> if (change < 0) onLost() }, main)
                .build()
            if (runCatching { a.requestAudioFocus(r) }.getOrNull() != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
            focus = r
            return true
        }

        private fun onLost() {
            dropFocus()
            queue.interrupted()
        }

        private fun dropFocus() {
            main.removeCallbacks(letGo)
            focus?.let { f -> runCatching { audio?.abandonAudioFocusRequest(f) } }
            focus = null
        }

        private fun shutdown() {
            if (done != null || inDialogue) return
            main.removeCallbacks(sleep)
            dropFocus()
            runCatching { tts?.shutdown() }
            tts = null
            ready = false
        }
    }

    private const val OPEN_MS = 250L
    /** Ferma da cosi': la sintesi si chiude e libera la memoria. */
    private const val SLEEP_MS = 60_000L
}
