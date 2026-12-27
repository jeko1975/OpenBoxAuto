package dev.openboxauto

import dev.openboxauto.AutoBackup.Outcome
import dev.openboxauto.AutoBackupRules.Copy
import dev.openboxauto.AutoBackupRules.Every
import dev.openboxauto.AutoBackupRules.FolderException
import dev.openboxauto.AutoBackupRules.Problem
import dev.openboxauto.AutoBackupRules.Seen
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.CancellationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Backup automatico: le regole, e le copie in una cartella finta che sa anche guastarsi. */
class AutoBackupTest {

    @get:Rule val tmp = TemporaryFolder()
    private val zone = ZoneId.of("Europe/Rome")
    private lateinit var phone: FakeContext
    private lateinit var folder: FakeFolder

    @Before fun prima() {
        trForTests = { id, args -> "testo $id ${args.joinToString()}" }
        phone = FakeContext(tmp.newFolder("telefono"))
        folder = FakeFolder("content://prova/tree/a")
    }

    @After fun dopo() { trForTests = null }

    private fun t(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()

    // ---- auto collegata? ----

    /** Tutto cio' che riguarda CarConnection sta sul thread principale, anche crearlo: altrove lancia un'eccezione. */
    @Test fun loStatoDellAutoSiChiedeSulThreadPrincipale() {
        val main = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "principale") }
        try {
            val where = java.util.Collections.synchronizedList(mutableListOf<String>())
            fun here(what: String) { where += "$what: ${Thread.currentThread().name}" }
            assertEquals(2, AutoBackup.askOn(main::execute) { reply -> here("chiede"); reply(2); { here("smette") } })
            assertNull("nessuna risposta", AutoBackup.askOn(main::execute, waitMs = 50) { { here("smette") } })
            assertNull("domanda non riuscita", AutoBackup.askOn(main::execute, waitMs = 50) { error("niente Android Auto") })
            main.submit {}.get()
            assertEquals(listOf("chiede: principale", "smette: principale", "smette: principale"), where.toList())
        } finally { main.shutdownNow() }
    }

    // ---- quando tocca ----

    private fun due(now: String, every: Every, copy: String? = null, check: String? = null, failed: String? = null) =
        AutoBackupRules.due(t(now), zone, every, copy?.let(::t) ?: 0, check?.let(::t) ?: 0, failed?.let(::t) ?: 0)

    @Test fun quandoTocca() {
        assertTrue("mai fatta", due("2026-12-25T10:00", Every.MONTH))
        // A giorni di calendario: quella di ieri sera non fa saltare stamattina.
        assertTrue(due("2026-12-25T07:00", Every.DAY, copy = "2026-12-24T23:50"))
        assertFalse(due("2026-12-25T23:00", Every.DAY, copy = "2026-12-25T00:10"))
        assertFalse(due("2026-12-24T23:59", Every.WEEK, copy = "2026-12-18T08:00"))
        assertTrue(due("2026-12-25T00:01", Every.WEEK, copy = "2026-12-18T22:00"))
        assertFalse(due("2027-02-27T12:00", Every.MONTH, copy = "2027-01-31T12:00"))
        assertTrue("mese corto", due("2027-02-28T12:00", Every.MONTH, copy = "2027-01-31T12:00"))
        assertTrue("ora legale", due("2027-03-29T00:30", Every.DAY, copy = "2027-03-28T23:30"))
        assertTrue("telefono spento per mesi", due("2027-06-01T12:00", Every.WEEK, copy = "2026-12-25T12:00"))
    }

    @Test fun controlloUnaVoltaAlGiorno() {
        assertFalse(due("2026-12-25T18:00", Every.WEEK, copy = "2026-12-01T10:00", check = "2026-12-25T08:00"))
        assertTrue(due("2026-12-26T08:00", Every.WEEK, copy = "2026-12-01T10:00", check = "2026-12-25T08:00"))
    }

    @Test fun dopoUnErroreSiAspetta() {
        assertFalse(due("2026-12-25T15:59", Every.DAY, failed = "2026-12-25T10:00"))
        assertTrue(due("2026-12-25T16:00", Every.DAY, failed = "2026-12-25T10:00"))
    }

    /** Una data nel futuro (orologio sbagliato e poi corretto) non ferma le copie per anni. */
    @Test fun orologioSbagliato() {
        assertTrue(due("2026-12-25T10:00", Every.WEEK, copy = "2031-01-01T00:00"))
        assertTrue(due("2026-12-25T10:00", Every.WEEK, copy = "2026-12-01T00:00", check = "2031-01-01T00:00", failed = "2031-01-01T00:00"))
    }

    // ---- nomi ----

    @Test fun nomi() {
        val n = AutoBackupRules.fileName(t("2026-12-25T15:03:07"), zone)
        assertEquals("OpenBoxAuto-auto-2026-12-25_15-03-07.zip", n)
        assertEquals(LocalDateTime.parse("2026-12-25T15:03:07"), AutoBackupRules.madeAt(n))
        for (x in listOf(Backup.suggestedFileName(), "$n.part", "x$n", "OpenBoxAuto-auto-2026-12-25_15-03-07 (1).zip",
            "OpenBoxAuto-auto-2026-13-45_99-99-99.zip", "OpenBoxAuto-auto-2026-02-30_10-00-00.zip", "", "foto.zip")) assertNull(x, AutoBackupRules.madeAt(x))
    }

    // ---- quali togliere ----

    private fun copy(i: Int, size: Long = 100) = Copy("t", "id$i", AutoBackupRules.fileName(t("2026-12-0${i}T10:00:00"), zone), size, i.toLong())

    @Test fun siTolgonoSoloLePiuVecchie() {
        val mine = (1..7).map { copy(it) }
        val seen = mine.associate { it.id to Seen(it.name, it.size) }
        assertEquals(listOf("id1", "id2"), AutoBackupRules.toRemove(mine, seen, 5, "id7").map { it.id })
        assertTrue(AutoBackupRules.toRemove(mine.takeLast(5), seen, 5, "id7").isEmpty())
        assertEquals("almeno una resta", 6, AutoBackupRules.toRemove(mine, seen, 0, "id7").size)
    }

    @Test fun nelDubbioNonSiToglie() {
        val mine = (1..7).map { copy(it) }
        val seen = mine.associate { it.id to Seen(it.name, it.size) }
        fun with(vararg s: Pair<String, Seen?>) = AutoBackupRules.toRemove(mine, seen + s, 5, "id7").map { it.id }
        assertEquals("rinominata dall'utente", listOf("id2").take(1), with("id1" to Seen("la mia.zip", 100)))
        assertEquals("cambiata", listOf("id2").take(1), with("id1" to Seen(mine[0].name, 101)))
        assertEquals("misura ignota", listOf("id2").take(1), with("id1" to Seen(mine[0].name, null)))
        assertEquals("gia' tolta", listOf("id2").take(1), with("id1" to null))
        // La copia nuova non si vede, o non e' piu' lei: non si toglie niente.
        assertTrue(with("id7" to null).isEmpty())
        assertTrue(with("id7" to Seen(mine[6].name, 3)).isEmpty())
        assertTrue(AutoBackupRules.toRemove(mine, seen, 1, "altro").isEmpty())
        assertTrue(AutoBackupRules.toRemove(mine, emptyMap(), 1, "id7").isEmpty())
    }

    @Test fun elencoSalvatoRovinato() {
        assertEquals(listOf(copy(1)), Copy.listFrom(Copy.listToString(listOf(copy(1)))))
        for (s in listOf(null, "", "{", "[]", "[1,null,{}]", """[{"tree":"t","id":"x"}]""")) assertTrue("$s", Copy.listFrom(s).isEmpty())
    }

    // ---- cambiato o no ----

    private fun export(c: FakeContext, addresses: Boolean = true) = ByteArrayOutputStream().also { Backup.export(c, it, addresses) }.toByteArray()
    private fun print(b: ByteArray) = AutoBackupRules.fingerprint(ByteArrayInputStream(b))

    @Test fun impronta() {
        phone.prefs().map += mapOf("a" to 1, "b" to "x", "c" to setOf("1", "2", "3"))
        val before = print(export(phone))
        Thread.sleep(1100) // la data nel file cambia di un secondo
        assertEquals(before, print(export(phone)))
        phone.prefs().map += mapOf("recents" to "org.a/org.a.Main", "trip_last" to "1;2")
        assertEquals("app aperte di recente e stato non contano", before, print(export(phone)))
        phone.prefs().map["a"] = 2
        val after = print(export(phone))
        assertNotEquals(before, after)
        phone.prefs().map["a"] = 1L // stesso numero, altro tipo
        assertNotEquals(before, print(export(phone)))
        phone.prefs().map["a"] = 1
        assertEquals(before, print(export(phone)))
        assertNotEquals("caselle diverse", before, print(export(phone, addresses = false)))
        dev.openboxauto.car.CarTheme.imageFileOf(phone, "img1").also { it.parentFile?.mkdirs() }.writeBytes(byteArrayOf(1, 2))
        val img = print(export(phone))
        assertNotEquals(before, img)
        dev.openboxauto.car.CarTheme.imageFileOf(phone, "img1").writeBytes(byteArrayOf(1, 3))
        assertNotEquals(img, print(export(phone)))
    }

    // ---- che cosa non va ----

    @Test fun problemi() {
        assertEquals(Problem.SPACE, AutoBackupRules.problemOf(IOException("write failed", IOException("ENOSPC (No space left on device)"))))
        assertEquals(Problem.PERMISSION, AutoBackupRules.problemOf(SecurityException("x")))
        assertEquals(Problem.FOLDER, AutoBackupRules.problemOf(IOException(FolderException(Problem.FOLDER, SecurityException()))))
        assertEquals(Problem.WRITE, AutoBackupRules.problemOf(IllegalStateException()))
    }

    // ---- le copie nella cartella ----

    private var clock = t("2026-12-01T10:00:00")
    private fun state() = phone.prefs(AutoBackup.PREFS)

    private fun turnOn() { state().map += mapOf("on" to true, "tree" to folder.tree) }

    /** Una copia un giorno dopo l'altra; [change] = prima cambia un'impostazione. */
    private fun run(change: Boolean = true, f: FakeFolder = folder, stop: () -> Boolean = { false }): Outcome {
        clock += 24 * 3_600_000L
        if (change) phone.prefs().map["n"] = clock
        return AutoBackup.run(phone, f, clock, zone, stop) { c, file -> file.outputStream().use { Backup.export(c, it, log = false) } }
    }

    private fun auto() = folder.files.values.filter { AutoBackupRules.madeAt(it.name) != null }

    @Test fun copiaERipristino() {
        turnOn()
        phone.prefs().map += mapOf("stringa" to "a", "si" to true)
        assertTrue(run() is Outcome.Done)
        val f = folder.files.values.single()
        val other = FakeContext(tmp.newFolder("nuovo"))
        Backup.apply(other, Backup.plan(other, Backup.read(ByteArrayInputStream(f.bytes))))
        assertEquals(phone.prefs().map, other.prefs().map - "car_bg_ver")
        // Cartella e stato delle copie non finiscono nel file.
        assertFalse(folder.tree in String(f.bytes, Charsets.ISO_8859_1))
        assertTrue(other.prefs(AutoBackup.PREFS).map.isEmpty())
        assertEquals(clock, AutoBackup.lastCopy(phone))
        assertTrue(AutoBackup.pending(phone).isEmpty())
        assertTrue(phone.cacheDir.listFiles().orEmpty().isEmpty())
    }

    @Test fun nienteDiNuovoNienteCopia() {
        turnOn()
        run()
        val at = AutoBackup.lastCopy(phone)
        assertEquals(Outcome.Unchanged, run(change = false))
        assertEquals(1, folder.files.size)
        assertEquals(at, AutoBackup.lastCopy(phone))
        assertEquals(clock, AutoBackup.lastCheck(phone))
        // L'utente ha tolto la copia: non e' vero che va bene quella.
        folder.files.clear()
        assertTrue(run(change = false) is Outcome.Done)
        assertEquals(1, folder.files.size)
    }

    /** Backup a mano, copie di un'altra installazione e file qualsiasi restano, qualunque nome abbiano. */
    @Test fun siTolgonoSoloLeNostre() {
        turnOn()
        val others = listOf(Backup.suggestedFileName(), "OpenBoxAuto-auto-2020-01-01_10-00-00.zip", "OpenBoxAuto-auto-2020-01-01_10-00-00.zip.part", "foto.jpg")
        others.forEach { folder.put(it, byteArrayOf(1)) }
        repeat(9) { assertTrue(run() is Outcome.Done) }
        assertTrue(folder.files.values.map { it.name }.containsAll(others))
        assertEquals(others.size + 5, folder.files.size)
        assertEquals(5, AutoBackup.copies(phone).size)
        // Restano le cinque piu' nuove.
        assertEquals(AutoBackup.copies(phone).map { it.name }.toSet(), auto().map { it.name }.toSet() - others[1])
        assertEquals(AutoBackupRules.fileName(clock, zone), AutoBackup.copies(phone).last().name)
    }

    @Test fun copiaCheLUtenteHaPresoPerSe() {
        turnOn()
        run()
        folder.files.values.single().name = "configurazione buona.zip"
        repeat(8) { run() }
        assertTrue(folder.files.values.any { it.name == "configurazione buona.zip" })
        assertEquals(6, folder.files.size)
    }

    /** Ogni guasto a meta': le copie di prima restano tutte, la data dell'ultima riuscita anche. */
    @Test fun guastiAMeta() {
        turnOn()
        repeat(5) { run() }
        val good = folder.files.values.map { it.name to it.bytes.toList() }
        val at = AutoBackup.lastCopy(phone)
        fun fails(p: Problem, set: FakeFolder.() -> Unit) {
            folder.set()
            val out = run()
            assertEquals(p, (out as Outcome.Failed).problem)
            assertEquals(p, AutoBackup.problem(phone))
            assertEquals(at, AutoBackup.lastCopy(phone))
            folder.heal()
            assertEquals("$p", good, folder.files.values.filter { AutoBackupRules.PART !in it.name }.map { it.name to it.bytes.toList() })
        }
        fails(Problem.SPACE) { writeLimit = 10 }
        fails(Problem.CHECK) { corrupt = true }
        fails(Problem.PERMISSION) { problem = Problem.PERMISSION }
        fails(Problem.FOLDER) { problem = Problem.FOLDER }
        fails(Problem.FOLDER) { vanishOnWrite = true }
        fails(Problem.WRITE) { noCreate = true }
        fails(Problem.CHECK) { loseOnRename = true }
        // Passato il guasto si riparte, e l'errore sparisce.
        assertTrue(run() is Outcome.Done)
        assertNull(AutoBackup.problem(phone))
        assertEquals(5, folder.files.size)
    }

    /** Chiuso da Android a meta' scrittura e senza poter togliere il file: non sembra una copia, e la volta dopo sparisce. */
    @Test fun chiusuraAMeta() {
        turnOn()
        run()
        folder.killOnWrite = true
        folder.noDelete = true
        assertEquals(Outcome.Skipped, run())
        assertNull(AutoBackup.problem(phone))
        folder.heal()
        assertEquals(1, auto().size)
        assertEquals(2, folder.files.size)
        assertTrue(folder.files.values.last().name.endsWith(".zip.part"))
        assertEquals(1, AutoBackup.pending(phone).size)
        run()
        assertEquals(2, folder.files.size)
        assertEquals(2, auto().size)
        assertTrue(AutoBackup.pending(phone).isEmpty())
    }

    @Test fun fermatoPrimaDiScrivere() {
        turnOn()
        assertEquals(Outcome.Skipped, run(stop = { true }))
        assertTrue(folder.files.isEmpty())
        assertNull(AutoBackup.problem(phone))
    }

    /** Dove non si rinomina si scrive subito col nome vero; un file rimasto a meta' si toglie solo dopo una copia buona. */
    @Test fun senzaRinominare() {
        turnOn()
        folder.canRename = false
        repeat(6) { assertTrue(run() is Outcome.Done) }
        assertEquals(5, folder.files.size)
        assertEquals(5, auto().size)
        folder.killOnZip = true
        folder.noDelete = true
        assertEquals(Outcome.Skipped, run())
        val half = folder.files.values.last { it.name.endsWith(".zip") }
        assertTrue("tagliata: il ripristino la rifiuta", runCatching { Backup.read(ByteArrayInputStream(half.bytes)) }.isFailure)
        folder.heal(); folder.canRename = false
        run()
        assertFalse(half in folder.files.values)
        assertEquals(5, folder.files.size)
        folder.files.values.forEach { Backup.read(ByteArrayInputStream(it.bytes)) }
    }

    @Test fun copieVecchieCheNonSiPossonoTogliere() {
        turnOn()
        folder.noDelete = true
        repeat(7) { assertTrue(run() is Outcome.Done) }
        assertEquals(7, folder.files.size)
        folder.noDelete = false
        run()
        assertEquals(5, folder.files.size)
    }

    /** Chi tiene la cartella non dice le misure: le copie si fanno, ma non se ne toglie nessuna. */
    @Test fun misureSconosciute() {
        turnOn()
        folder.noSizes = true
        repeat(7) { assertTrue(run() is Outcome.Done) }
        assertEquals(7, folder.files.size)
        assertEquals(Outcome.Unchanged, run(change = false))
    }

    @Test fun altraCartella() {
        turnOn()
        repeat(5) { run() }
        val b = FakeFolder("content://prova/tree/b")
        state().map["tree"] = b.tree
        repeat(6) { assertTrue(run(f = b) is Outcome.Done) }
        assertEquals("quelle nella vecchia restano", 5, folder.files.size)
        assertEquals(5, b.files.size)
        assertEquals(10, AutoBackup.copies(phone).size)
        // Stessa configurazione di prima ma in un'altra cartella: li' la copia non c'e' ancora.
        assertTrue(run(change = false, f = FakeFolder("content://prova/tree/c")) is Outcome.Done)
    }

    @Test fun contenutoDiBase() {
        assertFalse(AutoBackup.on(phone))
        assertEquals(Every.WEEK, AutoBackup.every(phone))
        assertEquals(5, AutoBackup.keep(phone))
        assertEquals(AutoBackup.Contents(addresses = true, trips = true, places = false, faults = true, refuels = true), AutoBackup.contents(phone))
        val c = AutoBackup.Contents(addresses = false, trips = false, places = false, faults = false, refuels = true)
        AutoBackup.setContents(phone, c)
        assertEquals(c, AutoBackup.contents(phone))
    }

    /** Un file finto che non e' un backup valido non arriva nella cartella. */
    @Test fun contenutoNonValido() {
        turnOn()
        val out = AutoBackup.run(phone, folder, clock, zone) { _, f -> f.writeText("PK rotto") }
        assertTrue(out is Outcome.Failed)
        assertTrue(folder.files.isEmpty())
    }

    @Test fun testiNelleCinqueLingue() {
        val all = listOf("en", "it", "fr", "de", "es").associateWith { TestStrings("strings_autobackup.xml", it).byName }
        val holders = Regex("%\\d\\$[sd]")
        for ((lang, m) in all) {
            assertEquals(lang, all["en"]!!.keys, m.keys)
            m.forEach { (k, v) -> assertEquals("$lang $k", holders.findAll(all["en"]!![k]!!).map { it.value }.toSet(), holders.findAll(v).map { it.value }.toSet()) }
        }
    }
}

/** Una cartella in memoria, con i guasti che capitano a quelle vere. */
private class FakeFolder(override val tree: String) : BackupFolder {
    class F(val id: String, var name: String, var bytes: ByteArray)
    val files = LinkedHashMap<String, F>()
    private var next = 0

    var problem: Problem? = null
    var writeLimit = Int.MAX_VALUE
    var corrupt = false
    var vanishOnWrite = false
    var noCreate = false
    var loseOnRename = false
    var killOnWrite = false
    var killOnZip = false
    var noDelete = false
    var noSizes = false
    var canRename = true

    fun heal() {
        problem = null; writeLimit = Int.MAX_VALUE; corrupt = false; vanishOnWrite = false; noCreate = false
        loseOnRename = false; killOnWrite = false; killOnZip = false; noDelete = false; canRename = true
    }

    fun put(name: String, bytes: ByteArray) = F("f${next++}", name, bytes).also { files[it.id] = it }

    override fun check() { problem?.let { throw FolderException(it) } }
    override fun stat(id: String) = files[id]?.let { FolderFile(id, it.name, if (noSizes) null else it.bytes.size.toLong()) }
    override fun list() = files.keys.map { stat(it)!! }
    override fun create(name: String): FolderFile {
        if (noCreate) throw IOException("no")
        return stat(put(name, ByteArray(0)).id)!!
    }

    override fun write(id: String, from: File, stop: () -> Boolean) {
        val b = from.readBytes()
        val f = files.getValue(id)
        if (vanishOnWrite) { problem = Problem.FOLDER; throw IOException("EIO") }
        if (killOnWrite || (killOnZip && f.name.endsWith(".zip"))) { f.bytes = b.copyOf(b.size / 2); throw CancellationException() }
        if (b.size > writeLimit) { f.bytes = b.copyOf(writeLimit); throw IOException("write failed: ENOSPC (No space left on device)") }
        f.bytes = b
        if (corrupt) f.bytes = b.copyOf().also { it[b.size / 2] = (it[b.size / 2] + 1).toByte() }
    }

    override fun read(id: String): InputStream = ByteArrayInputStream(files.getValue(id).bytes)

    override fun rename(id: String, name: String): String? {
        if (!canRename) return null
        val f = files.remove(id)!!
        if (loseOnRename) return "perso"
        return put(name, f.bytes).id // il riferimento cambia, come nella memoria del telefono
    }

    override fun delete(id: String): Boolean = !noDelete && files.remove(id) != null
}
