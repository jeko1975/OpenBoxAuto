package dev.openboxauto.smarthome

import dev.openboxauto.smarthome.HomeRule.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Quando compare il pulsante arrivando a casa ([HomeRule]) e cosa si salva ([SmartNear]). Coordinate inventate. */
class SmartNearTest {

    /** Quante volte compare lungo un percorso di distanze da casa, 14 m al secondo. */
    private fun HomeRule.drive(vararg path: Int, accuracy: Float = 5f): Int {
        var shown = 0
        for ((a, b) in path.toList().zipWithNext()) {
            var m = a.toDouble()
            while (true) {
                if (onFix(m, accuracy) == Step.ARRIVED) shown++
                if (m == b.toDouble()) break
                m = if (b > m) minOf(b.toDouble(), m + 14) else maxOf(b.toDouble(), m - 14)
            }
        }
        return shown
    }

    @Test fun `arrivando da fuori compare una volta sola`() {
        for (r in SmartNear.RADII) assertEquals("$r m", 1, HomeRule(r).drive(5_000, 0, 0))
    }

    @Test fun `compare entro la distanza scelta, non prima`() {
        for (r in SmartNear.RADII) {
            val rule = HomeRule(r)
            assertEquals(0, rule.drive(3_000, r + 1))
            assertEquals(1, rule.drive(r - 1, r - 20))
        }
    }

    @Test fun `partendo da casa non compare`() {
        val rule = HomeRule(200)
        assertEquals(0, rule.drive(0, 5_000))
        assertEquals(1, rule.drive(5_000, 0)) // al ritorno si'
    }

    @Test fun `avanti e indietro sul confine non la fa tornare`() {
        val rule = HomeRule(200)
        assertEquals(1, rule.drive(3_000, 150))
        assertEquals(0, rule.drive(150, 260, 150, 260, 100, 480, 0))
    }

    @Test fun `la volta dopo serve essersi allontanati abbastanza`() {
        for ((r, away) in listOf(100 to 400, 200 to 500, 500 to 1_000)) {
            val rule = HomeRule(r)
            assertEquals(away, rule.awayM)
            assertEquals(1, rule.drive(5_000, 0))
            assertEquals("$r m, poco", 0, rule.drive(0, away - 50, 0))
            assertEquals("$r m, abbastanza", 1, rule.drive(0, away + 100, 0))
        }
    }

    @Test fun `sessione che comincia vicino a casa senza venire da lontano`() {
        assertEquals(0, HomeRule(200).drive(350, 0))
    }

    @Test fun `una spesa vicino a casa non fa dimenticare il viaggio`() {
        val rule = HomeRule(200)
        rule.drive(5_000, 350)
        rule.resume()
        assertEquals(1, rule.drive(350, 0))
    }

    @Test fun `ripresa gia' a casa non e' un arrivo`() {
        val rule = HomeRule(200)
        rule.drive(5_000, 350)
        rule.resume()
        assertEquals(0, rule.drive(20, 300, 0))
    }

    @Test fun `un salto del GPS non basta`() {
        val rule = HomeRule(200)
        rule.drive(0, 20)
        rule.onFix(3_000.0, 5f)
        rule.onFix(3_000.0, 5f)
        assertEquals(0, rule.drive(20, 0)) // due posizioni sbagliate non sono un viaggio
        rule.drive(20, 3_000)
        assertEquals(Step.NOTHING, rule.onFix(10.0, 5f)) // una sola «a casa» non e' un arrivo
        assertEquals(Step.NOTHING, rule.onFix(3_000.0, 5f))
        assertEquals(1, rule.drive(3_000, 0))
    }

    @Test fun `le posizioni imprecise non contano`() {
        assertEquals(0, HomeRule(200).drive(3_000, 0, accuracy = 80f))
        val rule = HomeRule(200)
        rule.onFix(5_000.0, 900f) // all'avvio, dalla rete
        assertEquals(0, rule.drive(0, 100, 0))
    }

    @Test fun `galleria prima di casa, il GPS torna gia' dentro`() {
        val rule = HomeRule(100)
        rule.drive(4_000, 2_000)
        assertEquals(1, rule.drive(60, 0))
    }

    @Test fun `passando soltanto, dopo se ne va`() {
        val rule = HomeRule(200)
        rule.drive(3_000, 100)
        val left = generateSequence(100.0) { it + 14 }.takeWhile { it < 1_000 }.filter { rule.onFix(it, 5f) == Step.LEFT }.toList()
        assertEquals(1, left.size)
        assertTrue(left.single() in 300.0..330.0)
    }

    // ---- cosa si salva ----

    @Test fun `andata e ritorno`() {
        val s = SmartNear.fromJson(SmartNear(true, "id-1", 500, 0.5, -30.0).toJson())
        assertTrue(s.on && s.hasPlace)
        assertEquals(listOf("id-1", 500, 0.5, -30.0), listOf(s.actionId, s.radius, s.lat, s.lng))
    }

    @Test fun `di base spento, e senza punto resta spento`() {
        assertFalse(SmartNear().on)
        val empty = SmartNear.fromJson(SmartNear().toJson())
        assertFalse(empty.on || empty.hasPlace)
        assertNull(empty.actionId)
        assertEquals(SmartNear.DEFAULT_RADIUS, empty.radius)
        for (bad in listOf("{\"on\":true}", "{\"on\":true,\"lat\":1.0}", "{\"on\":true,\"lat\":95,\"lng\":1}", "{\"on\":true,\"lat\":\"x\",\"lng\":1}"))
            assertFalse(bad, SmartNear.fromJson(bad).let { it.on || it.hasPlace })
        assertFalse(SmartNear(true, "a", 200, 0.5, -30.0).at(null, null).on)
        assertEquals(SmartNear.DEFAULT_RADIUS, SmartNear.fromJson("{\"radius\":7}").radius)
    }

    @Test fun `il punto non si vede`() {
        val text = SmartNear(true, "a", 200, 0.5123, -30.4567).toString()
        assertFalse("5123" in text || "4567" in text)
    }
}
