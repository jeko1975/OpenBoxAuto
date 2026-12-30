package dev.openboxauto.radio

/**
 * I canali della stessa emittente: le radio col sito nello stesso dominio ("play.rtl.it" e "rtl.it"), e quelle senza sito
 * che cominciano col nome di una di loro. Le stesse regole di OpenRadioTuner. Senza Android (test: RadioFamilyTest).
 */
internal object RadioFamily {
    /** Un sito con piu' radio di cosi' e' un catalogo, non un'emittente. */
    private const val MOST = 100
    private val BRACKETS = Regex("""[\[(][^\])]*\b\d{2,3}\s*k[^\])]*[\])]""", RegexOption.IGNORE_CASE)
    private val SPLIT = Regex("""[^\p{L}\p{M}\p{N}_]+""")
    private val ENDS = Regex("""^https?://|\?.*$|/$""")
    private val SECOND = setOf("co", "com", "org", "net", "gov", "edu", "ac")

    /** "rtl.it" per play.rtl.it; "" se non c'e' o se ospita radio di tutti. */
    fun home(site: String): String {
        val p = site.split('.')
        if (p.size < 2 || p.last().toIntOrNull() != null || p.indices.any { p.drop(it).joinToString(".") in Categorizer.SHARED }) return ""
        return p.takeLast(if (p.size > 2 && p.last().length == 2 && p[p.size - 2] in SECOND) 3 else 2).joinToString(".")
    }

    private fun words(s: Station) = s.name.replace("+", " plus ").split(SPLIT).map(RadioRules::plain).filter { it.isNotEmpty() && it != "radio" }

    /** [name] comincia con [brand] e dice qualcosa in piu'. */
    private fun starts(name: List<String>, brand: List<String>) = brand.size < name.size && brand.sumOf { it.length } >= 3 && name.subList(0, brand.size) == brand

    /** Lei compresa, se e' in [all], e prima le piu' ascoltate; vuoto se e' sola. */
    fun of(s: Station, all: List<Station>): List<Station> {
        val mine = words(s)
        val where = home(s.site).ifEmpty {
            if (s.site.isNotEmpty()) "" else all.filter { home(it.site).isNotEmpty() }.map { it to words(it) }.filter { starts(mine, it.second) }.maxByOrNull { it.second.size }?.let { home(it.first.site) }.orEmpty()
        }
        if (where.isEmpty()) return emptyList()
        var same = all.filter { home(it.site) == where }.map { it to words(it) }
        if (same.size > MOST) return emptyList()
        // Nomi che cominciano quasi tutti diversi: il sito ospita radio di tutti. Restano quelle che cominciano come lei.
        val firsts = same.mapNotNull { it.second.firstOrNull() }.toSet()
        if (firsts.size > 1 && firsts.size > same.size * 0.6) {
            val first = mine.firstOrNull().orEmpty()
            same = same.filter { first.length >= 3 && it.second.firstOrNull() == first }
        }
        val ids = same.mapTo(HashSet()) { it.first.id }
        val brands = same.map { it.second }
        val found = ArrayList<Triple<String, String, Station>>()
        for (x in all) {
            if (x.id !in ids && (x.site.isNotEmpty() || words(x).let { w -> brands.none { starts(w, it) } })) continue
            // Le versioni leggere e lo stesso flusso con un altro nome sono un canale solo.
            val name = RadioRules.same(LightRules.QUALITY.replace(BRACKETS.replace(x.name, " "), " "))
            val url = x.url.replace(ENDS, "").lowercase()
            val twin = found.indexOfFirst { it.first == name || it.second == url }
            if (twin < 0) found += Triple(name, url, x) else if (x.id == s.id) found[twin] = found[twin].copy(third = x)
        }
        return if (found.size > 1) found.map { it.third } else emptyList()
    }
}
