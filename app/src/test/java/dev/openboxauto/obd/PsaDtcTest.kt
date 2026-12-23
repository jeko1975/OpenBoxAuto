package dev.openboxauto.obd

import dev.openboxauto.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Codici di errore PSA (obd/PsaDtc.kt): componenti e auto a cui valgono. */
class PsaDtcTest {

    @Test
    fun cerinaEAdBlueNonSiConfondono() {
        for (c in listOf("P1434", "P1435")) assertEquals(R.string.psa_dtc_additive_pump, PsaDtc.TEXTS[c])
        assertEquals(R.string.psa_dtc_additive_link, PsaDtc.TEXTS["U0118"])
        assertEquals(R.string.psa_dtc_additive_tank, PsaDtc.TEXTS["P15B3"])
        for (c in listOf("P202D", "P21C5")) assertEquals(R.string.psa_dtc_adblue_level, PsaDtc.TEXTS[c])
    }

    @Test
    fun codiciBenFormati() {
        for (c in PsaDtc.TEXTS.keys) assertTrue(c, Regex("[PU][0-3][0-9A-F]{3}").matches(c))
        assertEquals(269, PsaDtc.TEXTS.size)
    }

    @Test
    fun cilindroDellaBobina() {
        val coils = PsaDtc.TEXTS.filterValues { it == R.string.psa_dtc_coil }.keys.sorted()
        assertEquals(listOf(1, 1, 2, 2, 3, 3, 4, 4), coils.map { PsaDtc.cylinder(it) })
    }

    @Test
    fun opelSoloSeNataConPsa() {
        assertTrue(PsaDtc.applies("Opel", "Crossland X", 2017))
        assertTrue(PsaDtc.applies("Opel", "Crossland", 0))
        assertTrue(PsaDtc.applies("Vauxhall", "Corsa", 2021))
        assertFalse(PsaDtc.applies("Opel", "Corsa", 2017))
        assertFalse(PsaDtc.applies("Opel", "Corsa", 0))
        assertFalse(PsaDtc.applies("Opel", "Mokka X", 2018))
        assertFalse(PsaDtc.applies("Opel", "Zafira", 2016))
        assertFalse(PsaDtc.applies("Opel", "", 2017))
    }

    @Test
    fun altreMarche() {
        assertTrue(PsaDtc.applies("Peugeot", "", 0))
        assertTrue(PsaDtc.applies("Citroën", "C3", 2015))
        assertFalse(PsaDtc.applies("Geely", "Starray", 2025))
        assertFalse(PsaDtc.applies("", "", 0))
    }
}
