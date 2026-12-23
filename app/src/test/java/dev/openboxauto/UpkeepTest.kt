package dev.openboxauto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Manutenzione a chilometri e a tempo ([Upkeep]): conti, preavviso, miglia, garage di prima, backup. */
class UpkeepTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var ctx: FakeContext
    private val today = LocalDate.of(2026, 12, 23)
    private val warn = 1000.0

    @Before fun prima() { ctx = FakeContext(tmp.newFolder("uno")) }

    private fun item(km: Double = 0.0, months: Int = 0, lastKm: Double? = null, last: LocalDate? = null, id: String = "u", kind: Upkeep.Kind = Upkeep.Kind.OIL) =
        Upkeep(id, kind, "", km, months, lastKm, last)

    // ---- conti ----

    @Test fun `a chilometri`() {
        val u = item(km = 15_000.0, lastKm = 40_000.0)
        fun at(km: Double) = u.due(km, warn, today)
        assertEquals(5_000.0, at(50_000.0).kmLeft!!, 0.0)
        assertEquals(Upkeep.State.FAR, at(53_999.0).state)
        assertEquals(Upkeep.State.SOON, at(54_000.0).state)
        assertEquals(Upkeep.State.SOON, at(55_000.0).state) // e' il momento, non ancora passata
        assertEquals(Upkeep.State.OVER, at(55_001.0).state)
        assertNull(at(50_000.0).date)
    }

    @Test fun `a tempo, con la fine del mese`() {
        val u = item(months = 12, last = LocalDate.of(2026, 1, 10))
        assertEquals(18L, u.due(null, warn, today).daysLeft)
        assertEquals(Upkeep.State.SOON, u.due(null, warn, today).state)
        assertEquals(Upkeep.State.FAR, u.due(null, warn, LocalDate.of(2026, 12, 1)).state)
        assertEquals(Upkeep.State.SOON, u.due(null, warn, LocalDate.of(2027, 1, 10)).state)
        assertEquals(Upkeep.State.OVER, u.due(null, warn, LocalDate.of(2027, 1, 11)).state)
        assertEquals(LocalDate.of(2027, 2, 28), item(months = 6, last = LocalDate.of(2026, 8, 31)).dueDate)
    }

    @Test fun `vale quello che arriva prima`() {
        val u = item(km = 15_000.0, months = 12, lastKm = 40_000.0, last = LocalDate.of(2026, 1, 10))
        assertEquals(Upkeep.State.SOON, u.due(45_000.0, warn, today).state) // i giorni
        assertEquals(Upkeep.State.OVER, u.due(56_000.0, warn, today).state) // i chilometri
        assertEquals(Upkeep.State.FAR, u.due(45_000.0, warn, LocalDate.of(2026, 6, 1)).state)
    }

    @Test fun `se manca qualcosa non si inventa`() {
        assertEquals(Upkeep.Due(null, null, null, Upkeep.State.UNKNOWN), item(km = 15_000.0, months = 12).due(50_000.0, warn, today))
        assertEquals(Upkeep.State.UNKNOWN, item(km = 15_000.0, lastKm = 1.0).due(null, warn, today).state)
        // Senza i chilometri dell'auto resta il conto a tempo.
        assertEquals(Upkeep.State.SOON, item(km = 15_000.0, months = 12, lastKm = 1.0, last = LocalDate.of(2026, 1, 10)).due(null, warn, today).state)
    }

    @Test fun miglia() {
        val u = item(km = CarKm.fromShown(10_000, true), lastKm = CarKm.fromShown(20_000, true))
        val left = u.due(CarKm.fromShown(29_500, true), CarKm.fromShown(600, true), today)
        assertEquals(500L, CarKm.shown(left.kmLeft!!, true))
        assertEquals(Upkeep.State.SOON, left.state)
        assertEquals(Upkeep.State.FAR, u.due(CarKm.fromShown(29_300, true), CarKm.fromShown(600, true), today).state)
        assertEquals(1000.0, Upkeep.warnKm(ctx), 0.0)
        ctx.prefs().map[DrivingPrefs.KEY_SIM_MILES] = true
        assertEquals(600L, CarKm.shown(Upkeep.warnKm(ctx), true))
        Upkeep.setWarnKm(ctx, CarKm.fromShown(1234, true))
        assertEquals(1234L, CarKm.shown(Upkeep.warnKm(ctx), true))
    }

    // ---- avvisi ----

    @Test fun `le soglie ripartono dopo ogni intervento`() {
        val car = Garage.Car(id = "a")
        fun keys(u: Upkeep, km: Double?) = GarageReminder.upkeepKeys(Upkeep.Item(car, u, u.due(km, warn, today), null), warn)
        val u = item(km = 15_000.0, months = 12, lastKm = 40_000.0, last = LocalDate.of(2026, 1, 10))
        assertEquals(listOf("a|u:u|55000 km|vicina", "a|u:u|2027-01-10|30"), keys(u, 54_500.0))
        assertEquals(listOf("a|u:u|55000 km|passata", "a|u:u|2027-01-10|30"), keys(u, 55_500.0))
        assertEquals(listOf("a|u:u|2027-01-10|30"), keys(u, 50_000.0))
        assertEquals(emptyList<String>(), keys(u.copy(lastKm = 55_500.0, lastDate = today), 55_500.0))
    }

    @Test fun `con l'auto collegata niente avvisi, arrivano dopo`() {
        val now = mapOf("a|tax" to listOf("a|tax|7"), "a|u:1" to listOf("a|u:1|km|vicina", "a|u:1|30"))
        val seen = setOf("a|tax|7", "a|u:1|30", "a|vecchia|7")
        assertEquals(emptySet<String>() to setOf("a|tax|7", "a|u:1|30"), GarageReminder.choose(now, seen, connected = true))
        val (show, keep) = GarageReminder.choose(now, setOf("a|tax|7", "a|u:1|30"), connected = false)
        assertEquals(setOf("a|u:1"), show)
        assertEquals(now.values.flatten().toSet(), keep)
        assertTrue(GarageReminder.choose(now, keep, connected = false).first.isEmpty())
    }

    @Test fun `le voci vicine di tutte le auto, prima le passate`() {
        Garage.put(ctx, Garage.Car(id = "a", upkeep = listOf(item(km = 10_000.0, lastKm = 40_000.0, id = "vicina"), item(km = 90_000.0, lastKm = 1.0, id = "lontana"))))
        Garage.put(ctx, Garage.Car(id = "b", upkeep = listOf(item(km = 10_000.0, lastKm = 10_000.0, id = "passata"), item(km = 5.0, id = "senza"))))
        assertTrue(Upkeep.upcoming(ctx).isEmpty()) // chilometri non noti
        CarKm.setByHand(ctx, "a", 49_500.0)
        CarKm.setByHand(ctx, "b", 21_000.0)
        assertEquals(listOf("passata", "vicina"), Upkeep.upcoming(ctx).map { it.upkeep.id })
    }

    @Test fun `i chilometri che tornano indietro non riportano indietro il conto`() {
        val wifi = dev.openboxauto.obd.ObdSource.parse("wifi:192.0.2.1:35000")
        Garage.put(ctx, Garage.Car(id = "a", upkeep = listOf(item(km = 10_000.0, lastKm = 40_000.0))))
        val t = 1_800_000_000_000L
        CarKm.onRead(ctx, wifi, 50_500.0, null, t)
        CarKm.onRead(ctx, wifi, 41_000.0, null, t + 1000)
        assertEquals(-500.0, Upkeep.of(ctx, Garage.get(ctx, "a")!!).single().due.kmLeft!!, 0.0)
    }

    @Test fun `i chilometri di un intervento di oggi valgono come lettura`() {
        Garage.put(ctx, Garage.Car(id = "a"))
        Upkeep.learnKm(ctx, "a", 40_000.0, LocalDate.now().minusDays(1))
        assertNull(CarKm.reading(ctx, "a")) // un intervento passato non dice dove si e' ora
        Upkeep.learnKm(ctx, "a", 40_000.0, LocalDate.now())
        assertEquals(40_000.0, CarKm.reading(ctx, "a")!!.km, 0.0)
        Upkeep.learnKm(ctx, "a", 400_000.0, LocalDate.now()) // uno zero di troppo
        assertEquals(40_000.0, CarKm.reading(ctx, "a")!!.km, 0.0)
    }

    // ---- garage di prima e backup ----

    /** Un garage scritto dalla 0.25.0: niente si perde, ne' leggendolo ne' riscrivendolo. */
    @Test fun `il garage di prima resta com'era`() {
        ctx.prefs().map[Garage.KEY_CARS] = """[{"id":"a","name":"Prova","plate":"XX000XX","make":"Opel","model":"","year":2017,"vin":"","obd":"","obdName":"",
            "deadlines":{"tax":"2027-01-31","insurance":"2027-05-02","inspection":"2027-06-30","service":"2027-03-01"},"fuel":"diesel","tank":45,"cc":1560}]"""
        val before = Garage.cars(ctx).single()
        assertEquals(4, before.deadlines.size)
        assertTrue(before.upkeep.isEmpty())
        val u = item(km = 15_000.0, months = 12, lastKm = 40_000.5, last = today)
        val free = Upkeep("f", Upkeep.Kind.CUSTOM, "Liquido freni", 0.0, 24, null, null)
        Garage.put(ctx, before.copy(upkeep = listOf(u, free)))
        assertEquals(before.copy(upkeep = listOf(u, free)), Garage.cars(ctx).single())
        assertEquals(LocalDate.of(2027, 3, 1), Garage.cars(ctx).single().deadlines[Garage.Deadline.SERVICE])
    }

    @Test fun `voci rovinate`() {
        ctx.prefs().map[Garage.KEY_CARS] = """[{"id":"a","upkeep":[5,{"kind":"boh","km":-3,"months":-1,"lastKm":"x","lastDate":"ieri"}]},{"id":"b","upkeep":"no"}]"""
        val (a, b) = Garage.cars(ctx)
        a.upkeep.single().let { assertEquals(Upkeep(it.id, Upkeep.Kind.CUSTOM), it) }
        assertTrue(b.upkeep.isEmpty())
    }

    @Test fun `il backup le porta`() {
        trForTests = { id, _ -> "$id" }
        try {
            val car = Garage.Car(id = "a", name = "Prova", deadlines = mapOf(Garage.Deadline.TAX to today),
                upkeep = listOf(item(km = 16_093.44, months = 24, lastKm = 40_000.0, last = today), Upkeep("f", Upkeep.Kind.CUSTOM, "Liquido \"freni\"", 5.0)))
            Garage.put(ctx, car)
            Upkeep.setWarnKm(ctx, 1500.0)
            ctx.prefs().map[GarageReminder.KEY_NOTIFIED] = setOf("a|u:u|1 km|vicina")
            val new = FakeContext(tmp.newFolder("due"))
            val file = ByteArrayOutputStream().also { Backup.export(ctx, it) }.toByteArray()
            Backup.apply(new, Backup.plan(new, Backup.read(ByteArrayInputStream(file))))
            assertEquals(car, Garage.cars(new).single())
            assertEquals(1500.0, Upkeep.warnKm(new), 0.0)
            assertNull(new.prefs().map[GarageReminder.KEY_NOTIFIED])
        } finally {
            trForTests = null
        }
    }
}
