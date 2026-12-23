package dev.openboxauto.car

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import dev.openboxauto.BuildConfig
import dev.openboxauto.Diag
import dev.openboxauto.Heard
import java.util.Locale

/**
 * Una frase dal microfono del telefono, col riconoscimento vocale di sistema (di solito Google, che puo'
 * usare Internet), nella lingua del telefono. A differenza di [VoiceCommands] quello che si sente non va
 * MAI nel registro: e' il testo di un messaggio. Solo dal thread principale.
 */
class Dictation(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var turn = 0

    /** Ascolta una frase; [done] arriva una volta sola, e mai dopo [stop]. */
    fun listen(done: (Heard) -> Unit) {
        stop()
        val mine = turn
        val once = { h: Heard -> if (turn == mine) { stop(); done(h) } }
        fake?.let { f ->
            val h = f.removeFirstOrNull() ?: Heard.Silence
            main.postDelayed({ once(h) }, FAKE_MS)
            return
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ||
            !SpeechRecognizer.isRecognitionAvailable(context)) {
            Diag.log("Dettatura: manca il microfono o il riconoscimento vocale")
            return once(Heard.Unavailable)
        }
        // Un riconoscimento che non risponde piu' vale come un errore: non si resta ad ascoltare.
        main.postDelayed({ once(Heard.Error) }, MAX_MS)
        begin(once, retry = true)
    }

    private fun begin(once: (Heard) -> Unit, retry: Boolean) {
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty().filter { it.isNotBlank() }
                once(if (list.isEmpty()) Heard.Silence else Heard.Words(list))
            }
            override fun onError(error: Int) {
                if (recognizer !== r) return
                Diag.log("Dettatura: errore $error")
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> once(Heard.Silence)
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> once(Heard.Unavailable)
                    // Quello di prima non ha ancora chiuso: si riprova una volta.
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT -> if (retry) {
                        val mine = turn
                        r.destroy()
                        recognizer = null
                        main.postDelayed({ if (turn == mine) begin(once, retry = false) }, 500)
                    } else once(Heard.Error)
                    else -> once(Heard.Error)
                }
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            // Chi detta guidando fa delle pause.
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_800L)
        })
    }

    fun stop() {
        turn++
        main.removeCallbacksAndMessages(null)
        recognizer?.let { runCatching { it.destroy() } }
        recognizer = null
    }

    companion object {
        private const val MAX_MS = 40_000L
        private const val FAKE_MS = 1_500L

        /** Solo build di debug (DebugMessageActivity): risposte gia' trascritte, al posto del microfono. */
        var fake: ArrayDeque<Heard>? = null
            get() = field.takeIf { BuildConfig.DEBUG }
    }
}
