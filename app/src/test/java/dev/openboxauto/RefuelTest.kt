package dev.openboxauto

import dev.openboxauto.obd.FuelUnit
import dev.openboxauto.obd.ObdPrefs
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import org.json.JSONArray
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

/** Conti, archivio, promemoria e CSV del registro dei rifornimenti. Numeri inventati. */
class RefuelTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var ctx: FakeContext
    private val zone: ZoneId = ZoneOffset.UTC
    private val day0 = LocalDate.of(2026, 1, 10)

    @Before fun prima() {
        trForTests = { id, args -> "testo $id ${args.joinToString()}" }
        ctx = FakeContext(tmp.newFolder())
    }

    @After fun dopo() { trForTests = null; RefuelReminder.onSessionStart() }

    private fun at(day: Int, hour: Int = 12) = day0.plusDays(day.toLong()).atTime(LocalTime.of(hour, 0)).atZone(zone).toInstant().toEpochMilli()

    private fun fill(day: Int, liters: Double, km: Double?, full: Boolean = true, total: Double? = null, missed: Boolean = false, fuel: String = "",
                     guess: Boolean = false, currency: String? = "EUR") =
        Refuel(id = "r$day", at = at(day), liters = liters, total = total, currency = currency.takeIf { total != null }, km = km, kmGuess = guess,
            full = full, missedBefore = missed, fuel = fuel)

    private fun sum(vararg r: Refuel) = RefuelSummary.of(r.toList(), zone)

    // ---- da pieno a pieno ----

    @Test fun daPienoAPieno() {
        val s = sum(fill(0, 40.0, 10_000.0), fill(10, 30.0, 10_500.0), fill(20, 28.0, 10_900.0))
        assertEquals(6.0, s.stretches[0].l100!!, 1e-9)
        // La media pesa la strada: 58 litri su 900 km, non (6 + 7) / 2.
        assertEquals(58.0 / 9, s.avgL100!!, 1e-9)
        assertEquals(7.0, s.last!!.l100!!, 1e-9)
    }

    @Test fun iParzialiSiSommanoAlPienoDopo() {
        val s = sum(fill(0, 40.0, 10_000.0), fill(5, 10.0, 10_200.0, full = false), fill(7, 5.0, null, full = false), fill(10, 15.0, 10_500.0))
        assertEquals(1, s.stretches.size)
        assertEquals(30.0, s.last!!.liters, 1e-9)
        assertEquals(6.0, s.last!!.l100!!, 1e-9)
        assertEquals("r10", s.byEnd.keys.single())
    }

    @Test fun primaDelPrimoPienoNonConta() {
        val s = sum(fill(0, 10.0, 9_900.0, full = false), fill(2, 40.0, 10_000.0), fill(10, 30.0, 10_500.0))
        assertEquals(30.0, s.stretches.single().liters, 1e-9)
    }

    @Test fun senzaDuePieniIlConsumoManca() {
        for (s in listOf(sum(), sum(fill(0, 40.0, 10_000.0)), sum(fill(0, 40.0, 10_000.0), fill(5, 10.0, 10_300.0, full = false)),
            sum(fill(0, 40.0, null), fill(5, 30.0, null)))) {
            assertNull(s.avgL100); assertNull(s.last); assertNull(s.perKm)
        }
    }

    @Test fun pienoSenzaChilometri() {
        // Non chiude il tratto: i suoi litri vanno al pieno dopo.
        val s = sum(fill(0, 40.0, 10_000.0), fill(5, 20.0, null), fill(10, 10.0, 10_500.0))
        assertEquals(6.0, s.stretches.single().l100!!, 1e-9)
    }

    @Test fun seNeMancaUnoIlTrattoNonSiCalcola() {
        val s = sum(fill(0, 40.0, 10_000.0), fill(10, 30.0, 11_000.0, missed = true), fill(20, 30.0, 11_500.0))
        assertEquals(Stretch.Problem.MISSED, s.stretches[0].problem)
        assertNull(s.stretches[0].l100)
        assertEquals(6.0, s.avgL100!!, 1e-9) // dal pieno dopo si riparte
        // Vale anche segnato su un parziale in mezzo.
        assertEquals(Stretch.Problem.MISSED,
            sum(fill(0, 40.0, 10_000.0), fill(5, 9.0, 10_300.0, full = false, missed = true), fill(10, 30.0, 10_600.0)).last!!.problem)
    }

    @Test fun chilometriIndietroSegnalatiENonCorretti() {
        val s = sum(fill(0, 40.0, 10_000.0), fill(10, 30.0, 9_500.0), fill(20, 30.0, 11_000.0), fill(30, 30.0, 11_500.0))
        // Anche il tratto che parte dal numero sbagliato: darebbe 2 l/100 km, credibile e falso.
        assertEquals(listOf(Stretch.Problem.BACKWARD, Stretch.Problem.BACKWARD, null), s.stretches.map { it.problem })
        assertNull(s.stretches[0].l100)
        assertEquals(6.0, s.avgL100!!, 1e-9)
        assertEquals(setOf("r10"), s.backward)
        assertEquals(9_500.0, s.refuels[1].km!!, 0.0)
        // Sbagliato quello prima, troppo alto: restano fuori i suoi due tratti e quello dopo e' buono.
        val high = sum(fill(0, 40.0, 10_000.0), fill(10, 30.0, 11_500.0), fill(20, 30.0, 11_000.0), fill(30, 30.0, 11_400.0))
        assertEquals(setOf("r10"), high.backward)
        assertEquals(listOf(Stretch.Problem.BACKWARD, Stretch.Problem.BACKWARD, null), high.stretches.map { it.problem })
        // Anche con lo sbaglio in un parziale fra due pieni giusti.
        assertEquals(Stretch.Problem.BACKWARD,
            sum(fill(0, 40.0, 10_000.0), fill(5, 9.0, 900.0, full = false), fill(10, 21.0, 10_500.0)).last!!.problem)
        assertEquals(Stretch.Problem.BACKWARD, sum(fill(0, 40.0, 10_000.0), fill(10, 30.0, 10_000.0)).last!!.problem) // strada zero
    }

    @Test fun consumoAssurdoFuoriDallaMedia() {
        val s = sum(fill(0, 40.0, 10_000.0), fill(10, 30.0, 10_050.0), fill(20, 30.0, 10_550.0), fill(30, 3.0, 11_550.0))
        assertEquals(listOf(Stretch.Problem.ABSURD, null, Stretch.Problem.ABSURD), s.stretches.map { it.problem })
        assertEquals(60.0, s.stretches[0].l100!!, 1e-9) // si fa vedere
        assertEquals(6.0, s.avgL100!!, 1e-9)
    }

    @Test fun carburantiDiversi() {
        val s = sum(fill(0, 40.0, 10_000.0, fuel = "petrol"), fill(10, 30.0, 10_500.0, fuel = "lpg"), fill(20, 45.0, 11_000.0, fuel = "lpg"))
        assertEquals(Stretch.Problem.MIXED, s.stretches[0].problem)
        assertEquals(9.0, s.avgL100!!, 1e-9)
        // Un carburante non detto non e' un altro carburante.
        assertNull(sum(fill(0, 40.0, 10_000.0, fuel = "petrol"), fill(10, 30.0, 10_500.0)).last!!.problem)
    }

    @Test fun nelloStessoGiornoLordineEDeiChilometri() {
        val a = fill(1, 5.0, 10_400.0, full = false).copy(id = "a", at = at(1, 18))
        val b = fill(1, 25.0, 10_500.0).copy(id = "b", at = at(1, 12))
        assertEquals(listOf("r0", "a", "b"), sum(b, a, fill(0, 40.0, 10_000.0)).refuels.map { it.id })
        assertEquals(6.0, sum(b, a, fill(0, 40.0, 10_000.0)).avgL100!!, 1e-9)
    }

    // ---- volume, prezzo, totale ----

    @Test fun ilTerzoValoreSiCalcola() {
        val p = PumpValues()
        assertNull(p.type(PumpValues.Field.VOLUME, 40.0))
        assertEquals(PumpValues.Field.TOTAL, p.type(PumpValues.Field.PRICE, 1.759))
        assertEquals(70.36, p[PumpValues.Field.TOTAL]!!, 1e-9)
        // Contano gli ultimi due scritti: prezzo e totale danno i litri.
        assertEquals(PumpValues.Field.VOLUME, p.type(PumpValues.Field.TOTAL, 50.0))
        assertEquals(28.43, p[PumpValues.Field.VOLUME]!!, 1e-9)
        // Svuotata una casella scritta, quella calcolata si svuota con lei.
        assertEquals(PumpValues.Field.VOLUME, p.type(PumpValues.Field.PRICE, null))
        assertNull(p[PumpValues.Field.VOLUME])
        assertEquals(50.0, p[PumpValues.Field.TOTAL]!!, 0.0)
        assertEquals(PumpValues.Field.PRICE, p.type(PumpValues.Field.VOLUME, 25.0))
        assertEquals(2.0, p[PumpValues.Field.PRICE]!!, 0.0)
    }

    @Test fun riaprendoUnRifornimento() {
        val p = PumpValues(40.0, 1.75, 70.0)
        assertEquals(PumpValues.Field.TOTAL, p.computed)
        assertEquals(PumpValues.Field.PRICE, p.type(PumpValues.Field.TOTAL, 72.0))
        assertEquals(1.8, p[PumpValues.Field.PRICE]!!, 1e-9)
        // Solo i litri: gli altri due restano vuoti finche' non se ne scrive uno.
        PumpValues(volume = 40.0).let { assertNull(it.computed); assertEquals(PumpValues.Field.TOTAL, it.type(PumpValues.Field.PRICE, 2.0)) }
    }

    @Test fun numeriScritti() {
        assertEquals(1.745, PumpValues.parse("1,745")!!, 0.0)
        assertEquals(1.745, PumpValues.parse(" 1.745 ")!!, 0.0)
        for (bad in listOf("", "1.234,5", "abc", "-3", "1e5", ",", "NaN")) assertNull(bad, PumpValues.parse(bad))
    }

    @Test fun unita() {
        assertEquals(1.0, PumpValues.litersPerVolume(FuelUnit.L100), 0.0)
        assertEquals(3.785411784, PumpValues.litersPerVolume(FuelUnit.MPG_US), 0.0)
        assertEquals(1.0, PumpValues.litersPerVolume(FuelUnit.MPG_UK), 0.0) // alla pompa si comprano litri
        val l100 = sum(fill(0, 40.0, 10_000.0), fill(10, 30.0, 10_500.0)).avgL100!!
        assertEquals(16.67, FuelUnit.KML.economy(l100), 0.01)
        assertEquals(39.2, FuelUnit.MPG_US.economy(l100), 0.05)
        assertEquals(47.1, FuelUnit.MPG_UK.economy(l100), 0.05)
    }

    // ---- spese ----

    @Test fun spesaPerMeseEAnno() {
        val s = sum(fill(-15, 40.0, 9_000.0, total = 60.0), fill(0, 30.0, 9_500.0, total = 45.0), fill(5, 10.0, 9_600.0, full = false, total = 20.0),
            fill(30, 20.0, 10_000.0), fill(31, 5.0, 10_100.0, full = false, total = 9.0, currency = "CHF"))
        assertEquals(mapOf("EUR" to 60.0), s.byYear[2025])
        assertEquals(mapOf("EUR" to 65.0, "CHF" to 9.0), s.byYear[2026]) // valute diverse non si sommano
        assertEquals(mapOf("EUR" to 65.0), s.byMonth[YearMonth.of(2026, 1)])
        assertEquals(mapOf(2026 to 1), s.unpriced)
    }

    @Test fun costoAlChilometro() {
        val s = sum(fill(0, 40.0, 10_000.0, total = 70.0), fill(10, 30.0, 10_500.0, total = 50.0), fill(20, 30.0, 11_000.0), fill(30, 30.0, 11_500.0, total = 60.0))
        // Il primo pieno e il tratto senza prezzo restano fuori: 110 euro su 1000 km.
        assertEquals(0.11, s.perKm!!.first, 1e-9)
        assertEquals("EUR", s.perKm!!.second)
        assertNull(sum(fill(0, 40.0, 10_000.0, total = 70.0), fill(10, 30.0, 10_500.0)).perKm)
    }

    // ---- confronto e correzione ----

    private fun trip(day: Int, km: Double, l100: Double) = TripRecord(start = at(day, 8), end = at(day, 10), drivingMs = 7_000_000, meters = km * 1000,
        maxKmh = 100f, carId = "a", liters = km * l100 / 100, fuelMeters = km * 1000)

    private val four = arrayOf(fill(0, 40.0, 10_000.0), fill(10, 30.0, 10_500.0), fill(20, 30.0, 11_000.0), fill(30, 30.0, 11_500.0))

    @Test fun correzioneDopoTrePieni() {
        val trips = listOf(5, 15, 25).map { trip(it, 490.0, 7.5) }
        val two = RefuelCheck.of(sum(*four.copyOf(3).requireNoNulls()).stretches, trips)
        assertEquals(2, two.used)
        assertEquals(0.25, two.error!!, 1e-9)
        assertNull(two.factor) // due non bastano
        val c = RefuelCheck.of(sum(*four).stretches, trips)
        assertEquals(3, c.used)
        assertEquals(7.5, c.estimate, 1e-9)
        assertEquals(6.0, c.real, 1e-9)
        assertEquals(0.8, c.factor!!, 1e-9)
    }

    @Test fun trattiSenzaDatiDellAuto() {
        // Strada coperta a meta', viaggi senza stima, chilometri stimati: non si confrontano.
        val c = RefuelCheck.of(sum(*four).stretches, listOf(trip(5, 250.0, 7.5), trip(15, 480.0, 7.5).copy(liters = null), trip(25, 480.0, 7.5)))
        assertEquals(1 to 2, c.used to c.skipped)
        val guessed = sum(four[0], four[1].copy(kmGuess = true), four[2], four[3])
        assertEquals(1, RefuelCheck.of(guessed.stretches, listOf(5, 15, 25).map { trip(it, 490.0, 7.5) }).used)
        RefuelCheck.of(emptyList(), emptyList()).let { assertNull(it.error); assertNull(it.factor) }
        // Uno scarto non credibile si dice ma non si corregge.
        RefuelCheck.of(sum(*four).stretches, listOf(5, 15, 25).map { trip(it, 490.0, 60.0) }).let { assertNotNull(it.error); assertNull(it.factor) }
    }

    @Test fun viaggioACavalloDelPieno() {
        // Il rifornimento e' a meta' del viaggio: a ogni tratto va la sua meta'.
        val across = trip(10, 200.0, 7.5).copy(start = at(10, 11), end = at(10, 13))
        val c = RefuelCheck.of(sum(*four.copyOf(3).requireNoNulls()).stretches, listOf(across, trip(5, 300.0, 7.5), trip(15, 300.0, 7.5)))
        assertEquals(2, c.used)
        assertEquals(7.5, c.estimate, 1e-9)
    }

    // ---- archivio ----

    @Test fun archivioPerAuto() {
        Refuels.put(ctx, "a", fill(0, 40.0, 10_000.0, total = 70.0), now = 5)
        Refuels.put(ctx, "a", fill(10, 30.0, 10_500.0, guess = true, missed = true, fuel = "diesel"), now = 6)
        Refuels.put(ctx, "b", fill(0, 20.0, null, full = false), now = 7)
        assertEquals(listOf(fill(0, 40.0, 10_000.0, total = 70.0).copy(edited = 5),
            fill(10, 30.0, 10_500.0, guess = true, missed = true, fuel = "diesel").copy(edited = 6)), Refuels.load(ctx, "a"))
        Refuels.put(ctx, "a", fill(0, 41.0, 10_000.0), now = 8) // stesso id: corretto, non aggiunto
        assertEquals(setOf(41.0, 30.0), Refuels.load(ctx, "a").map { it.liters }.toSet())
        Refuels.delete(ctx, "a", "r0")
        assertEquals(listOf("r10"), Refuels.load(ctx, "a").map { it.id })
        Refuels.clear(ctx, "a")
        assertEquals(setOf("b"), Refuels.all(ctx).keys)
    }

    @Test fun autoToltaDalGarage() {
        Garage.put(ctx, Garage.Car(id = "a")); Garage.put(ctx, Garage.Car(id = "b"))
        Refuels.put(ctx, "a", fill(0, 40.0, 1.0)); Refuels.put(ctx, "b", fill(0, 40.0, 1.0))
        ctx.prefs().map += mapOf(Refuels.FIX_PREFIX + "a" to true, RefuelReminder.LEVEL_PREFIX + "a" to "50;1")
        Garage.remove(ctx, "a")
        assertEquals(setOf("b"), Refuels.all(ctx).keys)
        assertFalse(ctx.prefs().map.keys.any { it.endsWith("_a") })
    }

    @Test fun archivioRotto() {
        val f = File(ctx.filesDir, "refuels/a.json").also { it.parentFile!!.mkdirs() }
        f.writeText("""[{"id":"x","at":5""")
        assertTrue(Refuels.load(ctx, "a").isEmpty())
        assertTrue(File(f.path + ".bad").exists()) // non si perde
        val rows = JSONArray("""[{"at":0,"liters":5},{"at":5},{"at":5,"liters":-1},7,{"at":5,"liters":10,"km":-3,"price":"x"}]""")
        Refuel.listFromJson(rows).single().let { assertEquals(10.0, it.liters, 0.0); assertNull(it.km); assertNull(it.pricePerLiter); assertTrue(it.full) }
    }

    @Test fun copieUnite() {
        val here = listOf(fill(0, 40.0, 1.0).copy(edited = 10), fill(1, 20.0, 2.0).copy(edited = 3))
        val saved = listOf(fill(0, 41.0, 1.0).copy(edited = 9), fill(1, 21.0, 2.0).copy(edited = 4), fill(2, 5.0, 3.0))
        assertEquals(mapOf("r0" to 40.0, "r1" to 21.0, "r2" to 5.0), Refuels.merge(here, saved).associate { it.id to it.liters })
    }

    // ---- promemoria ----

    private fun drive(vararg pct: Double, end: Boolean = true) {
        RefuelReminder.onSessionStart()
        pct.forEachIndexed { i, p -> RefuelReminder.onLevel(ctx, p, 100_000L * (i + 1)) }
        if (end) RefuelReminder.onSessionStop(ctx)
    }

    private fun level(pct: Double) = DoubleArray(16) { pct }

    private fun realCar() {
        Garage.put(ctx, Garage.Car(id = "a"))
        ctx.prefs().map[ObdPrefs.KEY_SOURCE] = "wifi:127.0.0.1:35000"
    }

    @Test fun livelloSalitoFraDueViaggi() {
        realCar()
        drive(*level(20.0))
        assertNull(RefuelReminder.pending(ctx, "a")) // del viaggio prima non si sa niente
        drive(*level(22.0))
        assertNull(RefuelReminder.pending(ctx, "a"))
        drive(*level(90.0), end = false)
        RefuelReminder.pending(ctx, "a")!!.let { assertEquals(22 to 90, it.before to it.after); assertFalse(it.asked) }
        RefuelReminder.onSessionStart()
        drive(*level(85.0), end = false) // e' il livello di adesso, non un altro rifornimento
        assertEquals(90, RefuelReminder.pending(ctx, "a")!!.after)
    }

    @Test fun giaScrittoNonSiChiede() {
        realCar()
        drive(*level(20.0))
        Refuels.put(ctx, "a", fill(0, 40.0, null).copy(at = System.currentTimeMillis()))
        drive(*level(90.0), end = false)
        assertNull(RefuelReminder.pending(ctx, "a"))
    }

    @Test fun colSimulatoreNonSiGuarda() {
        Garage.put(ctx, Garage.Car(id = "a"))
        ctx.prefs().map[ObdPrefs.KEY_SOURCE] = "sim"
        drive(*level(20.0)); drive(*level(90.0))
        assertFalse(ctx.prefs().map.keys.any { it.startsWith(RefuelReminder.LEVEL_PREFIX) || it == RefuelReminder.KEY_PENDING })
        assertFalse(RefuelReminder.enabled(ctx)) // spento di base
    }

    @Test fun autoElettricaNienteRifornimenti() {
        realCar()
        Garage.put(ctx, Garage.Car(id = "a", fuel = Refuels.ELECTRIC))
        drive(*level(20.0)); drive(*level(90.0))
        assertNull(RefuelReminder.pending(ctx, "a"))
    }

    @Test fun letturaSbagliataNonBasta() {
        val w = FuelLevelWatch(20.0)
        assertFalse(listOf(20.0, 95.0, 21.0, 0.0, 95.0, 20.0, 22.0, 20.0).any(w::add))
        val up = FuelLevelWatch(20.0)
        assertEquals(1, List(20) { up.add(60.0) }.count { it }) // una volta sola
        val slow = FuelLevelWatch(20.0)
        assertFalse(List(15) { slow.add(20.0) }.any { it })
        assertTrue(slow.settled)
        assertFalse(List(15) { slow.add(80.0) }.any { it }) // piu' avanti nel viaggio non e' un rifornimento di prima
    }

    @Test fun domandaInSospesoSalvata() {
        for (p in listOf(RefuelReminder.Pending("a", 5, 1234.5, true, 20, 90, true), RefuelReminder.Pending("a", 5, null, false, 20, 90)))
            assertEquals(p, RefuelReminder.Pending.decode(p.encode()))
        for (bad in listOf(null, "", "2;a;5;;false;1;2;false", "1;a;x")) assertNull(RefuelReminder.Pending.decode(bad))
    }

    // ---- CSV ----

    private val labels = RefuelCsv.Labels(List(13) { "c$it" }, "sì", "no", { it }, { it.name }, "stimati", "indietro")

    private fun csv(locale: Locale, unit: FuelUnit, miles: Boolean, vararg r: Refuel) =
        RefuelCsv.build(sum(*r), "Prova", labels, locale, zone, unit, miles).also { assertTrue(it.startsWith("\uFEFF")); assertTrue(it.endsWith("\r\n")) }
            .drop(1).trimEnd().split("\r\n").drop(1)

    @Test fun csvItaliano() {
        val rows = csv(Locale.ITALY, FuelUnit.L100, false, fill(0, 40.0, 10_000.0, total = 70.0, fuel = "diesel").copy(pricePerLiter = 1.75),
            fill(10, 30.5, 10_500.0, guess = true), fill(20, 9.0, 10_400.0, full = false, missed = true))
        assertEquals("10/01/2026;Prova;10000;diesel;40,00;1,750;70,00;EUR;sì;no;;;", rows[0])
        assertEquals("20/01/2026;Prova;10500;;30,50;;;;sì;no;500;6,1;stimati", rows[1])
        assertEquals("30/01/2026;Prova;10400;;9,00;;;;no;sì;;;indietro", rows[2])
    }

    @Test fun csvAmericano() {
        val rows = csv(Locale.US, FuelUnit.MPG_US, true, fill(0, 40.0, 16_093.44, total = 60.0, currency = "USD"), fill(10, 37.85411784, 16_898.112, total = 35.0, currency = "USD"),
            fill(20, 30.0, 16_900.0))
        rows[1].split(",").let { assertEquals("1/20/2026", it[0]); assertEquals("10500", it[2]); assertEquals("10.00", it[4]); assertEquals("500", it[10]); assertEquals("50.0", it[11]) }
        assertTrue(rows[2].endsWith("ABSURD"))
    }
}
