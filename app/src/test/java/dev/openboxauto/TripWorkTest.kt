package dev.openboxauto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

/** Viaggi di lavoro: colonne del diario, regola, tariffe, totali e arrotondamenti ([TripRule], [TripRates], [TripSummary]). */
class TripWorkTest {

    private val zone = ZoneId.of("Europe/Rome")
    // Il 21/12/2026 e' un lunedi'.
    private fun at(day: Int, h: Int, m: Int) = LocalDateTime.of(2026, 12, day, h, m).atZone(zone).toInstant().toEpochMilli()
    private fun trip(km: Double, tag: TripTag = TripTag.WORK, car: String? = "a", start: Long = at(21, 9, 0), minutes: Int = 10) =
        TripRecord(start = start, end = start + minutes * 60_000L, drivingMs = minutes * 60_000L, meters = km * 1000, maxKmh = 90f, carId = car, carName = car?.let { "Auto $it" }, tag = tag)
    private fun rate(v: String, currency: String = "EUR", miles: Boolean = false) = TripRate(BigDecimal(v), currency, miles)

    // ---- diario di prima ----

    @Test fun `al diario di prima si aggiunge solo quello che manca`() {
        val old = setOf("id", "start", "finish", "driving", "meters", "max_kmh", "car_id", "car_name", "liters", "fuel_meters", "price", "currency", "tag", "place_from", "place_to")
        assertEquals(listOf("ALTER TABLE trips ADD COLUMN note TEXT"), TripStore.missingColumns(old))
        assertTrue(TripStore.missingColumns(old + "note").isEmpty())
    }

    // ---- regola ----

    private val rule = TripRule(true, null, setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY), 8 * 60, 18 * 60)
    private fun asks(r: TripRule, start: Long, tag: TripTag = TripTag.NONE, car: String? = "a") = r.proposes(trip(5.0, tag, car, start), zone)

    @Test fun `la regola parte spenta e non propone niente`() {
        assertFalse(TripRule().on)
        assertFalse(asks(rule.copy(on = false), at(21, 9, 0)))
        assertFalse(asks(rule.copy(days = emptySet()), at(21, 9, 0)))
        assertEquals(TripRule(), TripRule.decode(null))
        assertEquals(TripRule(), TripRule.decode("{rotta"))
        assertEquals(TripRule(), TripRule.decode("""{"on":true,"days":[1,9],"from":480,"to":1080}"""))
        assertEquals(TripRule(), TripRule.decode("""{"on":true,"days":[1],"from":480,"to":9999}"""))
    }

    @Test fun `giorni, orario di partenza e auto`() {
        assertTrue(asks(rule, at(21, 8, 0)))
        assertFalse(asks(rule, at(21, 7, 59)))
        assertTrue(asks(rule, at(22, 17, 59)))
        assertFalse(asks(rule, at(22, 18, 0)))
        assertFalse(asks(rule, at(23, 9, 0))) // mercoledi'
        val mine = rule.copy(carId = "a")
        assertTrue(asks(mine, at(21, 9, 0)))
        assertFalse(asks(mine, at(21, 9, 0), car = "b"))
        assertFalse(asks(mine, at(21, 9, 0), car = null))
        assertTrue(asks(rule.copy(from = 0, to = 0), at(21, 23, 59)))
    }

    @Test fun `turno di notte, dopo mezzanotte vale il giorno in cui e' cominciato`() {
        val night = rule.copy(days = setOf(DayOfWeek.MONDAY), from = 22 * 60, to = 6 * 60)
        assertTrue(asks(night, at(21, 22, 0)))
        assertTrue(asks(night, at(22, 5, 59)))
        assertFalse(asks(night, at(22, 6, 0)))
        assertFalse(asks(night, at(21, 5, 0))) // notte cominciata domenica
        assertFalse(asks(night, at(22, 23, 0)))
    }

    @Test fun `non tocca quello che l'utente ha gia' segnato`() {
        assertFalse(asks(rule, at(21, 9, 0), TripTag.PERSONAL))
        assertFalse(asks(rule, at(21, 9, 0), TripTag.WORK))
        // Una proposta non e' un'etichetta: nei totali il viaggio resta non segnato.
        assertEquals(1, TripSummary.of(listOf(trip(5.0, TripTag.NONE)), mapOf("a" to rate("1")), false).of(TripTag.NONE).count)
    }

    @Test fun `la regola si rilegge uguale`() {
        for (r in listOf(rule, rule.copy(carId = "x y"), rule.copy(on = false, from = 0, to = 1439))) assertEquals(r, TripRule.decode(r.encode()))
    }

    // ---- tariffe ----

    @Test fun `tariffa scritta con la virgola o col punto`() {
        assertEquals(BigDecimal("0.45"), TripRates.parse(" 0,45 "))
        assertEquals(BigDecimal("0.4375"), TripRates.parse("0.4375"))
        assertEquals(BigDecimal("30"), TripRates.parse("30"))
        for (bad in listOf("", "0", "0,00", "-1", "abc", "1.234,56", "0,123456", ",5", "1e3", "99999999")) assertNull(bad, TripRates.parse(bad))
    }

    @Test fun `le tariffe si rileggono uguali e quelle rotte si saltano`() {
        val m = mapOf("a" to rate("0.4375"), "" to rate("0.67", "USD", true))
        assertEquals(m, TripRates.decode(TripRates.encode(m)))
        assertTrue(TripRates.decode("rotto").isEmpty())
        assertEquals(setOf("b"), TripRates.decode("""{"a":{"rate":"zero"},"b":{"rate":"0.3","currency":"EUR","miles":false},"c":3}""").keys)
    }

    // ---- totali ----

    @Test fun `totali per etichetta e per auto, i non segnati a parte`() {
        val s = TripSummary.of(listOf(trip(10.0), trip(5.5, car = "b", minutes = 20), trip(7.0, TripTag.PERSONAL), trip(3.0, TripTag.NONE), trip(2.0, TripTag.NONE, "b")),
            mapOf("a" to rate("0.50"), "b" to rate("0.30")), false)
        assertEquals(TripSum(2, 155, 30 * 60_000L), s.work)
        assertEquals(TripSum(1, 70, 10 * 60_000L), s.of(TripTag.PERSONAL))
        assertEquals(2, s.of(TripTag.NONE).count)
        assertEquals(listOf("a", "b"), s.cars.map { it.id })
        assertEquals(BigDecimal("5.00"), s.cars[0].amount)
        assertEquals(BigDecimal("1.65"), s.cars[1].amount)
        assertEquals(mapOf("EUR" to BigDecimal("6.65")), s.amounts)
        assertEquals(0, s.workWithoutRate.count)
    }

    @Test fun `senza tariffa non c'e' un rimborso, non e' zero`() {
        val s = TripSummary.of(listOf(trip(10.0), trip(4.0, car = null), trip(9.0, TripTag.PERSONAL, "c")), mapOf("a" to rate("0.5")), false)
        assertEquals(TripSum(1, 40, 600_000), s.workWithoutRate)
        assertNull(s.cars.first { it.id == null }.amount)
        assertTrue(TripSummary.of(listOf(trip(10.0)), emptyMap(), false).amounts.isEmpty())
        assertTrue(TripSummary.of(emptyList(), mapOf("a" to rate("0.5")), false).let { it.amounts.isEmpty() && it.cars.isEmpty() })
        assertNull(TripSummary.of(listOf(trip(9.0, TripTag.PERSONAL)), mapOf("a" to rate("0.5")), false).cars.single().amount)
    }

    @Test fun `una tariffa al miglio non si applica ai chilometri`() {
        val c = TripSummary.of(listOf(trip(10.0)), mapOf("a" to rate("0.67", "GBP", true)), false).cars.single()
        assertNull(c.rate); assertNull(c.amount); assertTrue(c.otherUnit)
        val mi = TripSummary.of(listOf(trip(16.09344)), mapOf("a" to rate("0.67", "GBP", true)), true)
        assertEquals(100L, mi.work.tenths)
        assertEquals(mapOf("GBP" to BigDecimal("6.70")), mi.amounts)
    }

    @Test fun `valute diverse non si sommano e lo yen non ha centesimi`() {
        val s = TripSummary.of(listOf(trip(10.0), trip(10.3, car = "b")), mapOf("a" to rate("0.5"), "b" to rate("25", "JPY")), false)
        assertEquals(mapOf("EUR" to BigDecimal("5.00"), "JPY" to BigDecimal("258")), s.amounts) // 257,5
    }

    // ---- arrotondamenti ----

    @Test fun `mezzo decimo e mezzo centesimo vanno in su`() {
        assertEquals(listOf(10L, 11L, 0L, 1L), listOf(1049.9, 1050.0, 49.0, 50.0).map { TripSummary.tenths(it, false) })
        assertEquals(BigDecimal("0.13"), TripSummary.money(BigDecimal("0.125"), "EUR"))
        assertEquals(BigDecimal("0.12"), TripSummary.money(BigDecimal("0.12499"), "EUR"))
    }

    @Test fun `il totale e' la somma delle righe che si leggono`() {
        // Tre viaggi da 1,04 km si leggono 1,0: il totale e' 3,0, non 3,1.
        val s = TripSummary.of(List(3) { trip(1.04) }, mapOf("a" to rate("0.4375")), false)
        assertEquals(BigDecimal("3.0"), s.work.distance)
        assertEquals(BigDecimal("1.31"), s.amounts["EUR"]) // 1,3125
    }

    @Test fun `CSV e totali danno gli stessi chilometri e lo stesso rimborso`() {
        val r = java.util.Random(7)
        val trips = List(400) { trip(0.5 + r.nextDouble() * 180, start = at(1, 0, 0) + it * 5_400_000L) } + listOf(trip(0.55), trip(1.15), trip(2.25), trip(10.05))
        val rates = mapOf("a" to rate("0.4375"))
        val labels = TripCsv.Labels((1..18).map { "$it" }, { "x" }, "n", "s", { it }, "p", List(4) { "e" })
        for (miles in listOf(false, true)) {
            val rs = if (miles) mapOf("a" to rate("0.4375", miles = true)) else rates
            val rows = TripCsv.build(trips, labels, Locale.US, zone, miles, false, rs).trim().split("\r\n").drop(1).map { it.split(",") }
            val s = TripSummary.of(trips, rs, miles)
            assertEquals(s.work.distance, rows.sumOf { it[5].toBigDecimal() })
            assertEquals(s.amounts["EUR"], TripSummary.money(rows.sumOf { it[18].toBigDecimal() }, "EUR"))
        }
    }

    // ---- periodi e notifica ----

    @Test fun `mese, anno e giorni scelti`() {
        val feb = TripPeriod.month(YearMonth.of(2028, 2))
        assertEquals(LocalDate.of(2028, 2, 29), feb.to)
        assertEquals(LocalDate.of(2028, 1, 1), feb.move(-1).from)
        assertEquals(TripPeriod.year(2027), TripPeriod.year(2026).move(1))
        assertEquals("2028-02", feb.slug)
        val d = TripPeriod.days(LocalDate.of(2026, 12, 23), LocalDate.of(2026, 12, 1))
        assertTrue(d.from < d.to)
        assertEquals(d, d.move(1))
    }

    @Test fun `la notifica parla del viaggio appena finito`() {
        val t = trip(5.0)
        assertTrue(TripTagActions.matches(t, t.end + 60_000))
        assertFalse(TripTagActions.matches(t, t.end + 3_600_000))
        assertFalse(TripTagActions.matches(trip(0.1), t.end))
    }
}
