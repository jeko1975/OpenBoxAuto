package dev.openboxauto.calls

import dev.openboxauto.calls.CallTracker.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Numeri inventati: nessuno e' di una persona vera. */
class CallRulesTest {

    @Test fun numeroPulito() {
        assertEquals("+39000111222", CallRules.clean(" +39 000-111.222 "))
        assertEquals("000111222", CallRules.clean("(000) 111\u00A0222"))
        listOf(null, "", "   ", "+", "nome@esempio.it", "800 PIZZA", "12+34", "1".repeat(41)).forEach { assertNull("$it", CallRules.clean(it)) }
    }

    @Test fun maiEmergenzaConUnTocco() {
        listOf("112", "113", "115", "118", "911", "999", "000", "1515", "116117", "116000", "+39112", "0039112", "+1911", "+44999", "+39118").forEach {
            assertFalse(it, CallRules.direct(it))
        }
    }

    @Test fun maiCodiciConUnTocco() {
        listOf("*#06#", "**21*000111222#", "*100#", "000111222,1", "000111222;9", "", "+").forEach { assertFalse(it, CallRules.direct(it)) }
    }

    @Test fun numeriNormali() {
        listOf("+39000111222", "0039000111222", "000111222", "06060", "116117000").forEach { assertTrue(it, CallRules.direct(it)) }
    }

    @Test fun iniziali() {
        assertEquals("AB", CallRules.initials("Anna  bianchi Verdi"))
        assertEquals("L", CallRules.initials("leo"))
        assertEquals("DA", CallRules.initials("D'Amico"))
        assertEquals("É", CallRules.initials("élodie"))
        assertEquals("M", CallRules.initials("❤️ Mamma"))
        assertEquals("", CallRules.initials("❤️"))
        assertEquals("", CallRules.initials(""))
    }

    @Test fun nome() {
        assertEquals("Zia Pina", CallRules.cleanName("  Zia \n Pina "))
        assertEquals(24, CallRules.cleanName("a".repeat(40)).length)
        // L'emoji a cavallo del limite sparisce intera.
        assertEquals("a".repeat(23), CallRules.cleanName("a".repeat(23) + "😀b"))
    }

    @Test fun codaDelNumero() = assertEquals("··· 222", CallRules.tail("+39000111222"))

    private fun c(id: String, number: String = "000111222", color: Int = 0) = CallContact(id, "Nome $id", number, color)

    @Test fun ordine() {
        val l = listOf(c("a"), c("b"), c("c"))
        assertEquals(listOf("b", "a", "c"), CallRules.move(l, "a", 1).map { it.id })
        assertEquals(listOf("a", "c", "b"), CallRules.move(l, "c", -1).map { it.id })
        assertEquals(l, CallRules.move(l, "a", -1))
        assertEquals(l, CallRules.move(l, "z", 1))
    }

    @Test fun coloriDiversi() {
        var l = emptyList<CallContact>()
        repeat(CallRules.MAX_CONTACTS) { l = l + c("$it", color = CallRules.freeColor(l)) }
        assertEquals(CallRules.MAX_CONTACTS, l.map { it.color }.distinct().size)
        assertEquals(l[2].color, CallRules.freeColor(l - l[2]))
    }

    @Test fun salvatoERiletto() {
        val r = CallRules.fromJson(CallRules.toJson(listOf(c("a", "+39000111222", 3), c("b"))))
        assertEquals(listOf("a", "b"), r.map { it.id })
        assertEquals("+39000111222", r[0].number)
        assertEquals(3, r[0].color)
    }

    /** Un contatto senza numero esiste solo nelle prove; piu' di sei non entrano. */
    @Test fun lettureStrane() {
        val trial = CallRules.toJson(listOf(c("a", ""), c("b")))
        assertEquals(listOf("b"), CallRules.fromJson(trial).map { it.id })
        assertTrue(CallRules.fromJson(trial, trials = true).first().trial)
        assertEquals(6, CallRules.fromJson(CallRules.toJson((1..9).map { c("$it") })).size)
        assertTrue(CallRules.fromJson("""[{"id":"a","number":"abc"},{"number":"000111222"},7]""").isEmpty())
    }

    /** Il permesso finto delle prove non fa mai partire una telefonata vera. */
    @Test fun permessoFintoSoloPerLeProve() {
        val never: (String) -> Boolean = { false }
        assertFalse(CallRules.direct(c("a"), allowed = false, fake = true, emergency = never))
        assertTrue(CallRules.direct(c("a", ""), allowed = false, fake = true, emergency = never))
        assertFalse(CallRules.direct(c("a", ""), allowed = false, fake = false, emergency = never))
        assertTrue(CallRules.direct(c("a"), allowed = true, fake = false, emergency = never))
        assertFalse(CallRules.direct(c("a"), allowed = true, fake = true, emergency = { true }))
    }

    @Test fun nienteDatiNelTesto() = c("a").toString().let { assertFalse("000111222" in it || "Nome" in it) }

    // ---- la linea ----

    @Test fun telefonataPartita() {
        val t = CallTracker()
        t.started("a", 0)
        assertFalse(t.free)
        assertEquals("a", t.id)
        assertFalse(t.tick(Line.FREE, 3_000))
        assertTrue(t.tick(Line.BUSY, 4_000))
        assertEquals(Phase.IN_CALL, t.phase)
        assertNull(t.id)
        assertFalse(t.tick(Line.BUSY, 60_000))
        assertTrue(t.tick(Line.FREE, 61_000))
        assertTrue(t.free)
    }

    @Test fun nonPartitaLoDice() {
        val t = CallTracker()
        t.started("a", 0)
        assertFalse(t.tick(Line.FREE, CallTracker.START_MS - 1))
        assertTrue(t.tick(Line.FREE, CallTracker.START_MS))
        assertEquals(Phase.NOT_STARTED, t.phase)
        assertTrue(t.free) // si puo' riprovare subito
        assertTrue(t.tick(Line.FREE, CallTracker.START_MS + CallTracker.NOTE_MS))
        assertEquals(Phase.IDLE, t.phase)
    }

    @Test fun nonNeParteUnAltra() = listOf(Line.BUSY to Phase.IN_CALL, Line.RINGING to Phase.RINGING).forEach { (line, phase) ->
        val t = CallTracker()
        assertTrue(t.tick(line, 0))
        assertEquals(phase, t.phase)
        assertFalse(t.free)
    }
}
