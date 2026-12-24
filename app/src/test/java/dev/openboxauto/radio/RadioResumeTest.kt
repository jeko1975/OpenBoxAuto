package dev.openboxauto.radio

import dev.openboxauto.radio.ResumeRules.Next
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioResumeTest {
    private fun was(on: Boolean = false, failed: Boolean = false, before: Boolean = true, by: Radio.By? = null, ago: Long = 60_000, music: Boolean = false) =
        ResumeRules.wasPlaying(on, failed, before, by, ago, music)

    @Test fun `si ricorda solo se suonava quando l'auto si e' scollegata`() {
        assertTrue(was(on = true, before = false))
        assertFalse(was(by = Radio.By.USER, ago = 100)) // l'ha spenta chi guida, anche un attimo prima
        assertFalse(was(by = Radio.By.OTHER_APP, ago = 100, music = true)) // si era messo a suonare altro
        assertFalse(was(by = Radio.By.OTHER_APP, ago = 60_000))
        assertFalse(was(by = Radio.By.SESSION))
    }

    @Test fun `le casse che si staccano un attimo prima sono l'auto che se ne va`() {
        assertTrue(was(by = Radio.By.NOISY, ago = 2_000))
        assertFalse(was(by = Radio.By.NOISY, ago = 600_000))
        assertTrue(was(by = Radio.By.SESSION, ago = 300))
    }

    /** Visto sul Realme: chiudendosi prende l'audio, poi (1-2 s) arriva «scollegata». */
    @Test fun `Android Auto che si prende l'audio chiudendosi e' l'auto che se ne va`() {
        assertTrue(was(by = Radio.By.OTHER_APP, ago = 2_000, before = false))
    }

    @Test fun `la galleria e la connessione che balla non la fanno dimenticare`() {
        assertTrue(was(failed = true))
        assertFalse(was(failed = true, before = false))
        assertTrue(was(by = Radio.By.CAR))
        assertFalse(was(by = Radio.By.CAR, before = false))
    }

    private fun next(car: Boolean = true, on: Boolean = false, since: Long = 5_000, music: Boolean = false, call: Boolean = false, net: Boolean = true) =
        ResumeRules.next(car, on, since, music, call, net)

    @Test fun `parte una volta sola, a connessione ferma`() {
        assertEquals(Next.WAIT, next(since = 1_000))
        assertEquals(Next.GO, next())
        assertEquals(Next.DROP, next(on = true))
        assertEquals(Next.DROP, next(car = false))
    }

    @Test fun `non parte sopra ad altro, e aspetta rete e telefonate`() {
        assertEquals(Next.DROP, next(music = true))
        assertEquals(Next.WAIT, next(call = true, music = true)) // la suoneria e la voce non sono musica
        assertEquals(Next.WAIT, next(net = false))
        assertEquals(Next.DROP, next(net = false, since = ResumeRules.WAIT_MS + 1))
        assertEquals(Next.DROP, next(call = true, since = ResumeRules.WAIT_MS + 1))
    }
}
