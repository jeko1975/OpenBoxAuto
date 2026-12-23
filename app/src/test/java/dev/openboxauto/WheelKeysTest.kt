package dev.openboxauto

import android.media.session.PlaybackState
import android.view.KeyEvent
import dev.openboxauto.WheelPress.Act
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tasti del volante: di chi e' ogni tasto ([WheelPress]) e chi comandano ([RelayRules]). */
class WheelKeysTest {

    private val next = KeyEvent.KEYCODE_MEDIA_NEXT
    private val prev = KeyEvent.KEYCODE_MEDIA_PREVIOUS
    private fun WheelPress.down(code: Int, repeat: Int = 0, ours: Boolean = true) = key(code, KeyEvent.ACTION_DOWN, repeat, ours)
    private fun WheelPress.up(code: Int, ours: Boolean = true) = key(code, KeyEvent.ACTION_UP, 0, ours)

    @Test fun pressioneBreve() {
        val p = WheelPress()
        for (code in listOf(next, prev, next)) {
            assertEquals(Act.HOLD, p.down(code))
            assertEquals(Act.SHORT, p.up(code))
        }
    }

    /** Lunga per tempo o per ripetizioni: una volta sola, e al rilascio non si sfoglia. */
    @Test fun pressioneLunga() {
        val p = WheelPress()
        p.down(next)
        assertTrue(p.long())
        assertFalse(p.long())
        assertEquals(Act.REPEAT, p.down(next, repeat = 1)) // le ripetizioni dopo non fanno altro
        assertFalse(p.long())
        assertEquals(Act.RELEASED, p.up(next))
        // La pressione dopo riparte da capo.
        p.down(next)
        assertEquals(Act.REPEAT, p.down(next, repeat = 1))
        assertTrue(p.long())
        assertEquals(Act.RELEASED, p.up(next))
        p.down(prev)
        assertEquals(Act.SHORT, p.up(prev))
    }

    /** Play, pausa, stop e volume non si toccano mai. */
    @Test fun altriTastiAllaMusica() {
        val p = WheelPress()
        for (code in listOf(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_STOP, KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_VOLUME_UP)) {
            assertEquals(Act.MUSIC, p.down(code))
            assertEquals(Act.MUSIC, p.up(code))
        }
        // Anche in mezzo a una pressione, che continua.
        p.down(next)
        assertEquals(Act.MUSIC, p.down(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertEquals(Act.SHORT, p.up(next))
    }

    /** Con OpenBoxAuto non in vista tutta la pressione e' della musica, ripetizioni e rilascio compresi. */
    @Test fun nonInVistaAllaMusica() {
        val p = WheelPress()
        assertEquals(Act.MUSIC, p.down(next, ours = false))
        assertEquals(Act.MUSIC, p.down(next, repeat = 1, ours = false))
        // Torna in vista col tasto ancora premuto: l'app di musica ha visto premere, deve vedere rilasciare.
        assertEquals(Act.MUSIC, p.down(next, repeat = 2, ours = true))
        assertEquals(Act.MUSIC, p.up(next, ours = true))
    }

    /** Il contrario: premuto da noi, rilasciato quando non siamo piu' in vista. Il tasto resta nostro. */
    @Test fun sparisceMentreETenuto() {
        val p = WheelPress()
        p.down(next)
        assertEquals(Act.SHORT, p.up(next, ours = false))
        assertEquals(Act.MUSIC, p.up(next)) // un rilascio in piu' non e' un'altra pressione
    }

    /** Rilascio perso: la pressione dopo vale lo stesso. */
    @Test fun rilascioPerso() {
        val p = WheelPress()
        p.down(next)
        assertTrue(p.long())
        assertEquals(Act.HOLD, p.down(next))
        assertEquals(Act.SHORT, p.up(next))
        p.down(next)
        assertEquals(Act.HOLD, p.down(prev))
        assertEquals(Act.SHORT, p.up(prev))
    }

    // ---- chi si segue ----

    private val own = "dev.openboxauto"
    private val car = { p: String -> p == "com.spotify.music" }

    @Test fun chiSiSegue() {
        // Solo «tasti per le altre app»: le app media di Android Auto le comanda lui.
        assertTrue(RelayRules.follows("org.video", own, wheel = false, others = true, car))
        assertFalse(RelayRules.follows("com.spotify.music", own, wheel = false, others = true, car))
        // Coi riquadri si seguono anche quelle, se no il tasto non arriverebbe.
        assertTrue(RelayRules.follows("com.spotify.music", own, wheel = true, others = false, car))
        assertFalse(RelayRules.follows("org.video", own, wheel = false, others = false, car))
        // Mai noi stessi: i comandi girerebbero in tondo.
        for (w in listOf(true, false)) for (o in listOf(true, false)) assertFalse(RelayRules.follows(own, own, w, o) { false })
    }

    @Test fun chiComandanoITasti() {
        fun target(list: List<String>, playing: Set<String>, now: String?) = RelayRules.target(list, { it in playing }, { it == now })
        val list = listOf("a", "b", "c")
        assertEquals("b", target(list, setOf("b"), "c")) // chi suona vince
        assertEquals("c", target(list, emptySet(), "c")) // tutto in pausa: resta quella di prima
        assertEquals("a", target(list, emptySet(), "chiusa"))
        assertEquals("a", target(list, emptySet(), null))
        assertNull(target(emptyList(), emptySet(), "a"))
    }

    @Test fun avantiOSpostamento() {
        val seek = PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_FAST_FORWARD
        val skip = PlaybackState.ACTION_SKIP_TO_NEXT
        // Chi cambia brano: senza «±10 secondi» al posto dei brani in Android Auto.
        assertEquals(0L, RelayRules.seekActions(seek or skip))
        assertEquals(seek, RelayRules.seekActions(seek or PlaybackState.ACTION_PLAY))
        assertTrue(RelayRules.skipsByCommand(skip, next = true))
        assertFalse(RelayRules.skipsByCommand(skip, next = false))
        assertFalse(RelayRules.skipsByCommand(0L, next = true)) // le si manda il tasto media
    }

    @Test fun nonSiRincorreUnApp() {
        val c = ClaimLimit(5, 30_000)
        repeat(5) { assertTrue(c.allow(1000L * it)) }
        assertFalse(c.allow(5_000))
        assertFalse(c.allow(30_000))
        assertTrue(c.allow(30_001)) // la prima e' uscita dalla finestra
        assertFalse(c.allow(30_002))
    }
}
