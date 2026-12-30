package dev.openboxauto.radio

import dev.openboxauto.radio.AddRules.Hls
import dev.openboxauto.radio.AddRules.Moved
import dev.openboxauto.radio.AddRules.Sound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RadioAddTest {
    private fun look(type: String, text: String) = AddRules.look(type, text.toByteArray(Charsets.ISO_8859_1))

    @Test fun `gli indirizzi da provare`() {
        assertEquals(listOf("http://a.it/x"), AddRules.addresses(" http://a.it/x "))
        assertEquals(listOf("https://a.it/x", "http://a.it/x"), AddRules.addresses("a.it/x"))
        assertEquals(emptyList<String>(), AddRules.addresses("file:///etc/passwd"))
        assertEquals(emptyList<String>(), AddRules.addresses("http://"))
    }

    @Test fun `che cosa risponde`() {
        assertEquals(Sound, look("audio/mpeg", "qualunque"))
        assertEquals(Sound, look("application/octet-stream", "\u00FF\u00FBabc"))
        assertEquals(Hls, look("application/vnd.apple.mpegurl", "#EXTM3U\n#EXT-X-VERSION:3\n"))
        assertEquals(Moved("http://b.it/live"), look("audio/x-mpegurl", "#EXTM3U\n#EXTINF:-1,Radio\nhttp://b.it/live\n"))
        assertEquals(Moved("http://b.it:80/;"), look("audio/x-scpls", "[playlist]\nFile1=http://b.it:80/;\nTitle1=x"))
        assertNull(look("audio/x-scpls", "[playlist]\n"))
        assertNull(look("text/html; charset=utf-8", "<!doctype html>"))
        assertNull(look("audio/mpeg", "<html>errore"))
        assertNull(look("application/json", "{}"))
    }

    @Test fun `il formato dichiarato`() {
        assertEquals(listOf("MP3", "AAC", "OGG", ""), listOf("audio/mpeg", "audio/aacp", "application/ogg", "audio/x-mpegurl").map(AddRules::codec))
    }
}
