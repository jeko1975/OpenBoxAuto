package dev.openboxauto.radio

import dev.openboxauto.car.likeness
import dev.openboxauto.car.voiceWords

/**
 * Quale radio e' quella chiamata a voce, senza Android (test: RadioVoiceTest). Si guarda dal nome piu' uguale al meno
 * uguale ([Tier]) e ci si ferma al primo gradino con qualcosa: se li' ce n'e' piu' d'una non si indovina ([Several]).
 */
internal object RadioVoice {
    /** Quanto si somigliano, dal migliore. */
    enum class Tier {
        /** Lo stesso nome. */
        SAME,
        /** Uguale con «radio» davanti: «deejay» e «Radio Deejay». */
        RADIO,
        /** Uguale senza «radio», «FM» e simili, ovunque siano. */
        CORE,
        /** Uguale senza la frequenza, se non la si e' detta: «rtl» e «RTL 102.5». */
        FREQUENCY,
        /** Comincia cosi': «virgin radio» e «Virgin Radio Italy». */
        START,
        /** Ha tutte quelle parole, sparse. */
        WORDS,
        /** Detta o capita male, coi numeri giusti. */
        LIKE,
    }

    sealed interface Pick
    data class One(val station: Station, val tier: Tier) : Pick
    data class Several(val stations: List<Station>, val tier: Tier) : Pick
    data object None : Pick

    private val Pick.rank: Int get() = when (this) { is One -> tier.ordinal; is Several -> tier.ordinal; None -> Int.MAX_VALUE }

    /** La radio di nome [name] fra [stations], fino al gradino [upTo]. A nomi uguali (due nazioni) vale la prima. */
    fun pick(name: String, stations: List<Station>, upTo: Tier = Tier.LIKE): Pick {
        val asked = Name(name)
        if (asked.full.length < 2) return None
        val named = stations.map { Name(it.name) to it }.filter { it.first.full.isNotEmpty() }
        for (tier in Tier.entries) {
            if (tier > upTo) break
            val found = if (tier == Tier.LIKE) alike(asked, named) else named.filter { (n, _) -> fits(asked, n, tier) }
            val different = found.distinctBy { it.first.full }.map { it.second }
            if (different.size == 1) return One(different[0], tier)
            if (different.isNotEmpty()) return Several(different, tier)
        }
        return None
    }

    /**
     * Fra le proprie ([mine]: preferite e ultima ascoltata) e l'elenco ([all], null se non c'e'), provando tutte le ipotesi di
     * [names]: vince il nome piu' uguale, a pari merito la prima ipotesi e poi le proprie. Non [sure] (nessuno ha detto
     * «radio»): dall'elenco solo un nome uguale, che la frase potrebbe voler dire altro.
     */
    fun choose(names: List<String>, mine: List<Station>, all: List<Station>?, sure: Boolean): Pick =
        names.flatMap { n -> listOf(pick(n, mine), all?.let { pick(n, it, if (sure) Tier.LIKE else Tier.CORE) } ?: None) }
            .minByOrNull { it.rank } ?: None

    private fun fits(a: Name, n: Name, tier: Tier): Boolean = when (tier) {
        Tier.SAME -> a.full == n.full
        Tier.RADIO -> n.full == "radio" + a.full || a.full == "radio" + n.full
        Tier.CORE -> a.core.isNotEmpty() && a.core == n.core
        Tier.FREQUENCY -> a.core.isNotEmpty() && a.numbers.isEmpty() && a.core == n.bare
        Tier.START -> a.core.length >= 2 && a.core in n.starts
        Tier.WORDS -> a.words.any { it.length >= 3 } && n.words.containsAll(a.words)
        Tier.LIKE -> false
    }

    private fun alike(a: Name, named: List<Pair<Name, Station>>): List<Pair<Name, Station>> {
        if (a.core.length < 4) return emptyList()
        val scored = named.filter { it.first.numbers == a.numbers }.map { it to likeness(a.core, it.first.core) }.filter { it.second >= LIKE }
        val best = scored.maxOfOrNull { it.second } ?: return emptyList()
        return scored.filter { it.second > best - CLOSE }.sortedByDescending { it.second }.map { it.first }
    }

    private const val LIKE = 0.8
    /** Sotto questa differenza due nomi sono ugualmente probabili. */
    private const val CLOSE = 0.08

    private class Name(text: String) {
        private val all = voiceWords(text).split(' ').filter { it.isNotEmpty() && it !in QUALITY && !KBIT.matches(it) }
            .map { SPELLED[it] ?: it }
        /** Tutto attaccato: «dee jay» e «deejay» sono uguali. */
        val full = all.joinToString("")
        val words = all.filter { it !in GENERIC }
        val core = words.joinToString("")
        val numbers = words.filter { w -> w.all(Char::isDigit) }
        val bare = words.filterNot { w -> w.all(Char::isDigit) }.joinToString("")
        /** Gli inizi del nome, una parola in piu' alla volta. */
        val starts: Set<String> = words.runningReduce { a, b -> a + b }.toSet()
    }

    private val GENERIC = setOf("radio", "fm", "am", "dab", "webradio")
    private val QUALITY = setOf("hq", "hd", "mp3", "aac", "aacplus", "aac+", "stream", "streaming", "kbps", "kbit")
    private val KBIT = Regex("""\d+k(?:bps|bit)?""")

    /** Chi trascrive scrive i numeri come vuole, e «dj» per «deejay»: si riportano a una forma sola, da tutte e due le parti. */
    private val SPELLED: Map<String, String> = buildMap {
        put("dj", "deejay")
        listOf("1 uno one eins", "2 due two deux zwei dos", "3 tre three trois drei tres", "4 quattro four quatre vier cuatro",
            "5 cinque five cinq funf cinco", "6 sei six sechs seis", "7 sette seven sept sieben siete", "8 otto eight huit acht ocho",
            "9 nove nine neuf neun nueve", "10 dieci ten dix zehn diez")
            .forEach { l -> l.split(' ').let { w -> w.drop(1).forEach { put(it, w[0]) } } }
    }
}
