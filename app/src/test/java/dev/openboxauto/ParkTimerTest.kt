package dev.openboxauto

import dev.openboxauto.ParkTimerPlan.Due
import dev.openboxauto.ParkTimerPlan.MINUTE
import dev.openboxauto.ParkTimerPlan.Stay
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipInputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Scadenza della sosta: quando avvisare, riavvio, cambio dell'ora, prolungamento, auto ricollegata. */
class ParkTimerTest {

    @get:Rule val tmp = TemporaryFolder()
    private val rome = ZoneId.of("Europe/Rome")
    private val t0 = 1_800_000_000_000L
    private val hour = 60 * MINUTE

    @Before fun prima() { trForTests = { _, args -> "scaduta ${args.joinToString()}" } }
    @After fun dopo() { trForTests = null }

    private fun stay(minutes: Long, connected: Boolean = false) = ParkTimerPlan.start(t0 + minutes * MINUTE, t0, connected)
    private fun warn(s: Stay, lead: Int = 15, walk: Boolean = true) = ParkTimerPlan.warnAt(s, lead, walk)
    /** Minuti dall'inizio. */
    private fun min(at: Long) = (at - t0) / MINUTE

    // ---- calcolo degli avvisi ----

    @Test fun avvisoPrimaDellaScadenza() {
        assertEquals(45, min(warn(stay(60))))
        assertEquals(30, min(warn(stay(60), lead = 30)))
        assertEquals(15, min(warn(stay(30))))
    }

    @Test fun sostaBreveAvvisoAMeta() {
        assertEquals(10, min(warn(stay(20))))
        assertEquals(2, min(warn(stay(4), lead = 45)))
        assertEquals(30, min(warn(stay(60), lead = 45)))
    }

    @Test fun distanzaAPiedi() {
        val s = stay(120)
        // 10 min in linea d'aria: 13 di strada stimata piu' 5 di margine.
        assertEquals(120 - 18, min(warn(s.copy(walkMin = 10))))
        assertEquals(105, min(warn(s.copy(walkMin = 2)))) // vicina: resta l'anticipo scelto
        assertEquals(105, min(warn(s.copy(walkMin = 10), walk = false)))
        assertEquals(105, min(warn(s))) // distanza mai vista
        assertEquals(30, min(warn(s.copy(walkMin = 900)))) // non piu' di 90 minuti prima
        assertEquals(t0 + MINUTE / 2, warn(stay(30).copy(walkMin = 60))) // troppo lontana: quasi subito
        assertEquals(1, ParkTimerPlan.walkMinutes(20f))
        assertEquals(12, ParkTimerPlan.walkMinutes(1000f))
    }

    @Test fun ogniAvvisoUnaVoltaSola() {
        var s = stay(60)
        assertEquals(Due.NOTHING, ParkTimerPlan.due(s, t0, warn(s)))
        assertEquals(t0 + 45 * MINUTE, ParkTimerPlan.next(s, warn(s)))
        assertEquals(Due.WARNING, ParkTimerPlan.due(s, t0 + 45 * MINUTE, warn(s)))
        s = ParkTimerPlan.mark(s, Due.WARNING)
        assertEquals(Due.NOTHING, ParkTimerPlan.due(s, t0 + 50 * MINUTE, warn(s)))
        assertEquals(s.end, ParkTimerPlan.next(s, warn(s)))
        assertEquals(Due.EXPIRY, ParkTimerPlan.due(s, s.end, warn(s)))
        s = ParkTimerPlan.mark(s, Due.EXPIRY)
        assertEquals(Due.NOTHING, ParkTimerPlan.due(s, s.end + hour, warn(s)))
        assertNull(ParkTimerPlan.next(s, warn(s)))
    }

    // ---- riavvio ----

    @Test fun riavvio() {
        val p = FakePrefs()
        val s = stay(60, connected = true).copy(warned = true, walkMin = 7, walkAt = t0 + 5)
        ParkTimer.save(p, s)
        assertEquals(s, ParkTimer.load(p))
        // Telefono spento durante la scadenza: alla riaccensione si dice che e' scaduta.
        assertEquals(Due.EXPIRY, ParkTimerPlan.due(ParkTimer.load(p)!!, s.end + 5 * MINUTE, warn(s)))
        ParkTimer.save(p, null)
        assertNull(ParkTimer.load(p))
        assertTrue(p.map.isEmpty())
    }

    @Test fun riavvioDopoEntrambiGliOrari() {
        // Un avviso solo: a scadenza passata quello di prima non serve piu'.
        val s = ParkTimerPlan.mark(stay(60), ParkTimerPlan.due(stay(60), t0 + 61 * MINUTE, warn(stay(60))))
        assertTrue(s.warned && s.expired)
    }

    @Test fun dimenticata() {
        assertFalse(ParkTimerPlan.forgotten(stay(60), t0 + 3 * hour))
        assertTrue(ParkTimerPlan.forgotten(stay(60), t0 + 8 * hour))
    }

    // ---- ora scritta, fuso e ora legale ----

    private fun at(s: String, zone: ZoneId = rome) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()

    @Test fun oraPrecisa() {
        val now = at("2026-12-23T18:00:30")
        assertEquals(at("2026-12-23T18:30:00"), ParkTimerPlan.endAt(18, 30, now, rome))
        assertEquals(at("2026-12-24T08:00:00"), ParkTimerPlan.endAt(8, 0, now, rome))
        assertEquals(at("2026-12-24T18:00:00"), ParkTimerPlan.endAt(18, 0, now, rome)) // lo stesso minuto: domani
    }

    @Test fun oraLegaleInPrimavera() {
        val night = at("2027-03-28T01:30:00") // alle 2 si va alle 3
        assertEquals(30 * MINUTE, ParkTimerPlan.endAt(3, 0, night, rome) - night)
        assertEquals(at("2027-03-28T03:30:00"), ParkTimerPlan.endAt(2, 30, night, rome)) // le 2:30 non esistono
        val evening = at("2027-03-27T20:00:00")
        assertEquals(11 * hour, ParkTimerPlan.endAt(8, 0, evening, rome) - evening)
    }

    @Test fun oraSolareInAutunno() {
        val evening = at("2027-10-30T20:00:00")
        assertEquals(13 * hour, ParkTimerPlan.endAt(8, 0, evening, rome) - evening)
        // Le 2:30 arrivano due volte: la prima, per non avvisare tardi; se e' passata, la seconda.
        val first = ParkTimerPlan.endAt(2, 30, evening, rome)
        assertEquals(6 * hour + 30 * MINUTE, first - evening)
        assertEquals(first + hour, ParkTimerPlan.endAt(2, 30, first + 10 * MINUTE, rome))
    }

    @Test fun cambioDiFuso() {
        // Fissata a Roma alle 18:30, letta a Londra: stesso istante, le 17:30.
        val end = ParkTimerPlan.endAt(18, 30, at("2026-12-23T18:00:00"), rome)
        assertEquals(at("2026-12-23T17:30:00", ZoneId.of("Europe/London")), end)
    }

    // ---- prolungamento ----

    @Test fun prolunga() {
        val s = stay(60).copy(warned = true, walkMin = 9, walkAt = t0)
        val before = ParkTimerPlan.extend(s, 30 * MINUTE, t0 + 50 * MINUTE, connected = false)
        assertEquals(90, min(before.end)) // dalla scadenza, non da adesso
        assertFalse(before.warned)
        assertEquals(9, before.walkMin)
        assertEquals(90 - 17, min(warn(before)))
        val after = ParkTimerPlan.extend(s.copy(expired = true), 30 * MINUTE, t0 + 70 * MINUTE, connected = false)
        assertEquals(100, min(after.end)) // gia' scaduta: da adesso
        assertFalse(after.expired)
    }

    // ---- auto ricollegata ----

    @Test fun ricollegandoSiChiude() {
        assertNull(ParkTimerPlan.onConnection(stay(60), true, t0 + 10_000))
        assertNotNull(ParkTimerPlan.onConnection(stay(60), false, t0 + 10_000))
    }

    @Test fun impostataDallAuto() {
        val s = stay(60, connected = true)
        assertEquals(s, ParkTimerPlan.onConnection(s, true, t0 + MINUTE)) // processo riavviato in auto: resta
        val left = ParkTimerPlan.onConnection(s, false, t0 + MINUTE)!!
        assertEquals(left, ParkTimerPlan.onConnection(left, false, t0 + 5 * MINUTE)) // conta il primo scollegamento
        assertNull(ParkTimerPlan.onConnection(left, true, t0 + 30 * MINUTE))
    }

    @Test fun androidAutoCheCade() {
        val left = ParkTimerPlan.onConnection(stay(60, connected = true), false, t0 + MINUTE)!!
        assertEquals(0L, ParkTimerPlan.onConnection(left, true, t0 + MINUTE + 20_000)!!.away)
    }

    // ---- senza il permesso degli allarmi esatti ----

    @Test fun ripiegoNonEsatto() {
        val target = t0 + 2 * hour
        var now = t0
        var wakes = 0
        // Peggior caso di Android: ogni allarme arriva col 75% di ritardo su quanto mancava.
        while (now < target) {
            val at = ParkTimerPlan.inexactTrigger(target, now)
            assertTrue(at > now)
            now = at + (at - now) * 3 / 4
            wakes++
        }
        assertTrue("ritardo ${(now - target) / MINUTE}", now - target <= 8 * MINUTE)
        assertTrue("$wakes sveglie", wakes < 12)
    }

    // ---- testi ----

    @Test fun contoAllaRovescia() {
        val s = stay(120)
        assertEquals("2 h", ParkTimer.countdown(s, t0))
        assertEquals("1 h 12 min", ParkTimer.countdown(s, t0 + 48 * MINUTE))
        assertEquals("43 min", ParkTimer.countdown(s, s.end - 42 * MINUTE - 1))
        assertEquals("4:05", ParkTimer.countdown(s, s.end - 245_000))
        assertEquals("0:01", ParkTimer.countdown(s, s.end - 1))
        assertEquals("scaduta 3 min", ParkTimer.countdown(s, s.end + 3 * MINUTE + 5))
    }

    // ---- backup ----

    @Test fun nelBackupSoloLePreferenze() {
        val c = FakeContext(tmp.newFolder("telefono"))
        ParkTimer.save(c.prefs(), stay(60).copy(walkMin = 4))
        c.prefs().map += mapOf("park_timer_asked" to true, ParkTimer.KEY_LEAD to 20, ParkTimer.KEY_USE_WALK to false)
        val zip = ByteArrayOutputStream().also { Backup.export(c, it) }.toByteArray()
        val text = ZipInputStream(ByteArrayInputStream(zip)).use { it.nextEntry; it.readBytes().toString(Charsets.UTF_8) }
        assertFalse("park_" in text)
        assertTrue(ParkTimer.KEY_LEAD in text && ParkTimer.KEY_USE_WALK in text)
        // Il cruscotto si ricostruisce solo se cambia la scadenza.
        assertTrue(c.prefs().map.keys.filter { it.startsWith(Parking.KEY_PREFIX) }.all { it == ParkTimer.KEY_END || ParkTimer.isQuiet(it) })
    }
}
