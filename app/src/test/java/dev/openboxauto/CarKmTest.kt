package dev.openboxauto

import dev.openboxauto.obd.ObdPrefs
import dev.openboxauto.obd.ObdSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Chilometri delle auto ([CarKm]): letture dell'auto e a mano, stima dal diario, letture da scartare, backup. */
class CarKmTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var ctx: FakeContext
    private val wifi = ObdSource.parse("wifi:192.0.2.1:35000")
    private val sim = ObdSource(ObdSource.Kind.SIMULATOR)
    private val day = 86_400_000L
    private val t0 = 1_800_000_000_000L

    @Before fun prima() {
        ctx = FakeContext(tmp.newFolder("uno"))
        Garage.put(ctx, Garage.Car(id = "a", name = "Prova"))
    }

    private fun read(km: Double, at: Long, oil: Double? = null) = CarKm.onRead(ctx, wifi, km, oil, at)
    private val good get() = CarKm.reading(ctx, "a")

    @Test fun `la lettura dell'auto vale con la sua data`() {
        read(98_765.0, t0, 12_600.0)
        assertEquals(CarKm.Reading(98_765.0, t0, false), good)
        assertEquals(12_600.0, CarKm.oilNext(ctx, "a")!!.km, 0.0)
        read(98_900.0, t0 + day)
        assertEquals(98_900.0, good!!.km, 0.0)
        assertEquals(12_600.0, CarKm.oilNext(ctx, "a")!!.km, 0.0) // questa volta non l'ha detto: resta il suo
    }

    @Test fun `indietro o con un salto assurdo non sostituisce quella buona`() {
        read(50_000.0, t0)
        read(49_000.0, t0 + day)
        assertEquals(50_000.0, good!!.km, 0.0)
        assertEquals(49_000.0, CarKm.odd(ctx, "a")!!.km, 0.0)
        read(1_500_000.0, t0 + day)
        assertEquals(50_000.0, good!!.km, 0.0)
        // Una lettura che torna toglie quella da parte.
        read(50_100.0, t0 + day)
        assertEquals(50_100.0, good!!.km, 0.0)
        assertNull(CarKm.odd(ctx, "a"))
        // Fuori da ogni numero possibile: nemmeno da parte.
        for (v in listOf(0.0, -5.0, 9e9, Double.NaN)) read(v, t0 + 2 * day)
        assertEquals(50_100.0, good!!.km, 0.0)
        assertNull(CarKm.odd(ctx, "a"))
    }

    @Test fun `molti giorni dopo molti chilometri sono normali`() {
        assertFalse(CarKm.believable(CarKm.Reading(1000.0, t0, false), 5000.0, t0 + day))
        assertTrue(CarKm.believable(CarKm.Reading(1000.0, t0, false), 5000.0, t0 + 10 * day))
        // L'orologio del telefono tornato indietro non toglie i chilometri appena fatti.
        assertTrue(CarKm.believable(CarKm.Reading(1000.0, t0, false), 1050.0, t0 - 5 * day))
    }

    @Test fun `un chilometro di arrotondamento non fa scendere il totale`() {
        read(1000.4, t0)
        read(1000.0, t0 + day)
        assertEquals(CarKm.Reading(1000.4, t0 + day, false), good)
    }

    @Test fun `decide l'utente`() {
        read(50_000.0, t0)
        read(20_000.0, t0 + day)
        CarKm.acceptOdd(ctx, "a")
        assertEquals(CarKm.Reading(20_000.0, t0 + day, false), good)
        CarKm.setByHand(ctx, "a", 10_000.0, t0 + 2 * day) // a mano anche indietro
        assertEquals(CarKm.Reading(10_000.0, t0 + 2 * day, true), good)
        // Scritti arrotondati: l'auto li corregge di poco, non di tanto.
        read(9_950.0, t0 + 2 * day)
        assertEquals(CarKm.Reading(9_950.0, t0 + 2 * day, false), good)
        CarKm.setByHand(ctx, "a", 10_000.0, t0 + 2 * day)
        read(9_000.0, t0 + 2 * day)
        assertEquals(10_000.0, good!!.km, 0.0)
        assertEquals(9_000.0, CarKm.odd(ctx, "a")!!.km, 0.0)
    }

    @Test fun `il simulatore non tocca l'auto vera`() {
        CarKm.onRead(ctx, sim, 98_765.0, 12_600.0, t0)
        assertNull(good)
        assertNull(CarKm.oilNext(ctx, "a"))
        assertEquals(98_765.0, CarKm.reading(ctx, CarKm.SIM)!!.km, 0.0)
        ctx.prefs().map[ObdPrefs.KEY_SOURCE] = sim.key
        assertEquals(98_765.0, CarKm.current(ctx)!!.km, 0.0)
        ctx.prefs().map[ObdPrefs.KEY_SOURCE] = wifi.key
        assertNull(CarKm.current(ctx))
    }

    @Test fun `senza garage niente da scrivere`() {
        val empty = FakeContext(tmp.newFolder("vuoto"))
        CarKm.onRead(empty, wifi, 5000.0, null, t0)
        assertTrue(empty.prefs().map.keys.none { it.startsWith("car_") })
        assertNull(CarKm.current(empty))
    }

    @Test fun `togliere l'auto toglie anche i suoi chilometri`() {
        read(50_000.0, t0, 100.0)
        read(1.0, t0)
        Garage.remove(ctx, "a")
        assertTrue(ctx.prefs().map.keys.none { it.startsWith("car_") })
    }

    // ---- stima ----

    private fun trip(start: Long, hours: Int, km: Double) =
        TripRecord(start = start, end = start + hours * 3_600_000L, drivingMs = hours * 3_600_000L, meters = km * 1000, maxKmh = 90f, carId = "a")

    @Test fun `fra una lettura e l'altra si aggiunge il diario e si chiama stima`() {
        val base = CarKm.Reading(1000.0, t0, false)
        assertEquals(CarKm.Value(1000.0, t0, CarKm.Origin.CAR, base), CarKm.estimate(base, listOf(trip(t0 - day, 1, 50.0))))
        val v = CarKm.estimate(base, listOf(trip(t0 - day, 1, 50.0), trip(t0 + day, 1, 60.0), trip(t0 + 2 * day, 2, 40.0)))
        assertEquals(CarKm.Origin.ESTIMATE, v.origin)
        assertEquals(1100.0, v.km, 1e-6)
        assertEquals(t0 + 2 * day + 7_200_000L, v.at)
        // Letti a meta' viaggio: conta la seconda meta'.
        assertEquals(1050.0, CarKm.estimate(base, listOf(trip(t0 - 3_600_000L, 2, 100.0))).km, 1e-6)
        assertEquals(CarKm.Origin.MANUAL, CarKm.estimate(base.copy(byHand = true), emptyList()).origin)
    }

    // ---- unita' e righe salvate ----

    @Test fun miglia() {
        assertEquals(10_000L, CarKm.shown(CarKm.fromShown(10_000, true), true))
        assertEquals(16_093L, CarKm.shown(CarKm.fromShown(10_000, true), false))
        assertEquals(10_000.0, CarKm.fromShown(10_000, false), 0.0)
    }

    @Test fun `righe rovinate`() {
        val r = CarKm.Reading(16_093.44, t0, true)
        assertEquals(r, CarKm.decode(CarKm.encode(r)))
        for (s in listOf(null, "", "1", "1;x;2;car", "2;5.0;2;car", "1;NaN;2;car", "1;-3;2;car")) assertNull("$s", CarKm.decode(s))
    }

    // ---- backup ----

    private fun export(c: FakeContext) = ByteArrayOutputStream().also { Backup.export(c, it) }.toByteArray()
    private fun restore(b: ByteArray, to: FakeContext) = Backup.apply(to, Backup.plan(to, Backup.read(ByteArrayInputStream(b))))

    @Test fun `il backup li porta e resta la lettura piu' recente`() {
        trForTests = { id, _ -> "$id" }
        try {
            read(50_000.0, t0, 900.0)
            read(1.0, t0) // da parte: non esce
            CarKm.onRead(ctx, sim, 98_765.0, null, t0)
            val file = export(ctx)
            val new = FakeContext(tmp.newFolder("due"))
            restore(file, new)
            assertEquals(good, CarKm.reading(new, "a"))
            assertEquals(900.0, CarKm.oilNext(new, "a")!!.km, 0.0)
            assertNull(CarKm.odd(new, "a"))
            assertNull(CarKm.reading(new, CarKm.SIM))
            // Un file vecchio sullo stesso telefono non riporta indietro i chilometri, e uno che non ne parla non li toglie.
            read(51_000.0, t0 + day)
            restore(file, ctx)
            assertEquals(51_000.0, good!!.km, 0.0)
            restore("""{"format":"${Backup.FORMAT}","version":1,"prefs":{"openbox":{"x":{"type":"int","value":1}}}}""".toByteArray(), ctx)
            assertEquals(51_000.0, good!!.km, 0.0)
        } finally {
            trForTests = null
        }
    }
}
