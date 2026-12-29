package dev.openboxauto.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tabelle dei codici di errore (obd/DtcTable.kt e resources/.../dtc.txt). */
class DtcTableTest {

    private fun e(part: String, fault: Char? = null, cylinder: Int = 0, bank: Int = 0, sensor: Int = 0, place: Int = 0) =
        DtcTable.Entry(part, fault, cylinder, bank, sensor, place)

    @Test
    fun codiciStandardNoti() {
        val s = DtcTable.standard
        assertEquals(e("o2", 'l', bank = 1, sensor = 1), s["P0131"])
        assertEquals(e("o2_heater", 'c', bank = 1, sensor = 2), s["P0141"])
        assertEquals(e("injector", 'c', cylinder = 1), s["P0201"])
        assertEquals(e("misfire", cylinder = 12), s["P0312"])
        assertEquals(e("catalyst", 'e', bank = 1), s["P0420"])
        assertEquals(e("egr", 'b'), s["P0401"])
        assertEquals(e("ect", 'h'), s["P0118"])
        assertEquals(e("battery12", 'b'), s["P0562"])
        assertEquals(e("link_engine", 'n'), s["U0100"])
        assertEquals(e("fuel_rail", 'c', bank = 1), s["P0190"])
        // carrozzeria e telaio
        assertEquals(e("airbag", place = 5), s["B0001"])
        assertEquals("wheel_speed" to 1, s["C0031"]!!.let { it.part to it.place })
        assertEquals("wheel_speed" to 4, s["C003A"]!!.let { it.part to it.place })
        assertEquals("abs_pump", s["C0020"]!!.part)
    }

    @Test
    fun tabelleBenFormate() {
        val form = Regex("[PUBC][0-3][0-9A-F]{3}")
        assertEquals(8543 + 747, DtcTable.standard.size)
        for ((code, x) in DtcTable.standard) {
            assertTrue(code, form.matches(code) && ObdDtcInfo.isGeneric(code))
            assertTrue(code, x.part in DtcTable.PARTS && (x.fault == null || x.fault in DtcTable.FAULTS))
            assertTrue(code, x.cylinder in 0..12 && x.bank in 0..2 && x.sensor in 0..9 && x.place in 0..8)
        }
        assertEquals(1056, DtcTable.psa.size)
        for ((code, parts) in DtcTable.psa) {
            assertTrue(code, form.matches(code) && parts.size in 1..3 && parts.all { it in DtcTable.PARTS })
            assertFalse(code, code in PsaDtc.TEXTS)
        }
    }

    /** Codici del costruttore: solo P1, solo con la marca giusta, e mai al posto di uno standard. */
    @Test
    fun codiciDelleMarche() {
        assertEquals(2146, DtcTable.makers.values.distinctBy { System.identityHashCode(it) }.sumOf { it.size })
        for ((make, codes) in DtcTable.makers) for ((code, x) in codes) {
            assertTrue("$make $code", code.startsWith("P1") && !ObdDtcInfo.isGeneric(code) && code !in DtcTable.standard)
            assertTrue("$make $code", x.part in DtcTable.PARTS && (x.fault == null || x.fault in DtcTable.FAULTS))
        }
        assertEquals(e("misfire", cylinder = 2), DtcTable.makers["bmw"]!!["P1345"])
        assertTrue(DtcTable.makers["audi"] === DtcTable.makers["volkswagen"])
        assertNull(DtcTable.makers["opel"])
        assertNull(DtcTable.makers["geely"])
    }

    /** Dove i motori PSA non concordano si dicono tutti i componenti; i codici P1 non sono standard. */
    @Test
    fun codiciPsa() {
        assertEquals(listOf("fuel_reg", "filter"), DtcTable.psa["P1206"])
        assertEquals(listOf("valves"), DtcTable.psa["P1007"])
        assertNull(DtcTable.standard["P1007"])
        assertNull(DtcTable.standard["P1435"])
    }

    @Test
    fun maiuscoleAMetaFrase() {
        assertEquals("filtro antiparticolato", DtcTable.inSentence("Filtro antiparticolato", "it"))
        assertEquals("AdBlue: livello", DtcTable.inSentence("AdBlue: livello", "it"))
        assertEquals("Kupplung", DtcTable.inSentence("Kupplung", "de"))
    }
}
