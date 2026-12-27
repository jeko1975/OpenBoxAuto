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

/** File di Francia e Spagna (dati inventati nel formato vero), paese dalla posizione, confine. */
class FuelAbroadTest {

    private val today = LocalDate.of(2026, 12, 24)

    // ---- Francia ----

    private val head = "\uFEFFlatitude;longitude;pop;adresse;ville;gazole_prix;gazole_maj;e10_prix;e10_maj;sp95_prix;sp95_maj;sp98_prix;sp98_maj;e85_prix;e85_maj;gplc_prix;gplc_maj\r\n"
    private fun french(vararg rows: String, h: String = head) = FrenchFuel.read((h + rows.joinToString("\r\n")).reader(), today)

    private val good = "4600000;-100000.5;R;\"1;  Rue \"\"de\"\"\n l'Été\";Ville;1.929;2026-12-23T10:11:00+00:00;1.909;2026-12-20T10:11:00+00:00;;;1.999;2026-12-23T10:11:00+00:00;0.859;2026-12-23T10:11:00+00:00;;"

    @Test fun `sigla corta, distingue ancora E5, E10 e 98`() {
        assertEquals("E5", PumpFuel.ES_95E5.short)
        assertEquals("E10", PumpFuel.ES_95E10.short)
        assertEquals("98", PumpFuel.ES_98E5.short)
        assertEquals("98", PumpFuel.ES_98E10.short)
        assertEquals("E5", PumpFuel.FR_SP95.short)
        assertEquals("E10", PumpFuel.FR_E10.short)
        assertEquals("98", PumpFuel.FR_SP98.short)
        for (f in PumpFuel.entries.filter { it.petrol == null }) assertEquals(f.label, f.short)
    }

    @Test fun `Francia, indirizzo al posto dell'insegna e nome del carburante alla pompa`() {
        val d = french(good, "4600000;100000;A;Aire;;;;;;;;;;;;1.099;2026-12-01T10:11:00+00:00")
        assertEquals(LocalDate.of(2026, 12, 23), d.day)
        val s = d.stations[0]
        assertEquals("1; Rue \"de\" l'Été, Ville", s.brand)
        assertEquals(46.0, s.lat, 0.0)
        assertEquals(-1.0, s.lon, 1e-4)
        assertEquals(FuelCountry.FR, s.country)
        assertFalse(s.highway)
        assertEquals(listOf("Gazole", "E10", "SP98", "E85"), s.offers.map { it.grade })
        assertEquals(FuelOffer(FuelType.PETROL, null, 1.909, LocalDate.of(2026, 12, 20), "E10"), s.offers[1])
        assertEquals(FuelType.ETHANOL, s.offers[3].type)
        assertEquals("Aire", d.stations[1].brand)
        assertTrue(d.stations[1].highway)
    }

    @Test fun `Francia, fuori prezzi assurdi, date future o rotte, coordinate mancanti`() {
        val bad = "4600000;100000;R;A;B;19.29;2026-12-23T10:11:00+00:00;1.909;2027-12-20T10:11:00+00:00;;;1.999;;;;;"
        assertEquals(1, french(good, bad, ";;R;A;B;1.929;2026-12-23T10:11:00+00:00;;;;;;;;;;", "riga;rotta", "").stations.size)
        assertThrows(IOException::class.java) { french(bad) }
    }

    @Test fun `Francia, pagina d'errore o file interrotto sono un errore`() {
        for (h in listOf("", "<html>\n", "{\"error\":1}\n", head.replace("sp98_maj;", ""))) assertThrows(h, IOException::class.java) { french(good, h = h) }
        assertThrows(IOException::class.java) { french(good.substringBefore("\n l'")) }
        for (c in listOf("select=latitude%2Clongitude", "%2Cgazole_prix%2Cgazole_maj")) assertTrue(FrenchFuel.URL.contains(c))
    }

    // ---- Spagna ----

    private fun station(id: String, price: String, lat: String = "40,000000", lon: String = "-3,000000", brand: String = "MARCA", kind: String = "P", street: String = "CALLE \\\"A\\\", 1") =
        """{"C.P.":"00000","Dirección":"$street","Latitud":"$lat","Longitud (WGS84)":"$lon","Municipio":"Pueblo","PrecioProducto":"$price","Rótulo":"$brand","Tipo Venta":"$kind","IDEESS":"$id"}"""

    private fun spanish(vararg s: String, end: String = """],"Nota":"\u00e8 {[,]}","ResultadoConsulta":"OK"}""") =
        """{"Fecha":"24\/12\/2026 18:53:18","ListaEESSPrecio":[${s.joinToString(",")}$end"""

    private fun read(json: String, fuel: PumpFuel, into: MutableMap<String, FuelStation> = LinkedHashMap()) =
        SpanishFuel.read(json.reader(), fuel, into).let { it to into }

    @Test fun `Spagna, piu' prodotti nello stesso distributore`() {
        val all = LinkedHashMap<String, FuelStation>()
        val (day, _) = read(spanish(station("1", "1,459"), station("2", "1,399", street = "AUTOPISTA AP-7 KM. 1", brand = " ")), PumpFuel.ES_95E5, all)
        read(spanish(station("1", "1,429")), PumpFuel.ES_95E10, all)
        assertEquals(today, day)
        assertEquals(listOf(FuelOffer(FuelType.PETROL, null, 1.459, today, "95 E5"), FuelOffer(FuelType.PETROL, null, 1.429, today, "95 E10")), all.getValue("1").offers)
        assertEquals("MARCA", all.getValue("1").brand)
        assertEquals("Pueblo", all.getValue("2").brand)
        assertTrue(all.getValue("2").highway)
        assertFalse(all.getValue("1").highway)
        assertEquals(FuelCountry.ES, all.getValue("1").country)
    }

    @Test fun `Spagna, fuori prezzi vuoti, coordinate sbagliate e vendita ai soli soci`() {
        val (_, all) = read(spanish(station("1", ""), station("2", "1,5", lat = "0,0", lon = "0,0"), station("3", "1,5", kind = "R"), station("4", "9,5"),
            station("5", "1,135", lat = "28,1", lon = "-15,4")), PumpFuel.ES_GASOLEO)
        assertEquals(setOf("5"), all.keys)
    }

    @Test fun `Spagna, file interrotto o formato cambiato sono un errore`() {
        for (s in listOf("", "<html>", "{}", spanish(), spanish(station("1", "1,5"), end = ""), spanish(station("1", "1,5"), end = "]"),
            spanish(station("1", "1,5"), end = """],"ResultadoConsulta":"ERROR"}"""), """{"ListaEESSPrecio":[${station("1", "1,5")}],"ResultadoConsulta":"OK"}"""))
            assertThrows(s, IOException::class.java) { read(s, PumpFuel.ES_GASOLEO) }
    }

    // ---- scelta della benzina ----

    @Test fun `la benzina scelta decide cosa si scarica e cosa si mostra`() {
        assertEquals(listOf("1", "23"), PumpFuel.wanted(FuelCountry.ES, FuelType.PETROL, PetrolChoice.ANY95).map { it.code })
        assertEquals(listOf("1"), PumpFuel.wanted(FuelCountry.ES, FuelType.PETROL, PetrolChoice.NO_E10).map { it.code })
        assertEquals(listOf("4"), PumpFuel.wanted(FuelCountry.ES, FuelType.DIESEL, PetrolChoice.OCTANE98).map { it.code })
        fun o(g: String?, p: Double) = FuelOffer(FuelType.PETROL, if (g == null) true else null, p, today, g)
        val s = listOf(FuelStation(46.0, 1.0, "A", false, listOf(o("E10", 1.8), o("SP95", 1.9), o("SP98", 2.0)), FuelCountry.FR))
        fun best(c: PetrolChoice, l: List<FuelStation> = s) = MimitData.stops(l, FuelType.PETROL, 46.0, 1.0, 5.0, today, c).single().offer.price
        assertEquals(1.8, best(PetrolChoice.ANY95), 0.0)
        assertEquals(1.9, best(PetrolChoice.NO_E10), 0.0)
        assertEquals(2.0, best(PetrolChoice.OCTANE98), 0.0)
        // In Italia la benzina e' una: la scelta non la tocca.
        assertEquals(1.7, best(PetrolChoice.OCTANE98, listOf(FuelStation(46.0, 1.0, "B", false, listOf(o(null, 1.7))))), 0.0)
    }

    @Test fun `la copia sul telefono tiene nome del carburante e self sconosciuto`() {
        val d = french(good)
        val w = StringWriter().also { MimitData.write(it, d) }
        fun back(s: String) = MimitData.read(s.reader().buffered(), 46.0, -1.0, 10.0, FuelCountry.FR).stations
        assertEquals(d.stations, back(w.toString()))
        // Una benzina che non si riconosce non si mostra: potrebbe essere E10.
        assertEquals(listOf("Gazole", "SP98", "E85"), back(w.toString().replace("FR_E10", "altro")).single().offers.map { it.grade })
        assertFalse(PumpFuel.fits(FuelOffer(FuelType.PETROL, null, 1.8, today, "altro"), PetrolChoice.NO_E10))
    }

    // ---- paese ----

    @Test fun `il paese segue la rete, se il punto gli sta intorno`() {
        assertEquals(FuelCountry.IT, FuelCountries.at(45.46, 9.19, "IT"))
        assertEquals(FuelCountry.FR, FuelCountries.at(43.70, 7.27, "FR")) // Nizza: nel rettangolo dell'Italia
        assertEquals(FuelCountry.FR, FuelCountries.at(43.73, 7.42, "MC"))
        assertEquals(FuelCountry.ES, FuelCountries.at(28.1, -15.4, "ES"))
        assertEquals(FuelCountry.ES, FuelCountries.at(40.4, -3.7, "IT")) // ultima rete vista a casa, poi l'aereo
        for ((la, lo, iso) in listOf(Triple(52.5, 13.4, "DE"), Triple(48.0, 7.85, "DE"), Triple(38.7, -9.1, "PT"), Triple(42.5, 1.5, "AD"), Triple(51.5, 0.0, "GB")))
            assertNull(iso, FuelCountries.at(la, lo, iso))
    }

    @Test fun `senza rete valgono i confini approssimati, e l'Italia resta com'era`() {
        for ((la, lo) in listOf(45.46 to 9.19, 46.5 to 11.35, 37.5 to 15.1)) for (iso in listOf(null, "", "AT", "CH")) assertEquals(FuelCountry.IT, FuelCountries.at(la, lo, iso))
        assertEquals(FuelCountry.FR, FuelCountries.at(48.85, 2.35, null))
        assertEquals(FuelCountry.FR, FuelCountries.at(43.6, 1.44, null)) // Tolosa
        assertEquals(FuelCountry.ES, FuelCountries.at(41.4, 2.17, null)) // Barcellona
        assertEquals(FuelCountry.ES, FuelCountries.at(42.8, -1.65, null)) // Pamplona
        assertNull(FuelCountries.at(60.0, 10.0, null))
    }

    @Test fun `mediana dove il self non e' indicato`() {
        fun s(km: Double, p: Double) = FuelStation(46.0 + km / FuelStation.KM_PER_DEG, 1.0, "A", false, listOf(FuelOffer(FuelType.DIESEL, null, p, today, "Gazole")), FuelCountry.FR)
        val m = MimitData.median(FuelStationData(today, listOf(s(1.0, 1.8), s(2.0, 1.9), s(3.0, 2.0), s(20.0, 3.0))), 46.0, 1.0) { it.type == FuelType.DIESEL }!!
        assertEquals(1.9, m.perLiter, 0.0)
        assertEquals(3, m.stations)
        assertNull(MimitData.median(FuelStationData(today, emptyList()), 46.0, 1.0) { true })
    }
}
