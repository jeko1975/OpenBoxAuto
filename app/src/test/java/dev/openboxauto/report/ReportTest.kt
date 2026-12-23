package dev.openboxauto.report

import dev.openboxauto.CarKm
import dev.openboxauto.FakeContext
import dev.openboxauto.Garage
import dev.openboxauto.R
import dev.openboxauto.obd.CodeList
import dev.openboxauto.obd.EcuCode
import dev.openboxauto.obd.FaultKind
import dev.openboxauto.obd.FaultLog
import dev.openboxauto.obd.FreezeFrame
import dev.openboxauto.obd.FreezeFrames
import dev.openboxauto.obd.Ignition
import dev.openboxauto.obd.Monitor
import dev.openboxauto.obd.Odometer
import dev.openboxauto.obd.Outcome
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
    @After fun dopo() { trForTests = null; Locale.setDefault(locale) }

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

    private fun data(log: FaultLog = rich(), c: Garage.Car? = car, plate: Boolean = false, vin: Boolean = false, battery: List<Ignition> = emptyList(), km: CarKm.Value? = null) =
        ReportData(c, c == null, t0 + 4 * hour, km, log, true, battery, plate, vin)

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
}
