package dev.openboxauto

import dev.openboxauto.TempUnit.CELSIUS
import dev.openboxauto.TempUnit.FAHRENHEIT
import dev.openboxauto.drive.DriveAlerts
import dev.openboxauto.drive.TempSource
import dev.openboxauto.obd.FreezePid
import dev.openboxauto.obd.ObdAlert
import dev.openboxauto.obd.ObdAlertKind
import dev.openboxauto.obd.ObdAlerts
import dev.openboxauto.obd.ObdDiagInfo
import dev.openboxauto.obd.ObdLimits
import dev.openboxauto.obd.ObdPid
import dev.openboxauto.obd.ObdRecCsv
import dev.openboxauto.obd.ObdRecFile
import dev.openboxauto.obd.SelfTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Locale

/** Gradi Celsius e Fahrenheit: si converte solo quello che si mostra. */
class TemperatureTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var ctx: FakeContext
    private val locale = Locale.getDefault()

    @Before fun prima() {
        ctx = FakeContext(tmp.newFolder())
        Locale.setDefault(Locale.ITALY)
        trForTests = { id, args -> "t$id" + args.joinToString("") { " $it" } }
    }

    @After fun dopo() { Temperature.forTests = null; trForTests = null; Locale.setDefault(locale) }

    // ---- conversione e arrotondamenti ----

    @Test fun conversione() {
        for ((c, f) in listOf(-40.0 to -40, 0.0 to 32, 3.0 to 37, 37.0 to 99, 100.0 to 212, 110.0 to 230, 950.0 to 1742)) {
            assertEquals(f, FAHRENHEIT.whole(c))
            assertEquals("$f °F", FAHRENHEIT.text(c))
            assertEquals(c, CELSIUS.from(c), 0.0)
        }
        assertEquals("100 °C", CELSIUS.text(100.0))
    }

    @Test fun arrotondamenti() {
        assertEquals("99,5 °F", FAHRENHEIT.text(37.5, 1))
        assertEquals("99,3", FAHRENHEIT.number(37.4, 1))
        // Si arrotonda dopo la conversione: 20,6 °C sono 69 °F, non i 70 di 21 °C.
        assertEquals("69°", FAHRENHEIT.degrees(20.6))
        // Mai «-0».
        assertEquals("0 °F", FAHRENHEIT.text(-17.9))
        assertEquals("0 °C", CELSIUS.text(-0.3))
        assertEquals("0,0 °C", CELSIUS.text(-0.04, 1))
        assertEquals("-1 °F", FAHRENHEIT.text(-18.2))
    }

    @Test fun gradoPiuVicino() {
        for ((c, n) in listOf(5.8 to 6, 5.5 to 6, 5.4 to 5, 0.5 to 1, 0.4 to 0, -0.4 to 0, -0.5 to 0, -0.7 to -1, -3.6 to -4, -10.4 to -10, -10.5 to -10, -10.6 to -11))
            assertEquals("$c", "$n°", CELSIUS.degrees(c))
        assertEquals("48°", FAHRENHEIT.degrees(8.7))
        assertEquals("31°", FAHRENHEIT.degrees(-0.7))
    }

    /** Meteo, avvisi e voce dicono lo stesso numero, anche sul mezzo grado e sotto zero. */
    @Test fun unSoloArrotondamento() {
        trForTests = { _, args -> args.joinToString(" ") }
        for (u in TempUnit.entries) for (i in -450..1300) {
            val c = i / 10.0
            val n = u.whole(c).toString()
            assertEquals("$c", "$n°", u.degrees(c))
            assertEquals("$c", "$n ${u.symbol}", u.text(c))
            assertEquals("$c", "$n ${u.symbol}", ObdAlerts.value(ObdAlert(ObdAlertKind.ICE, c, source = TempSource.WEATHER), u))
            assertEquals("$c", n, u.spoken(c))
        }
    }

    /** Minima e massima non si spezzano: nessun punto in cui andare a capo, neanche sotto zero. */
    @Test fun minimaEMassimaInsieme() {
        for (u in TempUnit.entries) for ((min, max) in listOf(27.0 to 29.0, -8.6 to -5.9, -30.0 to 45.0)) {
            val s = u.range(min, max)
            assertEquals("${u.degrees(min)}/${u.degrees(max)}", s.replace("\u2060", ""))
            assertEquals("\u2060/\u2060", s.substring(s.indexOf('/') - 1, s.indexOf('/') + 2))
            assertEquals(false, s.any { it.isWhitespace() })
        }
    }

    /** Un margine di 5 °C sono 9 °F, non 41: resta nel calcolo e non passa dalla conversione. */
    @Test fun leDifferenzeNonPrendonoI32() {
        val limits = ObdLimits(coolant = 110.0)
        fun first(l: ObdLimits.Level) = (90..130).first { limits.level(ObdPid.COOLANT, it.toDouble(), null) == l }.toDouble()
        val near = first(ObdLimits.Level.ATTENTION)
        val alarm = first(ObdLimits.Level.ALARM)
        assertEquals(ObdLimits.COOLANT_NEAR, alarm - near, 0.0)
        assertEquals(9.0, FAHRENHEIT.from(alarm) - FAHRENHEIT.from(near), 1e-9)
    }

    // ---- scelta automatica ----

    @Test fun automaticaPerPaese() {
        fun of(tag: String) = Temperature.of(Locale.forLanguageTag(tag))
        for (t in listOf("en-US", "es-US", "en-PR", "en-BS", "en-LR")) assertEquals(t, FAHRENHEIT, of(t))
        for (t in listOf("it-IT", "en-GB", "en-IE", "en-CA", "en-AU", "de-DE", "fr-FR", "es-MX", "en", "es")) assertEquals(t, CELSIUS, of(t))
    }

    /** Preferenze regionali di Android 14: vincono sul paese. */
    @Test fun preferenzaDiAndroid() {
        fun of(tag: String) = Temperature.of(Locale.forLanguageTag(tag))
        assertEquals(CELSIUS, of("en-US-u-mu-celsius"))
        assertEquals(FAHRENHEIT, of("it-IT-u-mu-fahrenhe"))
        assertEquals(FAHRENHEIT, of("en-GB-u-fw-mon-mu-fahrenhe"))
        assertEquals(CELSIUS, of("it-IT-u-mu-kelvin"))
        assertEquals(FAHRENHEIT, of("en-US-u-fw-mon"))
    }

    @Test fun laSceltaVinceSulPaese() {
        assertEquals(CELSIUS, Temperature.unit(ctx))
        assertEquals(Temperature.Choice.AUTO, Temperature.choice(ctx))
        Locale.setDefault(Locale.US)
        assertEquals(FAHRENHEIT, Temperature.unit(ctx))
        Temperature.setChoice(ctx, Temperature.Choice.CELSIUS)
        assertEquals(CELSIUS, Temperature.unit(ctx))
        Locale.setDefault(Locale.ITALY)
        Temperature.setChoice(ctx, Temperature.Choice.FAHRENHEIT)
        assertEquals(FAHRENHEIT, Temperature.unit(ctx))
        ctx.prefs().map[Temperature.KEY] = "boh" // un backup di un'altra versione
        assertEquals(CELSIUS, Temperature.unit(ctx))
    }

    // ---- soglie ----

    private fun unit(c: Temperature.Choice) = Temperature.setChoice(ctx, c)

    @Test fun soglieAvantiEIndietro() {
        ObdAlerts.set(ctx, ObdAlerts.Setting.COOLANT, 105.0)
        DriveAlerts.setIceLimit(ctx, 1.0)
        val before = ctx.prefs().map - Temperature.KEY
        repeat(3) {
            for (c in Temperature.Choice.entries) {
                unit(c)
                // La soglia salvata e' fra le proposte, tale e quale, una volta sola.
                assertEquals(1, ObdAlerts.choices(ctx, ObdAlerts.Setting.COOLANT).count { it == 105.0 })
                assertEquals(1, DriveAlerts.iceChoices(ctx).count { it == 1.0 })
            }
        }
        assertEquals(before, ctx.prefs().map - Temperature.KEY)
    }

    @Test fun passiDelleSoglie() {
        fun coolant() = ObdAlerts.choices(ctx, ObdAlerts.Setting.COOLANT)
        fun ice() = DriveAlerts.iceChoices(ctx)
        assertEquals(listOf(100.0, 105.0, 110.0, 115.0, 120.0), coolant())
        assertEquals(listOf(0.0, 1.0, 2.0, 3.0, 4.0, 5.0), ice())
        assertEquals("110 °C", CELSIUS.limit(110.0))
        unit(Temperature.Choice.FAHRENHEIT)
        assertEquals(listOf(210, 220, 230, 240, 250), coolant().map(FAHRENHEIT::whole))
        assertTrue(ObdAlerts.Setting.COOLANT.default in coolant())
        assertEquals(listOf(32, 34, 36, 37, 38, 40), ice().map(FAHRENHEIT::whole)) // 37 e' quella di base, 3 °C
        assertTrue(DriveAlerts.ICE_DEFAULT in ice())
        // Le altre soglie non sono temperature.
        assertEquals(ObdAlerts.Setting.FUEL.choices, ObdAlerts.choices(ctx, ObdAlerts.Setting.FUEL))
    }

    @Test fun sceltaInFahrenheitRilettaUguale() {
        unit(Temperature.Choice.FAHRENHEIT)
        for (v in ObdAlerts.choices(ctx, ObdAlerts.Setting.COOLANT)) {
            ObdAlerts.set(ctx, ObdAlerts.Setting.COOLANT, v)
            assertEquals(v, ObdAlerts.limit(ctx, ObdAlerts.Setting.COOLANT), 0.0)
        }
        for (v in DriveAlerts.iceChoices(ctx)) {
            DriveAlerts.setIceLimit(ctx, v)
            assertEquals(v, DriveAlerts.iceLimit(ctx), 0.0)
        }
        assertEquals("104,5 °C", CELSIUS.limit(TempUnit.fahrenheitLimit(220)))
        assertEquals("220 °F", FAHRENHEIT.limit(TempUnit.fahrenheitLimit(220)))
    }

    /** I sensori danno gradi Celsius interi: sopra o sotto la soglia deve dirlo anche il numero mostrato. */
    @Test fun sogliaENumeroMostratoConcordano() {
        for (f in -10..300) {
            val limit = TempUnit.fahrenheitLimit(f)
            assertEquals(f, FAHRENHEIT.whole(limit))
            for (c in -40..150) {
                assertEquals("$c °C da $f °F in su", FAHRENHEIT.whole(c.toDouble()) >= f, c >= limit)
                assertEquals("$c °C da $f °F in giu'", FAHRENHEIT.whole(c.toDouble()) <= f, c <= limit)
            }
        }
    }

    // ---- cosa si mostra ----

    @Test fun valoriOBD() {
        val temperatures = ObdPid.entries.filter { it.temperature }.toSet()
        assertTrue(temperatures.containsAll(setOf(ObdPid.COOLANT, ObdPid.INTAKE, ObdPid.OIL, ObdPid.AMBIENT, ObdPid.CATALYST, ObdPid.PSA_BATTERY_TEMP)))
        Temperature.forTests = FAHRENHEIT
        for (p in temperatures) assertTrue(p.name, p.text(100.0).startsWith("212") && p.text(100.0).endsWith(" °F"))
        assertEquals("100", ObdPid.SPEED.format(100.0))
        assertEquals("194 °F", FreezePid.rows(mapOf(0x05 to listOf(130))).single().second)
        Temperature.forTests = CELSIUS
        assertEquals("100 °C", ObdPid.COOLANT.text(100.0))
        assertEquals("90 °C", FreezePid.rows(mapOf(0x05 to listOf(130))).single().second)
    }

    /** Mode 06, unita' 16: decimi di grado da -40. L'esito resta sui numeri grezzi. */
    @Test fun proveInterneDellaCentralina() {
        val t = SelfTest("7E8", 0x21, 0x80, 0x16, 6400, 1400, 9400)
        fun shown() = ObdDiagInfo.values(t).substringAfter(' ')
        assertEquals("600,0 °C 100,0 900,0", shown())
        Temperature.forTests = FAHRENHEIT
        assertEquals("1112,0 °F 212,0 1652,0", shown())
        assertEquals(600.0, t.scaled(t.value)!!, 1e-9)
        assertEquals(SelfTest.Result.PASSED, t.result)
        // Un angolo («°») non e' una temperatura.
        assertEquals("10,00 ° 0,00 20,00", ObdDiagInfo.values(SelfTest("7E8", 0x35, 0x80, 0x1C, 1000, 0, 2000)).substringAfter(' '))
    }

    @Test fun avvisi() {
        val hot = ObdAlert(ObdAlertKind.COOLANT, 113.0)
        val ice = ObdAlert(ObdAlertKind.ICE, 2.0, source = TempSource.CAR)
        assertEquals("113 °C", ObdAlerts.value(hot))
        Temperature.forTests = FAHRENHEIT
        assertEquals("235 °F", ObdAlerts.value(hot))
        assertEquals("36 °F", ObdAlerts.value(ice))
        // Nel registro restano in Celsius.
        assertEquals("113 °C", ObdAlerts.value(hot, CELSIUS))
        assertEquals("2 °C", ObdAlerts.value(ice, CELSIUS))
        assertEquals("11,6 " + ObdPid.VOLTAGE.unit, ObdAlerts.value(ObdAlert(ObdAlertKind.VOLT_LOW_ON, 11.6)))
    }

    @Test fun aVoce() {
        for ((lang, c, f) in listOf(Triple("it", "110 gradi", "230 gradi Fahrenheit"), Triple("en", "110 degrees", "230 degrees Fahrenheit"),
            Triple("fr", "110 degrés", "230 degrés Fahrenheit"), Triple("de", "110 Grad", "230 Grad Fahrenheit"), Triple("es", "110 grados", "230 grados Fahrenheit"))) {
            TestStrings("strings_temperature.xml", lang).install()
            assertEquals(c, CELSIUS.spoken(110.0))
            assertEquals(f, FAHRENHEIT.spoken(110.0))
            // Le frasi di K.I.T.T. ricevono i gradi gia' scritti.
            val kitt = TestStrings("strings_kitt.xml", lang)
            for (id in listOf(R.string.kitt_say_coolant, R.string.kitt_say_oil, R.string.kitt_say_oil_coolant, R.string.kitt_say_catalyst))
                assertTrue(kitt.get(id, arrayOf(f)).endsWith("$f."))
        }
    }

    // ---- file: sempre Celsius ----

    @Test fun ilCsvRestaInCelsius() {
        fun csv() = StringBuilder().also { out ->
            val s = ObdRecFile.Series(0x05, longArrayOf(0), doubleArrayOf(100.0))
            ObdRecCsv.write(ObdRecFile.Recording(ObdRecFile.Header(1_798_000_000_000, "a"), mapOf(0x05 to s), emptyList(), emptyList(), 0), out,
                Locale.ITALY, java.time.ZoneId.of("Europe/Rome"), listOf("a", "b", "c", "d"), { ObdPid.of(it)!!.fileLabel }, { 0 })
        }.toString()
        Temperature.forTests = CELSIUS
        val before = csv()
        assertTrue(before, before.contains(" (°C);") && before.contains(";100;"))
        Temperature.forTests = FAHRENHEIT
        assertEquals(before, csv())
    }

    /** «°C» e «°F» si scrivono solo in [TempUnit]: altrove, a parte i commenti, sfuggirebbero alla scelta. */
    @Test fun nessunGradoScrittoAMano() {
        val main = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
        val found = main.walk().filter { it.extension in setOf("kt", "xml") && it.name != "Temperature.kt" }.flatMap { f ->
            f.readLines().map { it.trim() }.filter { !it.startsWith("*") && !it.startsWith("/*") && !it.startsWith("<!--") }
                .map { it.substringBefore("//").substringBefore("/**") }
                .filter { "°C" in it || "°F" in it || Regex("""(?:toInt|roundToInt)\(\)\}°""").containsMatchIn(it) }.map { "${f.name}: $it" }
        }.toList()
        assertEquals(emptyList<String>(), found)
    }
}
