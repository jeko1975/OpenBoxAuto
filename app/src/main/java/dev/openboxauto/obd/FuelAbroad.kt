package dev.openboxauto.obd

import java.io.IOException
import java.io.Reader
import java.time.LocalDate

/**
 * Lettura dei file nazionali di Francia e Spagna, a flusso: in memoria restano solo i distributori
 * coi prezzi che servono. Senza Android, cosi' si prova con i test unitari (FuelAbroadTest).
 */

/** Un carburante come lo chiama la pompa: [label] non si traduce, e' quello che si legge sul posto. */
enum class PumpFuel(val country: FuelCountry, val code: String, val type: FuelType, val label: String, val petrol: PetrolKind? = null) {
    FR_GAZOLE(FuelCountry.FR, "gazole", FuelType.DIESEL, "Gazole"),
    FR_E10(FuelCountry.FR, "e10", FuelType.PETROL, "E10", PetrolKind.E10),
    FR_SP95(FuelCountry.FR, "sp95", FuelType.PETROL, "SP95", PetrolKind.E5),
    FR_SP98(FuelCountry.FR, "sp98", FuelType.PETROL, "SP98", PetrolKind.P98),
    FR_E85(FuelCountry.FR, "e85", FuelType.ETHANOL, "E85"),
    FR_GPL(FuelCountry.FR, "gplc", FuelType.LPG, "GPLc"),
    // Spagna: il codice e' l'IDProducto del servizio; in Francia l'inizio dei nomi delle colonne.
    ES_GASOLEO(FuelCountry.ES, "4", FuelType.DIESEL, "Gasóleo A"),
    ES_95E5(FuelCountry.ES, "1", FuelType.PETROL, "95 E5", PetrolKind.E5),
    ES_95E10(FuelCountry.ES, "23", FuelType.PETROL, "95 E10", PetrolKind.E10),
    ES_98E5(FuelCountry.ES, "3", FuelType.PETROL, "98 E5", PetrolKind.P98),
    ES_98E10(FuelCountry.ES, "21", FuelType.PETROL, "98 E10", PetrolKind.P98),
    ES_GLP(FuelCountry.ES, "17", FuelType.LPG, "GLP");

    enum class PetrolKind { E5, E10, P98 }

    /** [label] dove non ci sta: in Spagna i 95 ottani si sottintendono, cosi' non si taglia proprio «E5» o «E10». */
    val short: String get() = when {
        country != FuelCountry.ES || petrol == null -> label
        petrol == PetrolKind.P98 -> "98"
        else -> petrol.name
    }

    /** Adatto alla scelta della benzina (gli altri carburanti sempre). */
    fun fits(choice: PetrolChoice): Boolean = when (petrol) {
        null -> true
        PetrolKind.E5 -> choice != PetrolChoice.OCTANE98
        PetrolKind.E10 -> choice == PetrolChoice.ANY95
        PetrolKind.P98 -> choice == PetrolChoice.OCTANE98
    }

    /** Prezzi credibili al litro: alle Canarie le tasse sono piu' basse. */
    val range: ClosedFloatingPointRange<Double> get() = when (type) {
        FuelType.LPG, FuelType.ETHANOL -> 0.4..2.5
        else -> if (country == FuelCountry.ES) 0.8..3.5 else 1.0..3.5
    }

    companion object {
        private val byLabel = entries.associateBy { it.label }
        fun ofLabel(label: String?): PumpFuel? = byLabel[label]

        /** L'offerta va bene per la scelta della benzina; quelle senza tipo (Italia) sempre, un tipo sconosciuto mai. */
        fun fits(offer: FuelOffer, choice: PetrolChoice): Boolean = offer.grade == null || ofLabel(offer.grade)?.fits(choice) == true

        /** Quello che serve scaricare per un carburante. */
        fun wanted(country: FuelCountry, type: FuelType, choice: PetrolChoice): List<PumpFuel> =
            entries.filter { it.country == country && it.type == type && it.fits(choice) }
    }
}

/** Nome da mostrare: spazi doppi tolti, e non piu' lungo di quello che serve. */
private fun clean(s: String): String = s.trim().replace(SPACES, " ").take(60)
private val SPACES = Regex("\\s+")

/**
 * Francia, «flux instantané» di prix-carburants.gouv.fr dal portale dei dati aperti del ministero
 * dell'Economia: tutto il paese in un CSV di 0,65 MB compressi, con le sole colonne che servono.
 * L'originale (`donnees.roulez-eco.fr`, uno zip) ha un certificato che Android 11 non riconosce.
 * L'insegna non c'e' (la fonte non la pubblica): al suo posto via e paese. Ogni prezzo ha il suo giorno.
 */
object FrenchFuel {
    private val FUELS = PumpFuel.entries.filter { it.country == FuelCountry.FR }
    private val PLACE = listOf("latitude", "longitude", "pop", "adresse", "ville")

    val URL = "https://data.economie.gouv.fr/api/explore/v2.1/catalog/datasets/prix-des-carburants-en-france-flux-instantane-v2/exports/csv" +
        "?delimiter=%3B&select=" + (PLACE + FUELS.flatMap { listOf("${it.code}_prix", "${it.code}_maj") }).joinToString("%2C")

    /** [today]: un prezzo con una data futura e' un errore e non si tiene. */
    fun read(r: Reader, today: LocalDate): FuelStationData {
        val csv = Csv(r)
        val head = csv.row()?.map { it.trim('\uFEFF', ' ') } ?: throw IOException("file vuoto")
        fun column(name: String) = head.indexOf(name).also { if (it < 0) throw IOException("formato cambiato") }
        val (la, lo, pop, street, town) = PLACE.map(::column)
        val prices = FUELS.map { Triple(it, column("${it.code}_prix"), column("${it.code}_maj")) }
        val out = ArrayList<FuelStation>(12_000)
        var last: LocalDate? = null
        while (true) {
            val f = csv.row() ?: break
            if (f.size != head.size) continue
            // In centomillesimi di grado.
            val lat = (f[la].toDoubleOrNull() ?: continue) / 100_000
            val lon = (f[lo].toDoubleOrNull() ?: continue) / 100_000
            if (!FuelCountry.FR.around(lat, lon)) continue
            val offers = prices.mapNotNull { (fuel, p, d) ->
                val price = f[p].toDoubleOrNull()?.takeIf { it in fuel.range } ?: return@mapNotNull null
                val day = runCatching { LocalDate.parse(f[d].take(10)) }.getOrNull()?.takeIf { it <= today } ?: return@mapNotNull null
                FuelOffer(fuel.type, null, price, day, fuel.label)
            }
            if (offers.isEmpty()) continue
            last = (offers.map { it.day } + listOfNotNull(last)).max()
            val name = clean(listOf(f[street], f[town]).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", "))
            out += FuelStation(lat, lon, name, f[pop] == "A", offers, FuelCountry.FR)
        }
        return FuelStationData(last ?: throw IOException("nessun prezzo"), out)
    }

    /** CSV col punto e virgola, a flusso; un campo fra virgolette puo' contenere separatori e a capo. */
    private class Csv(private val r: Reader) {
        private var ahead = r.read()
        private fun next(): Int = ahead.also { ahead = r.read() }

        /** La prossima riga, null alla fine. */
        fun row(): List<String>? {
            if (ahead < 0) return null
            val out = ArrayList<String>(20)
            val b = StringBuilder()
            var quoted = false
            while (true) {
                val c = next()
                when {
                    c < 0 -> if (quoted) throw IOException("file interrotto") else { out += b.toString(); return out }
                    c == '"'.code -> if (quoted && ahead == c) { b.append('"'); next() } else quoted = !quoted
                    quoted -> b.append(c.toChar())
                    c == ';'.code -> { out += b.toString(); b.clear() }
                    c == '\n'.code -> { out += b.toString(); return out }
                    c != '\r'.code -> b.append(c.toChar())
                }
            }
        }
    }
}

/**
 * Spagna, servizio del ministero (MITECO): JSON nazionale di un solo prodotto, circa 4 MB invece dei
 * 12 di tutti insieme (il server non comprime). I prezzi sono quelli in vigore all'ora del file: il
 * giorno in cui ognuno e' stato comunicato non c'e'.
 */
object SpanishFuel {
    private const val BASE = "https://energia.serviciosmin.gob.es/ServiciosRESTCarburantes/PreciosCarburantes/EstacionesTerrestres/FiltroProducto/"
    fun url(fuel: PumpFuel) = BASE + fuel.code

    private val TOLL = Regex("\\bAUTOPISTA\\b|\\bAP-?\\s?\\d", RegexOption.IGNORE_CASE)
    private val DATE = Regex("^(\\d{1,2})/(\\d{1,2})/(\\d{4})")

    /** Aggiunge a [into] (id -> distributore) i prezzi di un prodotto; restituisce il giorno del file. */
    fun read(r: Reader, fuel: PumpFuel, into: MutableMap<String, FuelStation>): LocalDate {
        var day: LocalDate? = null
        var list = false
        var ok = false
        FlatJson(r).read({ k, v ->
            if (k == "Fecha") day = DATE.find(v)?.destructured?.let { (d, m, y) -> runCatching { LocalDate.of(y.toInt(), m.toInt(), d.toInt()) }.getOrNull() }
            if (k == "ResultadoConsulta") ok = v == "OK"
        }) { s ->
            list = true
            val told = day ?: throw IOException("manca la data")
            if (s["Tipo Venta"] == "R") return@read // solo per i soci
            val id = s["IDEESS"] ?: return@read
            val price = number(s["PrecioProducto"])?.takeIf { it in fuel.range } ?: return@read
            val offer = FuelOffer(fuel.type, null, price, told, fuel.label)
            val old = into[id]
            if (old != null) { into[id] = old.copy(offers = old.offers + offer); return@read }
            val lat = number(s["Latitud"]) ?: return@read
            val lon = number(s["Longitud (WGS84)"]) ?: return@read
            if (!FuelCountry.ES.around(lat, lon)) return@read
            val name = clean(s["Rótulo"].orEmpty()).ifEmpty { clean(s["Municipio"].orEmpty()) }
            into[id] = FuelStation(lat, lon, name, TOLL.containsMatchIn(s["Dirección"].orEmpty()), listOf(offer), FuelCountry.ES)
        }
        if (!list || !ok) throw IOException("formato cambiato")
        return day ?: throw IOException("manca la data")
    }

    private fun number(s: String?) = s?.trim()?.replace(',', '.')?.toDoubleOrNull()
}

/**
 * Lettore del JSON spagnolo a flusso: un oggetto con campi semplici e un elenco di oggetti piatti.
 * org.json vorrebbe tutto il testo in memoria e android.util.JsonReader non c'e' nei test.
 */
private class FlatJson(private val r: Reader) {
    private var ahead = -2

    private fun next(): Char {
        val c = if (ahead != -2) ahead else r.read()
        ahead = -2
        if (c < 0) throw IOException("file interrotto")
        return c.toChar()
    }

    /** Il prossimo carattere che non e' uno spazio, senza consumarlo. */
    private fun peek(): Char {
        var c = next()
        while (c.isWhitespace() || c == '\uFEFF') c = next()
        ahead = c.code
        return c
    }

    private fun expect(c: Char) { if (peek() != c) throw IOException("formato cambiato") else next() }

    private fun string(): String {
        expect('"')
        val b = StringBuilder()
        while (true) {
            val c = next()
            if (c == '"') return b.toString()
            if (c != '\\') { b.append(c); continue }
            when (val e = next()) {
                'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r'); 'b' -> b.append('\b'); 'f' -> b.append('\u000C')
                'u' -> b.append((String(CharArray(4) { next() }).toIntOrNull(16) ?: throw IOException("formato cambiato")).toChar())
                else -> b.append(e)
            }
        }
    }

    /** Stringa, o numero, vero, falso, null come testo. */
    private fun value(): String {
        if (peek() == '"') return string()
        val b = StringBuilder()
        while (peek() !in ",]}") b.append(next())
        return b.toString()
    }

    /** Vero se c'e' un altro elemento, falso se l'elenco finisce con [end]. */
    private fun more(end: Char): Boolean = when (peek()) {
        ',' -> { next(); true }
        end -> { next(); false }
        else -> throw IOException("formato cambiato")
    }

    private fun each(open: Char, close: Char, item: () -> Unit) {
        expect(open)
        if (peek() == close) { next(); return }
        do item() while (more(close))
    }

    /** [item] riceve sempre la stessa mappa, riusata. */
    fun read(top: (String, String) -> Unit, item: (Map<String, String>) -> Unit) {
        val fields = HashMap<String, String>()
        each('{', '}') {
            val key = string()
            expect(':')
            if (peek() == '[') each('[', ']') {
                fields.clear()
                each('{', '}') { val k = string(); expect(':'); fields[k] = value() }
                item(fields)
            } else top(key, value())
        }
    }
}
