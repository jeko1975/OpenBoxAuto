package dev.openboxauto.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioNetTest {
    private fun s(name: String, kbit: Int, site: String = "radiox.it", url: String = "https://x/$name/$kbit", country: String = "IT") =
        Station("$name$kbit", name, url, country = country, bitrate = kbit, site = site)

    @Test fun `la versione leggera e' la stessa radio`() {
        val best = s("Radio Piterpan (HQ)", 128)
        assertEquals(64, LightRules.lighter(best, listOf(best, s("Radio Piterpan", 64)))?.bitrate)
        assertEquals(48, LightRules.lighter(s("Radio X MP3 128k", 128), listOf(s("RADIO X - AAC+ 48 kbps", 48)))?.bitrate)
        // Fra piu' leggere, la migliore fino a 64; se no la piu' piccola.
        assertEquals(64, LightRules.lighter(s("X Y", 320), listOf(s("X Y", 32), s("X Y", 64), s("X Y", 128)))?.bitrate)
        assertEquals(96, LightRules.lighter(s("X Y", 320), listOf(s("X Y", 96), s("X Y", 128)))?.bitrate)
    }

    @Test fun `mai un'altra radio`() {
        val x = s("Radio Deejay", 128)
        assertNull(LightRules.lighter(x, listOf(s("Radio Deejay 80", 48)))) // un decennio, non una qualita'
        assertNull(LightRules.lighter(x, listOf(s("Radio Deejay", 48, site = "altro.it"))))
        assertNull(LightRules.lighter(x, listOf(s("Radio Deejay", 48, country = "FR"))))
        assertNull(LightRules.lighter(s("Radio Deejay", 128, site = ""), listOf(s("Radio Deejay", 48, site = ""))))
        assertNull(LightRules.lighter(s("Uno", 128, site = "stream.zeno.fm"), listOf(s("Uno", 48, site = "stream.zeno.fm")))) // ospita tutti
        assertNull(LightRules.lighter(s("RTL 102.5", 128), listOf(s("RTL 103", 48))))
    }

    @Test fun `deve pesare davvero meno`() {
        assertNull(LightRules.lighter(s("X Y", 128), listOf(s("X Y", 112), s("X Y", 0), s("X Y", 8))))
        assertNull(LightRules.lighter(s("X Y", 0), listOf(s("X Y", 48)))) // senza sapere quanto pesa quella di adesso no
    }

    @Test fun `dell'elenco si tengono solo le stazioni con piu' versioni`() {
        val every = ArrayList<Station>()
        RadioRules.parse("""[{"stationuuid":"1","name":"Radio X","url":"http://a","bitrate":128,"homepage":"https://www.radiox.it/","countrycode":"IT"},
            {"stationuuid":"2","name":"RADIO x","url":"http://b","bitrate":48,"homepage":"http://radiox.it","countrycode":"IT"},
            {"stationuuid":"3","name":"Sola","url":"http://c","bitrate":128,"homepage":"http://sola.it","countrycode":"IT"}]""", LinkedHashMap(), every = every)
        assertEquals(3, every.size)
        val index = LightRules.index(every)
        assertEquals(listOf("radiox/radiox.it/IT"), index.keys.toList())
        assertEquals("http://b", LightRules.lighter(every[0], index.values.single())?.url)
    }

    @Test fun `si scende al secondo vuoto vicino, non al primo`() {
        val j = NetJudge()
        assertFalse(j.stall(1_000_000))
        assertFalse(j.stall(1_000_000 + 10 * 60_000))
        assertTrue(j.stall(1_000_000 + 11 * 60_000))
        assertFalse(j.long(5_000, true))
        assertTrue(j.long(20_000, true))
        assertFalse(j.long(20_000, false)) // galleria: cambiare versione non serve
    }

    @Test fun `si risale con calma, e sempre piu' tardi se si inciampa`() {
        val j = NetJudge()
        j.light(0)
        assertFalse(j.steady(60_000))
        assertTrue(j.steady(NetJudge.CALM_MS))
        j.notYet(180_000) // la prova dice di no
        assertFalse(j.steady(180_000 + NetJudge.CALM_MS))
        assertTrue(j.steady(180_000 + 2 * NetJudge.CALM_MS))
        j.best(600_000)
        assertTrue(j.stall(650_000)) // inciampa subito: si riscende al primo vuoto
        assertEquals(4 * NetJudge.CALM_MS, j.calm)
        repeat(9) { j.notYet(0) }
        assertEquals(NetJudge.MOST_MS, j.calm)
        j.best(2_000_000)
        j.fine(2_000_000 + 11 * 60_000)
        assertEquals(NetJudge.CALM_MS, j.calm)
    }

    @Test fun `dopo piu' vuoti si riparte con piu' scorta`() {
        assertEquals(listOf(3000L, 3000L, 6000L, 10000L, 10000L), (0..4).map(LightRules::restartMs))
    }

    @Test fun `i dati di oggi e del mese`() {
        val c = DataCount()
        c.add(100, true, "2026-12-30")
        c.add(50, false, "2026-12-30")
        assertEquals(listOf(150L, 100L, 150L, 100L), c.read("2026-12-30"))
        val again = DataCount(c.write())
        again.add(10, true, "2026-12-31")
        assertEquals(listOf(10L, 10L, 160L, 110L), again.read("2026-12-31"))
        assertEquals(listOf(0L, 0L, 0L, 0L), again.read("2027-01-01"))
        assertEquals(listOf(0L, 0L, 0L, 0L), DataCount("rovinato").read("2027-01-01"))
    }

    @Test fun `i titoli dentro il flusso`() {
        assertEquals("Mina - Città vuota", Icy.title("StreamTitle='Mina - Città vuota';StreamUrl='';".toByteArray() + ByteArray(5)))
        assertEquals("Mina - Città vuota", Icy.title("StreamTitle='Mina - Città vuota';".toByteArray(Charsets.ISO_8859_1)))
        assertEquals("L'Artista - Un'altra", Icy.title("StreamTitle='L'Artista - Un'altra';".toByteArray()))
        assertNull(Icy.title("StreamUrl='x';".toByteArray()))
    }

    @Test fun `il titolo si mostra quando ci arriva il suono`() {
        val t = TitleLine()
        assertNull(t.at(0))
        t.add(500, "Uno")
        t.add(60_000, "Due")
        t.add(61_000, "Due")
        assertEquals(listOf("Uno", "Uno", "Due", "Uno"), listOf(0L, 59_000L, 60_000L, 30_000L).map(t::at))
    }

    /** Cinque nazioni da 2000 loghi: dal vero, a ogni avvio se ne buttavano 2000 e in Wi-Fi si riscaricavano. */
    @Test fun `i loghi scaricati da soli non arrivano mai al punto di buttarne`() {
        var files = 0
        repeat(8) { files += minOf(2000, RadioLogos.room(files)) * 2 }
        assertTrue(files in 15_000..16_000)
        assertEquals(0, RadioLogos.room(20_000))
    }
}
