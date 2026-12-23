package dev.openboxauto.drive

import android.content.ContextWrapper
import dev.openboxauto.MessageAlerts
import dev.openboxauto.cams.CamAhead
import dev.openboxauto.cams.SpeedCam
import dev.openboxauto.car.MessageBanner
import dev.openboxauto.obd.ObdAlert
import dev.openboxauto.obd.ObdAlertKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Avvisi di viaggio durante una telefonata ([AlertQueue]) e loro posto sulla striscia ([MessageBanner]). */
class AlertQueueTest {

    private val queue = AlertQueue()
    private val ice = ObdAlert(ObdAlertKind.ICE, 1.0, source = TempSource.CAR)
    private val banner = MessageBanner(ContextWrapper(null), { true }, {}, {}, { _, _, _ -> })
    private val cam = CamAhead(SpeedCam(0.5, -30.0), 300.0)
    private val hot = ObdAlert(ObdAlertKind.COOLANT, 113.0)
    private val fuel = ObdAlert(ObdAlertKind.FUEL, 8.0)
    private val code = ObdAlert(ObdAlertKind.DTC, codes = listOf("P0420"))
    private val msg = MessageAlerts.Message("app", "Mario", "ciao")

    @Test fun `in telefonata aspetta, poi esce una volta`() {
        queue.add(0, ice)
        assertTrue(queue.due(5_000, inCall = true).isEmpty())
        assertEquals(listOf(ice), queue.due(60_000, inCall = false))
        assertTrue(queue.due(65_000, inCall = false).isEmpty())
    }

    @Test fun `dopo una telefonata lunga non serve piu'`() {
        queue.add(0, ice)
        assertTrue(queue.due(AlertQueue.FRESH_MS + 1, inCall = false).isEmpty())
    }

    @Test fun `arrivati insieme, prima i guasti`() {
        for (order in listOf(listOf(ice, code, hot, fuel), listOf(hot, ice, code, fuel), listOf(code, fuel, ice, hot))) {
            order.forEach(banner::show)
            val seen = generateSequence { (banner.shown as ObdAlert?)?.also { banner.next() } }.toList()
            assertEquals(ObdAlertKind.COOLANT, seen.first().kind)
            assertEquals(ObdAlertKind.ICE, seen.last().kind)
            assertEquals(4, seen.size)
        }
    }

    @Test fun `i tre avvisi di viaggio insieme, prima il ghiaccio e dopo i guasti`() {
        val hotPhone = ObdAlert(ObdAlertKind.PHONE_HOT)
        val rest = ObdAlert(ObdAlertKind.BREAK, 120.0)
        for (a in listOf(rest, hotPhone, ice)) queue.add(0, a)
        val due = queue.due(1_000, inCall = false)
        assertEquals(ice, due.first())
        due.forEach(banner::show)
        banner.show(fuel)
        assertSame(fuel, banner.shown)
        val seen = generateSequence { (banner.shown as ObdAlert?)?.also { banner.next() } }.toList()
        assertEquals(setOf(fuel, ice, hotPhone, rest), seen.toSet())
        assertEquals(fuel, seen.first())
    }

    @Test fun `un codice guasto non aspetta l'avviso di viaggio`() {
        banner.show(ice)
        banner.show(code)
        assertSame(code, banner.shown)
        banner.next()
        assertSame(ice, banner.shown)
    }

    @Test fun `l'autovelox passa davanti, il messaggio dopo`() {
        banner.show(cam)
        banner.show(ice)
        banner.show(msg)
        for (x in listOf(cam, ice, msg)) { assertSame(x, banner.shown); banner.next() }
        assertNull(banner.shown)
        banner.show(ice)
        banner.show(cam)
        for (x in listOf(cam, ice)) { assertSame(x, banner.shown); banner.next() }
        assertNull(banner.shown)
    }
}
