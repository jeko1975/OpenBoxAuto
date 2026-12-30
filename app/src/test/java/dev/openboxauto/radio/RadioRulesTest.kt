package dev.openboxauto.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioRulesTest {
    private fun s(id: String, name: String, place: String = "") = Station(id, name, "https://x/$id", place = place)

    @Test fun `il paese e' quello di Android finche' non se ne sceglie uno`() {
        assertEquals("IT", RadioRules.country(null, "it"))
        assertEquals("IT", RadioRules.country(RadioRules.AUTO, "IT"))
        assertEquals("FR", RadioRules.country("FR", "IT"))
        assertEquals("", RadioRules.country(RadioRules.WORLD, "IT"))
        assertEquals("", RadioRules.country(null, ""))
        assertEquals("", RadioRules.country(null, "419")) // spagnolo dell'America Latina: non e' un paese
    }

    @Test fun `di un paese si chiedono tutte`() {
        assertTrue("limit=1000&countrycode=IT" in RadioRules.query("IT")) // a blocchi
        assertTrue("limit=1000&offset=2000&countrycode=IT" in RadioRules.query("IT", offset = 2000))
        assertTrue("limit=500" in RadioRules.query(""))
        val q = RadioRules.query("", "caffè & jazz")
        assertTrue(q, "name=caff%C3%A8+%26+jazz" in q && "limit=100" in q)
    }

    @Test fun `elenco - i doppioni e quelle senza indirizzo si saltano`() {
        val l = RadioRules.parse("""[
            {"stationuuid":"1","name":"  Rai  Radio 1 ","url":"http://a/1.m3u","url_resolved":"http://a/1.mp3","hls":0,"countrycode":"IT","state":"Roma","codec":"MP3","bitrate":256,"favicon":"null"},
            {"stationuuid":"2","name":"RAI RADIO 1","url":"http://b/1","url_resolved":"","countrycode":"IT"},
            {"stationuuid":"3","name":"Rotta","url":"ftp://c","url_resolved":"","countrycode":"IT"},
            {"stationuuid":"4","name":"name	Margherita","url":"http://d/x.m3u8?k=1","countrycode":"IT"}]""")
        assertEquals(listOf("1", "4"), l.map { it.id })
        assertEquals(Station("1", "Rai Radio 1", "http://a/1.mp3", false, "", "IT", "Roma", "MP3", 256), l[0])
        assertEquals("MP3 256k", l[0].quality)
        assertEquals("Margherita", l[1].name)
        assertTrue(l[1].hls)
        assertEquals(l, Station.list(Station.write(l)))
    }

    @Test fun `i canali col piu' non sono doppioni della radio principale`() {
        fun o(id: String, name: String) = """{"stationuuid":"$id","name":"$name","url":"http://a/$id","countrycode":"IT"}"""
        val l = RadioRules.parse("[" + listOf(o("1", "Radio Subasio"), o("2", "Radio Subasio+"), o("3", "RADIO SUBASIO"), o("4", "Radio Subasio Plus"), o("5", "???"), o("6", "?????")).joinToString(",") + "]")
        assertEquals(listOf("1", "2", "5", "6"), l.map { it.id })
        assertEquals(listOf("1", "2"), RadioRules.filter(l, "subasio").map { it.id })
    }

    @Test fun `con poca rete non si passa dal canale col piu' alla radio principale`() {
        fun v(name: String, kbps: Int) = Station("$name$kbps", name, "http://a/$name$kbps", country = "IT", bitrate = kbps, site = "radiosubasio.it")
        val plus = v("Radio Subasio+", 128)
        assertNull(LightRules.lighter(plus, listOf(plus, v("Radio Subasio", 48))))
        assertEquals("Radio Subasio+ AAC+", LightRules.lighter(plus, listOf(plus, v("Radio Subasio", 48), v("Radio Subasio+ AAC+", 64)))?.name)
        assertNull(LightRules.key(v("MP3 128k", 128))) // solo la qualita': non dice che radio e'
    }

    @Test fun `una radio salvata rovinata non fa perdere le altre`() {
        assertEquals(listOf("1"), Station.list("""[{"id":"1","name":"a","url":"http://a"},{"id":"2","url":"javascript:x"}]""").map { it.id })
        assertEquals(emptyList<Station>(), Station.list("non e' json"))
        assertEquals(emptyList<Station>(), Station.list(null))
    }

    @Test fun `ricerca per nome e provincia, senza accenti`() {
        val l = listOf(s("a", "Dance Deejay"), s("b", "Radio Più", "Veneto"), s("c", "Radio Deejay"), s("d", "Deejay Time"))
        assertEquals(listOf("c", "d", "a"), RadioRules.filter(l, "deejay").map { it.id })
        assertEquals(listOf("b"), RadioRules.filter(l, "piu veneto").map { it.id })
        assertEquals(listOf("c"), RadioRules.filter(l, "RADIO dee").map { it.id })
        assertEquals(l, RadioRules.filter(l, "  "))
        assertEquals(emptyList<Station>(), RadioRules.filter(l, "zzz"))
    }

    @Test fun `avanti e indietro girano in tondo`() {
        val l = listOf(s("a", "A"), s("b", "B"), s("c", "C"))
        assertEquals("b", RadioRules.neighbour(l, l[0], 1)?.id)
        assertEquals("c", RadioRules.neighbour(l, l[0], -1)?.id)
        assertEquals("a", RadioRules.neighbour(l, s("z", "Z"), 1)?.id)
        assertNull(RadioRules.neighbour(l.take(1), l[0], 1))
        assertNull(RadioRules.neighbour(emptyList(), null, 1))
    }

    @Test fun `il brano in onda`() {
        assertEquals("L'Artista - Un titolo", RadioRules.song(" L'Artista -  Un titolo "))
        assertEquals("", RadioRules.song(" - "))
        assertEquals("", RadioRules.song(null))
        assertEquals("Via - Claudio Baglioni", RadioRules.song("Via~Claudio Baglioni~~1981~~311~2026-12-28T07:45:38~Radio~225.96~318a5c87"))
        assertEquals("Radio Disco", RadioRules.song("Radio Disco~~~~~6~2026"))
        assertEquals("BETTE DAVIS EYES - KIM CARNES", RadioRules.song("Song*BETTE DAVIS EYES*KIM CARNES*1981*8cbb75bd-1a5c"))
        assertEquals("Salieri - Sinfonia", RadioRules.song("Salieri - Sinfonia  { info: sito.it }"))
        assertEquals("Vasco - Albachiara", RadioRules.song("""x="1" text="Vasco - Albachiara" y="2""""))
    }

    @Test fun `le attese fra un tentativo e l'altro`() {
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 15000L, 15000L), (1..6).map(RadioRules::retryMs))
    }

    private fun g(name: String, tags: String = "") = Genre.of(Station("x", name, "https://x", tags = tags))

    @Test fun `le categorie dalle etichette e dal nome`() {
        assertEquals(setOf(Genre.NEWS), g("Radio 24", "news talk"))
        assertEquals(setOf(Genre.POP, Genre.ROCK), g("Una", "pop rock"))
        assertTrue(Genre.ITALIAN in g("Radio Italia Solo Musica Italiana", ""))
        assertEquals(setOf(Genre.ROCK, Genre.OLDIES), g("Virgin Radio Rock '80"))
        assertEquals(setOf(Genre.SPORT), g("Radio Sportiva"))
        assertEquals(setOf(Genre.CLASSICAL), g("Una", "Clásica"))
        assertEquals(setOf(Genre.NEWS), g("Eine", "Nachrichten"))
        assertEquals(setOf(Genre.POP), g("RTL 102.5"))
    }

    @Test fun `le categorie non si fanno ingannare`() {
        assertEquals(emptySet<Genre>(), g("Radio Popolare")) // non e' pop
        assertEquals(emptySet<Genre>(), g("Radio Uno 90.5 FM")) // una frequenza, non gli anni Novanta
        assertEquals(emptySet<Genre>(), g("Antenna", "italy,milano"))
    }

    @Test fun `elenco diviso - ogni radio sta da qualche parte`() {
        val l = StationList(listOf(s("a", "Zeta Rock"), s("b", "Boh"), s("c", "Àncora Jazz")))
        assertEquals(listOf(Genre.ROCK, Genre.JAZZ, Genre.OTHER), l.byGenre.keys.toList())
        assertEquals(listOf("c", "b", "a"), l.byName.map { it.id })
        assertEquals(l.all.toSet(), l.byGenre.values.flatten().toSet())
        assertEquals(StationList.POPULAR, StationList((1..80).map { s("$it", "R$it") }).popular.size)
    }

    @Test fun `la ricerca guarda anche il genere, per ultimo`() {
        val l = listOf(s("a", "Capital").copy(tags = "jazz,soul"), s("b", "Jazz Club"))
        assertEquals(listOf("b", "a"), RadioRules.filter(l, "jazz").map { it.id })
        assertEquals(l, Station.list(Station.write(l)))
    }

    @Test fun `una stazione nuova senza etichette va dove stanno quelle del suo sito`() {
        fun t(name: String, tags: String, site: String) = Station(name, name, "https://x", tags = tags, site = site)
        val l = listOf(t("Uno", "rock", "gruppo.it"), t("Due", "rock,pop", "gruppo.it"), t("Tre", "rock", "gruppo.it"), t("Nuova", "", "gruppo.it"),
            t("Ospite", "jazz", "stream.zeno.fm"), t("Altra ospite", "", "stream.zeno.fm"),
            t("Radio Norba Music", "pop", ""), t("Radio Norba", "", ""), t("Sola", "", ""))
        val g = l.map { it.name }.zip(Categorizer.sort(l)).toMap()
        assertEquals(setOf(Genre.ROCK), g["Nuova"])
        assertEquals(setOf(Genre.OTHER), g["Altra ospite"]) // zeno.fm ospita tutti
        assertEquals(setOf(Genre.POP), g["Radio Norba"])
        assertEquals(setOf(Genre.OTHER), g["Sola"])
    }

    @Test fun `del doppione restano le etichette, e il sito si legge dalla pagina`() {
        val l = RadioRules.parse("""[{"stationuuid":"1","name":"Radio X","url":"http://a","homepage":"https://www.radiox.it:443/live?a=1"},
            {"stationuuid":"2","name":"RADIO x","url":"http://b","tags":"jazz"},{"stationuuid":"3","name":"Y","url":"http://c","homepage":"boh"}]""")
        assertEquals(listOf("1", "3"), l.map { it.id })
        assertEquals("jazz", l[0].tags)
        assertEquals(listOf("radiox.it", ""), l.map { it.site })
        assertEquals(l, Station.list(Station.write(l)))
    }

    /** Coi dati veri, se ci sono: OPENBOX_RADIO_JSON = risposta di Radio Browser salvata. */
    @Test fun `prova sull'elenco vero`() {
        val f = System.getenv("OPENBOX_RADIO_JSON")?.let { java.io.File(it) }?.takeIf { it.exists() } ?: return
        val t0 = System.nanoTime()
        val l = StationList(RadioRules.parse(f.readText()))
        println("ELENCO ${l.all.size} in ${(System.nanoTime() - t0) / 1_000_000} ms")
        for ((g, s) in l.byGenre) println("ELENCO $g ${s.size}: " + s.take(14).joinToString(" ; ") { it.name.take(26) })
        assertEquals(l.all.toSet(), l.byGenre.values.flatten().toSet())
    }

    @Test fun `le radio mute si ricordano finche' stanno nell'elenco scaricato`() {
        val m = MuteList()
        for (x in listOf(s("a", "A").copy(country = "IT"), s("b", "B").copy(country = "IT"), s("c", "C").copy(country = "FR"))) m.add(x, 1000)
        val again = MuteList(m.write())
        assertEquals(1000L, again.at("a"))
        val ids = HashSet<String>()
        RadioRules.parse("""[{"stationuuid":"z","name":"A","url":"http://z"},{"stationuuid":"a","name":"a","url":"http://a"}]""", LinkedHashMap(), ids)
        assertTrue(again.prune("IT", ids)) // "a" c'e' ancora, anche se e' un doppione; "b" no
        assertEquals(listOf(1000L, null, 1000L), listOf("a", "b", "c").map(again::at))
        assertTrue(!again.prune("", emptySet())) // tutto il mondo sono solo le piu' ascoltate: non dice chi e' sparito
        assertTrue(again.remove("a"))
        assertEquals(0, MuteList("rovinato").size)
    }

    @Test fun `le icone di un sito, la piu' grande prima`() {
        val html = """<link rel="shortcut icon" href="/f.png"><link rel='mask-icon' href='/m.png'><LINK href=//cdn.x.it/a.png rel=apple-touch-icon>
            <link rel="icon" sizes="512x512" href="g.png?a=1&amp;b=2"><link rel="icon" href="v.svg"><link rel="stylesheet" href="icon.css">"""
        assertEquals(listOf("https://r.it/x/g.png?a=1&b=2", "https://cdn.x.it/a.png", "https://r.it/f.png", "https://r.it/favicon.ico"),
            RadioRules.icons(html, "https://r.it/x/"))
        assertEquals(listOf("http://r.it/favicon.ico"), RadioRules.icons("", "http://r.it/"))
    }

    @Test fun `il logo si prende anche dal doppione`() {
        val l = RadioRules.parse("""[{"stationuuid":"a","name":"A","url":"http://a"},{"stationuuid":"b","name":"a","url":"http://b","favicon":"http://b/l.png","homepage":"https://www.a.it/"}]""")
        assertEquals(listOf("a", "http://b/l.png", "a.it"), l.single().let { listOf(it.id, it.logo, it.site) })
    }

    @Test fun `piu' nazioni, senza ripetizioni`() {
        assertEquals(listOf("IT"), RadioRules.countries(listOf(""), "IT"))
        assertEquals(listOf("IT", "FR"), RadioRules.countries(listOf("", "IT", "FR"), "IT"))
        assertEquals(listOf("DE", ""), RadioRules.countries(listOf("DE", RadioRules.WORLD), "IT"))
        assertEquals(listOf("IT"), RadioRules.countries(emptyList(), "IT"))
    }

    private fun levels(hz: Double, gain: Double) = Levels().also { o ->
        Analyzer(44_100).run(FloatArray(1024) { (gain * kotlin.math.sin(2 * Math.PI * hz * it / 44_100)).toFloat() }, o)
    }

    @Test fun `gli effetti seguono il suono`() {
        fun top(hz: Double) = levels(hz, 0.5).bands.let { b -> b.indices.maxByOrNull { b[it] }!! }
        assertTrue(top(100.0) < 4)
        assertTrue(top(1000.0) in 7..10)
        assertTrue(top(8000.0) > 13)
        // Una radio bassa si muove quasi quanto una alta; il silenzio no.
        assertTrue(levels(1000.0, 0.05).bands.max() > 0.6f)
        assertEquals(0f, levels(1000.0, 0.0).bands.max(), 0.01f)
        assertTrue(levels(440.0, 0.1).wave.all { it in -1f..1f })
    }

    @Test fun `le preferite si ordinano e nessuna si perde`() {
        val l = listOf("a", "b", "c", "d").map { Station(it, it, "http://$it") }
        fun ids(vararg v: String) = Station.ordered(l, v.toList()).map { it.id }
        assertEquals(listOf("d", "b", "a", "c"), ids("d", "b", "a", "c"))
        assertEquals(listOf("c", "a", "b", "d"), ids("c", "tolta", "a"))
        assertEquals(l, Station.ordered(l, emptyList()))
    }
}
