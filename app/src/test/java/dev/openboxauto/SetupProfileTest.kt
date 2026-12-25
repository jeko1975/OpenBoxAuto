package dev.openboxauto

import dev.openboxauto.drive.DriveAlerts
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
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

/** Profili del primo avvio: cosa cambiano, cosa no, quando chiedono e come si annullano. */
class SetupProfileTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var phone: FakeContext

    @Before fun prima() {
        trForTests = { id, args -> "testo $id ${args.joinToString()}" }
        phone = FakeContext(tmp.newFolder("telefono"))
    }

    @After fun dopo() { trForTests = null }

    private val guide get() = phone.prefs("setup_guide").map

    /** Guida aperta su un'installazione nuova. */
    private fun firstRun() { guide["first_run"] = true }

    private fun use(p: SetupProfile) = SetupProfiles.change(phone, p).also { SetupProfiles.apply(phone, p, it) }
    private fun undo() = SetupProfiles.undoChange(phone, SetupProfiles.undo(phone)!!).also { SetupProfiles.undo(phone, it) }
    private fun cards() = WidgetPrefs.enabledIds(phone)
    private fun cards(vararg ids: String) = WidgetPrefs.setLayout(phone,
        ids.map { it to true } + WidgetPrefs.all.map { it.id }.filter { it !in ids }.map { it to false })

    // ---- contenuto ----

    @Test fun ogniProfiloContieneQuelloPrima() {
        val (a, b, c) = SetupProfile.entries
        assertTrue(b.cards.containsAll(a.cards) && c.cards.containsAll(b.cards))
        assertTrue(b.alerts.containsAll(a.alerts) && c.alerts.containsAll(b.alerts))
    }

    @Test fun leSchedeEsistono() = SetupProfile.entries.forEach { p ->
        assertTrue(p.cards.all { id -> WidgetPrefs.all.any { it.id == id } })
        assertEquals(p.cards.distinct(), p.cards)
    }

    /** Quello che chiede internet pesante o un altro servizio non si accende con un profilo. */
    @Test fun maiDistributoriNeDomotica() = SetupProfile.entries.forEach { p ->
        assertFalse("stations" in p.cards)
        assertFalse(WidgetPrefs.SMART_HOME in p.cards)
        assertFalse(WidgetPrefs.CALLS in p.cards)
    }

    @Test fun permessi() {
        val base = listOf(ProfilePermission.LOCATION, ProfilePermission.NOTIFICATIONS)
        assertEquals(base, ProfilePermission.of(SetupProfile.ESSENTIAL, nearby = true))
        assertEquals(base, ProfilePermission.of(SetupProfile.CAR_OBD, nearby = false))
        assertEquals(base + ProfilePermission.NEARBY, ProfilePermission.of(SetupProfile.CAR_OBD, nearby = true))
    }

    // ---- installazione nuova ----

    @Test fun nuovaSiApplicaSenzaChiedere() {
        firstRun()
        SetupProfile.entries.forEach { p ->
            assertFalse(SetupProfiles.mustAsk(phone, SetupProfiles.change(phone, p)))
            use(p)
            assertEquals(p.cards, cards())
            assertEquals(p, SetupProfiles.current(phone))
        }
    }

    /** Provati tutti, «Scelgo io» torna a com'era prima del primo. */
    @Test fun nuovaSiTornaAllInizio() {
        firstRun()
        val start = cards()
        SetupProfile.entries.forEach { use(it) }
        undo()
        assertEquals(start, cards())
        assertNull(SetupProfiles.undo(phone))
        assertTrue(SetupProfiles.fresh(phone))
    }

    @Test fun nuovaMaSchedeGiaCambiateChiede() {
        firstRun()
        cards("clock", "calendar")
        assertTrue(SetupProfiles.mustAsk(phone, SetupProfiles.change(phone, SetupProfile.ESSENTIAL)))
    }

    @Test fun nuovaMaAvvisoSpentoChiede() {
        firstRun()
        DriveAlerts.setBreak(phone, false)
        assertFalse(SetupProfiles.mustAsk(phone, SetupProfiles.change(phone, SetupProfile.ESSENTIAL)))
        assertTrue(SetupProfiles.mustAsk(phone, SetupProfiles.change(phone, SetupProfile.TRAVEL)))
    }

    @Test fun guidaChiusaNonEPiuNuova() {
        firstRun()
        SetupGuideActivity.setDone(phone, true)
        assertFalse(SetupProfiles.fresh(phone))
    }

    @Test fun laGuidaRiconosceUnInstallazioneNuova() {
        assertTrue(SetupGuideActivity.shouldShow(phone))
        assertTrue(SetupGuideActivity.firstRun(phone))
        val used = FakeContext(tmp.newFolder("usato")).also { it.prefs() }
        assertFalse(SetupGuideActivity.shouldShow(used))
        assertFalse(SetupGuideActivity.firstRun(used))
    }

    // ---- chi l'ha gia' configurata ----

    @Test fun configurataChiedeSempre() = SetupProfile.entries.forEach {
        assertTrue(SetupProfiles.mustAsk(phone, SetupProfiles.change(phone, it)))
    }

    /** L'ordine resta, le schede nuove vanno in fondo, quelle dell'utente non si toccano. */
    @Test fun configurataTieneOrdineESchedeSue() {
        cards("media", "aw:7", "calendar", "clock", "smarthome", "stations", "status")
        val c = use(SetupProfile.ESSENTIAL)
        assertEquals(listOf("media", "aw:7", "clock", "smarthome", "stations", "weather", "navinfo", "nav", "favorites"), cards())
        assertEquals(listOf("weather", "navinfo", "nav", "favorites"), c.shown)
        assertEquals(listOf("calendar", "status"), c.hidden)
        assertEquals(SetupProfile.ESSENTIAL, SetupProfiles.current(phone))
    }

    @Test fun cambiaSoloSchedeEAvvisi() {
        val mine = mapOf("dest_home" to "Via Inventata 1", "favorites" to "a/b\nc/d", "garage_cars" to "[]", "phone_widgets" to "clock,phone",
            "cam_on" to false, "update_check" to false, "msg_voice_auto" to false, "drive_alert_sound" to "off", "car_layout_mode" to "pages")
        phone.prefs().map += mine
        SetupProfile.entries.forEach { use(it) }
        val now = phone.prefs().map
        mine.forEach { (k, v) -> assertEquals(k, v, now[k]) }
        assertEquals(setOf("widgets", "widgets_order"), now.keys - mine.keys)
    }

    @Test fun gliAvvisiSpentiSiRiaccendonoEPoiTornanoSpenti() {
        DriveAlerts.setIce(phone, false)
        val c = use(SetupProfile.TRAVEL)
        assertEquals(setOf(ProfileAlert.ICE), c.alertsOn)
        assertTrue(DriveAlerts.iceOn(phone))
        DriveAlerts.setHeat(phone, false) // spento dopo, a mano: annullando resta spento
        undo()
        assertFalse(DriveAlerts.iceOn(phone))
        assertFalse(DriveAlerts.heatOn(phone))
        assertTrue(DriveAlerts.breakOn(phone))
    }

    /** Passare a un profilo piu' piccolo non spegne avvisi. */
    @Test fun gliAvvisiNonSiSpengono() {
        use(SetupProfile.CAR_OBD)
        assertTrue(use(SetupProfile.ESSENTIAL).alertsOff.isEmpty())
        assertEquals(ProfileAlert.entries.toSet(), SetupProfiles.state(phone).alerts)
    }

    @Test fun giaCosiNonCambiaNiente() {
        use(SetupProfile.TRAVEL)
        assertTrue(SetupProfiles.change(phone, SetupProfile.TRAVEL).none)
        assertFalse(SetupProfiles.change(phone, SetupProfile.ESSENTIAL).none)
    }

    // ---- annullare ----

    @Test fun annullaRimetteOrdineESpente() {
        cards("status", "aw:7", "clock")
        val before = WidgetPrefs.layout(phone)
        use(SetupProfile.CAR_OBD)
        undo()
        assertEquals(before, WidgetPrefs.layout(phone))
    }

    /** Un widget tolto intanto non torna (il suo id non esiste piu'), uno aggiunto resta. */
    @Test fun annullaRispettaIWidgetAndroid() {
        cards("clock", "aw:7")
        use(SetupProfile.ESSENTIAL)
        WidgetPrefs.removeAndroid(phone, 7)
        WidgetPrefs.addAndroid(phone, 9)
        undo()
        assertEquals(listOf("clock", "aw:9"), cards())
    }

    @Test fun annullaSoloPerLAutoDiAllora() {
        val u = ProfileUndo(SetupProfile.TRAVEL, listOf("clock" to true, "obd" to false), setOf(ProfileAlert.ICE), listOf("clock"), 5L, "auto1")
        assertEquals(u, ProfileUndo.fromJson(u.toJson()))
        guide["profile_undo"] = u.toJson()
        assertNull(SetupProfiles.undo(phone)) // adesso non c'e' nessuna auto
        guide["profile_undo"] = u.copy(car = null).toJson()
        assertNotNull(SetupProfiles.undo(phone))
    }

    /** Due auto finte, «a» in uso, con una schermata per tutte. */
    private fun twoCars() {
        Garage.put(phone, Garage.Car(id = "a", name = "Prima"))
        Garage.put(phone, Garage.Car(id = "b", name = "Seconda"))
    }

    /** Una schermata per tutte: si annulla da qualunque auto, anche dopo aver toccato le schede. */
    @Test fun schermataComuneSiAnnullaDaOgniAuto() {
        twoCars()
        val start = cards()
        use(SetupProfile.TRAVEL)
        Garage.switchTo(phone, "b")
        WidgetPrefs.setEnabled(phone, cards() - "radio")
        undo()
        assertEquals(start, cards())
    }

    /** Una schermata per ogni auto: il profilo cambia solo quella in uso, e li' si annulla. */
    @Test fun schermataPerAuto() {
        twoCars()
        val start = cards()
        CarScreens.turnOn(phone)
        use(SetupProfile.TRAVEL)
        val travel = cards()
        Garage.switchTo(phone, "b")
        assertEquals(start, cards())
        assertNull(SetupProfiles.current(phone))
        assertNull(SetupProfiles.undo(phone))
        // Neanche se le schede sono uguali: l'annullamento e' dell'altra auto.
        CarScreens.copy(phone, "a", "b")
        assertEquals(travel, cards())
        assertNull(SetupProfiles.undo(phone))
        Garage.switchTo(phone, "a")
        assertEquals(SetupProfile.TRAVEL, SetupProfiles.current(phone))
        undo()
        assertEquals(start, cards())
        Garage.switchTo(phone, "b")
        assertEquals(travel, cards())
    }

    /** Accesa dopo il profilo: le schede partono uguali per tutte. Se poi si cambiano, non e' piu' la schermata di allora. */
    @Test fun schermataPerAutoAccesaDopo() {
        twoCars()
        use(SetupProfile.ESSENTIAL)
        CarScreens.turnOn(phone)
        assertNotNull(SetupProfiles.undo(phone))
        WidgetPrefs.setEnabled(phone, listOf("clock"))
        assertNull(SetupProfiles.undo(phone))
    }

    /** Spenta mentre e' in uso l'altra auto: resta la sua schermata, che il profilo non ha mai toccato. */
    @Test fun schermataPerAutoSpentaSullAltra() {
        twoCars()
        CarScreens.turnOn(phone)
        use(SetupProfile.ESSENTIAL)
        Garage.switchTo(phone, "b")
        CarScreens.turnOff(phone)
        assertNull(SetupProfiles.undo(phone))
        Garage.switchTo(phone, "a")
        assertNull(SetupProfiles.undo(phone))
    }

    /** «Auto e OBD» manda ad aggiungere l'auto al garage: l'annullamento resta. */
    @Test fun annullaDopoAverAggiuntoLAuto() {
        val start = cards()
        use(SetupProfile.CAR_OBD)
        Garage.put(phone, Garage.Car(id = "auto1", name = "Prova"))
        assertNotNull(Garage.current(phone))
        undo()
        assertEquals(start, cards())
    }

    /** Sullo schermo la Domotica e' seconda, nell'elenco non c'e' ancora: vale lo schermo. */
    @Test fun valeLOrdineDelloSchermo() {
        phone.prefs("openbox").map["widgets_order"] = "clock,media,speed,weather"
        phone.prefs("openbox").map["widgets"] = "clock,smarthome,media,phone,weather"
        val start = cards()
        use(SetupProfile.ESSENTIAL)
        assertEquals(listOf("clock", "smarthome", "media", "weather", "navinfo", "nav", "favorites"), cards())
        undo()
        assertEquals(start, cards())
    }

    @Test fun annullamentoRovinatoSiIgnora() {
        guide["profile_undo"] = "{\"profile\":\"BOH\"}"
        assertNull(SetupProfiles.undo(phone))
    }

    // ---- backup ----

    /** Il profilo passa col backup come le altre schede; l'annullamento no, e quello di qui non vale piu'. */
    @Test fun backup() {
        use(SetupProfile.TRAVEL)
        val file = ByteArrayOutputStream().also { Backup.export(phone, it) }.toByteArray()
        assertFalse(String(file, Charsets.ISO_8859_1).contains("profile_undo"))
        val other = FakeContext(tmp.newFolder("nuovo")).also { it.prefs("setup_guide").map["first_run"] = true }
        SetupProfiles.apply(other, SetupProfile.ESSENTIAL, SetupProfiles.change(other, SetupProfile.ESSENTIAL))
        Backup.apply(other, Backup.plan(other, Backup.read(ByteArrayInputStream(file))))
        assertEquals(SetupProfile.TRAVEL, SetupProfiles.current(other))
        assertNull(SetupProfiles.undo(other))
        assertTrue(SetupProfiles.mustAsk(other, SetupProfiles.change(other, SetupProfile.ESSENTIAL)))
    }

    // ---- testi ----

    @Test fun stessiTestiNelleCinqueLingue() {
        val en = TestStrings("strings_profile.xml", "en").byName
        for (lang in listOf("it", "fr", "de", "es")) {
            val t = TestStrings("strings_profile.xml", lang).byName
            assertEquals(lang, en.keys, t.keys)
            en.forEach { (k, v) -> assertEquals("$lang $k", Regex("%\\d").findAll(v).count(), Regex("%\\d").findAll(t.getValue(k)).count()) }
        }
    }
}
