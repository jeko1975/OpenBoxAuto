package dev.openboxauto.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cronologia, gruppi e flussi dentro una pagina. */
class RadioExtrasTest {
    private fun s(id: String, url: String = "http://$id.it/") = Station(id, id.uppercase(), url)

    @Test fun cronologia() {
        assertEquals(listOf("b", "a", "c"), HistoryRules.stations(listOf(s("a"), s("b"), s("c")), s("b")).map { it.id })
        val one = HistoryRules.songs(emptyList(), Heard(1, "Radio Uno", "A - B"))
        assertEquals(one, HistoryRules.songs(one, Heard(2, "Radio Uno", "A - B")))
        assertEquals(one, HistoryRules.songs(one, Heard(2, "Radio Uno", "RADIO UNO")))
        assertEquals(2, HistoryRules.songs(one, Heard(2, "Radio Due", "A - B")).size)
        assertEquals(one, HistoryRules.read(HistoryRules.write(one)))
    }

    @Test fun `ordinare un gruppo non sposta le altre`() =
        assertEquals(listOf("c", "b", "a", "d"), Station.placed(listOf("a", "b", "c", "d").map(::s), listOf("c", "a", "tolta")).map { it.id })

    @Test fun `i flussi di una pagina`() {
        val page = """<script src="/player.js"></script><img src="https://r.it/live/logo.png"><a href="/news">x</a>
            <script>var o={"url":"https:\/\/cdn.it\/r\/stream.m3u8?x=1&amp;y=2"}</script><audio src='//ice.it:8000/r.mp3'></audio><a data-s="http://s.it:8000/live">"""
        assertEquals(listOf("https://ice.it:8000/r.mp3", "https://cdn.it/r/stream.m3u8?x=1&y=2", "http://s.it:8000/live"), AddRules.streams(page, "https://r.it/ascolta"))
        assertTrue(AddRules.streams("<html>", "https://r.it").isEmpty())
        assertEquals("https://r.it/a" to "Radio X", AddRules.shared("Radio X - https://r.it/a"))
        assertNull(AddRules.shared("ciao"))
    }

    @Test fun `dove sta il lettore`() {
        val page = """<iframe src="https://play.it/1"></iframe><a href="/ascolta-la-radio/">x</a><a href="/news/ascolta-chi-parla/articolo/">y</a>
            <script src="/js/menu.js"></script><script src="https://cdn.it/player.js"></script><script src="https://www.google.com/player.js"></script>"""
        assertEquals(listOf("https://play.it/1", "https://www.r.it/ascolta-la-radio/") to listOf("https://cdn.it/player.js", "https://www.r.it/js/menu.js"), AddRules.places(page, "https://www.r.it/"))
        assertEquals(listOf("zeta", "fip", "subasio", "radio"), listOf("https://www.radiozeta.it", "https://r.fr/fip", "https://www.radiosubasio.it/player/", "https://radio.it/").map(AddRules::brand))
        // Un sito con piu' canali: prima quello che si chiama come la pagina.
        assertEquals("https://s.fr/fip/fip.m3u8", AddRules.streams("""'https://s.fr/inter/a.m3u8' `https://s.fr/fip/fip.m3u8`""", "https://r.fr/fip").first())
        assertEquals("Radio X", AddRules.named("/live-128", "Radio X"))
    }

    @Test fun `il sito di una radio dell'elenco`() {
        fun st(name: String, site: String) = Station(name, name, "http://x/$name", site = site)
        val all = listOf(st("RTL 102.5", "rtl.it"), st("Radio Zeta", "play.rtl.it"), st("Radio Zeta Due", "rtl.it"), st("Altra", "altra.it"))
        fun at(url: String, sure: Boolean = true) = AddRules.listed(url, all, sure).map { it.name }
        assertEquals(listOf("RTL 102.5", "Radio Zeta", "Radio Zeta Due"), at("https://www.rtl.it/"))
        assertEquals(listOf("Radio Zeta", "Radio Zeta Due", "RTL 102.5"), at("https://radiozeta.rtl.it"))
        assertEquals(emptyList<String>(), at("https://rtl.it/notizie"))
        assertEquals(3, at("https://rtl.it/notizie", false).size)
        assertEquals(listOf("Radio Zeta", "Radio Zeta Due"), at("https://rtl.it/zeta"))
        assertEquals(emptyList<String>(), at("https://sconosciuta.it"))
    }
}
