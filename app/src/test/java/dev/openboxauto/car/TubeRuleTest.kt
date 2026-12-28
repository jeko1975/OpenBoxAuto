package dev.openboxauto.car

import dev.openboxauto.car.TubeScreen.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TubeRuleTest {

    /** Come lo scrive Android 11 con YouTube 21.51 (Realme X2 Pro, 27/12/2026), ridotto. */
    private fun dump(page: String = "V", at: String = "0,0-1450,815", window: String = "0,0-2232,1200") = """
        |TASK 10099:com.google.android.youtube id=2187 userId=0
        |  ACTIVITY com.google.android.youtube/.app.honeycomb.Shell${'$'}HomeActivity 28b262d pid=13366
        |    View Hierarchy:
        |      DecorView@9cf9df2[Shell${'$'}HomeActivity]
        |        android.widget.LinearLayout{494a435 V.E...... ........ $window}
        |          android.view.ViewStub{35040ca G.E...... ......I. 0,0-0,0 #10201af android:id/action_mode_bar_stub}
        |          android.widget.FrameLayout{325523b V.E...... ........ 0,0-2232,1200}
        |            com.google.android.apps.youtube.app.watch.nextgenwatch.ui.NextGenWatchLayout{e241771 $page.E...... ........ 0,0-2232,1200 #7f0b0d6a app:id/next_gen_watch_layout}
        |              android.widget.FrameLayout{bd5f666 VFE...... ........ $at #7f0b189f app:id/watch_player}
        |                android.widget.ImageView{9b457e5 VFED..... ..S...I. 1270,192-1450,336 #7f0b0877 app:id/fullscreen_button}
        |              android.widget.FrameLayout{cd5f667 V.E...... ........ 1450,40-2232,1200 #7f0b189c app:id/watch_panel}
        |                android.view.View{cd5f668 V.ED..... ........ 10,20-30,60 aid=1073 #7f0b189d app:id/inside}
        |    Added Fragments:
        |      mContainer=android.widget.FrameLayout{bd5f666 VFE...... ........ 5,5-9,9 #7f0b189f app:id/watch_player}
    """.trimMargin().lineSequence()

    private fun sessions(title: String) = """
        |    Spotify com.spotify.music/Spotify (userId=0)
        |      package=com.spotify.music
        |      metadata: size=9, description=Una canzone, Qualcuno, Un disco
        |    YouTube playerlib com.google.android.youtube/YouTube playerlib (userId=0)
        |      package=com.google.android.youtube
        |      state=PlaybackState {state=3, position=244083}
        |      metadata: size=6, description=$title
    """.trimMargin().lineSequence()

    private fun screen(at: String = "0,0-1450,815", title: String = "A, B, B", page: String = "V") = TubeScreen.parse(dump(page, at), sessions(title))
    private val none = screen(page = "G")
    private val small = screen()
    private val full = screen("0,0-2232,1200")
    private val mini = screen("1632,708-2208,1032")

    private fun TubeRule.all(vararg s: TubeScreen) = s.map { seen(it) }

    @Test fun postiSommatiEVisteNascoste() {
        val v = ViewDump.find(dump(), setOf("inside", "fullscreen_button", "action_mode_bar_stub"))
        assertEquals(ViewDump.Box(1460, 60, 1480, 100), v["inside"])
        assertEquals(ViewDump.Box(1270, 192, 1450, 336), v["fullscreen_button"])
        assertNull(v["action_mode_bar_stub"])
        assertNull(ViewDump.find(dump(page = "G"), setOf("watch_player"))["watch_player"])
        assertTrue(ViewDump.find(emptySequence(), setOf("inside")).isEmpty())
    }

    @Test fun comeSiVede() {
        assertEquals(Player.NONE, none.state)
        assertEquals(Player.SMALL, small.state)
        assertEquals(Player.FULL, full.state)
        assertEquals(Player.MINI, mini.state)
        assertEquals(Player.WIDE, TubeScreen.parse(dump(at = "0,0-1098,555", window = "0,0-1098,1200"), emptySequence()).state)
        assertEquals("A, B, B", small.title)
        assertNull(TubeScreen.title(sessions("null")))
    }

    @Test fun passaDalServizio() {
        val s = screen(title = "Uno | due, tre")
        assertEquals(s, TubeScreen.unpack(s.pack()))
        val empty = TubeScreen(null, null, null)
        assertEquals(empty, TubeScreen.unpack(empty.pack()))
        assertNull(TubeScreen.unpack(null))
        assertNull(TubeScreen.unpack("rotto"))
    }

    @Test fun videoSceltoDaUnElenco() {
        val r = TubeRule().apply { tap() }
        assertEquals(listOf(false, false, false, false, true), r.all(none, none, screen("0,300-1450,1115"), small, small))
        // Non riuscito: si riprova; riuscito: basta.
        assertTrue(r.seen(small))
        assertEquals(listOf(false, false, false), r.all(full, full, small))
    }

    @Test fun dallaMiniatura() {
        val r = TubeRule().apply { tap() }
        assertEquals(listOf(false, false, true), r.all(mini, small, small))
    }

    @Test fun chiEsceDalloSchermoInteroCiResta() {
        val r = TubeRule().apply { tap() }
        assertEquals(listOf(false, false, false, false), r.all(full, small, small, small))
        // Un tocco nella pagina (mi piace, descrizione) non cambia video.
        r.stop(); r.tap()
        assertEquals(listOf(false, false, false), r.all(small, small, small))
    }

    @Test fun partitoGiaGrandeEPoiUscito() {
        val r = TubeRule().apply { tap() }
        r.all(none, full, full)
        r.tap() // il pulsante per uscire, pochi secondi dopo
        assertFalse(r.all(full, small, small, small).any { it })
    }

    @Test fun altroVideoDaiConsigli() {
        val r = TubeRule().apply { tap() }
        val other = screen(title = "C, D, D")
        // Il lettore e' gia' li', fermo: appena cambia il titolo si ingrandisce.
        assertEquals(listOf(false, false, true), r.all(small, small, other))
        r.stop()
        assertFalse(r.seen(small)) // finito: senza un tocco e' solo il punto di partenza
    }

    @Test fun secondoToccoMentreSiApre() {
        val r = TubeRule().apply { tap() }
        r.seen(none)
        r.tap()
        assertEquals(listOf(false, true), r.all(small, small))
    }

    /** Meta' schermo: il video e' gia' largo quanto il riquadro. */
    private val wide = TubeScreen.parse(dump(at = "0,0-1098,618", window = "0,0-1098,1200"), sessions("A, B, B"))

    @Test fun sceltoNelloSchermoDivisoPoiIntero() {
        val r = TubeRule().apply { tap() }
        assertFalse(r.all(none, wide, wide, wide).any { it })
        // Appena allargato YouTube e' ancora disposto come prima.
        assertTrue(r.widened())
        assertEquals(listOf(false, false, false, false, true), r.all(wide, wide, wide, small, small))
        assertTrue(r.seen(small)) // non riuscito: si riprova
        r.stop()
        // Ogni volta che si allarga, finche' non se ne esce.
        assertTrue(r.widened())
        r.leave()
        assertFalse(r.widened())
    }

    @Test fun aSchermoInteroPoiDivisoPoiIntero() {
        val r = TubeRule().apply { tap() }
        assertTrue(r.all(none, small, small).last())
        r.stop()
        assertTrue(r.widened())
        assertEquals(listOf(false, false, true), r.all(small, small, small))
        r.stop()
        // Rimesso grande a mano, col pulsante del video.
        r.leave(); r.tap()
        r.all(small, full, full); r.stop()
        assertTrue(r.widened())
    }

    @Test fun uscitoColDito() {
        val r = TubeRule().apply { tap() }
        r.all(none, full, full)
        r.rest(wide) // scorso nella pagina, nello schermo diviso: non vuol dire niente
        assertTrue(r.widened())
        r.rest(small)
        assertFalse(r.widened())
        r.rest(full)
        assertTrue(r.widened())
        r.rest(mini)
        assertFalse(r.widened())
    }

    @Test fun riquadroAllargatoMaAncoraStretto() {
        val r = TubeRule().apply { tap() }
        r.all(none, wide, wide)
        assertTrue(r.widened())
        assertFalse(r.all(wide, wide, wide).any { it })
        r.stop() // finito di guardare
        assertTrue(r.widened())
        assertEquals(listOf(false, false, true), r.all(small, small, small))
    }

    @Test fun allargareNonRiportaChiEraUscito() {
        // Uscito dallo schermo intero, poi diviso, poi di nuovo intero.
        val r = TubeRule().apply { tap() }
        r.all(none, small, small, full); r.stop()
        r.tap(); r.all(full, small, small); r.stop()
        assertFalse(r.widened())
        // Nello schermo diviso: a schermo intero col pulsante del video, e poi fuori.
        r.tap(); r.all(none, wide, wide); r.stop()
        r.tap(); r.all(full, wide, wide); r.stop()
        assertFalse(r.widened())
        // Indietro.
        r.tap(); r.all(none, wide, wide); r.leave()
        assertFalse(r.widened())
    }

    @Test fun allargareSenzaVideoNonFaNiente() {
        assertFalse(TubeRule().widened())
        val r = TubeRule().apply { tap() }
        r.all(none, wide, wide)
        assertTrue(r.widened())
        assertFalse(r.all(mini, mini, mini).any { it })
        r.stop()
        assertFalse(r.widened())
    }
}
