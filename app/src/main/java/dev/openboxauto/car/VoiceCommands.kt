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
import dev.openboxauto.R
import java.text.Normalizer
import java.util.Locale

/**
 * Comandi vocali dal microfono di OpenBoxAuto (barra di Android Auto).
 *
 * Il riconoscimento e' quello di sistema (Google), nella lingua del telefono. Le parole chiave
 * si riconoscono in tutte e cinque le lingue dell'app insieme (it, en, fr, de, es), qualunque
 * sia la lingua del sistema: le liste stanno qui nel codice, non nelle risorse. Si confrontano
 * dopo [normalize]: minuscole, senza accenti, ß -> ss, apostrofi e trattini come spazi.
 * Frasi capite (esempi in italiano, ma valgono gli equivalenti nelle altre lingue):
 * - "apri YouTube", "avvia Maps", "YouTube a destra", "apri Chrome a sinistra"
 * - "dividi" / "schermo diviso", "schermo intero" / "unisci"
 * - rapporti dello schermo diviso: "meta'", "sette a tre" / "7 a 3", "tre a sette" / "3 a 7"
 * - "home" / "menu", "indietro", "widget" / "cruscotto", "app"
 * - "spegni lo schermo del telefono", "accendi lo schermo del telefono"
 * - il nome di un pulsante della Domotica, da solo o dopo "attiva" / "avvia"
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
        /** Pulsante della Domotica con questo nome (parole gia' normalizzate); false se non c'e'. */
        fun smartHome(phrase: String): Boolean
        fun notify(text: String)
    }

    private var recognizer: SpeechRecognizer? = null

    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Va chiamato sul thread principale. */
    fun listen() {
        if (!hasPermission()) {
            actions.notify(context.getString(R.string.car_voice_need_mic))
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
                actions.notify(context.getString(R.string.car_voice_listening))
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
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                            context.getString(R.string.car_voice_not_understood)
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                            context.getString(R.string.car_voice_no_permission)
                        else -> context.getString(R.string.car_voice_error, error)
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
            // La lingua del telefono: le parole chiave si capiscono comunque in tutte e cinque.
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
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
        // La Domotica solo dall'ipotesi piu' sicura: fra le altre puo' esserci «accendi» al posto di «spegni».
        heard.forEachIndexed { i, h -> if (tryCommand(normalize(h), smart = i == 0)) return }
        // Nessun comando: la frase e' per l'assistente AI.
        actions.notify(context.getString(R.string.car_voice_opening_assistant))
        actions.assistant()
    }

    private fun tryCommand(t: String, smart: Boolean): Boolean {
        if (t.isBlank()) return false
        when {
            FULL_RE.matches(t) -> { actions.setSplit(false); return true }
            SPLIT_RE.matches(t) -> { actions.setSplit(true); return true }
        }
        ratioOf(t)?.let { actions.setRatio(it); return true }
        when {
            HOME_RE.matches(t) -> { actions.home(); return true }
            WIDGETS_RE.matches(t) -> { actions.widgets(); return true }
            APPS_RE.matches(t) -> { actions.apps(); return true }
            BACK_RE.matches(t) -> { actions.back(); return true }
            PHONE_SCREEN.any { t.contains(it) } -> {
                val words = t.split(' ').toSet()
                when {
                    words.any { it in OFF_WORDS } -> { actions.phonePanel(false); return true }
                    words.any { it in ON_WORDS } -> { actions.phonePanel(true); return true }
                }
            }
            ASSISTANT_RE.matches(t) -> { actions.assistant(); return true }
        }
        if (smart && actions.smartHome(t)) return true

        // "apri X [a destra|a sinistra]", "open X on the right", "X rechts öffnen"...
        var rest = t
        OPEN_PREFIX_RE.find(rest)?.let { rest = rest.substring(it.range.last + 1) }
        OPEN_SUFFIX_RE.find(rest)?.let { rest = rest.substring(0, it.range.first) }
        var pane: Int? = null
        SIDE_RE.find(rest)?.let { side ->
            pane = if (side.groupValues[1] in RIGHT) 1 else 0
            rest = rest.substring(0, side.range.first)
        }
        rest = rest.trim()
        // Prima il nome cosi' com'e' (app che si chiamano "La Repubblica", "App Store"...),
        // poi senza articoli e senza la parola "app".
        val bare = rest.replace(ARTICLE_PREFIX_RE, "").replace(APP_WORD_PREFIX_RE, "")
            .replace(APP_WORD_SUFFIX_RE, "").trim()
        val app = findApp(rest) ?: bare.takeIf { it != rest }?.let { findApp(it) } ?: return false
        actions.openApp(pane, app.first, app.second)
        return true
    }

    /** Rapporto dello schermo diviso detto a voce ("sette a tre", "70 30", "half"), o null. */
    private fun ratioOf(t: String): Float? {
        val m = RATIO_RE.matchEntire(t) ?: return null
        if (m.groupValues[3].isNotEmpty()) return 0.5f
        val a = NUMBER_OF[m.groupValues[1]] ?: return null
        val b = NUMBER_OF[m.groupValues[2]] ?: return null
        if (a + b != 10 && a + b != 100) return null
        val r = a.toFloat() / (a + b)
        return RATIOS.firstOrNull { kotlin.math.abs(it - r) < 0.01f }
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
            .plus(CarMirrorActivity.COMPONENT to context.getString(R.string.mirror_app))
            .plus(CarRadioActivity.COMPONENT to context.getString(R.string.radio_name))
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

    private fun normalize(s: String): String = voiceWords(s)

    private companion object {
        // ---- parole chiave nelle cinque lingue (it, en, fr, de, es), gia' normalizzate ----

        /** Verbi "apri/mostra/avvia" e simili, facoltativi davanti ai comandi e ai nomi delle app. */
        val OPEN = listOf(
            "apri", "avvia", "lancia", "fai partire", "metti", "mostra", "mostrami", "vai a", "vai alla", "vai al", "passa a",
            "open", "launch", "start", "run", "show", "show me", "go", "go to", "switch to",
            "ouvre", "ouvrir", "lance", "lancer", "demarre", "demarrer", "mets", "affiche", "montre", "montre moi", "va a", "aller a", "passe en", "passer en",
            "offne", "offnen", "starte", "starten", "zeige", "zeig", "zeig mir", "geh zu", "gehe zu", "wechsle zu",
            "abre", "abrir", "inicia", "iniciar", "lanza", "lanzar", "pon", "arranca", "muestra", "muestrame", "ve a", "ir a", "cambia a",
        )

        /** Verbi in fondo alla frase (tedesco: "YouTube rechts öffnen"). */
        val OPEN_LAST = listOf("offnen", "starten", "aufmachen", "zeigen", "anzeigen")

        /** Articoli e "tutte le", facoltativi dopo il verbo. Apostrofi gia' tolti: "l'" diventa "l". */
        val ARTICLES = listOf(
            "il", "lo", "la", "l", "i", "gli", "le", "tutte le", "tutti i", "le mie", "i miei",
            "the", "my", "all", "all the",
            "les", "un", "une", "mes", "toutes les", "tous les",
            "der", "die", "das", "den", "dem", "meine", "alle",
            "el", "los", "las", "mis", "todas las", "todos los",
        )

        /** Schermo intero (chiude lo schermo diviso). */
        val FULL = listOf(
            "intero", "schermo intero", "a schermo intero", "unisci", "chiudi diviso", "chiudi schermo diviso",
            "chiudi lo schermo diviso", "un solo schermo",
            "full", "full screen", "fullscreen", "merge", "unsplit", "single screen", "one screen",
            "close split", "close split screen", "stop split screen", "exit split screen",
            "plein ecran", "en plein ecran", "ecran entier", "ecran complet", "fusionner", "fusionne", "un seul ecran",
            "fermer l ecran partage", "ferme l ecran partage", "fermer l ecran divise", "ferme l ecran divise",
            "vollbild", "ganzer bildschirm", "ganzen bildschirm", "zusammenfuhren", "ein bildschirm",
            "teilung beenden", "geteilten bildschirm schliessen", "geteilten bildschirm beenden",
            "pantalla completa", "pantalla entera", "unir", "una sola pantalla",
            "cerrar pantalla dividida", "cerrar la pantalla dividida", "cierra la pantalla dividida", "quitar pantalla dividida",
        )

        /** Schermo diviso. */
        val SPLIT = listOf(
            "dividi", "dividi schermo", "dividi lo schermo", "schermo diviso", "due app",
            "split", "split screen", "splitscreen", "two apps",
            "diviser", "divise", "diviser l ecran", "divise l ecran", "partager l ecran", "partage l ecran",
            "ecran partage", "ecran divise", "deux applis", "deux applications",
            "teilen", "teile", "bildschirm teilen", "teile den bildschirm", "geteilter bildschirm", "geteilten bildschirm", "zwei apps",
            "dividir", "divide", "dividir pantalla", "dividir la pantalla", "divide la pantalla", "pantalla dividida",
            "dos apps", "dos aplicaciones",
        )

        /** Parole facoltative davanti a un rapporto: "dividi sette a tre", "screen half and half". */
        val RATIO_PREFIX = SPLIT + ARTICLES + OPEN + listOf(
            "schermo", "rapporto", "a", "screen", "ratio", "at", "ecran", "rapport", "en",
            "bildschirm", "verhaltnis", "auf", "pantalla", "proporcion", "al",
        )

        /** Numeri dei rapporti, in cifre e a parole. */
        val NUMBER_OF: Map<String, Int> = buildMap {
            fun num(n: Int, vararg words: String) = words.forEach { put(it, n) }
            num(3, "3", "tre", "three", "trois", "drei", "tres")
            num(5, "5", "cinque", "five", "cinq", "funf", "cinco")
            num(7, "7", "sette", "seven", "sept", "sieben", "siete")
            num(30, "30", "trenta", "thirty", "trente", "dreissig", "treinta")
            num(50, "50", "cinquanta", "fifty", "cinquante", "funfzig", "cincuenta")
            num(70, "70", "settanta", "seventy", "soixante dix", "siebzig", "setenta")
        }

        /** Fra i due numeri: "sette a tre", "seven to three", "sieben zu drei"; "7:3" arriva come "7 3". */
        val RATIO_JOIN = listOf("a", "e", "su", "to", "and", "by", "x", "sur", "et", "zu", "und", "y")

        /** Meta' e meta'. */
        val HALF = listOf(
            "meta", "a meta", "meta e meta", "half", "half and half", "halves", "in half", "fifty fifty",
            "moitie", "a moitie", "moitie moitie", "en deux", "halb", "halbe", "halb halb", "halbe halbe", "halbiert",
            "mitad", "a la mitad", "mitad y mitad", "por la mitad",
        )

        val RATIOS = listOf(0.5f, 0.7f, 0.3f)

        val HOME = listOf(
            "home", "menu", "launcher", "torna al menu", "torna alla home", "schermata iniziale",
            "home screen", "go home", "main menu",
            "accueil", "ecran d accueil", "retour a l accueil", "menu principal",
            "startseite", "startbildschirm", "hauptmenu", "zum startbildschirm",
            "inicio", "pantalla de inicio", "volver al inicio", "ir al inicio",
        )

        val WIDGETS = listOf(
            "widget", "widgets", "cruscotto", "schermata widget", "schermata dei widget",
            "dashboard", "tableau de bord", "armaturenbrett",
        )

        val APPS = listOf(
            "app", "apps", "applicazioni", "applications", "application", "appli", "applis",
            "anwendungen", "aplicaciones", "app list", "liste des applis",
        )

        val BACK = listOf(
            "indietro", "torna indietro", "vai indietro",
            "back", "go back",
            "retour", "revenir", "reviens", "precedent", "en arriere",
            "zuruck", "geh zuruck", "gehe zuruck", "zuruckgehen",
            "atras", "volver", "vuelve", "volver atras", "ir atras", "regresar",
        )

        /** Lo schermo del telefono (pannello fisico): con un verbo per accenderlo o spegnerlo. */
        val PHONE_SCREEN = listOf(
            "schermo del telefono", "schermo del cellulare", "pannello",
            "phone screen", "phone display", "screen of the phone",
            "ecran du telephone", "ecran du portable", "ecran du mobile",
            "handybildschirm", "handy bildschirm", "bildschirm des handys", "handydisplay", "handy display",
            "display des handys", "telefonbildschirm",
            "pantalla del telefono", "pantalla del movil", "pantalla del celular",
        )
        val OFF_WORDS = setOf("spegni", "spegnere", "off", "eteins", "eteindre", "aus", "ausschalten", "apaga", "apagar")
        val ON_WORDS = setOf("accendi", "accendere", "on", "allume", "allumer", "ein", "an", "einschalten", "enciende", "encender")

        val ASSISTANT = listOf(
            "assistente", "gemini", "assistant", "google assistant", "assistente google",
            "assistant google", "assistent", "asistente", "asistente de google", "ok google", "hey google",
        )

        /** Lato del riquadro in fondo alla frase: "a destra", "on the right", "a droite", "rechts", "a la derecha". */
        val RIGHT = setOf("destra", "destro", "right", "droite", "droit", "rechts", "rechten", "rechte", "rechter", "derecha", "derecho")
        val LEFT = setOf("sinistra", "sinistro", "left", "gauche", "links", "linken", "linke", "linker", "izquierda", "izquierdo")
        val SIDE_FILLER = listOf(
            "a", "al", "alla", "sulla", "nella", "sul", "nel", "parte", "lato",
            "on", "to", "in", "the", "at",
            "sur", "la", "le", "du", "cote",
            "auf", "der", "die", "nach", "im",
            "en", "el", "lado", "hacia",
        )

        /** Parola "app" prima o dopo il nome: "apri l'app YouTube", "open the YouTube app". */
        val APP_WORDS = listOf("app", "applicazione", "application", "appli", "anwendung", "aplicacion")

        private fun alt(words: Collection<String>) = words.distinct().sortedByDescending { it.length }.joinToString("|")

        private val OPT_OPEN = "(?:(?:${alt(OPEN)}) )?"
        private val OPT_ARTICLES = "(?:(?:${alt(ARTICLES)}) )?"
        private fun command(targets: List<String>) = Regex("^$OPT_OPEN$OPT_ARTICLES(?:${alt(targets)})$")

        val FULL_RE = command(FULL)
        val SPLIT_RE = command(SPLIT)
        val HOME_RE = command(HOME)
        val WIDGETS_RE = command(WIDGETS)
        val APPS_RE = command(APPS)
        val BACK_RE = command(BACK)
        val ASSISTANT_RE = command(ASSISTANT)

        /** Gruppi: 1 e 2 i due numeri, 3 "meta'". */
        val RATIO_RE = Regex(
            "^(?:(?:${alt(RATIO_PREFIX)}) )*" +
                "(?:(${alt(NUMBER_OF.keys)})(?: (?:${alt(RATIO_JOIN)}))? (${alt(NUMBER_OF.keys)})|(${alt(HALF)}))$"
        )

        val OPEN_PREFIX_RE = Regex("^(?:${alt(OPEN)}) ")
        val OPEN_SUFFIX_RE = Regex(" (?:${alt(OPEN_LAST)})$")
        val SIDE_RE = Regex("(?: (?:${alt(SIDE_FILLER)}))* (${alt(RIGHT + LEFT)})(?: (?:seite|side|pane|lato))?$")
        val ARTICLE_PREFIX_RE = Regex("^(?:(?:${alt(ARTICLES)}) )+")
        val APP_WORD_PREFIX_RE = Regex("^(?:${alt(APP_WORDS)}) ")
        val APP_WORD_SUFFIX_RE = Regex(" (?:${alt(APP_WORDS)})$")
    }
}

/** Minuscole, senza accenti, ß -> ss, apostrofi/trattini/punteggiatura come spazi. */
internal fun voiceWords(s: String): String =
    Normalizer.normalize(s.lowercase().replace("ß", "ss").replace("œ", "oe").replace("æ", "ae"), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "")
        .replace(Regex("[^a-z0-9 ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
