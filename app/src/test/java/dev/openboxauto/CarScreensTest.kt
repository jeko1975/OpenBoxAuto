package dev.openboxauto

import dev.openboxauto.car.ClockStyle
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** «Schermata diversa per ogni auto» ([CarScreens]). Auto, targa e telaio sono inventati. */
class CarScreensTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var c: FakeContext
    private val map get() = c.prefs().map

    private val vinB = "L6T000000S0000002"

    @Before fun prima() {
        trForTests = { id, args -> "testo $id ${args.joinToString()}" }
        c = FakeContext(tmp.newFolder("telefono"))
        Garage.put(c, Garage.Car(id = "a", name = "Prima", plate = "XX000XX", vin = "L6T000000S0000001"))
        Garage.put(c, Garage.Car(id = "b", name = "Seconda", plate = "YY000YY", vin = vinB))
        map += mapOf("widgets" to "clock,media", "widgets_order" to "clock,media,trip", ClockStyle.KEY to "retro",
            "favorites" to "a/b", "car_zoom" to 85, "car_dock" to true, "car_bg" to "s:mare",
            "dest_home" to "Via Inventata 1", "phone_widgets" to "clock,aw:9", "widget_size_9" to "2x2", "recents" to "x/y")
    }

    @After fun dopo() { trForTests = null }

    /** Le chiavi per auto in vigore adesso. */
    private fun screen() = map.filterKeys { CarScreens.isPerCar(it) }
    private fun copies() = map.keys.filter { it.startsWith(CarScreens.PREFIX) }.toSet()

    // ---- quali chiavi ----

    @Test fun elencoDelleChiavi() {
        for (k in listOf("widgets", "widgets_order", "widget_size_12", "start_with_widgets", "car_layout_mode", "car_layout_rows",
            "car_layout_cols", "clock_style", "obd_dash_style", "radio_tuner_style", "una_scheda_futura_style", "favorites_size", "car_bg",
            "car_accent", "car_day_night", "car_zoom", "car_render_scale", "car_large_panes", "car_dock", "favorites", "radio_favorites",
            "obd_values", "kitt_p1_app")) assertTrue(k, CarScreens.isPerCar(k))
        for (k in listOf("dest_home", "nav_app", "music_app", "temp_unit", "phone_widgets", "phone_widgets_order", "recents", "radio_country",
            "radio_last", "obd_source", "video_in_motion", "wheel_panes", "msg_alerts", "cam_on", "car_is_night", "car_night_now", "car_bg_ver",
            "garage_cars", "garage_current", "car_km_a", "trip_last", "park_lat", "fuel_price", CarScreens.KEY_ON,
            CarScreens.PREFIX + "x_style")) assertFalse(k, CarScreens.isPerCar(k))
    }

    // ---- cambio d'auto ----

    @Test fun spentaNonCambiaNiente() {
        val before = HashMap(map)
        Garage.switchTo(c, "b")
        assertEquals(before + (Garage.KEY_CURRENT to "b"), map)
    }

    @Test fun accendendoPartonoUguali() {
        val before = HashMap(map)
        CarScreens.turnOn(c)
        assertEquals(before, map - CarScreens.KEY_ON - copies())
        assertTrue(CarScreens.different(c).isEmpty())
        Garage.switchTo(c, "b")
        assertEquals(before + (Garage.KEY_CURRENT to "b"), map - CarScreens.KEY_ON - copies() - "car_night_now")
        assertEquals(setOf("car_screen_a"), copies())
    }

    @Test fun ognunaTieneLaSua() {
        CarScreens.turnOn(c)
        val a = screen()
        Garage.switchTo(c, "b")
        WidgetPrefs.setEnabled(c, listOf("speed"))
        map -= "car_dock"; map["car_layout_rows"] = 2; map["dest_home"] = "Via Finta 2"
        val b = screen()
        assertEquals(listOf("a"), CarScreens.different(c).map { it.id })
        Garage.switchTo(c, "a")
        assertEquals(a, screen())
        assertFalse("car_layout_rows" in map) // di base sull'altra auto
        assertEquals("Via Finta 2", map["dest_home"]) // comune
        Garage.switchTo(c, "b")
        assertEquals(b, screen())
        assertFalse("car_dock" in map)
    }

    @Test fun cambioDalTelaio() {
        CarScreens.turnOn(c)
        val wifi = dev.openboxauto.obd.ObdSource.parse("wifi:192.0.2.1:35000")
        map["car_zoom"] = 65
        Garage.onVinRead(c, vinB, wifi)
        assertEquals("b", Garage.current(c)?.id)
        assertEquals(85, map["car_zoom"])
        // Auto mai vista: parte dalla schermata di adesso, e le altre restano com'erano.
        Garage.onVinRead(c, "L6T000000S0000003", wifi)
        assertEquals(3, Garage.cars(c).size)
        assertEquals(85, map["car_zoom"])
        assertEquals(setOf("car_screen_a", "car_screen_b"), copies())
        Garage.switchTo(c, "a")
        assertEquals(65, map["car_zoom"])
    }

    /** La modifica e' una sola: chi legge vede tutto il prima o tutto il dopo. */
    @Test fun unaSolaScrittura() {
        CarScreens.turnOn(c)
        map["car_screen_b"] = CarScreens.Screen(mapOf("widgets" to JSONObject("""{"type":"string","value":"trip"}""")), CarScreens.PER_CAR).toJson()
        val seen = mutableListOf<Set<String>>()
        c.prefs().onCommit = { seen += it }
        Garage.switchTo(c, "b")
        val change = seen.single { "widgets" in it }
        assertTrue(change.containsAll(listOf(Garage.KEY_CURRENT, "car_screen_a", "car_screen_b", "widgets", "car_zoom", "car_bg")))
        assertEquals("trip", map["widgets"])
    }

    @Test fun copiaRovinataOMancante() {
        CarScreens.turnOn(c)
        val a = screen()
        for (bad in listOf(null, "", "{", "{}", "[]", """{"values":{}}""")) {
            if (bad == null) map -= "car_screen_b" else map["car_screen_b"] = bad
            Garage.switchTo(c, "b")
            assertEquals("copia $bad", a, screen())
            Garage.switchTo(c, "a")
            assertEquals(a, screen())
        }
    }

    @Test fun tipoSbagliatoNonEntra() {
        CarScreens.turnOn(c)
        map["car_screen_b"] = CarScreens.Screen(mapOf(
            "car_zoom" to JSONObject("""{"type":"string","value":"grande"}"""),
            "garage_cars" to JSONObject("""{"type":"string","value":"[]"}""")), CarScreens.PER_CAR).toJson()
        Garage.switchTo(c, "b")
        assertEquals(85, map["car_zoom"])
        assertEquals(2, Garage.cars(c).size)
    }

    /** Una chiave dichiarata per auto da un aggiornamento: la scelta di prima non si azzera. */
    @Test fun chiaveDiventataPerAutoDopo() {
        CarScreens.turnOn(c)
        val old = CarScreens.Screen.parse(map["car_screen_b"] as String)!!
        map["car_screen_b"] = CarScreens.Screen(old.values - "car_zoom", old.rules - "car_zoom").toJson()
        Garage.switchTo(c, "b")
        assertEquals(85, map["car_zoom"])
    }

    @Test fun misuraDeiWidgetDelTelefonoComune() {
        CarScreens.turnOn(c)
        Garage.switchTo(c, "b")
        map["widget_size_9"] = "1x1"
        Garage.switchTo(c, "a")
        assertEquals("1x1", map["widget_size_9"])
    }

    // ---- garage ----

    @Test fun togliereUnAuto() {
        Garage.put(c, Garage.Car(id = "d", name = "Terza"))
        CarScreens.turnOn(c)
        Garage.switchTo(c, "b"); map["car_zoom"] = 65
        Garage.switchTo(c, "a"); map["car_zoom"] = 75
        Garage.remove(c, "d") // non in uso
        assertEquals(75, map["car_zoom"])
        assertEquals(setOf("car_screen_b"), copies())
        Garage.remove(c, "a") // in uso: si passa all'altra, con la sua
        assertEquals("b", Garage.current(c)?.id)
        assertEquals(65, map["car_zoom"])
        assertTrue(copies().isEmpty())
        Garage.remove(c, "b")
        assertEquals(65, map["car_zoom"])
    }

    @Test fun autoAggiuntaParteDaQuellaDiAdesso() {
        CarScreens.turnOn(c)
        Garage.put(c, Garage.Car(id = "d", name = "Terza"))
        map["car_zoom"] = 65
        Garage.put(c, Garage.get(c, "d")!!.copy(tankL = 40)) // salvarla di nuovo non la cambia
        Garage.switchTo(c, "d")
        assertEquals(85, map["car_zoom"])
    }

    @Test fun copiare() {
        Garage.put(c, Garage.Car(id = "d", name = "Terza"))
        CarScreens.turnOn(c)
        map["car_zoom"] = 65; map -= "car_dock"
        CarScreens.copy(c, "a", "b") // da quella in uso
        assertEquals(listOf("d"), CarScreens.different(c).map { it.id })
        CarScreens.copy(c, "d", "a") // su quella in uso
        assertEquals(85, map["car_zoom"]); assertEquals(true, map["car_dock"])
        CarScreens.copy(c, "b", "d") // fra due non in uso
        assertEquals(85, map["car_zoom"])
        Garage.switchTo(c, "d")
        assertEquals(65, map["car_zoom"]); assertFalse("car_dock" in map)
    }

    @Test fun spegnereTieneQuellaInUso() {
        CarScreens.turnOn(c)
        Garage.switchTo(c, "b"); map["car_zoom"] = 65
        val b = screen()
        CarScreens.turnOff(c)
        assertEquals(b, screen())
        assertTrue(copies().isEmpty()); assertFalse(CarScreens.on(c))
        Garage.switchTo(c, "a")
        assertEquals(b, screen())
    }

    /** Un widget Android che serve a un'altra auto non si libera. */
    @Test fun widgetAndroidDelleAltreAuto() {
        map["widgets"] = "clock,aw:7"; map["widgets_order"] = "clock,aw:7"
        CarScreens.turnOn(c)
        WidgetPrefs.removeAndroid(c, 7)
        assertEquals(setOf(7, 9), WidgetPrefs.allAndroidIds(c))
        CarScreens.turnOff(c)
        assertEquals(setOf(9), WidgetPrefs.allAndroidIds(c))
    }

    // ---- backup ----

    private fun export() = ByteArrayOutputStream().also { Backup.export(c, it) }.toByteArray()
    private fun restore(b: ByteArray, to: FakeContext) = Backup.plan(to, Backup.read(ByteArrayInputStream(b))).also { Backup.apply(to, it) }

    @Test fun backup() {
        map["favorites"] = ""; map["car_bg"] = "img:mai_vista"
        CarScreens.turnOn(c)
        Garage.switchTo(c, "b"); map["car_zoom"] = 65; map["car_bg"] = "default"
        val file = export()
        val text = java.util.zip.ZipInputStream(ByteArrayInputStream(file)).use { it.nextEntry; it.readBytes().toString(Charsets.UTF_8) }
        for (secret in listOf("XX000XX", "YY000YY", vinB, "L6T000000S0000001")) assertFalse(secret in text)
        val other = FakeContext(tmp.newFolder("altro"))
        restore(file, other)
        assertTrue(CarScreens.on(other))
        assertEquals("b" to 65, Garage.current(other)?.id to other.prefs().map["car_zoom"])
        Garage.switchTo(other, "a")
        assertEquals(85, other.prefs().map["car_zoom"])
        assertEquals("retro", other.prefs().map[ClockStyle.KEY])
        assertNull(other.prefs().map["car_bg"]) // l'immagine non e' nel file: sfondo di base
        // Un backup fatto prima di questa funzione la spegne, senza lasciare copie.
        val old = """{"format":"openboxauto-backup","version":1,"app_version":"0.31.1","prefs":{"openbox":{"car_zoom":{"type":"int","value":75}}}}"""
        restore(old.toByteArray(), other)
        assertFalse(CarScreens.on(other))
        assertTrue(other.prefs().map.keys.none { it.startsWith(CarScreens.PREFIX) })
    }

    @Test fun backupSenzaAppNeWidgetCheQuiNonCiSono() {
        map["widgets"] = "clock,aw:7"; map["widgets_order"] = "clock,aw:7"
        CarScreens.turnOn(c)
        Garage.switchTo(c, "b")
        val other = FakeContext(tmp.newFolder("altro2"))
        assertEquals(listOf("a"), restore(export(), other).missingApps)
        Garage.switchTo(other, "a")
        assertEquals("clock", other.prefs().map["widgets"])
        assertEquals("", other.prefs().map["favorites"])
    }

    /** Chi aggiunge uno stile non deve fare niente: le chiavi degli stili nel codice finiscono tutte in "_style". */
    @Test fun stiliNelCodice() {
        val dir = listOf("src/main/java", "app/src/main/java").map(::File).first { it.isDirectory }
        val key = Regex("""const val KEY\w* = "(\w+)"""")
        val keys = dir.walkTopDown().filter { it.name.endsWith("Style.kt") }.flatMap { f -> key.findAll(f.readText()).map { it.groupValues[1] } }.toList()
        assertTrue(keys.size > 10)
        assertEquals(emptyList<String>(), keys.filterNot(CarScreens::isPerCar))
    }
}
