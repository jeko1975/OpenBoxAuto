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
}
