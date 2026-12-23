package dev.openboxauto.cams

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.cos
import kotlin.math.sin

/** Distanza, direzione e ripetizioni degli avvisi autovelox ([SpeedCamEngine]); coordinate inventate. */
class SpeedCamEngineTest {

    private var now = 1_000L

    /** Postazione a [north] e [east] metri dal punto di partenza, controllata nel senso [dir]. */
    private fun cam(north: Double, east: Double = 5.0, dir: Double? = 0.0, both: Boolean = false, limit: Int? = 50) = SpeedCam(
        LAT + north / M, LON + east / (M * cos(Math.toRadians(LAT))), limit?.let { SpeedLimit(it, false) },
        listOfNotNull(dir?.let { CamDirection(it, both) }))

    private fun engine(vararg cams: SpeedCam) = SpeedCamEngine(SpeedCamList("XX", Instant.EPOCH, cams.toList()))

    /** Guida dritto da [from] a [to] metri lungo [heading]; restituisce i metri percorsi a ogni avviso. */
    private fun SpeedCamEngine.drive(kmh: Double, from: Double, to: Double, heading: Double = 0.0, sides: Double = 0.0): List<Pair<SpeedCam, Double>> {
        val out = mutableListOf<Pair<SpeedCam, Double>>()
        val rad = Math.toRadians(heading)
        var m = from
        while (m <= to) {
            val r = onFix(fix(m * cos(rad), m * sin(rad) + sides, kmh, heading))
            if (r.alert) out += r.next!!.cam to r.next!!.meters
            m += kmh / 3.6
            now += 1000
        }
        return out
    }

    private fun fix(north: Double, east: Double, kmh: Double, heading: Double?) =
        CamFix(LAT + north / M, LON + east / (M * cos(Math.toRadians(LAT))), kmh, heading, now)

    // ---- distanza ----

    @Test fun `la distanza dell'avviso segue la velocita'`() {
        assertEquals(250.0, SpeedCamEngine.warnMeters(30.0), 0.1)
        assertEquals(305.0, SpeedCamEngine.warnMeters(50.0), 1.0)
        assertEquals(794.0, SpeedCamEngine.warnMeters(130.0), 1.0)
        assertEquals(1000.0, SpeedCamEngine.warnMeters(250.0), 0.1)
    }

    @Test fun `avvisa una volta sola e alla distanza giusta`() {
        for (kmh in listOf(50.0, 90.0, 130.0)) {
            val out = engine(cam(2000.0)).drive(kmh, 0.0, 2500.0)
            assertEquals(1, out.size)
            val warn = SpeedCamEngine.warnMeters(kmh)
            assertTrue("$kmh: ${out[0].second}", out[0].second in warn - kmh / 3.6..warn)
        }
    }

    @Test fun `la prossima davanti si sa anche prima dell'avviso`() {
        val r = engine(cam(2000.0)).onFix(fix(0.0, 0.0, 50.0, 0.0))
        assertEquals(2000.0, r.next!!.meters, 2.0)
        assertFalse(r.near || r.alert)
        assertNull(engine(cam(3500.0)).onFix(fix(0.0, 0.0, 50.0, 0.0)).next)
    }

    @Test fun `passata la postazione non e' piu' davanti`() {
        val e = engine(cam(500.0))
        e.drive(50.0, 0.0, 495.0)
        assertNull(e.onFix(fix(510.0, 0.0, 50.0, 0.0)).next)
    }

    // ---- direzione ----

    @Test fun `senso opposto e strada che incrocia non avvisano`() {
        assertTrue(engine(cam(1000.0, dir = 180.0)).drive(70.0, 0.0, 1500.0).isEmpty())
        assertTrue(engine(cam(1000.0, dir = 90.0, both = true)).drive(70.0, 0.0, 1500.0).isEmpty())
    }

    @Test fun `strada senza verso avvisa nei due sensi`() {
        assertEquals(1, engine(cam(1000.0, dir = 0.0, both = true)).drive(70.0, 0.0, 1500.0).size)
        assertEquals(1, engine(cam(1000.0, dir = 175.0, both = true)).drive(70.0, 0.0, 1500.0).size)
    }

    @Test fun `senza direzione avvisa comunque`() {
        assertEquals(1, engine(cam(1000.0, dir = null)).drive(70.0, 0.0, 1500.0).size)
    }

    @Test fun `la direzione passa dal nord senza saltare`() {
        assertEquals(20.0, angle(350.0, 10.0), 1e-9)
        assertEquals(20.0, angle(10.0, 350.0), 1e-9)
        assertEquals(180.0, angle(90.0, 270.0), 1e-9)
        assertEquals(1, engine(cam(1000.0, dir = 350.0)).drive(70.0, 0.0, 1500.0, heading = 5.0, sides = -80.0).size)
    }

    @Test fun `strada parallela lontana non avvisa`() {
        assertTrue(engine(cam(1000.0, east = 300.0)).drive(50.0, 0.0, 1500.0).isEmpty())
    }

    @Test fun `postazione alle spalle non avvisa`() {
        assertTrue(engine(cam(-100.0)).drive(50.0, 0.0, 1000.0).isEmpty())
    }

    @Test fun `da fermi la direzione resta quella di prima e poi scade`() {
        val e = engine(cam(1000.0))
        e.onFix(fix(0.0, 0.0, 50.0, 0.0))
        now += 5_000
        assertNotNull(e.onFix(fix(0.0, 0.0, 0.0, 213.0)).next)
        now += SpeedCamEngine.HEADING_KEEP_MS
        assertNull(e.onFix(fix(0.0, 0.0, 0.0, 213.0)).next)
    }

    @Test fun `in coda vicino all'autovelox l'avviso arriva ripartendo`() {
        val e = engine(cam(1000.0))
        e.onFix(fix(0.0, 0.0, 50.0, 0.0))
        now += 1000
        val still = e.onFix(fix(900.0, 0.0, 0.0, null))
        assertTrue(still.near)
        assertFalse(still.alert)
        now += 1000
        assertTrue(e.onFix(fix(905.0, 0.0, 20.0, 0.0)).alert)
    }

    // ---- ripetizioni ----

    @Test fun `due pali dello stesso posto un avviso solo`() {
        assertEquals(1, engine(cam(1000.0), cam(1120.0)).drive(70.0, 0.0, 1500.0).size)
    }

    @Test fun `due postazioni distanti due avvisi`() {
        assertEquals(2, engine(cam(1000.0), cam(2000.0)).drive(70.0, 0.0, 2500.0).size)
    }

    @Test fun `girare intorno non ripete, tornare dopo si'`() {
        val e = engine(cam(1000.0))
        assertEquals(1, e.drive(50.0, 0.0, 1100.0).size)
        assertEquals(0, e.drive(50.0, 0.0, 1100.0).size) // subito di nuovo: non ci si era allontanati
        now += SpeedCamEngine.REPEAT_MS
        assertEquals(0, e.drive(50.0, 0.0, 1100.0).size) // passato il tempo, ma non i 2 km
        e.onFix(fix(1000.0 + SpeedCamEngine.REPEAT_M + 100, 0.0, 50.0, 0.0))
        assertEquals(1, e.drive(50.0, 0.0, 1100.0).size)
    }

    // ---- file ----

    @Test fun `si leggono le righe buone e si saltano le rovinate`() {
        val l = SpeedCamList.parse(sequenceOf(
            "#speedcams\t1\tXX\t2026-12-23T09:40:36Z\t(c) OpenStreetMap contributors, ODbL 1.0",
            "0.50000\t-30.00000\t50\t120\t",
            "0.51000\t-30.00000\t30 mph\t12a,200\ts",
            "0.52000\t-30.00000\t\t\t",
            "rovinata", "999\t0\t50\t\t"))!!
        assertEquals("XX", l.country)
        assertEquals(3, l.cams.size)
        assertEquals(SpeedCam(0.5, -30.0, SpeedLimit(50, false), listOf(CamDirection(120.0, false))), l.cams[0])
        assertEquals(SpeedCam(0.51, -30.0, SpeedLimit(30, true), listOf(CamDirection(12.0, true), CamDirection(200.0, false)), true), l.cams[1])
        assertEquals(SpeedCam(0.52, -30.0), l.cams[2])
    }

    @Test fun `file di altro genere o vuoto non si accetta`() {
        assertNull(SpeedCamList.parse(emptySequence()))
        assertNull(SpeedCamList.parse(sequenceOf("<html>", "404")))
        assertNull(SpeedCamList.parse(sequenceOf("#speedcams\t2\tXX\t2026-12-23T09:40:36Z\tx", "0.5\t-30\t50\t\t")))
        assertNull(SpeedCamList.parse(sequenceOf("#speedcams\t1\tXX\t2026-12-23T09:40:36Z\tx")))
    }

    @Test fun `gli elenchi pubblicati si leggono tutti`() {
        val dir = generateSequence(java.io.File("").absoluteFile) { it.parentFile }.map { java.io.File(it, "data/speedcams") }.first { it.isDirectory }
        for (iso in SpeedCamCountries.AVAILABLE) {
            val f = java.io.File(dir, "$iso.tsv")
            val l = f.useLines { SpeedCamList.parse(it) }
            assertEquals(iso, l?.country)
            assertEquals(iso, f.readLines().size - 1, l!!.cams.size)
        }
    }

    // ---- paesi ----

    @Test fun `paesi vietati sospesi e mai fra quelli da scaricare`() {
        assertTrue(SpeedCamCountries.banned("de") && SpeedCamCountries.banned("CH") && SpeedCamCountries.banned("fr"))
        assertFalse(SpeedCamCountries.banned("it") || SpeedCamCountries.banned("") || SpeedCamCountries.banned(null))
        assertTrue(SpeedCamCountries.AVAILABLE.none { it in SpeedCamCountries.BANNED })
    }

    private companion object {
        const val LAT = 0.5
        const val LON = -30.0
        const val M = 111_320.0
    }
}
