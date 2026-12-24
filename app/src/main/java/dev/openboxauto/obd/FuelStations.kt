package dev.openboxauto.obd

import java.io.BufferedReader
import java.io.IOException
import java.io.Writer
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Distributori e prezzi dei dati aperti del MIMIT: lettura dei due file nazionali, copia ridotta
 * da tenere sul telefono, scelta dei piu' convenienti. Solo calcolo, senza Android, cosi' si prova
 * con i test unitari (FuelStationsTest); lo usano [FuelPrices] e [FuelStops].
 */

/**
 * Prezzo al litro comunicato dal gestore il [day]. [self] null dove i dati non lo dicono (Francia e
 * Spagna): li' c'e' [grade], il nome alla pompa ([PumpFuel.label]).
 */
data class FuelOffer(val type: FuelType, val self: Boolean?, val price: Double, val day: LocalDate, val grade: String? = null)

data class FuelStation(
    val lat: Double,
    val lon: Double,
    /** Insegna ("Q8", "Pompe Bianche"...); in Francia via e paese, perche' l'insegna non c'e'. */
    val brand: String,
    /** In autostrada: da fuori non ci si arriva. */
    val highway: Boolean,
    val offers: List<FuelOffer>,
    val country: FuelCountry = FuelCountry.IT,
) {
    /** Chilometri in linea d'aria (terra piatta: a queste distanze sbaglia di pochi metri). */
    fun km(lat: Double, lon: Double): Double =
        hypot((this.lat - lat) * KM_PER_DEG, (this.lon - lon) * KM_PER_DEG * cos(Math.toRadians(lat)))

    companion object {
        const val KM_PER_DEG = 111.32
    }
}

/** I dati di un giorno: [day] e' quello dell'estrazione (in Francia del prezzo piu' recente). */
class FuelStationData(val day: LocalDate, val stations: List<FuelStation>)

/** Un distributore scelto: la sua offerta migliore, quanto dista e quanti giorni ha il prezzo. */
data class FuelStop(val station: FuelStation, val offer: FuelOffer, val km: Double, val ageDays: Long) {
    /** Oltre l'obbligo settimanale di comunicarlo: potrebbe non valere piu'. */
    val old: Boolean get() = ageDays > MimitData.MAX_AGE_DAYS
}

object MimitData {
    /** L'obbligo di comunicare il prezzo e' settimanale: oltre, e' vecchio. */
    const val MAX_AGE_DAYS = 8L

    /** Nome base nei dati, solo self per la mediana, prezzi credibili al litro. */
    enum class Fuel(val type: FuelType, val label: String, val selfOnly: Boolean, val range: ClosedFloatingPointRange<Double>) {
        PETROL(FuelType.PETROL, "Benzina", true, 1.0..3.5),
        DIESEL(FuelType.DIESEL, "Gasolio", true, 1.0..3.5),
        LPG(FuelType.LPG, "GPL", false, 0.4..2.0),
    }

    private val DAY = Regex("\\d{4}-\\d{2}-\\d{2}")
    private val DATE = Regex("^(\\d{2})/(\\d{2})/(\\d{4})")
    private const val HIGHWAY = "Autostradale"
    private const val ROAD = "Stradale"

    /** "Estrazione del 2026-12-21" e l'intestazione: se non sono quelle il formato e' cambiato. */
    private fun header(r: BufferedReader): LocalDate {
        val day = r.readLine()?.let { DAY.find(it)?.value } ?: throw IOException("manca la data di estrazione")
        if (r.readLine()?.startsWith("idImpianto|") != true) throw IOException("intestazione cambiata")
        return LocalDate.parse(day)
    }

    /**
     * Anagrafica: id -> distributore ancora senza prezzi. Qualche nome contiene il separatore:
     * le coordinate si prendono dal fondo, l'insegna e' il campo prima del tipo di impianto.
     */
    fun readStations(r: BufferedReader): Map<String, FuelStation> {
        header(r)
        val out = HashMap<String, FuelStation>(32_768)
        val brands = HashMap<String, String>() // poche centinaia di insegne per 24.000 righe
        r.forEachLine { line ->
            val f = line.split('|')
            if (f.size < 10) return@forEachLine
            val lat = f[f.size - 2].toDoubleOrNull()?.takeIf { it in 35.0..47.5 } ?: return@forEachLine
            val lon = f[f.size - 1].toDoubleOrNull()?.takeIf { it in 6.0..19.0 } ?: return@forEachLine
            val kind = (3 until f.size - 2).firstOrNull { f[it] == ROAD || f[it] == HIGHWAY }
            val brand = f[(kind ?: 3) - 1].trim()
            out[f[0]] = FuelStation(lat, lon, brands.getOrPut(brand) { brand }, kind != null && f[kind] == HIGHWAY, emptyList())
        }
        return out
    }

    /** Prezzi: li aggiunge ai distributori di [stations]; chi non ne ha di validi resta fuori. */
    fun readPrices(r: BufferedReader, stations: Map<String, FuelStation>): FuelStationData {
        val day = header(r)
        val offers = HashMap<String, ArrayList<FuelOffer>>(32_768)
        val days = HashMap<String, LocalDate?>()
        r.forEachLine { line ->
            val f = line.split('|')
            if (f.size < 5 || f[0] !in stations) return@forEachLine
            val fuel = Fuel.entries.firstOrNull { it.label == f[1] } ?: return@forEachLine
            val price = f[2].toDoubleOrNull()?.takeIf { it in fuel.range } ?: return@forEachLine
            val told = days.getOrPut(f[4].take(10)) {
                DATE.find(f[4])?.destructured?.let { (d, m, y) -> runCatching { LocalDate.of(y.toInt(), m.toInt(), d.toInt()) }.getOrNull() }
            } ?: return@forEachLine
            offers.getOrPut(f[0]) { ArrayList(4) }.add(FuelOffer(fuel.type, f[3] == "1", price, told))
        }
        return FuelStationData(day, offers.map { (id, list) -> stations.getValue(id).copy(offers = list) })
    }

    // ---- copia sul telefono ----
    // Tutta Italia, senza sapere chi legge ne' da dove: "lat|lon|insegna|autostrada|offerta|...",
    // con l'offerta "carburante;self;prezzo;giorno"; fuori dall'Italia self e' vuoto e in fondo c'e' il
    // carburante alla pompa ([PumpFuel], il nome della costante: non va cambiato). Un file per paese.

    private const val VERSION = "obx1"

    fun write(w: Writer, data: FuelStationData) {
        w.write("$VERSION|${data.day}\n")
        for (s in data.stations) {
            w.write("${s.lat}|${s.lon}|${s.brand.replace('|', ' ')}|${if (s.highway) 1 else 0}")
            for (o in s.offers) w.write("|${o.type.key};${when (o.self) { true -> 1; false -> 0; null -> "" }};${o.price};${o.day.toEpochDay()}${PumpFuel.ofLabel(o.grade)?.let { ";${it.name}" }.orEmpty()}")
            w.write("\n")
        }
    }

    /** Legge la copia, solo i distributori entro [km] da un punto (righe rovinate saltate). */
    fun read(r: BufferedReader, lat: Double, lon: Double, km: Double, country: FuelCountry = FuelCountry.IT): FuelStationData {
        val head = r.readLine()?.split('|')
        if (head?.size != 2 || head[0] != VERSION) throw IOException("copia dei distributori non valida")
        val dLat = km / FuelStation.KM_PER_DEG
        val out = ArrayList<FuelStation>()
        r.forEachLine { line ->
            // La latitudine basta a scartare quasi tutto senza spezzare la riga.
            val la = line.substringBefore('|').toDoubleOrNull() ?: return@forEachLine
            if (la < lat - dLat || la > lat + dLat) return@forEachLine
            val f = line.split('|')
            if (f.size < 5) return@forEachLine
            val offers = f.drop(4).mapNotNull { e ->
                val o = e.split(';')
                if (o.size !in 4..5) return@mapNotNull null
                // Senza sapere quale benzina e' non si mostra: l'E10 non va bene per tutte le auto.
                val grade = o.getOrNull(4)?.let { n -> (PumpFuel.entries.firstOrNull { it.name == n } ?: return@mapNotNull null).label }
                FuelOffer(FuelType.of(o[0]) ?: return@mapNotNull null, if (o[1].isEmpty()) null else o[1] == "1",
                    o[2].toDoubleOrNull() ?: return@mapNotNull null,
                    LocalDate.ofEpochDay(o[3].toLongOrNull() ?: return@mapNotNull null), grade)
            }
            val s = FuelStation(la, f[1].toDoubleOrNull() ?: return@forEachLine, f[2], f[3] == "1", offers, country)
            if (offers.isNotEmpty() && s.km(lat, lon) <= km) out += s
        }
        return FuelStationData(LocalDate.parse(head[1]), out)
    }

    // ---- mediana, per il costo del viaggio ----

    const val NEAR_KM = 10.0
    const val FAR_KM = 25.0
    const val MIN_STATIONS = 3

    /** Mediana per carburante; un distributore conta una volta sola, col prezzo piu' basso. */
    fun medians(data: FuelStationData, lat: Double, lon: Double): Map<FuelType, FuelPrices.Price> =
        Fuel.entries.mapNotNull { fuel ->
            median(data, lat, lon) { it.type == fuel.type && (it.self == true || !fuel.selfOnly) }?.let { fuel.type to it }
        }.toMap()

    /** La mediana delle offerte buone per [accept], null senza distributori vicini. */
    fun median(data: FuelStationData, lat: Double, lon: Double, accept: (FuelOffer) -> Boolean): FuelPrices.Price? {
        val all = data.stations.mapNotNull { s ->
            val km = s.km(lat, lon)
            if (km > FAR_KM) return@mapNotNull null
            s.offers.filter { accept(it) && ChronoUnit.DAYS.between(it.day, data.day) <= MAX_AGE_DAYS }.minOfOrNull { it.price }?.let { it to km }
        }
        val close = all.filter { it.second <= NEAR_KM }
        val use = if (close.size >= MIN_STATIONS) close else all
        if (use.isEmpty()) return null
        return FuelPrices.Price(median(use.map { it.first }), data.day, use.size, (if (use === close) NEAR_KM else FAR_KM).toInt())
    }

    fun median(values: List<Double>): Double {
        val v = values.sorted()
        return if (v.size % 2 == 1) v[v.size / 2] else (v[v.size / 2 - 1] + v[v.size / 2]) / 2
    }

    // ---- i piu' convenienti ----

    /** Prezzo comunicato da piu' di cosi': non si mostra nemmeno come vecchio. */
    const val DROP_DAYS = 30L
    /**
     * Sotto questa parte della mediana della zona il prezzo e' quasi di sicuro sbagliato (gasolio a
     * 1,64 dove tutti stanno a 2,10): sarebbe sempre il primo della lista. I veri piu' bassi stanno
     * entro il 10% dalla mediana.
     */
    const val TOO_LOW = 0.85
    private const val TOO_LOW_MIN = 5

    /**
     * L'offerta migliore di ogni distributore entro [radiusKm]: la meno cara fra quelle fresche, se
     * no fra quelle vecchie. L'eta' si conta da [today], non dal giorno dell'estrazione: con dati
     * scaricati giorni fa anche i prezzi lo sono. Un paese alla volta: al confine i prezzi sono di
     * due livelli diversi e quelli del paese meno caro sembrerebbero sbagliati.
     */
    fun stops(stations: List<FuelStation>, type: FuelType, lat: Double, lon: Double, radiusKm: Double, today: LocalDate,
              petrol: PetrolChoice = PetrolChoice.ANY95): List<FuelStop> {
        fun best(s: FuelStation, floor: Double): FuelStop? = s.offers
            .filter { it.type == type && it.price >= floor && PumpFuel.fits(it, petrol) }
            .map { FuelStop(s, it, s.km(lat, lon), ChronoUnit.DAYS.between(it.day, today).coerceAtLeast(0)) }
            .filter { it.ageDays <= DROP_DAYS }
            .minWithOrNull(compareBy({ it.old }, { it.offer.price }))
        // La zona per il confronto e' almeno quella della mediana, anche con un raggio piccolo.
        val zone = stations.filter { it.km(lat, lon) <= maxOf(radiusKm, FAR_KM) }
        val prices = zone.mapNotNull { best(it, 0.0)?.takeIf { b -> !b.old }?.offer?.price }
        val floor = if (prices.size >= TOO_LOW_MIN) median(prices) * TOO_LOW else 0.0
        return zone.mapNotNull { best(it, floor) }.filter { it.km <= radiusKm }
    }

    /**
     * I primi [max]. Per prezzo i vecchi vanno in fondo (un prezzo che forse non vale piu' non e'
     * il piu' conveniente) e a pari prezzo vince il piu' vicino; per distanza restano al loro posto.
     */
    fun rank(stops: List<FuelStop>, byPrice: Boolean, max: Int): List<FuelStop> =
        stops.sortedWith(if (byPrice) compareBy({ it.old }, { it.offer.price }, { it.km }) else compareBy({ it.km }, { it.offer.price })).take(max)

    /**
     * Dove andare col carburante basso: il piu' vicino fra quelli non piu' cari della mediana, con
     * un prezzo fresco e fuori dall'autostrada; se non ce n'e', il piu' vicino e basta.
     */
    fun forLowFuel(stops: List<FuelStop>): FuelStop? {
        val good = stops.filter { !it.old && !it.station.highway }
        if (good.isEmpty()) return stops.minByOrNull { it.km }
        val median = median(good.map { it.offer.price })
        return good.filter { it.offer.price <= median }.minByOrNull { it.km }
    }
}
