package dev.openboxauto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Backup da un telefono finto a un altro. Targa, telaio e indirizzi sono inventati. */
class BackupTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var old: FakeContext
    private lateinit var new: FakeContext

    @Before fun prima() {
        trForTests = { id, args -> "testo $id ${args.joinToString()}" }
        old = FakeContext(tmp.newFolder("vecchio"))
        new = FakeContext(tmp.newFolder("nuovo"))
    }

    @After fun dopo() { trForTests = null }

    private val plate = "XX000XX"
    private val vin = "L6T000000S0000001"
    private val home = "Via Inventata 1"

    private fun export(c: FakeContext, addresses: Boolean = true) =
        ByteArrayOutputStream().also { Backup.export(c, it, addresses) }.toByteArray()

    private fun json(zip: ByteArray): String = ZipInputStream(ByteArrayInputStream(zip)).use { it.nextEntry; it.readBytes().toString(Charsets.UTF_8) }

    private fun read(b: ByteArray) = Backup.read(ByteArrayInputStream(b))

    private fun restore(b: ByteArray, to: FakeContext = new): Backup.Plan = Backup.plan(to, read(b)).also { Backup.apply(to, it) }

    private fun zip(vararg files: Pair<String, ByteArray>) = ByteArrayOutputStream().also { o ->
        ZipOutputStream(o).use { z -> files.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
    }.toByteArray()

    /** File come quello vero, con le preferenze [prefs] (JSON) e i campi [extra]. */
    private fun file(prefs: String = "{}", version: Any = 1, format: String = Backup.FORMAT, extra: String = "") =
        """{"format":"$format","version":$version,"app_version":"9.9.9"$extra,"prefs":$prefs}"""

    // ---- andata e ritorno ----

    @Test fun andataERitorno() {
        old.prefs().map += mapOf("stringa" to "a \"b\"\n\u00e8 \u20ac", "intero" to -5, "lungo" to 9_007_199_254_740_993L,
            "virgola" to 1.85f, "si" to true, "no" to false, "insieme" to setOf("x", "y"), "vuota" to "")
        old.prefs("openbox_alerts").map["soglia"] = 3
        new.prefs().map += mapOf("solo_qui" to "via", "si" to false)
        new.prefs("openbox_altro").map["resta"] = 1
        val plan = restore(export(old))
        assertEquals(old.prefs().map, new.prefs().map - "car_bg_ver")
        assertEquals(3, new.prefs("openbox_alerts").map["soglia"])
        assertEquals(1, new.prefs("openbox_altro").map["resta"]) // il file non ne parla
        assertEquals(9, plan.settings)
        assertEquals(BuildConfig.VERSION_NAME, plan.appVersion)
        assertTrue(plan.created != null)
    }

    @Test fun immagineDiSfondo() {
        val img = byteArrayOf(1, 2, 3)
        dev.openboxauto.car.CarTheme.imageFileOf(old, "img1").also { it.parentFile?.mkdirs() }.writeBytes(img)
        old.prefs().map["car_bg"] = "img:img1"
        val plan = restore(export(old))
        assertFalse(plan.backgroundLost)
        assertArrayEquals(img, dev.openboxauto.car.CarTheme.imageFileOf(new, "img1").readBytes())
        assertEquals("img:img1", new.prefs().map["car_bg"])
        // Senza l'immagine nel file lo sfondo torna quello predefinito.
        val lost = file("""{"openbox":{"car_bg":{"type":"string","value":"img:mai_vista"}}}""").toByteArray()
        assertTrue(restore(lost).backgroundLost)
        assertNull(new.prefs().map["car_bg"])
    }

    // ---- riservatezza ----

    @Test fun targaETelaioMaiNelFile() {
        Garage.put(old, Garage.Car(id = "a", name = "Prova", plate = plate, vin = vin, tankL = 45))
        old.prefs().map["obd_seen_faults_$vin"] = setOf("P0420")
        old.prefs().map += mapOf("park_lat" to "40.0", "park_addr" to home, "trip_last" to "1;2", "fuel_trip" to "{}")
        val text = json(export(old))
        for (secret in listOf(plate, vin, home, "park_", "trip_last", "fuel_trip")) assertFalse(secret, secret in text)
        // Telaio della prima versione, prima che il garage lo sposti.
        val first = FakeContext(tmp.newFolder("primo")).also { it.prefs().map["obd_vin"] = vin }
        assertFalse(vin in json(export(first)))
        // Il resto dell'auto c'e'; sullo stesso telefono targa e telaio restano i suoi.
        val b = export(old)
        restore(b)
        assertEquals(Garage.Car(id = "a", name = "Prova", tankL = 45), Garage.cars(new).single())
        restore(b, old)
        assertEquals(plate to vin, Garage.cars(old).single().let { it.plate to it.vin })
    }

    // ---- diario dei viaggi ----

    private val trip = TripRecord(start = 1_000_000, end = 2_800_000, drivingMs = 1_500_000, meters = 20_000.0, maxKmh = 90f,
        carId = "a", carName = "Prova", liters = 1.25, fuelMeters = 19_000.0, pricePerLiter = 1.7, currency = "EUR",
        tag = TripTag.WORK, from = "Partenza Inventata", to = "Arrivo Inventato", note = "Nota di prova")

    private fun withTrips(trips: List<TripRecord>, places: Boolean = false) =
        ByteArrayOutputStream().also { Backup.export(old, it, trips = trips, places = places) }.toByteArray()

    @Test fun diarioNelFile() {
        val bare = trip.copy(liters = null, fuelMeters = 0.0, pricePerLiter = null, currency = null, carId = null, carName = null, tag = TripTag.NONE, note = null)
        assertEquals(listOf(trip, bare), read(withTrips(listOf(trip, bare), places = true)).trips)
        assertTrue(read(export(old)).trips.isEmpty())
    }

    @Test fun tariffeERegolaDelLavoro() {
        val rates = mapOf("a" to TripRate("0.4375".toBigDecimal(), "EUR", false))
        val rule = TripRule(true, "a", setOf(java.time.DayOfWeek.MONDAY), 480, 1080)
        TripRates.set(old, "a", rates["a"])
        TripRule.set(old, rule)
        restore(export(old))
        assertEquals(rates, TripRates.all(new))
        assertEquals(rule, TripRule.get(new))
    }

    @Test fun diarioDiUnBackupDiPrima() {
        // Una riga come la scriveva la 0.26.0: etichetta si', nota no.
        val a = org.json.JSONArray("""[{"start":1000000,"end":2800000,"driving":1500000,"meters":20000,"max":90,"fuelMeters":0,"tag":"work"}]""")
        val t = TripStore.fromJson(a).single()
        assertEquals(TripTag.WORK, t.tag)
        assertNull(t.note)
    }

    @Test fun luoghiDelDiarioSoloSeChiesti() {
        val b = withTrips(listOf(trip))
        assertEquals(trip.copy(from = null, to = null), read(b).trips.single())
        val all = ZipInputStream(ByteArrayInputStream(b)).use { z -> generateSequence { z.nextEntry }.map { z.readBytes().toString(Charsets.UTF_8) }.joinToString() }
        assertFalse("Inventat" in all)
    }

    @Test fun diarioTagliatoORotto() {
        val cut = file(extra = ""","trips":2""").toByteArray()
        assertThrows(Backup.BadFile::class.java) { read(zip("openboxauto-backup.json" to cut)) }
        val rows = """[{"start":5,"end":1,"driving":90000,"meters":9000},{"meters":"x"},7]""".toByteArray()
        assertTrue(read(zip("openboxauto-backup.json" to cut, "trips.json" to rows)).trips.isEmpty())
    }

    @Test fun interruttoreDeiLuoghiNonPassa() {
        old.prefs().map += mapOf(TripLog.KEY_ON to false, TripLog.KEY_PLACES to true)
        restore(export(old))
        assertEquals(false, new.prefs().map[TripLog.KEY_ON])
        assertFalse(TripLog.placesOn(new))
    }

    // ---- rifornimenti ----

    private val fill = Refuel(id = "r1", at = 1_000_000, liters = 40.5, pricePerLiter = 1.759, total = 71.24, currency = "EUR", km = 12_345.0,
        kmGuess = true, missedBefore = true, fuel = "diesel", edited = 7)

    private fun withRefuels(list: Map<String, List<Refuel>>) =
        ByteArrayOutputStream().also { Backup.export(old, it, refuels = list) }.toByteArray()

    @Test fun rifornimentiNelFile() {
        val bare = Refuel(id = "r2", at = 2_000_000, liters = 10.0, full = false)
        assertEquals(mapOf("a" to listOf(fill, bare)), read(withRefuels(mapOf("a" to listOf(fill, bare)))).refuels)
        assertTrue(read(export(old)).refuels.isEmpty())
    }

    /** Si uniscono a quelli del telefono, e solo per le auto che nel garage ci sono. */
    @Test fun rifornimentiUniti() {
        Garage.put(old, Garage.Car(id = "a", name = "Prova"))
        old.prefs().map += mapOf(Refuels.FIX_PREFIX + "a" to true, Refuels.FACTOR_PREFIX + "a" to 0.8f, RefuelReminder.LEVEL_PREFIX + "a" to "50;1",
            RefuelReminder.KEY_PENDING to "x", RefuelReminder.KEY_ON to true)
        Refuels.put(new, "a", fill.copy(liters = 41.0), now = 9)
        Refuels.put(new, "a", fill.copy(id = "qui"), now = 9)
        val plan = restore(withRefuels(mapOf("a" to listOf(fill, fill.copy(id = "r3")), "tolta" to listOf(fill), "../fuori" to listOf(fill))))
        assertEquals(4, plan.refuels)
        assertEquals(mapOf("r1" to 41.0, "qui" to 40.5, "r3" to 40.5), Refuels.load(new, "a").associate { it.id to it.liters })
        assertEquals(setOf("a"), Refuels.all(new).keys)
        assertEquals(true, new.prefs().map[Refuels.FIX_PREFIX + "a"])
        assertEquals(true, new.prefs().map[RefuelReminder.KEY_ON])
        // Stato del telefono vecchio: non passa, e il fattore si ricalcola (qui i pieni non bastano).
        for (k in listOf(Refuels.FACTOR_PREFIX + "a", RefuelReminder.LEVEL_PREFIX + "a", RefuelReminder.KEY_PENDING)) assertFalse(k, k in new.prefs().map)
    }

    @Test fun rifornimentiTagliatiORotti() {
        val cut = file(extra = ""","refuels":2""").toByteArray()
        assertThrows(Backup.BadFile::class.java) { read(zip("openboxauto-backup.json" to cut)) }
        val rows = """{"a":[{"at":5},7],"b":"x"}""".toByteArray()
        assertTrue(read(zip("openboxauto-backup.json" to cut, "refuels.json" to rows)).refuels.values.all { it.isEmpty() })
    }

    /** Un garage illeggibile resta fuori intero: potrebbe contenere targa e telaio. */
    @Test fun garageIlleggibile() {
        old.prefs().map[Garage.KEY_CARS] = """[{"id":"a","plate":"$plate","vin":"$vin" """
        json(export(old)).let { assertFalse(plate in it); assertFalse(vin in it) }
    }

    @Test fun indirizziSoloSeSiVuole() {
        old.prefs().map += mapOf("dest_home" to home, "dest_work" to "Via Inventata 2", "altro" to 1)
        new.prefs().map["dest_home"] = "Casa nuova"
        assertTrue(Backup.hasAddresses(old))
        val without = export(old, addresses = false)
        assertFalse("Inventata" in json(without))
        assertTrue(restore(without).addressesKept)
        assertEquals("Casa nuova", new.prefs().map["dest_home"])
        assertEquals(1, new.prefs().map["altro"])
        restore(export(old, addresses = true))
        assertEquals(home, new.prefs().map["dest_home"])
    }

    /** Dove e' parcheggiata l'auto e gli altri stati del telefono restano i suoi, qualunque cosa dica il file. */
    @Test fun loStatoNonSiTocca() {
        new.prefs().map += mapOf("park_lat" to "1", "trip_last" to "qui")
        restore(file("""{"openbox":{"park_lat":{"type":"string","value":"9"},"trip_last":{"type":"string","value":"la'"}}}""").toByteArray())
        assertEquals("1", new.prefs().map["park_lat"])
        assertEquals("qui", new.prefs().map["trip_last"])
    }

    // ---- file che non vanno ----

    @Test fun versionePiuNuova() {
        val e = assertThrows(Backup.BadFile::class.java) { read(file(version = 2).toByteArray()) }
        assertTrue("9.9.9" in e.message!!) // dice da quale versione dell'app viene
        assertThrows(Backup.BadFile::class.java) { read(zip("openboxauto-backup.json" to file(version = 99).toByteArray())) }
        for (v in listOf(0, -1, "\"x\"", "null")) assertThrows("$v", Backup.BadFile::class.java) { read(file(version = v).toByteArray()) }
    }

    @Test fun nonEUnBackup() {
        for (s in listOf("", " ", "ciao", "[]", "{", "{}", "null", file(format = "altro"), file(prefs = "[]"), file(prefs = "null"), "PK", "PK\u0003\u0004")) {
            assertThrows(s, Exception::class.java) { read(s.toByteArray()) }
        }
        assertThrows(Backup.BadFile::class.java) { read(zip("altro.txt" to byteArrayOf(1))) }
        assertThrows(Backup.BadFile::class.java) { read(zip()) }
        read("\uFEFF\n${file()}".toByteArray()) // il solo JSON estratto e salvato da un editor
    }

    /** Un file tagliato in qualunque punto si rifiuta o si legge intero: mai a meta'. */
    @Test fun fileTagliato() {
        dev.openboxauto.car.CarTheme.imageFileOf(old, "img1").also { it.parentFile?.mkdirs() }.writeBytes(ByteArray(500) { it.toByte() })
        old.prefs().map["chiave"] = "valore"
        val whole = export(old)
        for (n in 0 until whole.size step 7) {
            val p = runCatching { read(whole.copyOf(n)) }.getOrNull() ?: continue
            assertEquals("tagliato a $n", 500, p.images["img1"]?.size)
        }
        // Il solo JSON, tirato fuori dallo zip, si legge anche se elenca immagini che non ha.
        assertTrue(read(json(whole).toByteArray()).images.isEmpty())
    }

    /** Nomi che escono dalla cartella delle immagini o chiavi di altri file: si ignorano. */
    @Test fun nomiOstili() {
        val evil = byteArrayOf(9)
        val b = zip("openboxauto-backup.json" to file("""{"openbox":{},"service_starter":{"paired":{"type":"boolean","value":true}},
            "../openbox":{"x":{"type":"int","value":1}},"openbox/../x":{"x":{"type":"int","value":1}}}""").toByteArray(),
            "car_bg/../../fuori.jpg" to evil, "car_bg/a/b.jpg" to evil, "../fuori.jpg" to evil, "/fuori.jpg" to evil,
            "kitt_sounds/../fuori" to evil, "kitt_sounds/sconosciuto" to evil)
        val before = tmp.root.walk().filter { it.isFile }.map { it.path }.toSet()
        read(b).let { assertTrue(it.images.isEmpty()); assertTrue(it.sounds.isEmpty()) }
        restore(b)
        // Scritti dal ripristino: le impostazioni e l'annullamento dei profili, che non vale piu'.
        val ours = listOf("openbox", "setup_guide").map { File(tmp.root, "nuovo/shared_prefs/$it.xml").path }.toSet()
        assertEquals(emptySet<String>(), tmp.root.walk().filter { it.isFile }.map { it.path }.toSet() - before - ours)
        assertFalse("paired" in new.prefs("service_starter").map)
    }

    /** Bomba zip: ci si ferma al limite, anche se il contenuto gonfiato sta in una voce che non si usa. */
    @Test fun fileCheSiGonfia() {
        fun bomb(name: String): InputStream {
            val o = ByteArrayOutputStream()
            ZipOutputStream(o).use { z ->
                z.putNextEntry(ZipEntry(name))
                val block = ByteArray(1024 * 1024)
                repeat(60) { z.write(block) }
                z.closeEntry()
                z.putNextEntry(ZipEntry("openboxauto-backup.json")); z.write(file().toByteArray()); z.closeEntry()
            }
            return ByteArrayInputStream(o.toByteArray())
        }
        assertThrows(Backup.BadFile::class.java) { Backup.read(bomb("car_bg/grande.jpg")) }
        assertThrows(Backup.BadFile::class.java) { Backup.read(bomb("voce_ignorata.bin")) }
    }

    /** Valori rovinati: si saltano, e quelli buoni entrano. */
    @Test fun valoriRovinati() {
        restore(file("""{"openbox":{"a":{"type":"boh","value":1},"b":5,"c":null,"d":{"type":"set"},
            "buono":{"type":"int","value":7}},"openbox_x":[1]}""").toByteArray())
        assertEquals(mapOf<String, Any>("buono" to 7), new.prefs().map - "car_bg_ver")
    }

    /** Una chiave col tipo sbagliato farebbe chiudere l'app a ogni avvio (ClassCastException). */
    @Test fun tipoSbagliato() {
        WheelKeysPrefs.set(new)
        restore(file("""{"openbox":{"wheel_panes":{"type":"string","value":"si"},"car_accent":{"type":"int","value":3}}}""").toByteArray())
        assertFalse(WheelKeys.enabled(new))
        assertEquals(3, new.prefs().map["car_accent"])
    }

    private object WheelKeysPrefs { fun set(c: FakeContext) { c.prefs().map["wheel_panes"] = true } }

    /** App e widget Android che su questo telefono non ci sono. */
    @Test fun appEWidgetCheMancano() {
        old.prefs().map += mapOf("favorites" to "org.app/org.app.Main\norg.b/org.b.Main", "widgets" to "clock,aw:12,fuel", "widget_size_12" to "2x1")
        val b = JSONObject(json(export(old))).put("android_widgets",
            org.json.JSONArray("""[{"id":12,"provider":"org.w/org.w.P","label":"Un widget"}]""")).toString().toByteArray()
        val plan = restore(b)
        assertEquals(listOf("org.app", "org.b"), plan.missingApps)
        assertEquals(listOf("Un widget"), plan.widgetsToAdd)
        assertEquals("clock,fuel", new.prefs().map["widgets"])
        assertEquals("", new.prefs().map["favorites"])
        assertNull(new.prefs().map["widget_size_12"])
        assertNotEquals(0, plan.missingPermissions.size)
    }
}
