package dev.openboxauto.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyPadTest {

    private val langs = listOf("it", "en", "de", "es", "fr")

    private fun keys(lang: String = "it", symbols: Boolean = false) =
        KeyPad.layout(KeyPad.rows(lang, symbols), 744f, 30f, 37f)

    @Test fun ogniLinguaHaTutteLeLettereEIComandi() {
        for (l in langs) {
            val ids = keys(l).map { it.id }
            for (c in ('a'..'z') + ('0'..'9') + ' ') assertTrue("$l $c", "$c" in ids)
            for (s in listOf(false, true)) {
                val all = keys(l, s).map { it.id }
                assertEquals("$l doppioni", all.toSet().size, all.size)
                for (c in listOf(KeyPad.SHIFT, KeyPad.DELETE, KeyPad.PAGE, KeyPad.HIDE, KeyPad.DONE)) assertTrue("$l $c", c in all)
            }
        }
    }

    /** Dentro lo spazio, righe attaccate, tasti larghi abbastanza per un dito. */
    @Test fun iTastiStannoNelloSpazio() {
        for (l in langs) for (s in listOf(false, true)) for (k in keys(l, s)) {
            assertTrue("$l ${k.id}", k.left >= -0.01f && k.right <= 744.01f && k.top >= 30f && k.bottom <= 30f + 37 * KeyPad.ROWS)
            assertTrue("$l ${k.id}", k.right - k.left >= 60f)
        }
    }

    @Test fun ilToccoTrovaIlTasto() {
        val all = keys()
        for (k in all) assertEquals(k, KeyPad.at(all, (k.left + k.right) / 2, (k.top + k.bottom) / 2))
        val a = all.first { it.id == "a" }
        assertEquals(a, KeyPad.at(all, 1f, a.top + 5)) // nel vuoto a sinistra della riga: il tasto piu' vicino
        assertNull(KeyPad.at(all, 100f, 10f)) // la riga di cio' che si e' scritto
    }

    @Test fun maiuscole() = assertEquals(listOf(1, 2, 0), listOf(0, 1, 2).map { KeyPad.nextShift(it) })

    @Test fun `con lo schermo diviso di Android Auto sta nella parte visibile`() {
        assertEquals(0..720, KeyPad.span(800, 80, 0, 800))
        assertEquals(0..720, KeyPad.span(800, 80, 8, 792)) // il bordo di Android Auto
        assertEquals(0..420, KeyPad.span(800, 80, 0, 500)) // la barra dei comandi si sposta con lei
        assertEquals(300..720, KeyPad.span(800, 80, 300, 800))
        assertEquals(0..720, KeyPad.span(800, 80, 0, 100)) // coperto quasi tutto
        assertEquals(300, KeyPad.hiddenRight(800, 0, 500))
        assertEquals(0, KeyPad.hiddenRight(800, 8, 792))
        assertEquals(0, KeyPad.hiddenRight(800, 0, 100))
        assertEquals(1188, KeyPad.hiddenLeft(1785, 1188, 1767)) // riquadro stretto di destra, col launcher aperto
        assertEquals(0, KeyPad.hiddenLeft(1785, 150, 1761)) // i pulsanti di Android Auto
        assertEquals(0, KeyPad.hiddenLeft(800, 0, 500))
        assertEquals(0, KeyPad.hiddenLeft(800, 700, 800)) // coperto quasi tutto
        assertEquals(18, KeyPad.rim(1785, 18, 1137, 36))
        assertEquals(18, KeyPad.rim(1785, 648, 1767, 36)) // guida a destra: l'altra app sta a sinistra
        assertNull(KeyPad.rim(1785, 239, 1761, 36)) // i pulsanti di Android Auto
    }
}
