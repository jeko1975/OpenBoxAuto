package dev.openboxauto

import android.content.ContextWrapper
import dev.openboxauto.car.MessageBanner
import dev.openboxauto.obd.ObdAlert
import dev.openboxauto.obd.ObdAlertKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** A chi si risponde ([LiveReplies]) e il pannello della risposta sulla striscia ([MessageBanner]). */
class MessageReplyTest {

    private val live = LiveReplies<String>()

    @Test fun `si risponde solo finche' la notifica c'e'`() {
        live.put("k", "Mario", "azione")
        assertEquals("azione", live.current("k", "Mario"))
        live.remove("k")
        assertNull(live.current("k", "Mario"))
        assertFalse(live.has("k", "Mario"))
        assertNull(live.current(null, "Mario"))
        live.put("senza nome", "", "azione") // non si sa a chi: niente risposta
        assertNull(live.current("senza nome", ""))
    }

    @Test fun `la stessa notifica passata a un'altra chat non vale piu'`() {
        live.put("k", "Mario", "azione di Mario")
        live.put("k", "Anna", "azione di Anna")
        assertNull(live.current("k", "Mario"))
        assertEquals("azione di Anna", live.current("k", "Anna"))
    }

    @Test fun `messaggio nuovo nella stessa chat, vale l'azione nuova`() {
        live.put("k", "Mario", "vecchia")
        live.put("k", "Mario", "nuova")
        assertEquals("nuova", live.current("k", "Mario"))
        live.put("k", "Mario", null)
        assertNull(live.current("k", "Mario"))
        assertTrue(live.has("k", "Mario"))
    }

    // ---- striscia (senza superficie: resta solo l'ordine) ----

    private val renders = mutableListOf<Any?>()
    private val banner = MessageBanner(ContextWrapper(null), { true }, {}, {}, { b, _, _ -> renders += b })
    private val panel = MessageBanner.Panel("app", "Rispondi a Mario", { "" }, emptyList())
    private val msg = MessageAlerts.Message("app", "Anna", "ciao")
    private val hot = ObdAlert(ObdAlertKind.COOLANT, 113.0)

    @Test fun `il pannello resta, un messaggio nuovo aspetta`() {
        banner.show(MessageAlerts.Message("app", "Mario", "ci sei?"))
        banner.panel = panel
        assertSame(panel, banner.shown)
        banner.show(msg)
        banner.next()
        assertSame(panel, banner.shown)
        banner.panel = null
        assertSame(msg, banner.shown)
    }

    @Test fun `un avviso passa davanti al pannello, che poi torna`() {
        banner.panel = panel
        banner.show(hot)
        assertSame(hot, banner.shown)
        banner.next()
        assertSame(panel, banner.shown)
        banner.panel = null
        assertNull(banner.shown)
        assertEquals(1, renders.size) // tolta una volta
    }

    @Test fun `chiudere un pannello che non c'e' non toglie il messaggio`() {
        banner.show(msg)
        banner.panel = null
        assertSame(msg, banner.shown)
        assertTrue(renders.isEmpty())
    }

    @Test fun `mentre si legge il messaggio non sparisce`() {
        banner.show(msg)
        banner.hold = true
        banner.next()
        assertSame(msg, banner.shown)
        banner.hold = false
        banner.next()
        assertNull(banner.shown)
    }
}
