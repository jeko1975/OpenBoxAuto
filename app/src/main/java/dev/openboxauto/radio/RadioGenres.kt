package dev.openboxauto.radio

import dev.openboxauto.R
import java.text.Normalizer

/**
 * Le categorie della pagina Radio, nell'ordine delle schede. Radio Browser ha solo etichette libere, scritte da chi aggiunge
 * la stazione: si riconoscono le piu' comuni (anche nelle altre lingue dell'app), nelle etichette o nel nome.
 * Una stazione puo' stare in piu' categorie. Chi non ne ha nessuna passa da [Categorizer].
 */
enum class Genre(val label: Int, words: String) {
    NEWS(R.string.radio_g_news, "news|notizie|informazione|information|infos?|politica|politics|politik|talk|parole|speech|spoken word|attualita|" +
        "actualites?|noticias|nachrichten|giornale radio|radiogiornale|parlamento|cultura|culture|kultur|isoradio|podcast"),
    POP(R.string.radio_g_pop, "pop|hits?|top ?\\d+|adult contemporary|chr|charts?|mainstream|successi|tubes|exitos"),
    ITALIAN(R.string.radio_g_italian, "italian (pop|music|oldies|hits|classics?|songs)|(classic|pop|musica|canzoni|solo) italian[aoe]?|" +
        "solo musica italiana|italo ?pop|cantautori|napoletan[aei]|neomelodic[aio]"),
    OLDIES(R.string.radio_g_oldies, "(19)?[5-9]0 ?s?|(20)?00s|oldies|classic hits|greatest hits|retro|evergreens?|revival|nostalgia|vintage|gold|ricordi|migliori anni"),
    ROCK(R.string.radio_g_rock, "rock|metal|punk|grunge|indie|alternative|hardcore"),
    DANCE(R.string.radio_g_dance, "dance|house|techno|electronic[ao]?|electro|elektro|disco|eurodance|italodance|trance|edm|club|clubbing|minimal|" +
        "drum and bass|dubstep|synthwave"),
    RAP(R.string.radio_g_rap, "hip ?hop|rap|trap|urban|black|rnb|r b|reggaeton"),
    JAZZ(R.string.radio_g_jazz, "jazz|soul|funky?|blues|swing|bossa ?nova|motown"),
    RELAX(R.string.radio_g_relax, "chill ?out|chill|lounge|ambient|relax|relaxing|easy listening|smooth|soft|meditation|sleep|new age|love songs|ballads|wellness|romantic[ao]?"),
    CLASSICAL(R.string.radio_g_classical, "classical|classica|opera|lirica|klassik|classique|clasica|baroque|symphon(y|ic)|orchestral"),
    WORLD(R.string.radio_g_world, "latin[ao]?|salsa|bachata|folk|world( music)?|reggae|dub|ska|country|liscio|schlager|volksmusik|flamenco|tango|chanson|pizzica|taranta|tarantella"),
    SPORT(R.string.radio_g_sport, "sports?|sportiv[ao]|raisport|pentasport|calcio|football|soccer|fussball|deportes?|futbol"),
    FAITH(R.string.radio_g_faith, "christian|christlich|chretienne|catholic|cattolica|catolica|catholique|religious|religion|religios[ao]|gospel|spiritual|" +
        "radio maria|vatican[ao]?|church|chiesa|cristian[ao]|evangel(o|ic[ao]?)|bibbia|worship"),
    KIDS(R.string.radio_g_kids, "kids|children( s)?|bambini|infantil|enfants|kinder|disney"),
    OTHER(R.string.radio_g_other, "");

    private val match = if (words.isEmpty()) null else Regex("(?<![a-z0-9])(?:$words)(?![a-z0-9])")

    companion object {
        /** Reti italiane molto ascoltate che nell'elenco stanno senza etichette, o con un nome che inganna. */
        private val KNOWN = mapOf("rtl1025" to POP, "rtl1025best" to POP, "radio105" to POP, "radiodeejay" to POP, "radiocapital" to POP,
            "radiosubasio" to POP, "radiozeta" to POP, "radiobruno" to POP, "rds" to POP, "radioitalia" to ITALIAN)

        /** Minuscole, senza accenti e con spazi al posto dei segni; le frequenze (90.5) non sono anni. */
        private fun words(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase()
            .replace(FREQUENCY, " ").replace(SIGNS, " ").trim()
        private val MARKS = Regex("\\p{Mn}+")
        private val FREQUENCY = Regex("\\d+[.,]\\d+")
        private val SIGNS = Regex("[^a-z0-9]+")

        /** Quelle che la stazione dichiara da se', con le etichette o col nome; vuoto se non si capisce. */
        fun of(s: Station): Set<Genre> {
            val text = (listOf(s.name) + s.tags.split(',')).joinToString(" , ") { words(it) }
            val found = entries.filterTo(LinkedHashSet()) { it.match?.containsMatchIn(text) == true }
            KNOWN[RadioRules.plain(s.name)]?.let { found += it }
            return found
        }
    }
}

/**
 * Mette da solo ogni stazione nella sua categoria, a ogni elenco scaricato: le nuove non richiedono niente. Nell'ordine:
 * cio' che dichiara ([Genre.of]); se non dichiara niente, cio' che fa piu' della meta' delle radio con lo stesso sito, poi di
 * quelle con lo stesso nome di base ("Radio Norba" e "Radio Norba Music"); altrimenti [Genre.OTHER], cosi' nessuna resta nascosta.
 */
internal object Categorizer {
    /** Siti che ospitano radio di tutti: non dicono niente su chi ci sta. */
    internal val SHARED = setOf("facebook.com", "instagram.com", "youtube.com", "twitter.com", "x.com", "google.com", "linktr.ee", "wikipedia.org",
        "tunein.com", "radio.it", "radio.net", "radio.garden", "streema.com", "onlineradiobox.com", "zeno.fm", "xdevel.com", "fluidstream.net",
        "fluidstream.it", "newradio.it", "listen2myradio.com", "caster.fm", "radioking.com", "airtime.pro", "github.com", "t.me")
    /** Un sito con piu' radio di cosi' e' un catalogo, non un gruppo. */
    private const val GROUP = 40
    private const val CORE = 4

    fun sort(all: List<Station>): List<Set<Genre>> {
        val own = all.map(Genre::of)
        val sites = HashMap<String, MutableList<Int>>()
        val names = java.util.TreeMap<String, MutableList<Int>>()
        val cores = all.map { RadioRules.plain(it.name).replace("radio", "") }
        all.forEachIndexed { i, s ->
            if (s.site.isNotEmpty() && SHARED.none { s.site == it || s.site.endsWith(".$it") }) sites.getOrPut(s.site) { ArrayList() } += i
            if (own[i].isNotEmpty() && cores[i].length >= CORE) names.getOrPut(cores[i]) { ArrayList() } += i
        }
        return all.mapIndexed { i, s ->
            own[i].ifEmpty { most(sites[s.site].orEmpty().takeIf { it.size <= GROUP }.orEmpty().map { own[it] }) }
                .ifEmpty { most(kin(cores[i], names).map { own[it] }) }
                .ifEmpty { setOf(Genre.OTHER) }
        }
    }

    /** Quelle il cui nome comincia con questo, o con cui questo comincia. */
    private fun kin(core: String, names: java.util.TreeMap<String, MutableList<Int>>): List<Int> {
        if (core.length < CORE) return emptyList()
        val longer = names.tailMap(core).entries.takeWhile { it.key.startsWith(core) }.flatMap { it.value }
        return longer + (CORE until core.length).flatMap { names[core.take(it)].orEmpty() }
    }

    /** Le categorie di piu' della meta' di chi ne ha una. */
    private fun most(others: List<Set<Genre>>): Set<Genre> {
        val known = others.filter { it.isNotEmpty() }
        return known.flatten().groupingBy { it }.eachCount().filterValues { it * 2 > known.size }.keys
    }
}

/** L'elenco di un paese gia' diviso per la pagina. [all]: prima le piu' ascoltate, e cosi' dentro ogni categoria. */
class StationList(val all: List<Station>) {
    val popular: List<Station> = all.take(POPULAR)
    val byName: List<Station> = all.map { RadioRules.plain(it.name) to it }.sortedBy { it.first }.map { it.second }
    /** Solo le categorie con qualcosa dentro, nell'ordine delle schede. */
    val byGenre: Map<Genre, List<Station>> = java.util.TreeMap<Genre, MutableList<Station>>().apply {
        Categorizer.sort(all).forEachIndexed { i, found -> for (g in found) getOrPut(g) { ArrayList() }.add(all[i]) }
    }

    companion object { const val POPULAR = 50 }
}
