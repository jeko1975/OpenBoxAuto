package dev.openboxauto.report

import dev.openboxauto.CarKm
import dev.openboxauto.FakeContext
import dev.openboxauto.Garage
import dev.openboxauto.R
import dev.openboxauto.TempUnit
import dev.openboxauto.Temperature
import dev.openboxauto.TripPeriod
import dev.openboxauto.TripRate
import dev.openboxauto.TripRecord
import dev.openboxauto.TripSummary
import dev.openboxauto.TripTag
import dev.openboxauto.obd.CodeList
import dev.openboxauto.obd.EcuCode
import dev.openboxauto.obd.FaultKind
import dev.openboxauto.obd.FaultLog
import dev.openboxauto.obd.FreezeFrame
import dev.openboxauto.obd.FreezeFrames
import dev.openboxauto.obd.Ignition
import dev.openboxauto.obd.Monitor
import dev.openboxauto.obd.ObdPid
import dev.openboxauto.obd.Odometer
import dev.openboxauto.obd.Outcome
import dev.openboxauto.obd.QuickCheck
import dev.openboxauto.obd.Readiness
import dev.openboxauto.obd.ReadinessList
import dev.openboxauto.obd.VoltSource
import dev.openboxauto.obd.VoltStats
import dev.openboxauto.trForTests
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/** Contenuto e impaginazione del rapporto, coi testi veri dell'app nelle cinque lingue. */
class ReportTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var context: FakeContext
    private val locale = Locale.getDefault()

    @Before fun prima() { context = FakeContext(tmp.newFolder()); language("it") }
    @After fun dopo() { Temperature.forTests = null; trForTests = null; Locale.setDefault(locale) }

    // ---- testi veri ----

    private val names: Map<Int, String> by lazy {
        (R.string::class.java.fields + R.plurals::class.java.fields).filter { it.type == Int::class.javaPrimitiveType }.associate { it.getInt(null) to it.name }
    }

    private fun texts(dir: String): Map<String, String> = File("src/main/res/$dir").listFiles()!!.filter { it.name.endsWith(".xml") }.flatMap { f ->
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).documentElement
        fun all(tag: String) = root.getElementsByTagName(tag).let { l -> (0 until l.length).map { l.item(it) as Element } }
        all("string").map { it.getAttribute("name") to it.textContent } +
            all("plurals").map { p -> p.getAttribute("name") to p.getElementsByTagName("item").let { it.item(it.length - 1) }.textContent }
    }.toMap().mapValues { it.value.replace("\\'", "'").replace("\\\"", "\"").replace("\\n", "\n") }

    private fun language(l: String) {
        Locale.setDefault(Locale(l, if (l == "en") "IE" else l.uppercase()))
        val base = texts("values")
        val mine = if (l == "en") base else base + texts("values-$l")
        trForTests = { id, args -> mine.getValue(names.getValue(id)).let { if (args.isEmpty()) it else String.format(it, *args) } }
    }

    // ---- dati inventati ----

    private val t0 = 1_800_000_000_000L
    private val hour = 3_600_000L
    private val car = Garage.Car(id = "a", name = "Prova", plate = "XX000XX", make = "Opel", model = "Crossland X", year = 2017, vin = "L6T000000S0000001")

    private fun ok(vararg codes: String) = CodeList(Outcome.OK, codes.map { EcuCode(it, "7E8") }, ecus = setOf("7E8"))

    private fun rich(codes: Int = 2): FaultLog {
        val list = (0 until codes).map { "P%04d".format(100 + it * 7) }.toTypedArray()
        return FaultLog().onRead(mapOf(FaultKind.STORED to ok("P0420"), FaultKind.PENDING to ok()), t0, Odometer(98_000, false))
            .onClear(t0 + hour)
            .onRead(mapOf(FaultKind.STORED to ok(), FaultKind.PENDING to ok("P0300")), t0 + 2 * hour)
            .onRead(mapOf(FaultKind.STORED to ok("P0420", *list), FaultKind.MAKER to ok("P1435"), FaultKind.PENDING to ok(),
                FaultKind.PERMANENT to ok("P0420")), t0 + 3 * hour, Odometer(98_500, true))
            .onFreeze(FreezeFrames(Outcome.OK, listOf(FreezeFrame("7E8", "P0420", mapOf(0x0C to listOf(0x23, 0x28), 0x05 to listOf(130), 0x0D to listOf(87), 0x06 to listOf(140))))), t0 + 3 * hour)
            .onReadiness(ReadinessList(Outcome.OK, listOf(Readiness("7E8", true, 2, true, Monitor.entries.associateWith { it.ordinal % 3 != 0 }))),
                ReadinessList(Outcome.OK, listOf(Readiness("7E8", true, 2, true, Monitor.entries.associateWith { it.ordinal % 2 == 0 }))), t0 + 3 * hour)
    }

    private fun data(log: FaultLog = rich(), c: Garage.Car? = car, plate: Boolean = false, vin: Boolean = false, battery: List<Ignition> = emptyList(), km: CarKm.Value? = null, check: List<QuickCheck.Finding>? = null) =
        ReportData(c, c == null, t0 + 4 * hour, km, log, true, battery, plate, vin, check)

    /** Larghezze finte ma non uniformi: le lettere strette e larghe contano. */
    private val measurer = Measurer { t, s -> t.sumOf { c -> when (c) { in "iljI.,:;'| " -> 0.28; in "mwMW@—" -> 0.9; else -> if (c.isUpperCase()) 0.68 else 0.55 } }.toFloat() * s.size * if (s.bold) 1.06f else 1f }

    private fun pages(b: List<Block>) = ReportLayout(measurer, "Piede", { a, n -> "Pagina $a di $n" }).pages(b)
    private fun pages(d: ReportData) = pages(ReportContent.blocks(context, d))
    private fun Page.texts() = ops.filterIsInstance<Op.Text>()
    private fun text(p: List<Page>) = p.flatMap { it.texts() }.joinToString(" ") { it.text }

    private fun check(p: List<Page>) = p.forEachIndexed { i, page ->
        assertEquals("Pagina ${i + 1} di ${p.size}", page.texts().last().text)
        val body = page.texts().filter { it.baseline <= ReportLayout.BOTTOM }
        assertTrue("pagina ${i + 1} vuota", body.isNotEmpty())
        for (o in page.texts()) {
            assertTrue("fuori a destra: ${o.text}", o.x >= ReportLayout.MARGIN && o.x + measurer.width(o.text, o.style) <= ReportLayout.RIGHT + 0.5f)
            assertTrue("fuori in alto o in basso: ${o.text}", o.baseline in ReportLayout.TOP..ReportLayout.HEIGHT - 30f)
        }
        // Due testi non si coprono: sulla stessa altezza stanno affiancati.
        for (a in body) for (b in body) if (a !== b && a.x <= b.x && kotlin.math.abs(a.baseline - b.baseline) < minOf(a.style.size, b.style.size) * 0.8f)
            assertTrue("«${a.text}» copre «${b.text}»", a.x + measurer.width(a.text, a.style) <= b.x + 0.5f)
        assertFalse("titolo da solo in fondo: ${body.maxBy { it.baseline }.text}", body.maxBy { it.baseline }.style == TextStyle.HEADING)
    }

    // ---- impaginazione ----

    @Test fun cinqueLingue() {
        for (l in listOf("it", "en", "fr", "de", "es")) {
            language(l)
            for (n in listOf(0, 2, 11, 40)) check(pages(data(rich(n), plate = true, vin = true, battery = battery())))
            check(pages(data(FaultLog())))
            check(pages(data(electric(), check = checks)))
        }
    }

    // ---- batteria di trazione e controllo rapido ----

    private val checks = QuickCheck.of(mapOf(ObdPid.VOLTAGE.pid to 12.1, ObdPid.EV_SOH.pid to 76.0, ObdPid.TYRE_FL.pid to 2.4, ObdPid.TYRE_FR.pid to 1.9), null, false, null)

    private fun electric(): FaultLog {
        fun v(soh: Double) = mapOf("EV_SOC" to 64.0, "EV_SOH" to soh, "EV_ENERGY_OUT" to 9000.0, "EV_ENERGY_IN" to 9800.0, "SPEED" to 3.0)
        return FaultLog().onEv(v(95.0), emptyMap(), t0, Odometer(20_000, false))
            .onEv(v(93.0), (1..96).associateWith { 3.82 }, t0 + 100 * 24 * hour, Odometer(60_000, false))
            .onEv(mapOf("EV_SOC" to 63.0), emptyMap(), t0 + 100 * 24 * hour + hour)
    }

    @Test fun batteriaDiTrazione() {
        val log = electric()
        assertEquals(2, log.ev.size) // la terza e' dello stesso giorno
        assertEquals(63.0, log.ev[1].values["EV_SOC"]!!, 0.0)
        assertEquals(96, log.ev[1].cells.size)
        assertFalse("SPEED" in log.ev[1].values)
        assertEquals(log, FaultLog.fromJson(org.json.JSONObject(log.toJson().toString())))
        assertEquals(log.ev, FaultLog().merge(log).ev)
        val t = text(pages(data(log)))
        for (x in listOf("Batteria di trazione", "93 %", "95 %", "15,0 kWh/100 km", "96 celle")) assertTrue(x, x in t)
        assertFalse("Batteria di trazione" in text(pages(data()))) // auto a benzina
    }

    @Test fun controlloRapidoSoloDalVivo() {
        assertTrue("76 %" in text(pages(data(check = checks))))
        assertFalse("Controllo rapido" in text(pages(data())))
    }

    /** I dati salvati al guasto seguono l'unita' scelta e la scrivono sempre. */
    @Test fun temperatureNellUnitaScelta() {
        for ((unit, shown) in listOf(TempUnit.CELSIUS to "90 °C", TempUnit.FAHRENHEIT to "194 °F")) {
            Temperature.forTests = unit
            val p = pages(data())
            check(p)
            assertTrue(text(p).contains(shown))
        }
    }

    @Test fun nessunTestoPerso() {
        val b = ReportContent.blocks(context, data(rich(20)))
        val words = text(pages(b)).split(" ").groupingBy { it }.eachCount()
        for (f in b.filterIsInstance<Block.Fault>()) for (w in (listOf(f.code, f.status, f.text) + f.notes).flatMap { it.split(" ") })
            assertTrue(w, w in words)
    }

    @Test fun unCodiceNonSiDivideFraDuePagine() {
        val b = ReportContent.blocks(context, data(rich(40)))
        val p = pages(b)
        assertTrue(p.size > 3)
        for (f in b.filterIsInstance<Block.Fault>().filter { it.color == Ink.BAD }) {
            val page = p.single { pg -> pg.texts().any { it.style == TextStyle.CODE && it.text == f.code } }
            val start = page.texts().indexOfFirst { it.style == TextStyle.CODE && it.text == f.code }
            assertTrue(f.code, page.texts().drop(start + 1).takeWhile { it.style != TextStyle.CODE }.any { it.style == TextStyle.SMALL && it.text.startsWith("Centralina") })
        }
    }

    @Test fun iValoriDiUnGuastoStannoInsieme() {
        val values = Block.Values("Valori salvati con P0420", "nota", List(13) { "Etichetta piuttosto lunga $it" to "$it kPa" })
        for (h in 0..60) {
            val p = pages(List(h) { Block.Paragraph("riga $it") } + values)
            check(p)
            assertEquals("con $h righe prima", 1, p.count { pg -> pg.texts().any { it.text.endsWith("kPa") } })
        }
    }

    @Test fun titoliMaiSoliInFondo() {
        for (h in 0..120) check(pages(List(h) { Block.Paragraph("riga $it") } + Block.Heading("Titolo") + Block.Sub("Sotto", "nota") + Block.Field("a", "b")))
    }

    @Test fun paroleLunghissime() {
        val p = pages(listOf(Block.Paragraph("x".repeat(900)), Block.Field("e".repeat(200), "v".repeat(300)), Block.Table(listOf("a", "b"), listOf(listOf(Cell("w".repeat(300)), Cell("ok"))), listOf(1f, 1f))))
        check(p)
        assertEquals(900, text(p).count { it == 'x' })
    }

    // ---- contenuto ----

    @Test fun targaETelaioSoloSeSpuntati() {
        val bare = text(pages(data()))
        assertFalse(car.plate in bare)
        assertFalse(car.vin in bare)
        assertTrue(car.plate in text(pages(data(plate = true))))
        assertFalse(car.vin in text(pages(data(plate = true))))
        assertTrue(car.vin in text(pages(data(vin = true))))
        // Anche se l'utente ha chiamato l'auto con la sua targa, o non le ha dato un nome.
        assertFalse("000-xx" in text(pages(data(c = car.copy(name = "Opel xx 000-xx")))))
        assertFalse(car.plate in text(pages(data(c = Garage.Car(id = "b", plate = car.plate)))))
    }

    @Test fun nonLettoSiDice() {
        val never = text(pages(data(FaultLog())))
        assertTrue("non si sa se ci sono guasti" in never)
        assertTrue("Non letto" in never)
        assertTrue("Nessuna misura della batteria" in never)
        assertFalse("Nessun codice" in never)
        // Riuscita ieri, fallita oggi: vale quella di prima, e si dice.
        val failed = text(pages(data(rich().onRead(mapOf(FaultKind.STORED to CodeList(Outcome.FAILED)), t0 + 4 * hour))))
        assertTrue("Lettura non riuscita" in failed)
        assertTrue("Ultima lettura completa:" in failed)
        assertTrue("P0420" in failed)
    }

    @Test fun senzaGuastiSiDiceDaQuando() {
        val t = text(pages(data(FaultLog().onRead(mapOf(FaultKind.STORED to ok()), t0))))
        assertTrue("Nessun guasto presente" in t)
        assertFalse("non si sa se ci sono guasti" in t)
    }

    @Test fun simulatoreDichiarato() = assertTrue("DATI DI PROVA" in text(pages(data(c = null))))

    @Test fun laParteNonLaCausa() = assertTrue("non la causa del guasto" in text(pages(data())).also { check(pages(data())) })

    @Test fun batteria() {
        val t = text(pages(data(battery = battery())))
        assertTrue(t, "A riposo" in t && "In carica" in t && "Tendenza" in t)
    }

    private fun battery() = (30 downTo 1).map { d ->
        val at = t0 - d * 24 * hour
        Ignition(at, at + hour / 2, at + 9000, at + hour / 2, 14 * 60, false, mapOf(VoltSource.ECU to VoltStats(rest = 12.6 - (30 - d) * 0.02, restN = 4, charge = 14.2, chargeN = 200)))
    }

    // ---- viaggi di lavoro ----

    private val zone = java.time.ZoneId.of("Europe/Rome")

    private fun trips(n: Int, cars: Int = 2): List<TripRecord> = List(n) { i ->
        val start = java.time.LocalDate.of(2026, 1, 1).plusDays(i.toLong()).atTime(8, 5).atZone(zone).toInstant().toEpochMilli()
        TripRecord(start = start, end = start + hour, drivingMs = hour, meters = 1234.0 * (i % 90 + 1), maxKmh = 90f, carId = "c${i % cars}", carName = "Auto numero ${i % cars}",
            tag = when (i % 5) { 3 -> TripTag.PERSONAL; 4 -> TripTag.NONE; else -> TripTag.WORK }, from = "Partenza$i", to = if (i % 3 == 0) null else "Arrivo$i",
            note = if (i % 4 == 1) "Nota di prova numero $i, piuttosto lunga per una colonna" else null)
    }

    private fun work(t: List<TripRecord>, places: Boolean = false, others: Boolean = false, miles: Boolean = false, rates: Set<String> = setOf("c0", "c1")) =
        TripReport.blocks(TripReportData(TripPeriod.year(2026), t, TripSummary.of(t, rates.associateWith { TripRate("0.4375".toBigDecimal(), "EUR", miles) }, miles),
            miles, java.time.LocalDate.of(2026, 12, 23), zone, places, others))

    @Test fun viaggiInCinqueLingue() {
        for (l in listOf("it", "en", "fr", "de", "es")) {
            language(l)
            for (n in listOf(0, 1, 5, 60, 365)) for (all in listOf(false, true)) for (r in listOf(emptySet(), setOf("c0"), setOf("c0", "c1")))
                check(pages(work(trips(n), places = all, others = all, miles = all, rates = r)))
        }
    }

    @Test fun ogniViaggioDiLavoroUnaVoltaEIntestazioneSuOgniPagina() {
        val t = trips(365)
        val p = pages(work(t, places = true))
        assertTrue(p.size > 5)
        val words = text(p).split(" ").groupingBy { it }.eachCount()
        for (r in t) assertEquals(r.from, if (r.tag == TripTag.WORK) 1 else 0, words[r.from] ?: 0)
        for (page in p.drop(1).dropLast(1)) assertTrue(page.texts().minBy { it.baseline }.style == TextStyle.STRONG && page.texts().any { it.text == "Data" })
    }

    @Test fun nessunaPaginaVuotaConQualunqueNumeroDiViaggi() {
        for (n in 1..120) check(pages(work(trips(n, 1))))
    }

    @Test fun luoghiEAltriViaggiSoloSeChiesti() {
        val t = trips(20)
        val bare = text(pages(work(t)))
        assertFalse("Partenza" in bare || "Arrivo1" in bare)
        assertFalse("Personale" in bare)
        assertTrue("Viaggi non segnati: 4" in bare) // questi si dicono sempre
        assertTrue("misurati dall'app" in bare)
        assertTrue("Personale" in text(pages(work(t, others = true))))
    }

    @Test fun rimborsoETariffaCheManca() {
        val t = trips(3) // 1,2 + 3,7 km con c0, 2,5 km con c1
        val both = text(pages(work(t)))
        assertTrue(both, "7,4 km" in both && "2,14 €" in both.replace('\u00a0', ' ') && "1,09 €" in both.replace('\u00a0', ' ') && "3,23 €" in both.replace('\u00a0', ' '))
        val one = text(pages(work(t, rates = setOf("c0"))))
        assertTrue(one, "Nessuna tariffa" in one && "non ha una tariffa: 2,5 km" in one)
        assertTrue("Nessun viaggio di lavoro" in text(pages(work(emptyList()))))
    }
}
