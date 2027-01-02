package dev.openboxauto.radio

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CastWireTest {
    @Test fun `messaggi avanti e indietro`() {
        // Gli stessi byte della prova di Windows (test_trasmetti.py).
        val m = CastWire.Message("sender-0", "receiver-0", "urn:x", "{\"a\":\"è\"}")
        val b = CastWire.write(m)
        assertEquals("0000002d0800120873656e6465722d301a0a72656365697665722d30220575726e3a782800320a7b2261223a22c3a8227d", b.joinToString("") { "%02x".format(it) })
        assertEquals(m, CastWire.read(b.copyOfRange(4, b.size)))
        val long = m.copy(text = "x".repeat(40_000))
        assertEquals(long, CastWire.read(CastWire.write(long).let { it.copyOfRange(4, it.size) }))
        assertNull(CastWire.read(byteArrayOf(0x12, 0x7F, 1)))
    }

    @Test fun `che cosa chiedere`() {
        val j = JSONObject(CastWire.load(Station("a", "Radio A", "http://a.it/x", hls = true, logo = "file:///x"), 7, "s")).getJSONObject("media")
        assertEquals(listOf("http://a.it/x", "LIVE", "application/x-mpegurl"), listOf("contentId", "streamType", "contentType").map(j::getString))
        assertEquals(0, j.getJSONObject("metadata").getJSONArray("images").length())
        assertEquals(listOf("audio/mpeg", "audio/aac", "audio/ogg"), listOf("", "AAC+", "OGG").map { CastWire.kind(Station("a", "A", "", codec = it)) })
    }

    @Test fun `che cosa risponde`() {
        fun now(state: String, why: String = "") = CastWire.now(JSONObject().put("playerState", state).put("idleReason", why))
        assertEquals(CastWire.Now.PLAYING, now("PLAYING"))
        assertEquals(CastWire.Now.FAILED, now("IDLE", "ERROR"))
        assertEquals(CastWire.Now.PAUSED, now("IDLE", "CANCELLED"))
        assertNull("un'altra radio al suo posto", now("IDLE", "INTERRUPTED"))
    }
}
