package dev.openboxauto.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tabelle dei codici di errore (obd/DtcTable.kt e resources/.../dtc.txt). */
class DtcTableTest {

    private fun e(part: String, fault: Char? = null, cylinder: Int = 0, bank: Int = 0, sensor: Int = 0) =
        DtcTable.Entry(part, fault, cylinder, bank, sensor)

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
    }

    @Test
    fun tabelleBenFormate() {
        val form = Regex("[PU][0-3][0-9A-F]{3}")
        assertEquals(8543, DtcTable.standard.size)
        for ((code, x) in DtcTable.standard) {
            assertTrue(code, form.matches(code) && ObdDtcInfo.isGeneric(code))
            assertTrue(code, x.part in DtcTable.PARTS && (x.fault == null || x.fault in DtcTable.FAULTS))
            assertTrue(code, x.cylinder in 0..12 && x.bank in 0..2 && x.sensor in 0..9)
        }
        assertEquals(1056, DtcTable.psa.size)
        for ((code, parts) in DtcTable.psa) {
            assertTrue(code, form.matches(code) && parts.size in 1..3 && parts.all { it in DtcTable.PARTS })
            assertFalse(code, code in PsaDtc.TEXTS)
        }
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
