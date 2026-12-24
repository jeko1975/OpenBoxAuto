package dev.openboxauto.mirror

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TubeRulesTest {
    private fun search(st: String, first: String = "M-SEARCH * HTTP/1.1") = "$first\r\nHOST: 239.255.255.250:1900\r\nst: $st\r\n\r\n"
    private fun f(vararg p: Pair<String, String>) = JSONObject(p.toMap())

    @Test fun `risponde solo a chi cerca uno schermo`() {
        assertEquals(TubeRules.DIAL, TubeRules.search(search(TubeRules.DIAL), "u"))
        assertEquals("uuid:u", TubeRules.search(search("uuid:u"), "u"))
        assertNull(TubeRules.search(search("urn:schemas-upnp-org:device:MediaServer:1"), "u"))
        assertNull(TubeRules.search(search(TubeRules.DIAL, "NOTIFY * HTTP/1.1"), "u"))
        assertNull(TubeRules.search("", "u"))
        val r = TubeRules.searchReply(TubeRules.DIAL, "u", "192.168.1.20", 47821)
        assertTrue(r.contains("LOCATION: http://192.168.1.20:47821/dd.xml\r\n") && r.contains("USN: uuid:u::${TubeRules.DIAL}\r\n") && r.endsWith("\r\n\r\n"))
    }

    @Test fun `il nome del telefono non rompe la descrizione`() {
        assertTrue(TubeRules.device("Rita & <Co>", "u").contains("<friendlyName>Rita &amp; &lt;Co&gt;</friendlyName>"))
    }

    @Test fun `avvio con codice, musica e pagine web`() {
        val l = TubeRules.launch("pairingCode=ab-1%2B2&theme=cl&dialLaunch=watch")!!
        assertEquals("ab-1+2", l.code)
        assertFalse(l.music)
        assertTrue(TubeRules.launch("pairingCode=x&theme=cl&topic=music")!!.music)
        assertTrue(TubeRules.launch("pairingCode=x&theme=m")!!.music)
        assertNull(TubeRules.launch("theme=cl"))
        assertNull(TubeRules.launch("pairingCode=%"))
        assertNull(TubeRules.launch(""))
        assertTrue(TubeRules.originAllowed(null) && TubeRules.originAllowed("package:com.google.android.youtube"))
        assertFalse(TubeRules.originAllowed("https://example.com") || TubeRules.originAllowed("HTTP://10.0.0.1") || TubeRules.originAllowed("null"))
    }

    @Test fun `nella pagina entrano solo identificativi`() {
        assertEquals("aqz-KE-bpKQ", TubeRules.video("aqz-KE-bpKQ"))
        assertNull(TubeRules.video("\"),alert(1)//"))
        assertNull(TubeRules.video(""))
        assertEquals("123 456 789 012", TubeRules.code("123456789012\n"))
        assertNull(TubeRules.code("<html>"))
    }

    @Test fun `blocchi spezzati, insieme e con lettere accentate`() {
        val a = """[[0,["c","SID","",8]],[1,["S","G"]]]"""
        val b = """[[2,["setVolume",{"volume":"40","x":"è 🚗"}]],[3,["noop"]]]"""
        val text = "${a.length}\n$a${b.length}\n$b"
        val whole = TubeChunks().add(text)
        assertEquals(listOf("c", "S", "setVolume", "noop"), whole.map { it.name })
        assertEquals("SID", whole[0].args.getString(0))
        assertEquals("40", whole[2].fields.getString("volume"))
        assertEquals(0, whole[3].fields.length())
        val c = TubeChunks()
        assertEquals(listOf(0, 1, 2, 3), text.flatMap { c.add("$it") }.map { it.id })
    }

    @Test(expected = IllegalArgumentException::class) fun `una pagina d'errore non e' un blocco`() { TubeChunks().add("<HTML>\n<HEAD>") }

    @Test fun `coda del telefono`() {
        val q = TubeQueue()
        q.set(f("listId" to "RQ", "videoId" to "bbbbbbbbbbb", "currentIndex" to "1", "videoIds" to "aaaaaaaaaaa,bbbbbbbbbbb,ccccccccccc"))
        assertEquals("bbbbbbbbbbb", q.current)
        assertTrue(q.hasPrevious && q.hasNext)
        assertEquals("ccccccccccc", q.next())
        assertNull(q.next())
        // Se ne aggiunge uno davanti e si toglie il primo: si resta sullo stesso video.
        assertTrue(q.update(f("videoIds" to "ddddddddddd,bbbbbbbbbbb,ccccccccccc,aaaaaaaaaaa")))
        assertEquals("ccccccccccc", q.current)
        assertEquals("aaaaaaaaaaa", q.next())
        assertFalse(q.update(f("listId" to "RQ")))
        assertNull(q.current)
        // Un indice che non torna: conta il video.
        q.set(f("videoId" to "bbbbbbbbbbb", "currentIndex" to "7", "videoIds" to "aaaaaaaaaaa,bbbbbbbbbbb"))
        assertEquals(1, q.index)
        q.set(f("videoId" to "eeeeeeeeeee"))
        assertEquals(0, q.index)
        assertFalse(q.hasNext || q.hasPrevious)
    }

    @Test fun `quello che si dice al telefono`() {
        val q = TubeQueue()
        val s = TubeState()
        assertTrue(s.fields(q).isEmpty())
        q.set(f("listId" to "RQ", "videoId" to "aaaaaaaaaaa", "currentIndex" to "0", "videoIds" to "aaaaaaaaaaa"))
        s.status = TubeState.of(1); s.position = 12.5; s.duration = Double.NaN
        val m = s.fields(q)
        assertEquals("1", m["state"])
        assertEquals("12.500", m["currentTime"])
        assertEquals("0", m["duration"])
        assertEquals("aaaaaaaaaaa", m["videoId"])
        assertFalse("videoId" in s.fields(null))
        assertEquals(TubeState.PAUSED, TubeState.of(0))
        assertEquals(TubeState.LOADING, TubeState.of(-1))
    }
}
