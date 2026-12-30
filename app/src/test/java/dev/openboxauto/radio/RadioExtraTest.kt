package dev.openboxauto.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioExtraTest {
    private val rtl = Station("1", "RTL 102.5", "http://a/1", country = "IT", site = "rtl.it")

    @Test fun `si trovano cercando e fra i canali tematici`() {
        val l = RadioExtra.with("IT", listOf(rtl))
        assertEquals(listOf("RTL 102.5 Caliente"), RadioRules.filter(l, "rtl caliente").map { it.name })
        assertTrue(RadioFamily.of(rtl, l).any { it.name == "RTL 102.5 Caliente" })
        assertEquals(listOf(rtl), RadioExtra.with("DE", listOf(rtl)))
    }

    @Test fun `se l'elenco li ha gia' restano i suoi`() {
        val e = RadioExtra.ALL.first()
        fun count(s: Station) = RadioExtra.with("IT", listOf(s)).size
        assertEquals(RadioExtra.ALL.size, count(rtl.copy(name = "rtl 102.5 caliente")))
        assertEquals(RadioExtra.ALL.size, count(rtl.copy(name = "Altro nome", url = e.url)))
    }

    @Test fun `sono scritti bene`() {
        assertEquals(RadioExtra.ALL.size, RadioExtra.ALL.map { it.id }.toSet().size)
        assertTrue(RadioExtra.ALL.all { it.url.startsWith("https://") && it.logo.startsWith("https://") && it.country.length == 2 && RadioExtra.byId(it.id) == it })
    }
}
