package dev.openboxauto.obd

import java.time.LocalDate
import java.util.Locale

/** Prezzo di listino al kWh per una colonnina, dove la potenza e la presa lo permettono. [app]: con quale app si paga, vuoto = quella del gestore. */
data class ListPrice(val ac: Double?, val dc: Double?, val day: LocalDate, val app: String) {
    /** Quello da mostrare in grande: l'alternata se c'e', che e' anche la presa di quasi tutte le colonnine senza tipo. */
    val main: Double get() = ac ?: dc!!
}

/** Listini dei gestori preparati ogni giorno da `tools/charger_prices.py`; solo calcolo, si prova con ChargersTest. */
class ChargerPrices private constructor(private val rows: List<Row>) {
    private class Row(val keys: List<String>, val areas: List<List<Double>>, val ac: List<Pair<Double, Double>>, val dc: List<Pair<Double, Double>>, val day: LocalDate, val app: String)

    fun of(c: Charger): ListPrice? {
        val name = c.name.lowercase(Locale.ROOT)
        val r = rows.firstOrNull { r ->
            r.keys.any { name.startsWith(it) && name.getOrNull(it.length)?.isLetterOrDigit() != true } &&
                (r.areas.isEmpty() || r.areas.any { (s, w, n, e) -> c.lat in s..n && c.lon in w..e })
        } ?: return null
        fun at(p: List<Pair<Double, Double>>, kw: Double) = p.lastOrNull { it.first <= kw }?.second
        val ac = if (c.ac != null || c.dc == null) at(r.ac, c.ac ?: 0.0) else null
        val dc = c.dc?.let { at(r.dc, it) }
        return if (ac == null && dc == null) null else ListPrice(ac, dc, r.day, r.app)
    }

    companion object {
        /** Se il processo su GitHub si ferma, dopo un po' i prezzi non si mostrano piu'. */
        private const val MAX_DAYS = 60L

        /** Null se il file non e' un listino; vuoto se e' troppo vecchio. Righe rovinate saltate. */
        fun parse(lines: Sequence<String>, today: LocalDate): ChargerPrices? {
            val all = lines.toList()
            val head = all.firstOrNull()?.split('\t') ?: return null
            if (head.size != 4 || head[0] != "#chargerprices" || head[1] != "1") return null
            val day = runCatching { LocalDate.parse(head[3]) }.getOrNull() ?: return null
            if (day.plusDays(MAX_DAYS) < today) return ChargerPrices(emptyList())
            return ChargerPrices(all.mapNotNull { l ->
                val f = l.split('\t')
                if (l.startsWith("#") || f.size != 8) return@mapNotNull null
                runCatching {
                    fun tiers(s: String) = s.split(';').filter { it.isNotEmpty() }.map { t -> t.split(':').map { it.toDouble() }.let { (if (it.size > 1) it[0] else 0.0) to it.last() } }
                    val areas = f[2].split(';').filter { it.isNotEmpty() }.map { a -> a.split(',').map { it.toDouble() }.also { require(it.size == 4) } }
                    Row(f[0].split('|').filter { it.isNotEmpty() }, areas, tiers(f[3]), tiers(f[4]), LocalDate.parse(f[5]), f[6])
                }.getOrNull()
            })
        }
    }
}
