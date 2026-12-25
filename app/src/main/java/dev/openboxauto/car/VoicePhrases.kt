package dev.openboxauto.car

import dev.openboxauto.radio.RadioVoice
import dev.openboxauto.radio.Station
import dev.openboxauto.smarthome.SmartAction
import dev.openboxauto.smarthome.SmartRules
import java.text.Normalizer

/** Un'app che si puo' chiamare a voce. */
internal data class VoiceApp(val component: String, val label: String)

/** Una destinazione: [names] sono i nomi dati dall'utente; quelli soliti (casa, lavoro...) li sa gia' [VoicePhrases]. */
internal data class VoicePlace(val id: String, val names: List<String> = emptyList())

/** Che cosa si e' chiesto. */
internal sealed interface VoiceCommand {
    data class Split(val on: Boolean) : VoiceCommand
    data class Ratio(val ratio: Float) : VoiceCommand
    data object Home : VoiceCommand
    data object Widgets : VoiceCommand
    data object Apps : VoiceCommand
    data object Back : VoiceCommand
    data class PhonePanel(val on: Boolean) : VoiceCommand
    data object Assistant : VoiceCommand
    data class Smart(val action: SmartAction) : VoiceCommand
    data class OpenApp(val pane: Int?, val app: VoiceApp) : VoiceCommand

    data object RadioOn : VoiceCommand
    /** [close]: spenta del tutto; se no in pausa. */
    data class RadioOff(val close: Boolean) : VoiceCommand
    data class RadioStep(val by: Int) : VoiceCommand
    /** Una radio fra le proprie, sicura. */
    data class Play(val station: Station) : VoiceCommand
    /**
     * Una radio da cercare: [names] sono le ipotesi. [sure]: si e' detto «radio», e se non c'e' si dice; se no la frase
     * torna all'assistente. [everywhere]: anche nell'elenco dei paesi scelti, non solo fra le proprie.
     */
    data class FindStation(val names: List<String>, val sure: Boolean, val everywhere: Boolean) : VoiceCommand

    /** Verso la destinazione [id] di Destinazioni. */
    data class GoTo(val id: String) : VoiceCommand
    data class Fuel(val cheapest: Boolean) : VoiceCommand
    data object FindCar : VoiceCommand
    data object SaveParking : VoiceCommand

    /** Nessun comando: la frase e' per l'assistente AI. */
    data object Free : VoiceCommand
}

/**
 * Dalla frase al comando, senza Android (test: VoicePhrasesTest). Le parole chiave valgono in tutte e cinque le lingue
 * dell'app insieme, e si confrontano dopo [voiceWords].
 *
 * L'ordine conta: i comandi dello schermo, il nome esatto di un pulsante della Domotica, il nome esatto di un'app, poi
 * radio, distributori, parcheggio e destinazioni, e per ultime le app dal nome somigliante. Cosi' «radio» da sola apre
 * la pagina Radio, «vai a home» la schermata iniziale e «metti Spotify» l'app, anche con una radio dal nome simile.
 */
internal class VoicePhrases(
    private val apps: () -> List<VoiceApp>,
    private val smart: () -> List<SmartAction> = { emptyList() },
    private val places: () -> List<VoicePlace> = { DEFAULT_PLACES },
    /** Le radio proprie: preferite e ultima ascoltata. */
    private val stations: () -> List<Station> = { emptyList() },
    /** La pagina Radio fra le [apps]. */
    private val tuner: String = "",
) {
    /** Prova le ipotesi del riconoscimento nell'ordine; la prima che e' un comando vince. */
    fun understand(heard: List<String>): VoiceCommand {
        val said = heard.map { voiceWords(it).replace(POLITE_RE, "") }
        var maybe: VoiceCommand? = null
        said.forEachIndexed { i, t ->
            val c = if (t.isBlank()) null else command(t, i == 0)
            when {
                c == null -> {}
                c !is VoiceCommand.FindStation -> return c
                // Le altre ipotesi servono solo per il nome: «zetta» e «zeta».
                c.sure -> return c.copy(names = said.drop(i).mapNotNull { station(it)?.takeIf { s -> s.sure }?.name }.distinct())
                maybe == null -> maybe = c
            }
        }
        return maybe ?: VoiceCommand.Free
    }

    /** [first]: l'ipotesi piu' sicura. Fra le altre puo' esserci «accendi» al posto di «spegni», o «casa» per «Casale». */
    private fun command(t: String, first: Boolean): VoiceCommand? {
        screen(t)?.let { return it }
        if (first) SmartRules.match(t, smart(), ::voiceWords)?.let { return VoiceCommand.Smart(it) }
        val app = app(t)
        if (app?.exact == true) return app.command
        radio(t)?.let { return it }
        fuelOrCar(t)?.let { return it }
        if (first) place(t)?.let { return VoiceCommand.GoTo(it) }

        val radio = station(t) ?: return app?.command
        // «Apri» e' per le app: vince una dal nome somigliante, se non e' solo la pagina Radio.
        if (radio.opens && app != null && app.command.app.component != tuner) return app.command
        if (radio.sure || first) {
            val mine = RadioVoice.pick(radio.name, stations(), RadioVoice.Tier.FREQUENCY)
            if (mine is RadioVoice.One) return VoiceCommand.Play(mine.station)
        }
        if (radio.sure) return VoiceCommand.FindStation(listOf(radio.name), sure = true, everywhere = true)
        if (app != null) return app.command
        if (!first || (radio.music && RadioVoice.pick(radio.name, stations()) == RadioVoice.None)) return null
        return VoiceCommand.FindStation(listOf(radio.name), sure = false, everywhere = !radio.music)
    }

    // ---- schermo ----

    private fun screen(t: String): VoiceCommand? {
        when {
            FULL_RE.matches(t) -> return VoiceCommand.Split(false)
            SPLIT_RE.matches(t) -> return VoiceCommand.Split(true)
        }
        ratioOf(t)?.let { return VoiceCommand.Ratio(it) }
        when {
            HOME_RE.matches(t) -> return VoiceCommand.Home
            WIDGETS_RE.matches(t) -> return VoiceCommand.Widgets
            APPS_RE.matches(t) -> return VoiceCommand.Apps
            BACK_RE.matches(t) -> return VoiceCommand.Back
            PHONE_SCREEN.any { t.contains(it) } -> {
                val words = t.split(' ').toSet()
                when {
                    words.any { it in OFF_WORDS } -> return VoiceCommand.PhonePanel(false)
                    words.any { it in ON_WORDS } -> return VoiceCommand.PhonePanel(true)
                }
            }
            ASSISTANT_RE.matches(t) -> return VoiceCommand.Assistant
        }
        return null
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

    // ---- app ----

    private class AppFound(val command: VoiceCommand.OpenApp, val exact: Boolean)

    /** "apri X [a destra|a sinistra]", "open X on the right", "X rechts öffnen"... */
    private fun app(t: String): AppFound? {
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
        val list = apps().map { voiceWords(it.label) to it }
        val (app, score) = named(rest, list) ?: bare.takeIf { it != rest }?.let { named(it, list) } ?: return null
        return AppFound(VoiceCommand.OpenApp(pane, app), score >= EXACT)
    }

    /** L'app il cui nome somiglia di piu', con quanto somiglia, o null. */
    private fun named(name: String, apps: List<Pair<String, VoiceApp>>): Pair<VoiceApp, Double>? {
        if (name.length < 2) return null
        var best: VoiceApp? = null
        var bestScore = 0.0
        for ((label, a) in apps) {
            val score = when {
                label == name -> 1.0
                label.replace(" ", "") == name.replace(" ", "") -> EXACT
                label.startsWith(name) || name.startsWith(label) -> 0.9
                else -> likeness(label, name)
            }
            if (score > bestScore) { bestScore = score; best = a }
        }
        return best?.takeIf { bestScore >= 0.75 }?.let { it to bestScore }
    }

    // ---- radio ----

    private fun radio(t: String): VoiceCommand? = when {
        RADIO_PAUSE_RE.any { it.matches(t) } -> VoiceCommand.RadioOff(close = false)
        RADIO_OFF_RE.any { it.matches(t) } -> VoiceCommand.RadioOff(close = true)
        RADIO_ON_RE.any { it.matches(t) } -> VoiceCommand.RadioOn
        RADIO_NEXT_RE.matches(t) -> VoiceCommand.RadioStep(1)
        RADIO_PREVIOUS_RE.matches(t) -> VoiceCommand.RadioStep(-1)
        else -> null
    }

    /** Il nome di una radio detto nella frase. [music]: verbo che si usa di piu' per le canzoni; [opens]: verbo per le app. */
    private class Asked(val name: String, val sure: Boolean, val music: Boolean, val opens: Boolean)

    private fun station(t: String): Asked? {
        var rest = SIDE_RE.find(t)?.takeIf { ' ' in it.value.trim() }?.let { t.substring(0, it.range.first) } ?: t
        var verb: Regex? = null
        for (re in listOf(LISTEN_RE, MUSIC_RE, STATION_OPEN_RE, SWITCH_RE)) {
            val m = re.find(rest) ?: continue
            verb = re
            rest = rest.substring(m.range.last + 1)
            break
        }
        if (verb == SWITCH_RE || verb == null) SWITCH_LAST_RE.find(rest)?.let { rest = rest.substring(0, it.range.first); verb = SWITCH_RE }
        rest = rest.replace(ARTICLE_PREFIX_RE, "")
        val noun = STATION_NOUN_RE.find(rest)?.also { rest = rest.substring(it.range.last + 1) }
        val words = rest.split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > MAX_NAME_WORDS || LOUDER_RE.containsMatchIn(rest)) return null
        if (words.all { it in RADIO_WORDS }) return null
        val radio = noun != null || words.any { it in RADIO_WORDS }
        // Senza un verbo vale solo se comincia con «radio»; «kiss fm» e' un forse.
        val sure = radio && (verb != null || noun != null || words[0] == "radio")
        if (!sure && verb == null && !(words.last() in RADIO_WORDS && words.size <= 4)) return null
        if (!sure && (verb == STATION_OPEN_RE || verb == SWITCH_RE || rest.length < 3 || words.all { it in NOT_A_NAME })) return null
        return Asked(rest, sure, verb == MUSIC_RE, verb == STATION_OPEN_RE)
    }

    // ---- distributori e parcheggio ----

    private fun fuelOrCar(t: String): VoiceCommand? = when {
        FUEL_CHEAP_RE.any { it.matches(t) } -> VoiceCommand.Fuel(cheapest = true)
        FUEL_NEAR_RE.any { it.matches(t) } -> VoiceCommand.Fuel(cheapest = false)
        SAVE_PARKING_RE.matches(t) -> VoiceCommand.SaveParking
        FIND_CAR_RE.any { it.matches(t) } -> VoiceCommand.FindCar
        else -> null
    }

    // ---- destinazioni ----

    /** «Portami a casa», «vai al lavoro», o il nome del Preferito anche da solo. Solo nomi uguali: «casale» non e' casa. */
    private fun place(t: String): String? {
        val list = places()
        val given = list.flatMap { p -> p.names.map { name(it) to p.id } }.filter { it.first.length >= 2 }
        given.firstOrNull { (n, id) -> id == FAVORITE && n.length >= 3 && n == name(t) }?.let { return it.second }
        val rest = GO_RE.find(t)?.let { t.substring(it.range.last + 1) } ?: return null
        val said = listOf(rest, rest.replace(PLACE_FILLER_RE, "")).filter { it.isNotEmpty() }
        said.forEach { s -> given.firstOrNull { it.first == name(s) }?.let { return it.second } }
        return said.firstNotNullOfOrNull { s -> PLACES.entries.firstOrNull { s in it.value }?.key }?.takeIf { id -> list.any { it.id == id } }
    }

    /** Il nome di un posto senza articolo e tutto attaccato. */
    private fun name(s: String) = voiceWords(s).replace(ARTICLE_PREFIX_RE, "").replace(" ", "")

    internal companion object {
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

        fun alt(words: Collection<String>) = words.distinct().sortedByDescending { it.length }.joinToString("|")

        val OPT_OPEN = "(?:(?:${alt(OPEN)}) )?"
        val OPT_ARTICLES = "(?:(?:${alt(ARTICLES)}) )?"
        fun command(targets: List<String>) = Regex("^$OPT_OPEN$OPT_ARTICLES(?:${alt(targets)})$")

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

        // ---- radio, distributori, parcheggio e destinazioni ----

        const val EXACT = 0.98
        const val FAVORITE = "fav"
        val DEFAULT_PLACES = listOf(VoicePlace("home"), VoicePlace("work"), VoicePlace(FAVORITE))

        private fun any(vararg words: String) = "(?:${alt(words.asList())})"
        private fun phrase(pattern: String) = Regex("^$pattern$")

        /** In fondo alla frase, e non cambia niente. */
        val POLITE_RE = Regex(" (?:per favore|per piacere|grazie|please|thanks|thank you|s il te plait|s il vous plait|merci|bitte|danke|por favor|gracias)$")

        private val RADIO = "(?:(?:${alt(ARTICLES)}) )?(?:mia |my |ma |mein |mi )?(?:web ?|internet ?)?radio"

        val RADIO_ON_RE = listOf(
            phrase(any("accendi", "riaccendi", "riprendi", "riattiva", "ascolta", "ascoltiamo", "fammi ascoltare", "fammi sentire", "suona", "metti una",
                "turn on", "switch on", "put on", "play", "resume", "listen to",
                "allume", "allumer", "rallume", "reprends", "ecoute", "ecouter", "mets en marche",
                "spiele", "spiel", "hore",
                "enciende", "encender", "escucha", "escuchar", "reanuda", "pon en marcha") + " $RADIO"),
            phrase("(?:turn|switch) $RADIO (?:back )?on"),
            phrase("(?:mach|mache|schalt|schalte) $RADIO (?:wieder )?(?:an|ein)"),
            phrase("$RADIO (?:on|an|ein|einschalten|anschalten|anmachen|accesa)"),
        )

        val RADIO_PAUSE_RE = listOf(
            phrase(any("ferma", "fermare", "stoppa", "stop", "interrompi", "pausa", "metti in pausa", "pause",
                "arrete", "arreter", "mets en pause", "stoppe", "stopp", "pausiere", "para", "parar", "deten", "detener", "pon en pausa") +
                "(?: a| alla| de| a la)? $RADIO"),
            phrase("(?:metti|mets|pon|put) $RADIO (?:in|en|on) (?:pausa|pause)"),
            phrase("halte $RADIO an"),
            phrase("$RADIO (?:in pausa|stop|stopp|stoppen|anhalten|pause|pausa|pausieren|en pause|en pausa)"),
        )

        val RADIO_OFF_RE = listOf(
            phrase(any("spegni", "spegnere", "chiudi", "turn off", "switch off", "close", "eteins", "eteindre", "coupe", "couper", "ferme",
                "beende", "apaga", "apagar", "quita", "cierra") + " $RADIO"),
            phrase("(?:turn|switch) $RADIO off"),
            phrase("(?:mach|mache|schalt|schalte) $RADIO (?:aus|ab)"),
            phrase("$RADIO (?:off|aus|ausschalten|ausmachen|beenden|spenta)"),
        )

        private val STATION = any("stazione", "stazione radio", "radio", "emittente", "station", "radio station", "station de radio",
            "sender", "radiosender", "emisora", "emisora de radio", "estacion de radio", "estacion")
        private val MOVE = "$OPT_OPEN(?:passa |torna |skip |go back |zuruck |pasa |vuelve )?(?:alla |to |zum |zur |a )?$OPT_ARTICLES"
        val RADIO_NEXT_RE = phrase("$MOVE(?:" +
            any("prossima", "successiva", "next", "prochaine", "nachste", "nachster", "nachsten", "nachstes", "siguiente", "proxima") + " $STATION|" +
            "$STATION " + any("successiva", "seguente", "dopo", "suivante", "siguiente") + "|" +
            any("cambia", "change", "change de", "change la", "change the", "cambia de", "cambia la", "cambiar de") + " $STATION|" +
            any("sender", "radiosender") + " wechseln)")
        val RADIO_PREVIOUS_RE = phrase("$MOVE(?:" +
            any("precedente", "previous", "vorherige", "vorheriger", "vorherigen", "voriger", "vorige", "vorigen", "anterior") + " $STATION|" +
            "$STATION " + any("precedente", "di prima", "d avant", "anterior") + ")")

        // I verbi davanti al nome di una radio.
        private fun lead(vararg words: String) = Regex("^${any(*words)} ")
        val LISTEN_RE = lead("metti", "mettimi", "metti su", "mettere", "ascolta", "ascoltare", "ascoltiamo", "fammi ascoltare", "fammi sentire", "voglio ascoltare",
            "sintonizza", "sintonizza su", "sintonizzati su", "sintonizzati sulla",
            "put on", "listen to", "tune to", "tune into", "tune in to", "i want to listen to",
            "mets", "mets moi", "mettre", "ecoute", "ecouter", "je veux ecouter",
            "hore", "horen",
            "pon", "ponme", "poner", "escucha", "escuchar", "quiero escuchar", "sintoniza")
        val MUSIC_RE = lead("suona", "suonami", "riproduci", "play", "joue", "jouer", "spiel", "spiele", "spiel mir", "reproduce", "reproducir", "toca")
        /** Quelli delle app: valgono solo se poi si dice «radio». */
        val STATION_OPEN_RE = lead("apri", "avvia", "lancia", "fai partire", "open", "launch", "start", "run", "ouvre", "lance", "demarre",
            "offne", "starte", "abre", "inicia", "lanza", "arranca")
        val SWITCH_RE = lead("accendi", "turn on", "switch on", "switch to", "allume", "mach", "mache", "schalt", "schalte", "schalt auf", "schalte auf",
            "wechsle zu", "enciende", "cambia a", "passa a", "passe a")
        val SWITCH_LAST_RE = Regex(" ${any("an", "ein", "einschalten", "anmachen", "spielen", "abspielen", "horen", "on")}$")
        val STATION_NOUN_RE = Regex("^(?:stazione|emittente|(?:radio )?station|sender|radiosender|emisora|estacion) (?:(?:di |de )(?=radio ))?(?=.)")
        val RADIO_WORDS = setOf("radio", "fm", "webradio")
        const val MAX_NAME_WORDS = 7
        /** «Metti la radio piu' forte»: e' il volume, non una stazione. */
        val LOUDER_RE = Regex("(?:^| )(?:volume|volumen|lautstarke|louder|quieter|lauter|leiser|up|down|(?:piu|meno) (?:alta|bassa|forte|piano)|" +
            "(?:plus|moins) (?:fort|haut|bas)|(?:mas|menos) (?:alta|alto|baja|bajo|fuerte))$")
        /** Dopo «metti» non sono il nome di una radio. */
        val NOT_A_NAME = setOf("musica", "music", "musique", "musik", "un", "una", "uno", "po", "di", "della", "the", "some", "de", "la", "du", "des", "etwas",
            "canzone", "canzoni", "song", "songs", "chanson", "chansons", "lied", "lieder", "cancion", "canciones", "video", "notizie", "news", "noticias",
            "nachrichten", "infos", "pausa", "pause", "in", "en", "on", "auf", "mappa", "map", "navigatore")

        // Distributori.
        private val PUMP = any("distributore", "distributore di benzina", "distributore di carburante", "benzinaio", "stazione di servizio", "pompa di benzina",
            "gas station", "petrol station", "fuel station", "filling station", "service station",
            "station service", "station essence", "pompe a essence", "tankstelle", "gasolinera", "gasolineria", "estacion de servicio")
        private val CHEAP = any("piu economico", "piu economica", "piu conveniente", "meno caro", "meno cara", "piu a buon mercato", "col prezzo piu basso", "con il prezzo piu basso",
            "cheapest", "least expensive", "moins chere", "la moins chere", "plus economique", "la plus economique", "moins cher",
            "gunstigste", "gunstigsten", "billigste", "billigsten", "preiswerteste", "preiswertesten",
            "mas barata", "mas barato", "mas economica", "mas economico")
        private val NEAR = any("piu vicino", "piu vicina", "piu vicino a me", "nearest", "closest", "plus proche", "la plus proche", "plus pres", "la plus pres", "nachste", "nachsten", "nachstgelegene", "nachstgelegenen",
            "mas cercana", "mas cercano", "mas proxima", "mas proximo")
        private val HERE = any("qui vicino", "vicino a me", "in zona", "qui intorno", "nei dintorni", "near me", "nearby", "around here", "near here",
            "pres d ici", "pres de moi", "autour de moi", "in der nahe", "in meiner nahe", "cerca de aqui", "cerca de mi", "cerca")
        /** Come si va da qualche parte. */
        private val GO = listOf(
            "portami", "mi porti", "riportami", "vai", "andiamo", "torna", "torniamo", "naviga", "guidami", "accompagnami", "voglio andare", "indicazioni", "navigazione",
            "take me", "take me back", "bring me", "drive", "drive me", "navigate", "go", "let s go", "i want to go", "directions", "head",
            "emmene moi", "amene moi", "ramene moi", "conduis moi", "va", "aller", "on va", "allons", "rentre", "rentrer", "rentrons", "navigue", "naviguer", "itineraire", "je veux aller",
            "bring mich", "bringe mich", "fahr", "fahre", "fahr mich", "fahren wir", "navigiere", "navigier", "navigation", "route", "geh", "gehe", "ich will",
            "llevame", "ve", "vamos", "ir", "volver", "vuelve", "navega", "navegar", "guiame", "conduceme", "ruta", "indicaciones", "quiero ir",
        )
        private val TO = listOf("a", "al", "alla", "all", "allo", "ai", "da", "dal", "dalla", "dall", "in", "nel", "nella", "verso", "verso il", "per", "fino a", "fino al",
            "to", "to the", "towards", "for", "au", "a la", "a l", "chez", "vers", "jusqu a", "jusqu au", "pour", "dans", "sur",
            "nach", "zu", "zur", "zum", "ins", "in die", "in den", "auf", "hacia", "hasta", "para")
        private val FIND = any("trova", "trovami", "cerca", "cercami", "mostra", "mostrami", "dov e", "dove e", "dove si trova", "qual e", "quale", "dimmi", "indicami",
            "find", "find me", "show", "show me", "where is", "where s", "what is", "what s", "which is", "search for", "look for", "locate",
            "trouve", "trouve moi", "cherche", "cherche moi", "ou est", "ou se trouve", "quelle est", "montre moi",
            "finde", "finde mir", "suche", "such", "zeig", "zeig mir", "zeige mir", "wo ist", "was ist", "welche ist",
            "encuentra", "encuentrame", "busca", "buscame", "donde esta", "cual es", "muestrame", "ensename")
        private val ASK = "(?:(?:$FIND|(?:${alt(GO)})(?: (?:${alt(TO)}))?) )?$OPT_ARTICLES"
        val FUEL_CHEAP_RE = listOf(phrase("$ASK$PUMP(?: $HERE)? $CHEAP(?: $HERE)?"), phrase("$ASK$CHEAP $PUMP(?: $HERE)?"))
        val FUEL_NEAR_RE = listOf(phrase("$ASK$PUMP $NEAR"), phrase("$ASK$NEAR $PUMP(?: $HERE)?"))

        // Parcheggio. L'auto vuole l'articolo o «mia»: «cerca auto» e' un'altra cosa.
        private val CAR = "(?:(?:la|l|il|the|my|ma|the|das|mein|meine|meinem|dem|zum|el|mi|al) )+(?:mia |mio )?(?:macchina|auto|automobile|car|voiture|bagnole|wagen|coche|carro)"
        private val LEFT_IT = any("dove ho parcheggiato", "dove ho lasciato", "dove ho messo", "dov e parcheggiata", "dove e parcheggiata",
            "where did i park", "where did i leave", "where have i parked", "where i parked", "where i left", "where is parked",
            "ou ai je gare", "ou j ai gare", "ou est ce que j ai gare", "ou ai je laisse", "ou j ai laisse", "ou est ce que j ai laisse", "ou est garee",
            "donde he aparcado", "donde aparque", "donde he dejado", "donde deje", "donde he estacionado", "donde estacione", "donde esta aparcado")
        val FIND_CAR_RE = listOf(
            phrase("$LEFT_IT $CAR"),
            phrase(any("dove ho parcheggiato", "dove abbiamo parcheggiato", "where did i park", "where have i parked", "where am i parked", "where i parked",
                "ou je suis gare", "ou suis je gare", "ou me suis je gare", "ou est ce que je suis gare", "ou ai je gare", "ou j ai gare",
                "donde he aparcado", "donde aparque", "donde he estacionado", "donde estacione", "donde estoy aparcado")),
            phrase("wo (?:habe|hab) ich (?:$CAR )?(?:geparkt|abgestellt|gelassen)"),
            phrase("(?:$FIND|dove sta|wo steht) $CAR"),
            phrase("(?:${alt(GO)})(?: (?:a|alla|all|verso|to|back to|vers|zu|zum|hasta|hacia))? $CAR"),
            phrase("(?:${alt(GO)}) (?:all auto|alla macchina|alla mia macchina|alla mia auto|zum auto|al coche|al carro)"),
        )
        private val KEEP = any("ricorda", "ricordati", "memorizza", "salva", "segna", "segnati", "remember", "save", "store", "mark",
            "memorise", "enregistre", "retiens", "sauvegarde", "note", "merk dir", "merke dir", "merke", "speicher", "speichere",
            "recuerda", "guarda", "memoriza", "apunta")
        private val PARKING = any("parcheggio", "posto auto", "posto della macchina", "posizione della macchina", "posizione dell auto", "parking", "parking spot", "parking place", "parking space",
            "parking location", "place", "place de parking", "stationnement", "parkplatz", "parkposition", "aparcamiento", "estacionamiento")
        val SAVE_PARKING_RE = phrase("(?:$KEEP (?:(?:questo|this|cette|ce|diesen|este|mio|mon|ma|my|meinen|mi|den) )?$OPT_ARTICLES$PARKING|" +
            "$KEEP (?:$LEFT_IT $CAR|dove ho parcheggiato|where i parked|where i m parked|ou je suis gare|ou j ai gare|wo ich (?:$CAR )?(?:geparkt habe|parke|stehe)|donde he aparcado|donde aparque)|" +
            "parkplatz (?:merken|speichern))")

        /** «Verso casa», «portami al», «take me to»: poi viene il posto. */
        val GO_RE = Regex("^(?:${alt(GO + listOf("verso", "nach"))}) ")
        val PLACE_FILLER_RE = Regex("^(?:(?:${alt(TO)}) )?(?:(?:${alt(ARTICLES + listOf("mio", "mia", "mi", "mon", "ma", "mein", "meiner", "our", "il mio", "la mia"))}) )*")
        /** Come si chiamano da sole le tre destinazioni, nelle cinque lingue. */
        val PLACES: Map<String, Set<String>> = mapOf(
            "home" to setOf("casa", "casa mia", "casa nostra", "home", "house", "my place", "maison", "domicile", "chez moi", "chez nous",
                "hause", "zu hause", "zuhause", "nach hause", "heim", "daheim"),
            "work" to setOf("lavoro", "ufficio", "work", "office", "travail", "boulot", "bureau", "arbeit", "buro", "arbeitsplatz", "trabajo", "oficina"),
            FAVORITE to setOf("preferito", "preferita", "posto preferito", "destinazione preferita", "favorite", "favourite", "favorite place", "favourite place",
                "favori", "lieu favori", "favorit", "favoriten", "lieblingsort", "favorito", "lugar favorito"),
        )
    }
}

/** Minuscole, senza accenti, ß -> ss, apostrofi/trattini/punteggiatura come spazi. */
internal fun voiceWords(s: String): String =
    Normalizer.normalize(s.lowercase().replace("ß", "ss").replace("œ", "oe").replace("æ", "ae"), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "")
        .replace(Regex("[^a-z0-9 ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

/** Quanto si somigliano due nomi: 1 uguali, 0 niente in comune. */
internal fun likeness(a: String, b: String): Double {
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
    return 1.0 - prev[b.length].toDouble() / maxOf(a.length, b.length, 1)
}
