package dev.openboxauto.car

import dev.openboxauto.TestStrings
import dev.openboxauto.car.VoiceCommand.*
import dev.openboxauto.radio.Station
import dev.openboxauto.smarthome.SmartAction
import dev.openboxauto.smarthome.SmartIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicePhrasesTest {
    private val tuner = "dev.openboxauto/Radio"
    private val installed = listOf("YouTube", "Maps", "Spotify", "Chrome", "Bussola", "La Repubblica", "Radio Garden", "Play Store", "Casa Mia Meteo")
        .map { VoiceApp("app/$it", it) } + VoiceApp(tuner, "Radio")

    private fun radio(name: String) = Station("id-$name", name, "https://x/$name")
    private fun button(name: String) = SmartAction("id-$name", name, SmartIcon.LIGHT, "https://example.com/x")

    private fun said(vararg heard: String, mine: List<Station> = emptyList(), buttons: List<SmartAction> = emptyList(),
                     fav: String? = null, apps: List<VoiceApp> = installed): VoiceCommand =
        VoicePhrases({ apps }, { buttons }, { listOf(VoicePlace("home"), VoicePlace("work"), VoicePlace("fav", listOfNotNull(fav))) }, { mine }, tuner)
            .understand(heard.toList())

    private fun all(expected: VoiceCommand, vararg phrases: String) = phrases.forEach { assertEquals(it, expected, said(it)) }
    private fun opens(app: String, vararg phrases: String, pane: Int? = null) = phrases.forEach { p ->
        val c = said(p)
        assertTrue("$p -> $c", c is OpenApp && c.app.label == app && c.pane == pane)
    }
    private fun looksFor(name: String, vararg phrases: String) = phrases.forEach { p ->
        assertEquals(p, FindStation(listOf(name), sure = true, everywhere = true), said(p))
    }

    // ---- quelli di sempre ----

    @Test fun `i comandi dello schermo non cambiano`() {
        all(Split(true), "dividi", "Schermo diviso", "split screen", "divise l'écran", "teile den Bildschirm", "pantalla dividida")
        all(Split(false), "schermo intero", "unisci", "full screen", "plein écran", "Vollbild", "pantalla completa")
        all(Ratio(0.7f), "sette a tre", "7:3", "dividi sette a tre", "seven to three", "sieben zu drei")
        all(Ratio(0.5f), "metà", "half and half", "moitié", "halb", "mitad")
        all(Home, "home", "vai a home", "menu", "torna alla home", "go home", "go to home", "accueil", "Startseite", "inicio")
        all(Widgets, "widget", "apri il cruscotto", "dashboard", "tableau de bord")
        all(Apps, "app", "mostra le app", "all the apps")
        all(Back, "indietro", "torna indietro", "go back", "retour", "zurück", "atrás", "precedent")
        all(PhonePanel(false), "spegni lo schermo del telefono", "turn off the phone screen", "éteins l'écran du téléphone")
        all(PhonePanel(true), "accendi lo schermo del telefono", "enciende la pantalla del móvil")
        all(Assistant, "assistente", "apri Gemini", "ok google")
    }

    @Test fun `le app si aprono come prima`() {
        opens("YouTube", "apri YouTube", "youtube", "metti you tube", "YouTube öffnen", "abre YouTube", "ouvre l'appli YouTube")
        opens("YouTube", "YouTube a destra", "open YouTube on the right", "YouTube rechts öffnen", pane = 1)
        opens("Maps", "vai a Maps", "apri Maps per favore")
        opens("Spotify", "metti Spotify", "metti spotifai", "mets Spotify", "pon Spotify")
        opens("La Repubblica", "apri la Repubblica")
        opens("Play Store", "play store")
        opens("Radio Garden", "radio garden", "metti Radio Garden", "apri radio gardn")
    }

    @Test fun `radio da sola apre la pagina Radio`() {
        opens("Radio", "radio", "apri la radio", "metti la radio", "start the radio", "pon la radio")
        opens("Radio", "radio a destra", pane = 1)
        opens("Radio", "metti la radio più forte") // il volume non lo tocca: come prima
    }

    @Test fun `i pulsanti della Domotica vengono prima`() {
        val b = listOf(button("Radio"), button("Luci casa"), button("Accendi la radio"), button("Benzinaio più vicino"))
        for (n in b) assertEquals(Smart(n), said(n.name, buttons = b))
        assertEquals(Smart(b[1]), said("attiva luci casa", buttons = b))
        assertEquals(RadioOff(true), said("spegni la radio", buttons = b)) // «Radio» potrebbe accendere: non e' il suo nome
        // Solo dalla frase capita meglio.
        assertEquals(Free, said("chissà", "luci casa", buttons = b))
    }

    @Test fun `il resto e' per l'assistente`() {
        all(Free, "", "che tempo fa domani", "chiama Mario", "quanto è alto il Monte Bianco", "portami in via Inventata 1", "portami a Casale", "take me to Inventedtown",
            "cerca auto usate", "find a parking", "a che ora chiude il benzinaio", "quanto costa la benzina", "chi ha inventato la radio", "alza il volume",
            "spegni la luce", "accendi le luci", "ferma la musica", "play some music", "suona Albachiara", "joue de la musique", "spiel Musik", "stop", "pausa",
            "ricorda di comprare il latte", "remember to buy milk", "wo ist der Bahnhof", "où est la gare", "prossima", "next", "metti musica", "accendi", "lavoro")
        // Da sola «casa» non e' una strada: apre un'app che comincia cosi', se c'e', come prima.
        assertEquals(Free, said("casa", apps = installed.filter { it.label == "Maps" }))
        opens("Casa Mia Meteo", "casa", "apri casa")
    }

    // ---- radio ----

    @Test fun `accendere, fermare e spegnere la radio`() {
        all(RadioOn, "accendi la radio", "riprendi la radio", "ascolta la radio", "turn on the radio", "turn the radio on", "play the radio", "radio on",
            "allume la radio", "écoute la radio", "Radio an", "mach das Radio an", "schalte das Radio ein", "Radio einschalten", "enciende la radio", "metti una radio")
        all(RadioOff(false), "ferma la radio", "metti in pausa la radio", "metti la radio in pausa", "stop the radio", "pause the radio", "arrête la radio",
            "mets la radio en pause", "stopp das Radio", "halte das Radio an", "para la radio", "pon la radio en pausa")
        all(RadioOff(true), "spegni la radio", "chiudi la radio", "turn off the radio", "turn the radio off", "radio off", "éteins la radio", "Radio aus",
            "mach das Radio aus", "schalte das Radio aus", "Radio ausschalten", "apaga la radio")
    }

    @Test fun `prossima stazione e precedente`() {
        all(RadioStep(1), "prossima stazione", "vai alla prossima stazione", "passa alla prossima radio", "stazione successiva", "cambia stazione", "cambia radio",
            "next station", "skip to the next station", "station suivante", "prochaine station", "change de station", "nächster Sender", "nächste Station",
            "Sender wechseln", "siguiente emisora", "emisora siguiente", "cambia de emisora")
        all(RadioStep(-1), "stazione precedente", "torna alla stazione precedente", "previous station", "go back to the previous station",
            "station précédente", "vorheriger Sender", "voriger Sender", "emisora anterior")
    }

    @Test fun `una radio per nome, detta radio`() {
        looksFor("radio deejay", "metti Radio Deejay", "radio deejay", "ascolta radio Deejay", "metti la radio Deejay", "fammi sentire Radio Deejay per favore",
            "metti la stazione Radio Deejay", "accendi radio Deejay", "avvia Radio Deejay", "metti Radio Deejay a destra", "sintonizza su Radio Deejay")
        looksFor("bbc radio 1", "play BBC Radio 1", "listen to BBC Radio 1", "tune to BBC Radio 1", "put on BBC Radio 1 please")
        looksFor("radio nova", "mets radio Nova", "écoute radio Nova", "mets-moi radio Nova s'il te plaît", "joue radio Nova")
        looksFor("radio hamburg", "spiele Radio Hamburg", "Radio Hamburg einschalten", "mach Radio Hamburg an", "schalte auf Radio Hamburg", "spiel Radio Hamburg bitte")
        looksFor("radio marca", "pon Radio Marca", "escucha radio Marca", "pon la emisora Radio Marca", "quiero escuchar Radio Marca")
        looksFor("kiss fm", "metti Kiss FM", "play Kiss FM")
        looksFor("105", "metti la stazione 105")
    }

    @Test fun `senza dire radio e' un forse`() {
        assertEquals(FindStation(listOf("deejay"), sure = false, everywhere = true), said("metti Deejay"))
        assertEquals(FindStation(listOf("virgin radio"), sure = false, everywhere = true), said("virgin radio"))
        // «Suona» e «play» sono di solito canzoni: solo fra le proprie.
        assertEquals(Free, said("play Queen"))
        assertEquals(Play(radio("Radio Queen")), said("play Queen", mine = listOf(radio("Radio Queen"))))
    }

    @Test fun `prima le proprie`() {
        val mine = listOf(radio("RTL 102.5"), radio("Radio Deejay"), radio("Radio Italia Anni 60"))
        assertEquals(Play(mine[1]), said("metti deejay", mine = mine))
        assertEquals(Play(mine[1]), said("radio dj", mine = mine))
        assertEquals(Play(mine[0]), said("metti RTL", mine = mine))
        assertEquals(Play(mine[0]), said("metti RTL 102.5", mine = mine))
        // Quella intesa puo' essere «Radio Italia», che non e' fra le proprie: si guarda anche l'elenco.
        assertEquals(FindStation(listOf("radio italia"), sure = true, everywhere = true), said("metti Radio Italia", mine = mine))
    }

    @Test fun `un'app con quel nome vince sulla radio`() {
        val spotify = listOf(radio("Radio Spotify"), radio("Maps"))
        assertTrue(said("metti Spotify", mine = spotify) is OpenApp)
        assertTrue(said("maps", mine = spotify) is OpenApp)
        val dj = listOf(VoiceApp("app/dj", "radio DEEJAY")) + installed // la pagina Radio e' l'ultima, come nell'app
        assertTrue(said("metti Radio Deejay", apps = dj, mine = listOf(radio("Radio Deejay"))) is OpenApp)
        // Un'app dal nome solo simile, invece, non ferma chi ha detto «metti radio ...».
        assertTrue(said("metti Radio Deejay Time", apps = dj) is FindStation)
        assertTrue(said("apri Radio Deejay Time", apps = dj) is OpenApp)
    }

    @Test fun `le altre ipotesi aiutano solo col nome`() {
        assertEquals(FindStation(listOf("radio zetta", "radio zeta"), sure = true, everywhere = true), said("metti radio zetta", "metti radio zeta", "metti la radio", "apri Maps"))
        assertTrue(said("metti spoti fai due", "metti spotify") is OpenApp)
        assertEquals(RadioOff(false), said("ferma la radia", "ferma la radio"))
    }

    // ---- destinazioni ----

    @Test fun `verso casa e lavoro`() {
        all(GoTo("home"), "portami a casa", "vai a casa", "torna a casa", "andiamo a casa", "naviga verso casa", "portami a casa mia", "verso casa", "indicazioni per casa",
            "take me home", "drive home", "navigate home", "take me to my house", "emmène-moi à la maison", "rentrer à la maison", "ramène-moi chez moi", "itinéraire vers la maison",
            "bring mich nach Hause", "nach Hause", "fahr nach Hause", "navigiere nach Hause", "llévame a casa", "ve a casa", "vamos a casa", "llévame a mi casa")
        all(GoTo("work"), "vai al lavoro", "portami al lavoro", "portami in ufficio", "take me to work", "go to work", "drive to the office", "va au travail", "emmène-moi au bureau",
            "fahr zur Arbeit", "bring mich zur Arbeit", "bring mich ins Büro", "ve al trabajo", "llévame a la oficina")
        all(GoTo("fav"), "portami al preferito", "take me to my favorite", "emmène-moi au favori", "bring mich zum Favoriten", "llévame al favorito")
    }

    @Test fun `il nome del Preferito`() {
        for (p in listOf("palestra", "vai in palestra", "portami in palestra", "portami alla Palestra", "naviga verso la palestra")) assertEquals(p, GoTo("fav"), said(p, fav = "Palestra"))
        for (p in listOf("casa al mare", "portami alla casa al mare", "vai a casa al mare")) assertEquals(p, GoTo("fav"), said(p, fav = "Casa al mare"))
        assertEquals(GoTo("home"), said("portami a casa", fav = "Casa al mare"))
        for (p in listOf("portami da nonna", "portami dalla nonna", "vai dalla nonna")) assertEquals(p, GoTo("fav"), said(p, fav = "Nonna"))
        assertEquals(GoTo("fav"), said("take me to Mum's", fav = "Mum’s"))
        // Un nome che contiene il Preferito non e' il Preferito.
        assertEquals(Free, said("portami in palestra a Inventopoli", fav = "Palestra"))
        assertEquals(Free, said("palestre aperte", fav = "Palestra"))
        // Un'app col suo nome resta quella di prima, da sola e con «vai a»; con «portami» si va.
        assertTrue(said("maps", fav = "Maps") is OpenApp)
        assertTrue(said("vai a maps", fav = "Maps") is OpenApp)
        assertEquals(GoTo("fav"), said("portami a maps", fav = "Maps"))
    }

    @Test fun `una destinazione vale solo dalla frase capita meglio`() = assertEquals(Free, said("portami a Casale", "portami a casa"))

    // ---- distributori ----

    @Test fun `distributori`() {
        all(Fuel(true), "distributore più economico", "il distributore più economico", "trova il distributore meno caro", "portami al distributore più economico",
            "distributore più economico qui vicino", "dov'è il distributore più conveniente", "benzinaio meno caro", "stazione di servizio più economica",
            "cheapest gas station", "take me to the cheapest gas station", "find the cheapest petrol station near me",
            "station-service la moins chère", "trouve la station-service la moins chère", "günstigste Tankstelle", "wo ist die billigste Tankstelle", "bring mich zur günstigsten Tankstelle",
            "gasolinera más barata", "llévame a la gasolinera más barata", "cuál es la gasolinera más económica")
        all(Fuel(false), "distributore più vicino", "portami al benzinaio più vicino", "vai al distributore più vicino", "dov'è il distributore più vicino", "nearest gas station",
            "where is the closest petrol station", "station-service la plus proche", "où est la station-service la plus proche", "nächste Tankstelle", "fahr zur nächsten Tankstelle",
            "gasolinera más cercana", "dónde está la gasolinera más próxima")
    }

    // ---- parcheggio ----

    @Test fun `parcheggio`() {
        all(FindCar, "dove ho parcheggiato", "dove ho parcheggiato la macchina", "dov'è la macchina", "dov'è la mia auto", "dove ho lasciato l'auto", "portami alla macchina",
            "torna alla macchina", "trova la mia macchina", "where did I park", "where is my car", "find my car", "take me to my car", "take me back to my car",
            "où je suis garé", "où est ma voiture", "où ai-je garé la voiture", "ramène-moi à ma voiture", "wo habe ich geparkt", "wo ist mein Auto", "wo steht mein Auto",
            "wo habe ich mein Auto abgestellt", "dónde he aparcado", "dónde está mi coche", "dónde he aparcado el coche", "llévame al coche")
        all(SaveParking, "ricorda il parcheggio", "salva il parcheggio", "ricorda dove ho parcheggiato", "remember where I parked", "save my parking spot",
            "enregistre ma place de parking", "merk dir den Parkplatz", "Parkplatz speichern", "guarda el aparcamiento", "recuerda dónde he aparcado")
    }

    // ---- quello che l'app promette ----

    @Test fun `ogni frase dell'elenco nell'app e' un comando`() {
        for (lang in listOf("it", "en", "fr", "de", "es")) {
            val text = TestStrings("strings_voice.xml", lang).byName.getValue("voice_help_text")
            // La parola «radio» e il titolo citati nelle spiegazioni non sono esempi.
            val phrases = Regex("[«“„][\\s\u00a0]?([^»”“]+?)[\\s\u00a0]?[»”“]").findAll(text).map { it.groupValues[1] }.filter { !it.equals("radio", true) }.toList()
            assertTrue("$lang: ${phrases.size}", phrases.size >= 15)
            for (p in phrases) assertNotEquals("$lang: $p", Free, said(p))
        }
    }

    @Test fun `i testi hanno gli stessi segnaposto in tutte le lingue`() {
        fun marks(lang: String) = TestStrings("strings_voice.xml", lang).byName.mapValues { (_, v) -> Regex("%\\d\\$\\w").findAll(v).map { it.value }.sorted().toList() }
        for (lang in listOf("it", "fr", "de", "es")) assertEquals(lang, marks("en"), marks(lang))
    }
}
