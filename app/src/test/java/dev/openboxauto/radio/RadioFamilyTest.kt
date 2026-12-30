package dev.openboxauto.radio

import org.junit.Assert.assertEquals
import org.junit.Test

class RadioFamilyTest {
    private fun s(name: String, site: String = "", url: String = name) = Station(name, name, "http://a/$url", country = "IT", site = site)
    private fun names(s: Station, l: List<Station>) = RadioFamily.of(s, l).map { it.name }

    @Test fun `i canali della stessa emittente`() {
        val l = listOf(s("RTL 102.5", "rtl.it"), s("RTL 102.5 Best", "play.rtl.it"), s("RTL 102.5 Best [Mobile 48kbps]", "rtl.it"), s("Radio Zeta", "radiozeta.rtl.it"),
            s("RTL 102.5 news"), s("RTL Sachsen", "rtl.de"), s("RTL 102.5 fan", "zeno.fm"), s("Altra"))
        val same = listOf("RTL 102.5", "RTL 102.5 Best", "Radio Zeta", "RTL 102.5 news")
        assertEquals(same, names(l[0], l))
        assertEquals(same, names(l[4], l)) // senza sito: dal nome
        assertEquals(emptyList<String>(), names(l[6], l))
        assertEquals(emptyList<String>(), names(l[7], l))
    }

    @Test fun `lo stesso flusso e' un canale solo, e resta quella scelta`() {
        val l = listOf(s("Virgin Radio Italy", "virgin.it", "v"), s("Virgin Radio Italia", "virgin.it", "v"), s("Virgin Rock", "virgin.it"))
        assertEquals(listOf("Virgin Radio Italy", "Virgin Rock"), names(l[0], l))
        assertEquals(listOf("Virgin Radio Italia", "Virgin Rock"), names(l[1], l))
        assertEquals(emptyList<String>(), names(l[0], l.take(2)))
    }

    @Test fun `un sito che ospita radio di tutti non e' un'emittente`() {
        val l = listOf("Alfa", "Beta", "Gamma", "Delta Rock", "Delta Jazz", "Omega").map { s(it, "ospite.net") }
        assertEquals(emptyList<String>(), names(l[0], l))
        assertEquals(listOf("Delta Rock", "Delta Jazz"), names(l[3], l))
        assertEquals("bbc.co.uk", RadioFamily.home("sounds.bbc.co.uk"))
        assertEquals("", RadioFamily.home("192.168.1.5"))
        assertEquals("", RadioFamily.home("stream.zeno.fm"))
    }
}
