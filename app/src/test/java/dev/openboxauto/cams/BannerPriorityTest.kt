package dev.openboxauto.cams

import android.content.ContextWrapper
import dev.openboxauto.MessageAlerts
import dev.openboxauto.car.MessageBanner
import dev.openboxauto.obd.ObdAlert
import dev.openboxauto.obd.ObdAlertKind
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Chi passa davanti sulla striscia: guasti, poi autovelox, poi il pulsante vicino a casa, poi messaggi ([MessageBanner]). */
class BannerPriorityTest {

    // Senza superficie la striscia non disegna: resta solo l'ordine.
    private val banner = MessageBanner(ContextWrapper(null), { true }, {}, {}, { _, _, _ -> })
    private val cam = CamAhead(SpeedCam(0.5, -30.0), 300.0)
    private val closer = cam.copy(meters = 200.0)
    private val hot = ObdAlert(ObdAlertKind.COOLANT, 113.0)
    private val fuel = ObdAlert(ObdAlertKind.FUEL, 8.0)
    private val msg = MessageAlerts.Message("app", "Mario", "ciao")

    @Test fun `il guasto interrompe subito l'autovelox, che torna se e' ancora davanti`() {
        for (a in listOf(hot, fuel)) {
            banner.show(cam)
            banner.show(a)
            assertSame(a, banner.shown)
            banner.move(closer)
            assertSame(a, banner.shown)
            banner.next()
            assertSame(closer, banner.shown)
            banner.move(null)
            assertNull(banner.shown)
        }
    }

    @Test fun `l'autovelox non copre un guasto`() {
        banner.show(fuel)
        banner.show(cam)
        assertSame(fuel, banner.shown)
    }

    @Test fun `autovelox passato mentre c'era il guasto non torna`() {
        banner.show(cam)
        banner.show(hot)
        banner.move(null)
        banner.next()
        assertNull(banner.shown)
    }

    @Test fun `prima tutti i guasti in attesa, poi l'autovelox, poi il messaggio`() {
        banner.show(msg)
        banner.show(cam)
        assertSame(cam, banner.shown)
        banner.show(hot)
        banner.show(fuel)
        for (x in listOf(hot, fuel, cam, msg)) {
            assertSame(x, banner.shown)
            banner.next()
        }
        assertNull(banner.shown)
    }

    @Test fun `un messaggio aspetta l'autovelox`() {
        banner.show(cam)
        banner.show(msg)
        assertSame(cam, banner.shown)
        banner.next()
        assertSame(msg, banner.shown)
    }

    // ---- pulsante vicino a casa ----

    private val home = MessageBanner.Panel("", "Cancello", { "" }, emptyList())
    private val reply = MessageBanner.Panel("app", "A Mario", { "" }, emptyList())

    @Test fun `il pulsante di casa cede a guasti e autovelox, e poi torna`() {
        banner.home = home
        assertSame(home, banner.shown)
        for (show in listOf({ banner.show(hot) }, { banner.show(fuel) }, { banner.show(cam) })) {
            show()
            assertNotSame(home, banner.shown)
            banner.next()
            assertSame(home, banner.shown)
        }
    }

    @Test fun `arrivando durante un guasto o un autovelox il pulsante aspetta`() {
        banner.show(cam)
        banner.home = home
        assertSame(cam, banner.shown)
        banner.show(hot)
        assertSame(hot, banner.shown)
        banner.next()
        assertSame(cam, banner.shown)
        banner.next()
        assertSame(home, banner.shown)
    }

    @Test fun `i messaggi aspettano il pulsante di casa`() {
        banner.show(msg)
        banner.home = home
        assertSame(home, banner.shown)
        banner.show(msg)
        assertSame(home, banner.shown)
        banner.home = null
        assertSame(msg, banner.shown)
    }

    @Test fun `il pulsante non interrompe una risposta ne' una lettura`() {
        banner.panel = reply
        banner.home = home
        assertSame(reply, banner.shown)
        banner.panel = null
        assertSame(home, banner.shown)
        banner.home = null
        banner.show(msg)
        banner.hold = true
        banner.home = home
        assertSame(msg, banner.shown)
        banner.hold = false
        banner.next()
        assertSame(home, banner.shown)
    }

    @Test fun `tolto mentre c'e' un guasto non torna`() {
        banner.home = home
        banner.show(hot)
        banner.home = null
        assertSame(hot, banner.shown)
        banner.next()
        assertNull(banner.shown)
    }
}
