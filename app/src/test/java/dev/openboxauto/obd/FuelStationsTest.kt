package dev.openboxauto.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.StringWriter
import java.time.LocalDate

/** Lettura dei file del MIMIT, copia sul telefono, filtro, ordine e prezzi vecchi ([MimitData]). */
class FuelStationsTest {

    private val today = LocalDate.of(2026, 12, 23)
    // Un punto inventato; un centesimo di grado di latitudine sono 1,1 km.
    private val lat = 45.0
    private val lon = 9.0

    private val head = "Estrazione del 2026-12-22\n"
    private val stationsHead = head + "idImpianto|Gestore|Bandiera|Tipo Impianto|Nome Impianto|Indirizzo|Comune|Provincia|Latitudine|Longitudine\n"
    private val pricesHead = head + "idImpianto|descCarburante|prezzo|isSelf|dtComu\n"

    private fun parse(stations: String, prices: String): FuelStationData =
        MimitData.readPrices((pricesHead + prices).reader().buffered(), MimitData.readStations((stationsHead + stations).reader().buffered()))

    private fun station(brand: String, km: Double, vararg offers: FuelOffer, highway: Boolean = false) =
        FuelStation(lat + km / FuelStation.KM_PER_DEG, lon, brand, highway, offers.toList())

    private fun diesel(price: Double, days: Long = 1, self: Boolean = true) = FuelOffer(FuelType.DIESEL, self, price, today.minusDays(days))

    private fun stops(vararg s: FuelStation, radius: Double = 10.0, type: FuelType = FuelType.DIESEL) =
        MimitData.stops(s.toList(), type, lat, lon, radius, today)

    private fun brands(l: List<FuelStop>) = l.map { it.station.brand }

    // ---- lettura ----

    @Test fun `legge distributori e prezzi`() {
        val d = parse("1|ROSSI SRL|Q8|Stradale|NOME|VIA ROMA 1|COMUNE|XX|45.01|9.02\n",
            "1|Benzina|1.899|1|21/12/2026 08:00:00\n1|Benzina|2.199|0|20/12/2026 08:00:00\n1|Gasolio|2.099|1|21/12/2026 08:00:00\n")
        assertEquals(LocalDate.of(2026, 12, 22), d.day)
        val s = d.stations.single()
        assertEquals("Q8", s.brand)
        assertEquals(45.01, s.lat, 0.0)
        assertEquals(9.02, s.lon, 0.0)
        assertFalse(s.highway)
        assertEquals(listOf(
            FuelOffer(FuelType.PETROL, true, 1.899, LocalDate.of(2026, 12, 21)),
            FuelOffer(FuelType.PETROL, false, 2.199, LocalDate.of(2026, 12, 20)),
            FuelOffer(FuelType.DIESEL, true, 2.099, LocalDate.of(2026, 12, 21)),
        ), s.offers)
    }

    @Test fun `il separatore dentro ai nomi non sposta insegna e coordinate`() {
        val d = parse("1|ROSSI | BIANCHI|Esso|Autostradale|NOME | sito.it|VIA|COMUNE|XX|45.01|9.02\n", "1|GPL|0.799|0|21/12/2026 08:00:00\n")
        val s = d.stations.single()
        assertEquals("Esso", s.brand)
        assertTrue(s.highway)
        assertEquals(9.02, s.lon, 0.0)
    }

    @Test fun `scarta righe rovinate, coordinate mancanti, altri carburanti e prezzi assurdi`() {
        val d = parse("1|A|Q8|Stradale|N|V|C|XX|45.01|9.02\n2|A|Q8|Stradale|N|V|C|XX||\n3|A|Q8|Stradale|N|V|C|XX|0|0\nrotta\n\n",
            "1|Blue Diesel|1.899|1|21/12/2026 08:00:00\n1|Benzina|9.999|1|21/12/2026 08:00:00\n1|Gasolio|2.099|1|ieri\n" +
                "1|Gasolio|2.099\n2|Benzina|1.899|1|21/12/2026 08:00:00\n3|Benzina|1.899|1|21/12/2026 08:00:00\n9|Benzina|1.899|1|21/12/2026 08:00:00\n")
        assertTrue(d.stations.isEmpty())
    }

    @Test fun `un formato cambiato e' un errore, non un elenco vuoto`() {
        assertThrows(IOException::class.java) { MimitData.readStations("<html>\nmanutenzione\n".reader().buffered()) }
        assertThrows(IOException::class.java) { MimitData.readStations((head + "idImpianto;Gestore\n").reader().buffered()) }
        assertThrows(IOException::class.java) { MimitData.readPrices("".reader().buffered(), emptyMap()) }
    }

    @Test fun `la copia sul telefono si rilegge uguale, solo nei dintorni`() {
        val near = station("Q8", 3.0, diesel(2.099), FuelOffer(FuelType.LPG, false, 0.799, today.minusDays(4)), highway = true)
        val far = station("Esso", 80.0, diesel(1.999))
        val east = FuelStation(lat, lon + 2, "Tamoil", false, listOf(diesel(1.999))) // stessa latitudine, 157 km a est
        val w = StringWriter()
        MimitData.write(w, FuelStationData(today, listOf(near, far, east)))
        val back = MimitData.read(w.toString().reader().buffered(), lat, lon, 60.0)
        assertEquals(today, back.day)
        assertEquals(listOf(near), back.stations)
    }

    @Test fun `una copia di un altro formato non si legge`() {
        assertThrows(IOException::class.java) { MimitData.read("obx0|2026-12-22\n".reader().buffered(), lat, lon, 60.0) }
        assertThrows(IOException::class.java) { MimitData.read("".reader().buffered(), lat, lon, 60.0) }
    }

    // ---- filtro ----

    @Test fun `solo entro il raggio e solo col carburante giusto`() {
        val petrol = station("Benzina", 1.0, FuelOffer(FuelType.PETROL, true, 1.8, today))
        val l = stops(station("A", 9.9, diesel(2.0)), station("B", 10.1, diesel(2.0)), petrol)
        assertEquals(listOf("A"), brands(l))
        assertEquals(9.9, l.single().km, 0.01)
    }

    @Test fun `la distanza est-ovest tiene conto della latitudine`() {
        val s = FuelStation(lat, lon + 0.1, "A", false, listOf(diesel(2.0)))
        assertEquals(7.87, s.km(lat, lon), 0.01) // 11,13 km all'equatore
    }

    @Test fun `di ogni distributore la meno cara fra self e servito`() {
        val s = stops(station("A", 1.0, diesel(2.3, self = false), diesel(2.1)), station("B", 2.0, diesel(2.2, self = false)))
        assertEquals(listOf(true, false), s.map { it.offer.self })
        assertEquals(2.1, s[0].offer.price, 0.0)
    }

    @Test fun `un prezzo molto sotto la zona e' sbagliato e non si mostra`() {
        val normal = (1..6).map { station("N$it", it.toDouble(), diesel(2.10 + it / 100.0)) }
        val l = MimitData.stops(normal + station("Errore", 1.0, diesel(1.639)) + station("Vero", 2.0, diesel(1.95)), FuelType.DIESEL, lat, lon, 10.0, today)
        assertFalse("Errore" in brands(l))
        assertEquals("Vero", MimitData.rank(l, byPrice = true, max = 1).single().station.brand)
        // Con pochi distributori non c'e' una zona con cui confrontare.
        assertEquals(2, stops(station("A", 1.0, diesel(1.639)), station("B", 1.0, diesel(2.1))).size)
    }

    // ---- prezzi vecchi ----

    @Test fun `un prezzo e' vecchio oltre gli otto giorni e sparisce dopo trenta`() {
        val l = stops(station("8", 1.0, diesel(2.0, 8)), station("9", 1.0, diesel(2.0, 9)), station("30", 1.0, diesel(2.0, 30)), station("31", 1.0, diesel(2.0, 31)))
        assertEquals(listOf("8" to false, "9" to true, "30" to true), l.map { it.station.brand to it.old })
        assertEquals(listOf(8L, 9L, 30L), l.map { it.ageDays })
    }

    @Test fun `il prezzo fresco vince su quello vecchio dello stesso distributore`() {
        val s = stops(station("A", 1.0, diesel(1.9, 12), diesel(2.2, 1, self = false))).single()
        assertEquals(2.2, s.offer.price, 0.0)
        assertFalse(s.old)
    }

    // ---- ordine ----

    private val mixed get() = stops(
        station("Vicino", 1.0, diesel(2.2)), station("Vecchio", 2.0, diesel(1.95, 15)),
        station("Economico", 8.0, diesel(2.0)), station("Pari", 5.0, diesel(2.0)),
    )

    @Test fun `per prezzo i vecchi in fondo, a pari prezzo il piu' vicino`() {
        assertEquals(listOf("Pari", "Economico", "Vicino", "Vecchio"), brands(MimitData.rank(mixed, byPrice = true, max = 5)))
        assertEquals(listOf("Pari", "Economico"), brands(MimitData.rank(mixed, byPrice = true, max = 2)))
    }

    @Test fun `per distanza ognuno al suo posto`() {
        assertEquals(listOf("Vicino", "Vecchio", "Pari", "Economico"), brands(MimitData.rank(mixed, byPrice = false, max = 5)))
    }

    // ---- carburante basso ----

    @Test fun `col carburante basso il piu' vicino fra i non cari`() {
        val l = stops(
            station("Autostrada", 0.5, diesel(1.99), highway = true), station("Caro", 1.0, diesel(2.4)), station("Vecchio", 1.5, diesel(1.9, 20)),
            station("Giusto", 3.0, diesel(2.1)), station("Economico", 9.0, diesel(2.0)),
        )
        assertEquals("Giusto", MimitData.forLowFuel(l)?.station?.brand)
        assertNull(MimitData.forLowFuel(emptyList()))
        // Solo in autostrada o col prezzo vecchio: meglio quello che niente.
        assertEquals("Autostrada", MimitData.forLowFuel(l.filter { it.old || it.station.highway })?.station?.brand)
    }

    // ---- mediana per il costo del viaggio ----

    @Test fun `mediana del self entro 10 km, o 25 se sono pochi`() {
        fun data(vararg s: FuelStation) = FuelStationData(today, s.toList())
        val near = arrayOf(station("A", 1.0, diesel(2.0)), station("B", 2.0, diesel(2.1), diesel(1.5, self = false)), station("C", 9.0, diesel(2.3)),
            station("Servito", 1.0, diesel(1.8, self = false)), station("Vecchio", 1.0, diesel(1.8, 9)))
        val far = station("D", 20.0, diesel(2.9))
        MimitData.medians(data(*near, far), lat, lon).getValue(FuelType.DIESEL).let {
            assertEquals(2.1, it.perLiter, 0.0); assertEquals(3, it.stations); assertEquals(10, it.km)
        }
        MimitData.medians(data(near[0], far), lat, lon).getValue(FuelType.DIESEL).let {
            assertEquals(2.45, it.perLiter, 1e-9); assertEquals(25, it.km)
        }
        assertTrue(MimitData.medians(data(), lat, lon).isEmpty())
    }
}
