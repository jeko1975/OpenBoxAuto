package dev.openboxauto.smarthome

import dev.openboxauto.TestStrings
import dev.openboxauto.car.SmartPages
import dev.openboxauto.car.voiceWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartRulesTest {

    private fun action(name: String, url: String = "https://example.com/x?token=segreto", sensitive: Boolean = false) =
        SmartAction("id-$name", name, SmartIcon.LIGHT, url, sensitive = sensitive)

    // ---- indirizzi ----

    @Test fun `solo https, con un sito e senza credenziali`() {
        assertEquals("https://example.com/a?b=c", SmartRules.cleanUrl("  https://example.com/a?b=c\n"))
        assertEquals("HTTPS://example.com", SmartRules.cleanUrl("HTTPS://example.com"))
        for (bad in listOf("", "example.com/a", "http://example.com/a", "https://", "https:///a", "file:///sdcard/a", "https://u:p@example.com/a",
            "https://example.com/a b", "https://example.com/" + "a".repeat(3000))) assertNull(bad.take(40), SmartRules.cleanUrl(bad))
    }

    @Test fun `il segreto non si vede`() {
        val a = action("Luci")
        assertEquals("example.com", SmartRules.host(a.url))
        assertFalse("segreto" in a.toString())
    }

    // ---- esito ----

    @Test fun `esito dalla risposta`() {
        assertEquals(SmartOutcome.SENT, SmartRules.outcome(200, ""))
        assertEquals(SmartOutcome.SENT, SmartRules.outcome(204, ""))
        assertEquals(SmartOutcome.SENT, SmartRules.outcome(200, "{\"error\":0,\"msg\":\"\"}"))
        assertEquals(SmartOutcome.SENT, SmartRules.outcome(200, "{\"success\":true,\"data\":\"OK\"}"))
        assertEquals(SmartOutcome.SENT, SmartRules.outcome(200, "{\"error\":null}"))
        assertEquals(SmartOutcome.SENT, SmartRules.outcome(200, "<html>ok</html>"))
        assertEquals(SmartOutcome.REFUSED, SmartRules.outcome(200, "{\"error\":405,\"msg\":\"invalid\"}"))
        assertEquals(SmartOutcome.REFUSED, SmartRules.outcome(200, "{\"error\":\"INVALID_TOKEN\"}"))
        assertEquals(SmartOutcome.REFUSED, SmartRules.outcome(200, "{\"success\":false}"))
        assertEquals(SmartOutcome.REFUSED, SmartRules.outcome(302, ""))
        assertEquals(SmartOutcome.REFUSED, SmartRules.outcome(401, ""))
        assertEquals(SmartOutcome.UNKNOWN, SmartRules.outcome(500, ""))
    }

    // ---- voce ----

    private val on = action("Accendi luci")
    private val lights = action("Luci")
    private val night = action("Buona notte")
    private fun said(phrase: String, vararg actions: SmartAction) = SmartRules.match(voiceWords(phrase), actions.toList(), ::voiceWords)?.name

    @Test fun `a voce vale il nome esatto`() {
        assertEquals("Accendi luci", said("accendi luci", on, night))
        assertEquals("Buona notte", said("Buona notte!", on, night))
        assertEquals("Buona notte", said("attiva buona notte", on, night))
        assertEquals("Luci", said("avvia le luci", lights))
        assertNull(said("buona nottata", on, night))
        assertNull(said("", on))
    }

    @Test fun `spegni non accende`() {
        assertNull(said("spegni luci", lights, on))
        assertNull(said("disattiva luci", lights))
        assertNull(said("non accendi luci", on))
    }

    @Test fun `un nome senza lettere latine non risponde a tutto`() {
        assertNull(said("attiva", action("\uD83D\uDCA1")))
        assertNull(said("attiva ", action("\uD83D\uDCA1")))
    }

    // ---- salvataggio ----

    @Test fun `andata e ritorno`() {
        val back = SmartRules.fromJson(SmartRules.toJson(listOf(SmartAction("1", "Cancello «A»", SmartIcon.GATE, "https://example.com/g", post = true, sensitive = true), lights)))
        assertEquals(listOf("Cancello «A»", "Luci"), back.map { it.name })
        assertEquals(SmartIcon.GATE, back[0].icon)
        assertTrue(back[0].post && back[0].sensitive)
        assertFalse(back[1].post || back[1].sensitive)
        assertEquals(lights.url, back[1].url)
    }

    @Test fun `dati incompleti, in dubbio si chiede conferma`() {
        val l = SmartRules.fromJson("[{\"id\":\"1\",\"name\":\"X\",\"icon\":\"boh\",\"url\":\"https://example.com\"},{\"id\":\"2\",\"url\":\"http://example.com\"},{\"url\":\"https://example.com\"},7]")
        assertEquals(1, l.size)
        assertTrue(l[0].sensitive)
        assertEquals(SmartIcon.ROUTINE, l[0].icon)
    }

    // ---- pagine della scheda ----

    @Test fun `ogni pulsante compare una volta sola girando le pagine`() {
        for (count in 1..SmartRules.MAX_ACTIONS) for (cols in 1..4) for (rows in (if (cols == 1) 2 else 1)..4) {
            val first = SmartPages.of(count, cols, rows, 0)
            val seen = mutableListOf<Int>()
            var p = 0
            do {
                val s = SmartPages.of(count, cols, rows, p)
                assertTrue(s.to - s.from + (if (s.more) 1 else 0) <= cols * rows)
                assertTrue(s.cols in 1..cols)
                seen += s.from until s.to
                p++
            } while (first.more && SmartPages.of(count, cols, rows, p).page != 0)
            assertEquals("$count in $cols x $rows", (0 until count).toList(), seen)
        }
    }

    // ---- testi ----

    @Test fun `testi uguali in tutte le lingue, con gli stessi segnaposto`() {
        val en = TestStrings("strings_smarthome.xml", "en").byName
        val slot = Regex("%\\d\\\$s")
        for (lang in listOf("it", "fr", "de", "es")) {
            val t = TestStrings("strings_smarthome.xml", lang).byName
            assertEquals(lang, en.keys, t.keys)
            en.forEach { (k, v) -> assertEquals("$lang $k", slot.findAll(v).map { it.value }.toList(), slot.findAll(t.getValue(k)).map { it.value }.toList()) }
        }
    }
}
