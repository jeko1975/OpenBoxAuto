package dev.openboxauto.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Riconoscimento dell'accensione e tensioni a riposo, all'avviamento e in carica ([BatteryTracker]). */
class BatteryTrackerTest {

    private var t = BatteryTracker()
    private var now = 1_000_000_000L
    private val done = mutableListOf<Ignition>()

    private fun check(at: Long) { if (t.startsNew(at)) done += t.current()!! }

    /** Un giro di letture al secondo, come fa Obd: giri e subito dopo tensione. */
    private fun hold(seconds: Int, rpm: Double, volts: Double, speed: Double = 0.0) = repeat(seconds) {
        now += 1000
        check(now); t.speed(now, speed)
        check(now + 60); t.rpm(now + 60, rpm)
        check(now + 120); t.volts(VoltSource.ECU, now + 120, volts)
    }

    private fun ecu() = t.current()!!.volts[VoltSource.ECU]

    @Test fun `accensione completa`() {
        t = BatteryTracker(previousOn = now - 10 * 3600_000L)
        hold(6, 0.0, 12.52)
        hold(1, 210.0, 10.1)
        hold(120, 820.0, 14.2)
        val i = t.current()!!
        assertEquals(12.52, i.volts[VoltSource.ECU]!!.rest!!, 0.001)
        assertEquals(10.1, i.volts[VoltSource.ECU]!!.low!!, 0.001)
        assertEquals(14.2, i.volts[VoltSource.ECU]!!.charge!!, 0.001)
        assertEquals(600, i.pauseMin)
        assertTrue(i.rested)
    }

    @Test fun `collegato a motore gia' acceso non inventa riposo ne' avviamento`() {
        hold(120, 800.0, 14.1)
        val e = ecu()!!
        assertNull(e.rest)
        assertNull(e.low)
        assertEquals(14.1, e.charge!!, 0.001)
        assertNull(t.current()!!.pauseMin)
        assertFalse(t.current()!!.rested)
    }

    @Test fun `la lettura caduta sull'avviamento non entra nel riposo`() {
        hold(3, 0.0, 12.6)
        // Giri ancora a zero, poi la tensione gia' in calo: il giro dopo il motore gira.
        now += 1000; t.rpm(now, 0.0); t.volts(VoltSource.ECU, now + 60, 9.8)
        hold(5, 900.0, 14.0)
        assertEquals(12.6, ecu()!!.rest!!, 0.001)
        assertEquals(9.8, ecu()!!.low!!, 0.001)
    }

    @Test fun `senza letture durante l'avviamento la piu' bassa resta vuota`() {
        hold(3, 0.0, 12.6)
        hold(60, 900.0, 14.0)
        assertNull(ecu()!!.low)
    }

    @Test fun `ibrida gia' in carica a motore fermo non e' a riposo`() {
        hold(30, 0.0, 14.3)
        assertNull(ecu())
        assertTrue(t.current()!!.offCharging)
    }

    @Test fun `in movimento a motore fermo non e' a riposo`() {
        hold(1, 0.0, 12.9, speed = 20.0)
        hold(20, 0.0, 12.9, speed = 20.0)
        assertNull(ecu()?.rest)
    }

    @Test fun `lo start e stop non e' un riposo ne' un'altra accensione`() {
        hold(60, 800.0, 14.2)
        hold(90, 0.0, 12.3)
        hold(60, 800.0, 14.2)
        assertTrue(done.isEmpty())
        assertNull(ecu()!!.rest)
        assertNull(ecu()!!.low)
        assertEquals(14.2, ecu()!!.charge!!, 0.001)
    }

    @Test fun `dopo una pausa comincia un'altra accensione con la sosta giusta`() {
        hold(60, 800.0, 14.2)
        now += 5 * 3600_000L
        hold(5, 0.0, 12.5)
        assertEquals(1, done.size)
        assertEquals(300, t.current()!!.pauseMin)
        assertTrue(t.current()!!.rested)
        now += 11 * 60_000L // spento senza partire, e ricollegato
        hold(2, 0.0, 12.5)
        assertEquals(2, done.size)
        assertEquals(311, t.current()!!.pauseMin)
    }

    @Test fun `quadro acceso a lungo dopo il viaggio non e' a riposo`() {
        hold(60, 800.0, 14.2)
        hold(700, 0.0, 12.7) // oltre dieci minuti a motore fermo
        assertEquals(1, done.size)
        assertFalse(t.current()!!.rested)
    }

    @Test fun `adattatore con la centralina muta`() {
        t = BatteryTracker(previousOn = now - 24 * 3600_000L)
        repeat(3) { now += 10_000; t.volts(VoltSource.ADAPTER, now, 12.4); t.mute(now + 1) }
        assertEquals(VoltStats(rest = 12.4, restN = 3), t.current()!!.volts[VoltSource.ADAPTER])
        assertNull(t.current()!!.volts[VoltSource.ECU])
        assertTrue(t.current()!!.rested)
    }

    @Test fun `valori impossibili scartati`() {
        hold(5, 0.0, 0.0)
        assertNull(ecu())
        hold(5, 0.0, 27.8)
        assertNull(ecu())
    }

    @Test fun `aspetta l'avviamento finche' il motore non parte, ma non per sempre`() {
        assertTrue(t.waitingStart(now))
        hold(10, 0.0, 12.5)
        assertTrue(t.waitingStart(now))
        assertFalse(t.waitingStart(now + 10 * 60_000))
        hold(1, 800.0, 13.0)
        assertFalse(t.waitingStart(now))
    }

    @Test fun `riga di testo andata e ritorno`() {
        val i = Ignition(1, 2, 3, 4, 600, true, mapOf(VoltSource.ECU to VoltStats(12.5, 4, null, 14.21, 99),
            VoltSource.ADAPTER to VoltStats(rest = 12.4, restN = 1)))
        assertEquals(i, Ignition.decode(i.encode()))
        val empty = Ignition(1, 2, 3, 4)
        assertEquals(empty, Ignition.decode(empty.encode()))
        assertNull(Ignition.decode(i.encode().dropLast(6)))
        assertNull(Ignition.decode("ciao"))
        // Vale l'ultima riga della stessa accensione.
        assertEquals(listOf(9L), BatteryHistory.parse(listOf(i.encode(), i.copy(end = 9).encode(), "2;5")).map { it.end })
    }
}

/** Tendenza della tensione a riposo ([BatteryTrend]). */
class BatteryTrendTest {

    private val noise = listOf(0.02, -0.03, 0.01, -0.01, 0.03, -0.02, 0.0)
    private fun days(vararg v: Double?) = v.mapIndexed { i, x -> BatteryDay(i.toLong(), x, 14.2) }
    private fun drop(d: List<BatteryDay>, today: Long = d.last().day) = BatteryTrend.drop(d, today, 0.15)

    @Test fun `stabile con rumore nessun avviso`() {
        assertNull(drop(days(*Array(40) { 12.55 + noise[it % 7] })))
    }

    @Test fun `cala piano e lo dice da quando`() {
        val d = days(*Array(40) { (if (it < 20) 12.6 else 12.6 - (it - 20) * 0.02) + noise[it % 7] })
        val r = drop(d)
        assertNotNull(r)
        assertTrue("giorni ${r!!.days}", r.days in 12..21)
        assertTrue("volt ${r.volts}", r.volts in 0.15..0.4)
    }

    @Test fun `un giorno solo basso non e' una tendenza`() {
        assertNull(drop(days(*Array(20) { if (it == 19) 12.0 else 12.55 })))
    }

    @Test fun `in salita niente`() {
        assertNull(drop(days(*Array(20) { 12.2 + it * 0.02 })))
    }

    @Test fun `poche misure o pochi giorni niente`() {
        assertNull(drop(days(12.6, 12.5, 12.4, 12.3)))
        assertNull(drop(days(12.6, 12.5, 12.4, 12.3, 12.2)))
        assertNotNull(drop(days(12.6, null, 12.55, null, 12.45, null, 12.35, null, 12.25)))
    }

    @Test fun `misure vecchie non parlano di adesso`() {
        val d = days(*Array(20) { 12.7 - it * 0.02 })
        assertNotNull(drop(d))
        assertNull(drop(d, today = 40))
    }

    @Test fun `solo le soste lunghe entrano nel giorno, e le fonti non si mescolano`() {
        fun ig(day: Long, pause: Int?, vararg v: Pair<VoltSource, Double>) =
            Ignition(day, day, pauseMin = pause, volts = v.associate { (s, x) -> s to VoltStats(rest = x, restN = 1) })
        val l = listOf(ig(1, 600, VoltSource.ECU to 12.5, VoltSource.ADAPTER to 12.9), ig(1, 20, VoltSource.ECU to 12.8),
            ig(2, null, VoltSource.ECU to 12.7), ig(3, 700, VoltSource.ADAPTER to 12.8))
        assertEquals(listOf(BatteryDay(1, 12.5, null)), BatteryTrend.days(l, VoltSource.ECU) { it })
        assertEquals(listOf(1L, 3L), BatteryTrend.days(l, VoltSource.ADAPTER) { it }.map { it.day })
        assertEquals(VoltSource.ADAPTER, BatteryTrend.source(l) { it })
        assertEquals(VoltSource.ECU, BatteryTrend.source(l.take(2)) { it })
    }
}
