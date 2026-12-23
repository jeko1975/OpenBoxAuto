package dev.openboxauto.cams

import android.content.ContextWrapper
import dev.openboxauto.MessageAlerts
import dev.openboxauto.car.MessageBanner
import dev.openboxauto.obd.ObdAlert
import dev.openboxauto.obd.ObdAlertKind
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Chi passa davanti sulla striscia: guasti, poi autovelox, poi messaggi ([MessageBanner]). */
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
}
