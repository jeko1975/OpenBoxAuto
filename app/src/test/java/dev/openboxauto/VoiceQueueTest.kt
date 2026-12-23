package dev.openboxauto

import dev.openboxauto.car.VoiceEnd
import dev.openboxauto.car.VoiceLevel
import dev.openboxauto.car.VoiceQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Una voce alla volta, mai sopra il navigatore o una telefonata ([VoiceQueue]). */
class VoiceQueueTest {

    private var time = 0L
    private val timers = mutableListOf<Pair<Long, () -> Unit>>()
    private var others = false
    private var denied = false
    private val said = mutableListOf<String>()
    private var done: ((Boolean) -> Unit)? = null
    private var stops = 0

    private val queue = VoiceQueue(object : VoiceQueue.Output {
        override fun busy() = others
        override fun speak(text: String, done: (Boolean) -> Unit): Boolean {
            if (denied) return false
            assertNull("due voci insieme", this@VoiceQueueTest.done)
            said += text
            this@VoiceQueueTest.done = done
            return true
        }
        override fun stop() { stops++; done = null }
        override fun dialogue(on: Boolean) {}
    }, { time }) { ms, run -> timers += (time + ms) to run }

    private fun advance(ms: Long) {
        val end = time + ms
        while (true) {
            val next = timers.filter { it.first <= end }.minByOrNull { it.first } ?: break
            timers.remove(next)
            time = next.first
            next.second()
        }
        time = end
    }

    private fun finish(ok: Boolean = true) = done!!.also { done = null }(ok)

    @Test fun `una alla volta, il piu' importante prima`() {
        val ends = mutableListOf<String>()
        queue.say("uno", VoiceLevel.MESSAGE) { ends += "uno $it" }
        queue.say("due", VoiceLevel.MESSAGE)
        queue.say("tre", VoiceLevel.NOTICE)
        assertEquals(listOf("uno"), said)
        finish(); finish(); finish()
        assertEquals(listOf("uno", "tre", "due"), said)
        assertEquals(listOf("uno SPOKEN"), ends)
        assertFalse(queue.speaking)
    }

    @Test fun `aspetta il navigatore e poi parla`() {
        others = true
        queue.say("ciao")
        advance(5_000)
        assertTrue(said.isEmpty())
        others = false
        advance(1_000)
        assertEquals(listOf("ciao"), said)
    }

    @Test fun `una telefonata lunga fa saltare la frase`() {
        others = true
        var end: VoiceEnd? = null
        queue.say("ciao", waitMs = 3_000) { end = it }
        advance(10_000)
        others = false
        advance(10_000)
        assertEquals(VoiceEnd.SKIPPED, end)
        assertTrue(said.isEmpty())
    }

    @Test fun `audio negato, si riprova`() {
        denied = true
        queue.say("ciao")
        advance(1_000)
        denied = false
        advance(1_000)
        assertEquals(listOf("ciao"), said)
    }

    @Test fun `interrotta dal navigatore, ridice da capo, ma non all'infinito`() {
        var end: VoiceEnd? = null
        queue.say("ciao") { end = it }
        repeat(VoiceQueue.MAX_TRIES) {
            assertEquals(it + 1, said.size)
            others = true
            queue.interrupted()
            advance(3_000)
            others = false
            advance(2_000)
        }
        assertEquals(VoiceEnd.INTERRUPTED, end)
        assertEquals(VoiceQueue.MAX_TRIES, said.size)
    }

    @Test fun `un avviso grave passa davanti e il messaggio riprende dopo`() {
        queue.say("messaggio", VoiceLevel.MESSAGE)
        val late = done!!
        queue.say("temperatura", VoiceLevel.SEVERE)
        assertEquals(listOf("messaggio", "temperatura"), said)
        late(true) // la fine in ritardo della frase fermata non conta
        assertTrue(queue.speaking)
        finish()
        assertEquals("messaggio", said.last())
    }

    @Test fun `annullata, in fila o mentre parla`() {
        val ends = mutableListOf<VoiceEnd>()
        val a = queue.say("a") { ends += it }
        val b = queue.say("b") { ends += it }
        queue.cancel(b)
        queue.cancel(a)
        assertEquals(listOf(VoiceEnd.CANCELLED, VoiceEnd.CANCELLED), ends)
        assertEquals(1, stops)
        assertFalse(queue.speaking)
    }

    @Test fun `nella conversazione gli avvisi aspettano`() {
        val d = queue.beginDialogue {}!!
        assertNull(queue.beginDialogue {})
        queue.say("pausa", VoiceLevel.NOTICE)
        advance(2_000)
        assertTrue(said.isEmpty())
        queue.say("invio?", dialogue = d)
        assertEquals(listOf("invio?"), said)
        finish()
        advance(2_000)
        assertEquals(1, said.size)
        queue.endDialogue(d)
        assertEquals(listOf("invio?", "pausa"), said)
    }

    @Test fun `un avviso grave chiude la conversazione`() {
        var preempted = false
        var end: VoiceEnd? = null
        val d = queue.beginDialogue { preempted = true }!!
        queue.say("invio?", dialogue = d) { end = it }
        queue.say("freni", VoiceLevel.SEVERE)
        assertTrue(preempted)
        assertEquals(VoiceEnd.CANCELLED, end)
        assertEquals("freni", said.last())
        assertNull(queue.dialogue)
        // Una frase della conversazione chiusa non parte piu'.
        finish()
        queue.say("ancora", dialogue = d) { end = it }
        assertEquals("freni", said.last())
    }

    @Test fun `la conversazione ferma il messaggio che si stava leggendo`() {
        var end: VoiceEnd? = null
        queue.say("messaggio", VoiceLevel.MESSAGE) { end = it }
        queue.beginDialogue {}
        assertEquals(VoiceEnd.CANCELLED, end)
        assertFalse(queue.speaking)
    }

    @Test fun `sintesi guasta, si passa alla prossima`() {
        var end: VoiceEnd? = null
        queue.say("a") { end = it }
        queue.say("b")
        finish(false)
        assertEquals(VoiceEnd.FAILED, end)
        assertEquals("b", said.last())
    }
}
