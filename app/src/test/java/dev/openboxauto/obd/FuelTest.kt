package dev.openboxauto.obd

import android.os.SystemClock
import dev.openboxauto.FakeContext
import dev.openboxauto.Garage
import dev.openboxauto.Trip
import java.io.BufferedReader
import java.io.IOException
import java.io.StringReader
import java.time.LocalDate
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FuelTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var ctx: FakeContext
    private val locale = Locale.getDefault()

    @Before fun prima() {
        ctx = FakeContext(tmp.root)
        Locale.setDefault(Locale.ITALY)
        SystemClock.fixed = 1_000_000
    }

    @After fun dopo() {
        FuelTrip.onSessionStop(ctx)
        Trip.stop(ctx)
        Locale.setDefault(locale)
        SystemClock.fixed = null
    }

    private fun car(type: FuelType, cc: Int = 0) = FuelCalc.Car(type, false, cc, 0)
    private fun v(vararg p: Pair<ObdPid, Double>) = p.associate { it.first.pid to it.second }
    private val mapPids = setOf(ObdPid.MAP.pid, ObdPid.RPM.pid, ObdPid.INTAKE.pid)

    // ---- da dove viene il consumo ----

    @Test fun fonteMigliore() {
        val all = mapPids + ObdPid.MAF.pid + ObdPid.FUEL_RATE.pid
        assertEquals(FuelCalc.Method.RATE, FuelCalc.method(all, 0))
        assertEquals(FuelCalc.Method.MAF, FuelCalc.method(all - ObdPid.FUEL_RATE.pid, 0))
        assertEquals(FuelCalc.Method.MAP, FuelCalc.method(mapPids, 1500))
        assertEquals(FuelCalc.Method.NONE, FuelCalc.method(mapPids, 0))
        assertTrue(FuelCalc.needsDisplacement(mapPids, 0))
        assertFalse(FuelCalc.needsDisplacement(mapPids, 1500))
        assertFalse(FuelCalc.needsDisplacement(all, 0)) // non serve: c'e' di meglio
        assertFalse(FuelCalc.needsDisplacement(setOf(ObdPid.RPM.pid), 0)) // chiederla non basterebbe
        assertEquals(FuelCalc.Method.NONE, FuelCalc.method(null, 1500))
        assertEquals(FuelCalc.Method.NONE, FuelCalc.method(emptySet(), 1500))
    }

    @Test fun dalFlussoDaria() {
        fun lph(type: FuelType, vararg p: Pair<ObdPid, Double>) = FuelCalc.litersPerHour(v(*p), FuelCalc.Method.MAF, car(type))
        val rpm = ObdPid.RPM to 2000.0
        // 14,7 g d'aria = 1 g di benzina; 745 g = 1 litro.
        assertEquals(3600.0 / 745, lph(FuelType.PETROL, rpm, ObdPid.MAF to 14.7)!!, 1e-9)
        assertEquals(3600.0 / 832, lph(FuelType.DIESEL, rpm, ObdPid.MAF to 14.5)!!, 1e-9)
        assertEquals(3600.0 / 540, lph(FuelType.LPG, rpm, ObdPid.MAF to 15.5)!!, 1e-9)
        // Gasolio con aria in eccesso: lambda 2 = meta' del carburante.
        assertEquals(1800.0 / 832, lph(FuelType.DIESEL, rpm, ObdPid.MAF to 14.5, ObdPid.LAMBDA to 2.0)!!, 1e-9)
        // Lambda impossibile (0 = centralina che non lo sa): si fa senza, non si divide per zero.
        for (l in listOf(0.0, 0.1, 9.0)) assertEquals(3600.0 / 745, lph(FuelType.PETROL, rpm, ObdPid.MAF to 14.7, ObdPid.LAMBDA to l)!!, 1e-9)
        assertNotNull(lph(FuelType.PETROL, ObdPid.MAF to 10.0)) // giri non letti: il flusso basta
        assertNull(lph(FuelType.PETROL, rpm))
    }

    /** Gasolio senza flusso d'aria ne' consumo dichiarato: serve la cilindrata, se no niente numeri. */
    @Test fun gasolioSenzaPortata() {
        val values = v(ObdPid.RPM to 2000.0, ObdPid.MAP to 100.0, ObdPid.INTAKE to 25.0)
        assertNull(FuelCalc.litersPerHour(values, FuelCalc.method(mapPids, 0), car(FuelType.DIESEL)))
        assertNull(FuelCalc.litersPerHour(values, FuelCalc.Method.MAP, car(FuelType.DIESEL)))
        // 2 litri a 2000 giri = 33,3 l/s d'aria aspirata, all'85%, a 1,168 g/l: 33,1 g/s.
        val lph = FuelCalc.litersPerHour(values, FuelCalc.method(mapPids, 2000), car(FuelType.DIESEL, 2000))!!
        assertEquals(33.1 / 14.5 / 832 * 3600, lph, 0.02)
        for (missing in listOf(ObdPid.RPM, ObdPid.MAP, ObdPid.INTAKE)) {
            assertNull(missing.name, FuelCalc.litersPerHour(values - missing.pid, FuelCalc.Method.MAP, car(FuelType.DIESEL, 2000)))
        }
    }

    @Test fun motoreSpentoEDatiMancanti() {
        for (m in FuelCalc.Method.entries) {
            assertEquals(0.0, FuelCalc.litersPerHour(v(ObdPid.RPM to 0.0), m, car(FuelType.PETROL))!!, 0.0)
            assertNull(m.name, FuelCalc.litersPerHour(emptyMap(), m, car(FuelType.PETROL, 1500)))
        }
        assertNull(FuelCalc.litersPerHour(ctx, Obd.State(Obd.Status.ERROR, values = v(ObdPid.FUEL_RATE to 5.0))))
    }

    @Test fun carburanteDellAuto() {
        assertEquals(FuelType.DIESEL, FuelType.ofSae(4))
        assertEquals(FuelType.LPG, FuelType.ofSae(12)) // bifuel che va a GPL
        for (c in listOf(null, 0, 6, 8, 13, 15, 20, 99)) assertNull("$c", FuelType.ofSae(c)) // metano, elettrico, non detto
        val diesel = Obd.State(fuelType = 4)
        assertEquals(FuelCalc.Car(FuelType.DIESEL, false, 0, 0), FuelCalc.car(ctx, diesel))
        assertEquals(FuelCalc.Car(FuelType.PETROL, true, 0, 0), FuelCalc.car(ctx, Obd.State())) // si suppone, e lo si dice
        Garage.put(ctx, Garage.Car(id = "a", fuel = "lpg", tankL = 50, engineCc = 1200))
        assertEquals(FuelCalc.Car(FuelType.LPG, false, 1200, 50), FuelCalc.car(ctx, diesel)) // vale la scelta dell'utente
    }

    /** Due alimentazioni: consumi e distributori sul carburante giusto, colonnine per le plug-in, niente autonomia con due serbatoi. */
    @Test fun doppiaAlimentazione() {
        fun use(fuel: String) = Garage.put(ctx, Garage.Car(id = "a", fuel = fuel, tankL = 50, engineCc = 1200))
        for ((key, type) in listOf("petrol+electric" to FuelType.PETROL, "diesel+electric" to FuelType.DIESEL, "petrol+lpg" to FuelType.LPG)) {
            use(key)
            val gas = key == "petrol+lpg"
            assertEquals(key, FuelCalc.Car(type, false, 1200, 50, gas), FuelCalc.car(ctx, Obd.State(fuelType = 1)))
            assertEquals(key, type, FuelStops.fuel(ctx))
            assertEquals(key, if (gas) FuelType.PETROL else type, FuelStops.tankFuel(ctx)) // il livello e' della benzina
            assertEquals(key, !gas, Chargers.wanted(ctx))
            assertFalse(key, Chargers.electric(ctx)) // i distributori restano
            assertTrue(key, dev.openboxauto.Refuels.fits(Garage.current(ctx)!!))
            assertEquals(key, Garage.Car.fromJson(Garage.current(ctx)!!.toJson()).fuel)
            val s = Obd.State(Obd.Status.CONNECTED, values = v(ObdPid.FUEL to 50.0))
            assertEquals(key, if (gas) null else 25.0, FuelData.of(ctx, s).tankLeftL)
        }
        assertEquals(DualFuel.entries.size, DualFuel.entries.map { it.key }.toSet().size)
        assertNull(FuelType.of("altro+altro"))
    }

    // ---- unita' ----

    @Test fun unita() {
        assertEquals(8.0, FuelUnit.L100.economy(8.0), 0.0)
        assertEquals(12.5, FuelUnit.KML.economy(8.0), 1e-9)
        assertEquals(23.52, FuelUnit.MPG_US.economy(10.0), 0.01)
        assertEquals(28.25, FuelUnit.MPG_UK.economy(10.0), 0.01)
        assertEquals(1.0, FuelUnit.MPG_US.volume(3.785411784), 1e-9)
        assertEquals(1.0, FuelUnit.MPG_UK.volume(4.54609), 1e-9)
        assertEquals(10.0, FuelUnit.KML.volume(10.0), 0.0)
        assertEquals(100.0, FuelUnit.MPG_UK.distance(160.9344), 1e-4)
    }

    /** In rilascio l'auto non consuma: in km/l e mpg e' il valore migliore, non «0». */
    @Test fun consumoZeroNonEIlPeggiore() {
        assertEquals(0.0, FuelUnit.L100.economy(0.0), 0.0)
        for (u in listOf(FuelUnit.KML, FuelUnit.MPG_US, FuelUnit.MPG_UK)) {
            assertTrue(u.name, u.economy(0.0) >= u.economy(0.5))
            assertTrue(u.name, u.economy(0.0).isFinite())
        }
    }

    @Test fun unitaDelPaese() {
        fun unit(country: String, choice: String = FuelPrefs.UNIT_AUTO): FuelUnit {
            Locale.setDefault(Locale("en", country))
            FuelPrefs.setUnitChoice(ctx, choice)
            return FuelPrefs.unit(ctx)
        }
        assertEquals(FuelUnit.L100, unit("IT"))
        assertEquals(FuelUnit.MPG_US, unit("US"))
        assertEquals(FuelUnit.MPG_UK, unit("GB"))
        assertEquals(FuelUnit.KML, unit("IN"))
        assertEquals(FuelUnit.L100, unit("GB", "l100"))
        assertEquals(FuelUnit.L100, unit("IT", "sconosciuta")) // da un backup di un'altra versione
    }

    // ---- prezzi ----

    @Test fun prezzoAssenteOSpento() {
        assertNull(FuelPrefs.price(ctx, FuelType.PETROL))
        assertNull(FuelData.of(ctx, Obd.State()).cost) // senza prezzo niente costo, non «0,00»
        ctx.prefs().map[FuelPrices.KEY_DATA] = """{"petrol":{"p":1.8,"day":"2026-12-20","n":5,"km":10}}"""
        assertEquals(FuelPrefs.Price(1.8, LocalDate.of(2026, 12, 20), "MIMIT"), FuelPrefs.price(ctx, FuelType.PETROL))
        assertNull(FuelPrefs.price(ctx, FuelType.DIESEL)) // non si usa il prezzo di un altro carburante
        FuelPrefs.setPricePerLiter(ctx, 1.95)
        assertEquals(1.95, FuelPrefs.price(ctx, FuelType.PETROL)!!.perLiter, 1e-6)
        assertNull(FuelPrefs.price(ctx, FuelType.PETROL)!!.day)
        for (none in listOf(null, 0.0, -1.0)) { FuelPrefs.setPricePerLiter(ctx, none); assertNull(FuelPrefs.manualPerLiter(ctx)) }
        FuelPrices.setEnabled(ctx, false)
        assertNull(FuelPrefs.price(ctx, FuelType.PETROL))
        FuelPrices.setEnabled(ctx, true)
        for (bad in listOf("", "{", "[]", """{"petrol":{}}""", """{"petrol":{"p":1.8,"day":"ieri"}}""")) {
            ctx.prefs().map[FuelPrices.KEY_DATA] = bad
            assertNull(bad, FuelPrefs.price(ctx, FuelType.PETROL))
        }
    }

    private fun csv(vararg lines: String) = BufferedReader(StringReader(lines.joinToString("\n")))
    private val stationHead = arrayOf("Estrazione del 2026-12-21", "idImpianto|Gestore|Bandiera|Tipo Impianto|Nome Impianto|Indirizzo|Comune|Provincia|Latitudine|Longitudine")
    private val priceHead = arrayOf("Estrazione del 2026-12-21", "idImpianto|descCarburante|prezzo|isSelf|dtComu")

    @Test fun distributoriVicini() {
        // Punto inventato in mezzo al mare: 0,1 gradi di latitudine = 11,1 km.
        val near = MimitData.readStations(csv(*stationHead,
            "1|G|B|S|Nome|Via|C|P|40.0|12.0",
            "2|G|B|S|Nome | con | sbarre|Via|C|P|40.1|12.0",
            "3|G|B|S|Lontano|Via|C|P|41.0|12.0",
            "4|G|B|S|Senza posto|Via|C|P||",
            "5|G|B|S|Rovinato|Via|C|P|NaN|12.0", "", "6")).mapValues { it.value.km(40.0, 12.0) }.filterValues { it <= MimitData.FAR_KM }
        assertEquals(setOf("1", "2"), near.keys)
        assertEquals(0.0, near.getValue("1"), 1e-9)
        assertEquals(11.13, near.getValue("2"), 0.01)
        assertThrows(IOException::class.java) { MimitData.readStations(csv("<html>", "manutenzione")) }
        assertThrows(IOException::class.java) { MimitData.readStations(csv(stationHead[0], "altro|formato")) }
        assertThrows(IOException::class.java) { MimitData.readStations(csv()) }
    }

    @Test fun mediane() {
        val near = mapOf("1" to 1.0, "2" to 2.0, "3" to 3.0, "4" to 20.0)
            .mapValues { (_, km) -> FuelStation(40.0 + km / FuelStation.KM_PER_DEG, 12.0, "B", false, emptyList()) }
        fun medians(prices: BufferedReader) = MimitData.medians(MimitData.readPrices(prices, near), 40.0, 12.0)
        val d = "20/12/2026 08:00:00"
        val m = medians(csv(*priceHead,
            "1|Benzina|1.80|1|$d", "1|Benzina|1.75|1|$d", // lo stesso impianto conta una volta, al meno caro
            "2|Benzina|1.85|1|$d", "3|Benzina|1.95|1|$d",
            "4|Benzina|1.10|1|$d", // lontano: bastano i tre vicini
            "1|Benzina|2.20|0|$d", // servito
            "2|Benzina|18.5|1|$d", "3|Benzina|0.001|1|$d", "3|Benzina|abc|1|$d", // prezzi assurdi
            "1|Benzina speciale|1.70|1|$d", "9|Benzina|1.60|1|$d",
            "1|Gasolio|1.70|1|$d", "4|Gasolio|1.60|1|$d", // meno di tre vicini: si allarga
            "2|Gasolio|1.00|1|01/12/2026 08:00:00", // comunicato da troppo
            "1|GPL|0.70|0|$d", "rovinata", "1|GPL"))
        assertEquals(FuelPrices.Price(1.85, LocalDate.of(2026, 12, 21), 3, 10), m[FuelType.PETROL])
        assertEquals(1.65, m.getValue(FuelType.DIESEL).perLiter, 1e-9)
        assertEquals(25, m.getValue(FuelType.DIESEL).km)
        assertEquals(0.70, m.getValue(FuelType.LPG).perLiter, 1e-9)
        assertEquals(emptyMap<FuelType, Any>(), medians(csv(*priceHead))) // nessun prezzo: niente, non zero
    }

    // ---- viaggio ----

    private fun tick(ms: Long, lph: Double?, kmh: Double? = null) {
        SystemClock.fixed = SystemClock.fixed!! + ms
        if (kmh != null) Trip.onObdSpeed(ctx, kmh)
        FuelTrip.onReading(ctx) { lph }
    }

    @Test fun litriEChilometri() {
        Trip.start(ctx)
        FuelTrip.onSessionStart(ctx)
        repeat(3601) { tick(1000, 6.0, 90.0) }
        val s = FuelTrip.snapshot(ctx)
        assertEquals(6.0, s.liters, 0.001)
        assertEquals(90_000.0, s.meters, 1.0)
        assertEquals(6.67, s.avgL100!!, 0.01)
        // Gli intervalli del grafico dicono la stessa cosa del totale, anche dopo le unioni.
        assertTrue(s.buckets.size in 2..FuelTrip.MAX_BUCKETS)
        assertEquals(s.liters, s.buckets.sumOf { it.first }, 1e-6)
        assertEquals(s.meters, s.buckets.sumOf { it.second }, 1e-6)
        FuelPrefs.setPricePerLiter(ctx, 2.0)
        assertEquals(12.0, FuelData.of(ctx, Obd.State()).cost!!, 0.01)
    }

    /** Adattatore muto per un po': il tratto in mezzo non si inventa. */
    @Test fun buchiNelleLetture() {
        Trip.start(ctx)
        FuelTrip.onSessionStart(ctx)
        tick(1000, 3.6, 36.0)
        tick(1000, 3.6, 36.0)
        val before = FuelTrip.snapshot(ctx).liters
        assertEquals(0.001, before, 1e-9)
        tick(60_000, 3.6, 36.0)
        assertEquals(before, FuelTrip.snapshot(ctx).liters, 0.0)
        tick(1000, null)
        tick(1000, 3.6, 36.0) // dopo un vuoto si riparte da qui
        assertEquals(before, FuelTrip.snapshot(ctx).liters, 0.0)
        tick(100, 3.6) // piu' avvisi per lo stesso giro di letture
        assertEquals(before, FuelTrip.snapshot(ctx).liters, 0.0)
        assertNull(FuelTrip.snapshot(ctx).avgL100) // 40 metri: troppo pochi per una media
    }

    @Test fun nuovoViaggioSoloSeSiVuole() {
        Trip.start(ctx)
        FuelTrip.onSessionStart(ctx)
        repeat(3) { tick(1000, 3.6, 36.0) }
        FuelTrip.onSessionStop(ctx)
        val liters = FuelTrip.snapshot(ctx).liters
        assertTrue(liters > 0)
        FuelPrefs.setAutoReset(ctx, false)
        FuelTrip.onSessionStart(ctx)
        assertEquals(liters, FuelTrip.snapshot(ctx).liters, 0.0)
        FuelTrip.onSessionStop(ctx)
        FuelPrefs.setAutoReset(ctx, true)
        FuelTrip.onSessionStart(ctx)
        assertEquals(0.0, FuelTrip.snapshot(ctx).liters, 0.0)
        assertNull(FuelTrip.snapshot(ctx).avgL100)
    }

    // ---- la scheda ----

    @Test fun schedaSoloCoiDatiCheCiSono() {
        FuelTrip.onSessionStart(ctx)
        fun data(values: Map<Int, Double>, status: Obd.Status = Obd.Status.CONNECTED) = FuelData.of(ctx,
            Obd.State(status, supported = setOf(ObdPid.FUEL_RATE.pid, ObdPid.RPM.pid), values = values))
        val go = v(ObdPid.SPEED to 100.0, ObdPid.RPM to 2000.0, ObdPid.FUEL_RATE to 6.0, ObdPid.FUEL to 50.0)
        val d = data(go)
        assertEquals(6.0, d.nowL100!!, 1e-9)
        assertNull(d.tankLeftL) // capacita' del serbatoio non detta
        assertNull(d.rangeKm)
        assertEquals(50.0, d.levelPct!!, 0.0)
        // Fermi: litri all'ora, non un consumo per 100 km enorme.
        data(go + v(ObdPid.SPEED to 2.0)).let { assertNull(it.nowL100); assertEquals(6.0, it.nowLph!!, 0.0) }
        // Col serbatoio e la media dei viaggi prima, l'autonomia.
        Garage.put(ctx, Garage.Car(id = "a", tankL = 50))
        ctx.prefs().map["fuel_avg"] = 5f
        data(go).let { assertEquals(25.0, it.tankLeftL!!, 0.0); assertEquals(500.0, it.rangeKm!!, 1e-6) }
        // Adattatore scollegato: i valori rimasti nello stato non valgono piu'.
        data(go, Obd.Status.ERROR).let { assertNull(it.nowLph); assertNull(it.nowL100); assertNull(it.levelPct); assertNull(it.rangeKm) }
    }

    /** La correzione sui pieni tocca solo la scheda: il viaggio, e quindi il diario, resta con la stima com'e'. */
    @Test fun stimaCorrettaSoloNellaScheda() {
        Garage.put(ctx, Garage.Car(id = "a", tankL = 50))
        ctx.prefs().map["fuel_avg"] = 5f
        Trip.start(ctx)
        FuelTrip.onSessionStart(ctx)
        repeat(3601) { tick(1000, 6.0, 90.0) }
        FuelPrefs.setPricePerLiter(ctx, 2.0)
        fun data() = FuelData.of(ctx, Obd.State(Obd.Status.CONNECTED, supported = setOf(ObdPid.FUEL_RATE.pid, ObdPid.RPM.pid),
            values = v(ObdPid.SPEED to 100.0, ObdPid.RPM to 2000.0, ObdPid.FUEL_RATE to 6.0, ObdPid.FUEL to 50.0)))
        val plain = data()
        assertFalse(plain.corrected)
        ctx.prefs().map[dev.openboxauto.Refuels.FACTOR_PREFIX + "a"] = 0.5f
        val d = data()
        assertTrue(d.corrected)
        assertEquals(plain.nowL100!! / 2, d.nowL100!!, 1e-6)
        assertEquals(plain.trip.liters / 2, d.trip.liters, 1e-6)
        assertEquals(plain.trip.avgL100!! / 2, d.trip.avgL100!!, 1e-6)
        assertEquals(plain.cost!! / 2, d.cost!!, 1e-6)
        assertEquals(plain.rangeKm!! * 2, d.rangeKm!!, 1e-3)
        assertEquals(6.0, FuelTrip.snapshot(ctx).liters, 0.001)
        // Coi dati del simulatore niente correzione.
        ctx.prefs().map[ObdPrefs.KEY_SOURCE] = "sim"
        assertFalse(data().corrected)
    }
}
