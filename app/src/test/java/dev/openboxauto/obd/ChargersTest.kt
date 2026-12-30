package dev.openboxauto.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Colonnine di OpenStreetMap: lettura dell'elenco, vicinanza, righe della scheda e auto che si ricaricano. */
class ChargersTest {

    private val file = """
        #chargers	1	IT	2026-12-30T10:00:00Z	(c) OpenStreetMap contributors, ODbL 1.0
        45.05000	9.00000	Lontana	22		0.4	2024-03-17	2	
        45.01000	9.00000	Vicina	+	150			4	c
        45.02000	9.00000							
        rovinata
        46.90000	9.00000	Fuori	22					
        45.03000	9.00000	Supermercato	11		0	2025-10-04		
    """.trimIndent()

    @Test fun elenco() {
        assertNull(ChargerList.parse(file.lineSequence(), "FR"))
        assertNull(ChargerList.parse("<html>".lineSequence(), "IT"))
        assertEquals(5, ChargerList.parse(file.lineSequence(), "IT")!!.size)
        val near = ChargerList.nearest(ChargerList.parse(file.lineSequence(), "IT", 45.0, 9.0, 60.0)!!, 45.0, 9.0, 10.0, 5)
        assertEquals(listOf("Vicina", "Supermercato", "", "Lontana"), near.map { it.charger.name })
        val (a, c, b, d) = near.map { it.charger }
        assertEquals(listOf(0.0, 150.0, null), listOf(a.ac, a.dc, a.price))
        assertTrue(a.customers)
        assertEquals(listOf(null, null, null), listOf(b.ac, b.dc, b.price))
        assertEquals(0.0, c.price!!, 0.0)
        assertEquals(LocalDate.of(2024, 3, 17) to 0.4, d.day to d.price)
    }

    @Test fun righe() {
        assertEquals(2 to 1, ChargerList.share(3, 5, 5))
        assertEquals(3 to 2, ChargerList.share(5, 5, 5))
        assertEquals(0 to 3, ChargerList.share(3, 0, 5)) // elettrica
        assertEquals(3 to 0, ChargerList.share(3, 5, 0))
        assertEquals(1 to 4, ChargerList.share(5, 1, 5))
        assertEquals(4 to 1, ChargerList.share(5, 5, 1))
        assertEquals(0 to 0, ChargerList.share(0, 0, 0))
    }

    @Test fun conLaPresa() {
        for ((make, model) in listOf("Geely" to "Starray EM-i Max+", "Mercedes-Benz" to "C 300 de plug-in", "Tesla" to "Model 3", "Fiat" to "500e", "Volkswagen" to "e-Golf", "MG" to "ZS EV"))
            assertTrue(model, Ev.plugIn(make, model))
        for ((make, model) in listOf("Opel" to "Crossland X", "Jaguar" to "E-Pace", "Mercedes-Benz" to "E-Class", "Toyota" to "Yaris Hybrid", "Volkswagen" to "Golf"))
            assertFalse(model, Ev.plugIn(make, model))
    }

    @Test fun listini() {
        val file = """
            #chargerprices	1	IT	2026-12-30
            #read	https://a	2026-12-30
            neogy|alperia	Neogy	46.5,10.4,47.1,12	0.45	0.55	2026-12-30		https://n
            neogy|alperia	Neogy		0.67	0.79;100:0.98	2026-12-30		https://n
            enel|ewiva	Enel		0.73	0.79;100:0.82	2026-12-01		https://e
            a2a	A2A		0.73		2026-12-01	Enel On Your Way	https://e
            rotta	x	1,2	a	b	c	d	e
        """.trimIndent()
        val today = java.time.LocalDate.of(2026, 12, 31)
        assertNull(ChargerPrices.parse("<html>".lineSequence(), today))
        val p = ChargerPrices.parse(file.lineSequence(), today)!!
        fun of(name: String, ac: Double?, dc: Double?, lat: Double = 45.0, lon: Double = 11.0) = p.of(Charger(lat, lon, name, ac, dc, null, null, 0, false))
        assertEquals(0.73 to null, of("Enel X Way", null, null)!!.let { it.ac to it.dc }) // tipo non detto: alternata
        assertEquals(0.73 to 0.79, of("ENEL", 22.0, 50.0)!!.let { it.ac to it.dc })
        assertEquals(null to 0.82, of("Ewiva", null, 300.0)!!.let { it.ac to it.dc })
        assertEquals(0.82, of("Ewiva", null, 100.0)!!.main, 0.0)
        assertNull(of("Enelbar", 22.0, null))
        assertNull(of("", 22.0, null))
        assertEquals("Enel On Your Way", of("a2a", 22.0, null)!!.app)
        assertNull(of("A2A", null, 50.0)) // la continua non e' nel listino
        assertEquals(0.45, of("Alperia AG", 22.0, null, 46.6)!!.main, 0.0)
        assertEquals(0.67, of("Neogy", 22.0, null)!!.main, 0.0)
        assertNull(ChargerPrices.parse(file.lineSequence(), today.plusDays(90))!!.of(Charger(45.0, 11.0, "Enel", 22.0, null, null, null, 0, false)))
    }
}
