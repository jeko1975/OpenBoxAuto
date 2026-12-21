package dev.openboxauto.car

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import dev.openboxauto.Diag
import java.text.Normalizer

/**
 * Comandi vocali dal microfono di OpenBoxAuto (barra di Android Auto).
 *
 * Il riconoscimento e' quello di sistema (Google), in italiano. Frasi capite:
 * - "apri YouTube", "avvia Maps", "YouTube a destra", "apri Chrome a sinistra"
 * - "dividi" / "schermo diviso", "schermo intero" / "unisci"
 * - rapporti dello schermo diviso: "meta'", "sette a tre" / "7 a 3", "tre a sette" / "3 a 7"
 * - "home" / "menu", "indietro", "widget" / "cruscotto", "app"
 * - "spegni lo schermo del telefono", "accendi lo schermo del telefono"
 * - "assistente" / "Gemini" / qualsiasi altra frase: si apre l'assistente AI scelto.
 *
 * Il microfono usato e' quello del telefono: Android Auto passa il microfono dell'auto solo
 * al proprio assistente.
 */
class VoiceCommands(private val context: Context, private val actions: Actions) {

    interface Actions {
        fun openApp(pane: Int?, component: String, label: String)
        fun setSplit(on: Boolean)
        /** Rapporto fisso dello schermo diviso (0.7 = 7:3); divide lo schermo se serve. */
        fun setRatio(ratio: Float)
        fun home()
        fun widgets()
        fun apps()
        fun back()
        fun phonePanel(on: Boolean)
        fun assistant()
        fun notify(text: String)
    }

    private var recognizer: SpeechRecognizer? = null

    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Va chiamato sul thread principale. */
    fun listen() {
        if (!hasPermission()) {
            actions.notify("Comandi vocali: concedi il microfono nell'app sul telefono")
            Diag.log("Comandi vocali: manca il permesso del microfono, apro l'assistente")
            actions.assistant()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            Diag.log("Comandi vocali: riconoscimento non disponibile, apro l'assistente")
            actions.assistant()
            return
        }
        recognizer?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                actions.notify("Ti ascolto…")
            }
            override fun onResults(results: Bundle?) {
                val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                Diag.log("Comando vocale: ${heard.joinToString(" | ")}")
                handle(heard)
                release()
            }
            override fun onError(error: Int) {
                Diag.log("Comandi vocali: errore $error")
                actions.notify(
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Non ho capito"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Manca il permesso del microfono"
                        else -> "Riconoscimento vocale non riuscito ($error)"
                    }
                )
                release()
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        })
    }

    fun release() {
        recognizer?.destroy()
        recognizer = null
    }

    // ---- interpretazione ----

    /** Prova le ipotesi del riconoscimento nell'ordine; la prima che e' un comando vince. */
    fun handle(heard: List<String>) {
        for (h in heard) if (tryCommand(normalize(h))) return
        // Nessun comando: la frase e' per l'assistente AI.
        actions.notify("Apro l'assistente")
        actions.assistant()
    }

    private fun tryCommand(t: String): Boolean {
        when {
            t.isBlank() -> return false
            t.matches(Regex("(schermo )?(intero|unisci|chiudi (lo )?(schermo )?diviso)")) -> {
                actions.setSplit(false); return true
            }
            t.matches(Regex("(dividi|schermo diviso|dividi (lo )?schermo|due app)")) -> {
                actions.setSplit(true); return true
            }
            // Rapporti: "metà" arriva come "meta" (accenti tolti), "7:3" come "7 3".
            t.matches(Regex("$RATIO_PREFIX(a )?meta( e meta)?|${RATIO_PREFIX}(cinque a cinque|5 a 5|5 5|50 e 50|50 50)")) -> {
                actions.setRatio(0.5f); return true
            }
            t.matches(Regex("$RATIO_PREFIX(sette a tre|7 a 3|7 3|70 a 30|70 30)")) -> {
                actions.setRatio(0.7f); return true
            }
            t.matches(Regex("$RATIO_PREFIX(tre a sette|3 a 7|3 7|30 a 70|30 70)")) -> {
                actions.setRatio(0.3f); return true
            }
            t in setOf("home", "menu", "launcher", "torna al menu", "torna alla home") -> {
                actions.home(); return true
            }
            t.matches(Regex("((apri|mostra) )?(i )?(widget|cruscotto|schermata widget)")) -> {
                actions.widgets(); return true
            }
            t.matches(Regex("((apri|mostra) )?(le |tutte le )?app")) -> {
                actions.apps(); return true
            }
            t in setOf("indietro", "torna indietro") -> {
                actions.back(); return true
            }
            t.contains("schermo del telefono") || t.contains("pannello") -> {
                when {
                    t.startsWith("spegni") -> { actions.phonePanel(false); return true }
                    t.startsWith("accendi") -> { actions.phonePanel(true); return true }
                }
            }
            t.matches(Regex("(apri |avvia )?(l')?(assistente|gemini)")) -> {
                actions.assistant(); return true
            }
        }

        // "apri X [a destra|a sinistra]"
        var rest = t
        var pane: Int? = null
        Regex("^(apri|avvia|lancia|fai partire|metti)\\s+").find(rest)?.let { rest = rest.substring(it.range.last + 1) }
        val side = Regex("\\s+(a|sulla|nella|sul|nel)\\s+(parte\\s+)?(destra|sinistra|lato destro|lato sinistro)$").find(rest)
        if (side != null) {
            pane = if (side.value.contains("destr")) 1 else 0
            rest = rest.substring(0, side.range.first)
        }
        rest = rest.removePrefix("l'").removePrefix("la ").removePrefix("il ").removePrefix("lo ").trim()
        val app = findApp(rest) ?: return false
        actions.openApp(pane, app.first, app.second)
        return true
    }

    /** (componente, etichetta) dell'app il cui nome somiglia di piu', o null. */
    private fun findApp(name: String): Pair<String, String>? {
        if (name.length < 2) return null
        val pm = context.packageManager
        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        )
            .filter { it.activityInfo.packageName != context.packageName }
            .map { "${it.activityInfo.packageName}/${it.activityInfo.name}" to it.loadLabel(pm).toString() }
        var best: Pair<String, String>? = null
        var bestScore = 0.0
        for (a in apps) {
            val label = normalize(a.second)
            val score = when {
                label == name -> 1.0
                label.replace(" ", "") == name.replace(" ", "") -> 0.98
                label.startsWith(name) || name.startsWith(label) -> 0.9
                else -> similarity(label, name)
            }
            if (score > bestScore) { bestScore = score; best = a }
        }
        return if (bestScore >= 0.75) best else null
    }

    private fun similarity(a: String, b: String): Double {
        val d = levenshtein(a, b)
        return 1.0 - d.toDouble() / maxOf(a.length, b.length, 1)
    }

    private fun levenshtein(a: String, b: String): Int {
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            cur.copyInto(prev)
        }
        return prev[b.length]
    }

    private fun normalize(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "")
            .replace(Regex("[^a-z0-9' ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private companion object {
        /** Parole facoltative prima di un rapporto: "dividi sette a tre", "schermo a meta'". */
        const val RATIO_PREFIX = "((dividi|dividi lo schermo|schermo diviso|schermo|rapporto) )?"
    }
}
