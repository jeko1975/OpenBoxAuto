package dev.openboxauto

import dev.openboxauto.Navigators.App.MAPS
import dev.openboxauto.Navigators.App.WAZE
import dev.openboxauto.Navigators.Opening.CENTER
import dev.openboxauto.Navigators.Opening.RESTART
import dev.openboxauto.Navigators.Opening.RESUME
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** Come la scheda «Navigazione» apre il navigatore preferito ([Navigators.opening]). Coordinate inventate. */
class NavigatorsTest {

    private val locale = Locale.getDefault()
    @After fun restore() = Locale.setDefault(locale)

    private val maps = "com.google.android.apps.maps/com.google.android.maps.MapsActivity"

    @Test fun `Maps si centra sulla posizione attuale`() =
        assertEquals(CENTER, Navigators.opening(MAPS, null, navKnown = true, hasPosition = true))

    @Test fun `Maps che sta navigando torna avanti e basta`() {
        for (known in listOf(true, false)) for (here in listOf(true, false))
            assertEquals(RESUME, Navigators.opening(MAPS, MAPS.pkg, known, here))
    }

    @Test fun `la navigazione di Waze non impedisce di centrare Maps`() =
        assertEquals(CENTER, Navigators.opening(MAPS, WAZE.pkg, navKnown = true, hasPosition = true))

    @Test fun `senza posizione Maps riparte da capo, ma solo se si sa che non naviga`() {
        assertEquals(RESTART, Navigators.opening(MAPS, null, navKnown = true, hasPosition = false))
        assertEquals(RESUME, Navigators.opening(MAPS, null, navKnown = false, hasPosition = false))
    }

    @Test fun `Waze si apre com'e', chiunque stia navigando`() {
        for (pkg in listOf(null, MAPS.pkg, WAZE.pkg))
            assertEquals(RESUME, Navigators.opening(WAZE, pkg, navKnown = true, hasPosition = true))
    }

    @Test fun `una posizione vecchia non e' quella attuale`() {
        assertTrue(Navigators.isCurrent(0))
        assertTrue(Navigators.isCurrent(10 * 60_000L))
        assertFalse(Navigators.isCurrent(10 * 60_000L + 1))
        assertFalse(Navigators.isCurrent(-1))
    }

    @Test fun `l'indirizzo della mappa ha sempre il punto decimale`() {
        Locale.setDefault(Locale.ITALY)
        assertEquals("https://www.google.com/maps/@?api=1&map_action=map&center=10.50000,-20.25000&zoom=15",
            Navigators.mapUrl(10.5, -20.25))
        // Vicino allo zero niente notazione esponenziale (1.0E-4).
        assertTrue(Navigators.mapUrl(0.0001, 0.0).contains("center=0.00010,0.00000"))
    }

    @Test fun `argomenti di am start`() {
        val url = Navigators.mapUrl(10.0, 20.0)
        assertEquals(listOf("-a", "android.intent.action.VIEW", "-d", url, "-p", MAPS.pkg, "-f", "0x10000000"),
            Navigators.openArgs(maps, CENTER, url))
        val restart = Navigators.openArgs(maps, RESTART, null)
        assertEquals(maps, restart.last())
        assertTrue("0x10008000" in restart)
        assertFalse("-d" in restart)
    }
}
