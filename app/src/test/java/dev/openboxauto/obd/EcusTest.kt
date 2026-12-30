package dev.openboxauto.obd

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Tutte le centraline ([Ecus]) e batteria delle elettriche ([Ev]), col simulatore. */
class EcusTest {
    @Before fun inizio() { SimulatorTransport.hurry = true }
    @After fun fine() { SimulatorTransport.evCar = null; SimulatorTransport.hurry = false }

    private fun elm() = Elm327(SimulatorTransport().apply { open() }).apply { init(); supportedPids() }

    @Test fun centraline() {
        val e = elm()
        val slots = Ecus.slots("Hyundai", "A6").filter { it.address.tx in setOf("7E0", "7E1", "7E3") } + Ecus.slots("", "A6").filter { it.address.tx in setOf("720", "733", "760", "761") }
        val here = e.present(slots)
        assertEquals(listOf("7E0", "7E1", "720", "733", "760"), here.map { it.address.tx })
        val by = here.mapNotNull { e.ecu(it) }.associateBy { it.address.tx }
        assertEquals(listOf("P0133", "P0420"), by.getValue("7E0").faults.map { it.code })
        assertEquals("SIM-ENGINE-01", by.getValue("7E0").info[0xF187])
        assertEquals(emptyList<UdsFault>(), by.getValue("7E1").faults)
        assertEquals(Outcome.UNSUPPORTED, by.getValue("733").outcome)
        assertEquals(listOf(UdsFault("C0035", 0x13, 0x09), UdsFault("U0100", 0x87, 0x08)), by.getValue("760").faults)
        assertEquals(listOf(UdsFault.State.PRESENT, UdsFault.State.STORED), by.getValue("760").faults.map { it.state })
        assertEquals("open", Ecus.TYPES[0x13])
        // Dopo, le richieste standard tornano a tutte.
        assertNotNull(e.read(ObdPid.RPM))
    }

    @Test fun batteria() {
        val e = elm()
        for (car in Ev.CARS) {
            SimulatorTransport.evCar = car
            for (r in car.reads) {
                val got = e.at(r.address) { e.ev(r) }!!
                assertEquals("${car.names} ${r.cmd}", r.fields.map { it.pid }.toSet(), got.keys)
                got[ObdPid.EV_SOC]?.let { assertEquals("${car.names}", 68.0, it, 1.1) }
                got[ObdPid.EV_CELL_MAX]?.let { assertEquals("${car.names}", 3.84, it, 0.011) }
                got[ObdPid.EV_TEMP_MIN]?.let { assertEquals("${car.names}", 24.0, it, 0.5) }
                if (null in got) assertEquals("${car.names}", 23456.0, got[null]!!, 1.0)
            }
        }
        assertNotNull(e.read(ObdPid.RPM))
    }

    /** Starray EM-i: motore a 11 bit, batteria a 29 sugli stessi fili. I byte di 4801 e 4803 sono letti da una EX30 vera. */
    @Test fun geely() {
        val car = Ev.of("Geely", "Starray EM-i Max+")!!
        fun value(cmd: String, hex: String) = car.reads.first { it.cmd == cmd }.fields[0].decode(DiagDecoder.hexBytes(hex))!!
        assertEquals(36.628, value("224801", "478A"), 0.001)
        assertEquals(389.48, value("224803", "9824"), 0.001)
        assertEquals(0.0, value("224802", "4000"), 0.001)
        assertEquals(-61.0, value("224802", "3D9E"), 0.001)
        assertFalse(Ev.excluded(1, "Starray EM-i Max+"))
        assertTrue(Ev.excluded(1, "Kona"))
        SimulatorTransport.evCar = car
        val e = elm()
        val some = Ecus.slots("Geely", "A6").filter { it.address.wide || it.address.tx == "7E0" || it.address.tx == "701" }
        assertEquals(listOf("7E0", "1DD01635"), e.present(some).mapNotNull { e.ecu(it) }.map { it.address.tx })
        assertNotNull(e.read(ObdPid.RPM))
    }

    @Test fun nomi() {
        assertNotNull(Ev.of("Hyundai", "IONIQ 5"))
        assertEquals(Ev.of("Volkswagen", "ID.4"), Ev.of("volkswagen", "id.4 pro"))
        assertNotNull(Ev.of("Ford", "Mustang Mach-E"))
        assertNotNull(Ev.of("BMW", "iX"))
        assertTrue(Ev.of("BMW", "iX") !== Ev.of("BMW", "iX3"))
        assertNull(Ev.of("BMW", "X3"))
        assertNull(Ev.of("Geely", "Starray"))
        // La stessa auto coi nomi di altri mercati.
        for (m in listOf("EX5 EM-i", "Galaxy Starship 7", "Starship 7 EM-i Max", "Starray EMi", "EX5 PHEV", "E5 EM-i")) assertEquals(m, Ev.of("Geely", "Starray EM-i"), Ev.of("Geely", m))
        for ((a, m) in listOf("Geely Galaxy" to "Starship 7", "Proton" to "e.MAS 7 PHEV", "Proton" to "eMas 7")) assertEquals(m, Ev.of("Geely", "Starray EM-i"), Ev.of(a, m))
        assertNull(Ev.of("Hyundai", ""))
        assertNull(Ev.of("Ford", "Mustang"))
        for (m in listOf("Golf", "500", "Corsa", "208", "Kona", "ZS", "up!", "XC40")) assertFalse(m, Ev.surely(m))
        for (m in listOf("e-Golf", "500e", "Corsa-e", "e-208", "Kona Electric", "ZS EV", "e-up!", "XC40 Recharge", "ID.3", "IONIQ 5", "Leaf")) assertTrue(m, Ev.surely(m))
    }

    /** Numeri che non tornano non si mostrano. */
    @Test fun valoriNonCredibili() {
        val soc = Ev.Field(ObdPid.EV_SOC, 0, 16, 0.01, 0.0, false, false)
        assertEquals(50.0, soc.decode(listOf(0x13, 0x88))!!, 0.001)
        assertNull(soc.decode(listOf(0xFF, 0xFF)))
        assertNull(soc.decode(listOf(0x40, 0x00)))
        assertNull(soc.decode(listOf(0x13)))
        assertEquals(-12.5, Ev.Field(ObdPid.EV_CURRENT, 8, 16, 0.1, 0.0, true, false).decode(listOf(0, 0xFF, 0x83))!!, 0.001)
        assertEquals(3.85, Ev.Field(ObdPid.EV_CELL_MAX, 0, 16, 0.001, 0.0, false, true).decode(listOf(0x0A, 0x0F))!!, 0.001)
    }

    /** Solo letture, e mai a tutte le centraline insieme. */
    @Test fun solaLettura() {
        for (c in Elm327.ReadOnly.TARGETED) assertTrue(c, Regex("19020D|21[0-9A-F]{2}|22[0-9A-F]{4}").matches(c))
        for (c in listOf("14FFFFFF", "1003", "2EF19000", "2F0000", "3101FF00", "3E00", "1902FF", "22F190", "ATSH123", "ATSP7", "ATPP0CSV23")) assertFalse(c, Elm327.ReadOnly.allowed(c))
        for (c in listOf("19020D", "22F187")) assertFalse(c, Elm327.ReadOnly.typed(c))
        for (c in Elm327.ReadOnly.TARGETED - Psa.REQUESTS + listOf("ATSH7E4", "ATSHDA10F1", "ATCRA607", "ATCEA07", "ATCP18")) assertFalse(c, Elm327.ReadOnly.allowed(c))
        val e = elm()
        for (c in listOf("19020D", "22F187", "ATSH7E4")) assertThrows(c, IllegalArgumentException::class.java) { e.send(c, 100) }
        assertThrows(IllegalStateException::class.java) { e.at(CanAddress("7E0", "7E8")) { e.send("010C", 100) } }
        assertNotNull(e.read(ObdPid.RPM))
    }

    /** Un adattatore che non conosce un comando: niente letture, e si torna a quelle standard o ci si ferma. */
    @Test fun indirizzi() {
        assertEquals(listOf("ATCP17", "ATSHFC007B", "ATCRA17FE007B"), CanAddress("17FC007B", "17FE007B").on)
        assertEquals(listOf("ATSH6F1", "ATCRA607", "ATCEA07"), CanAddress("6F1", "607", "07").on)
        assertEquals("77A", Ecus.slots("Škoda", "6").first { it.kind == "gateway" }.address.rx)
        assertEquals(239, Ecus.slots("", "A7").size)
        assertTrue(Ecus.slots("Audi", "A3").isEmpty())
        assertEquals(230, Ecus.slots("Honda", "6").size)
        assertEquals(listOf(246, 255), listOf("6", "7").map { Ecus.slots("Geely", it).size })
        // La risposta del gruppo Geely si ricava dalla richiesta.
        for (s in Ecus.slots("Geely", "6")) if (s.address.wide) assertEquals(0x1C000E80L + (s.address.tx.takeLast(4).toLong(16) shl 13), s.address.rx.toLong(16))
    }

    /** Gli errori trovati confrontando le tabelle con quelle di altri progetti. */
    @Test fun tabelleConfrontate() {
        // La 740 delle MG puo' far suonare l'antifurto: ne' con la marca ne' senza.
        for (m in listOf("MG", "Roewe", "", "Honda", "Geely", "Fiat")) for (p in listOf("6", "7")) assertFalse(m, "748" in Ecus.slots(m, p).map { it.address.rx })
        for (m in listOf("MG", "Nissan", "Geely", "Audi", "Fiat")) for (p in listOf("6", "7")) Ecus.slots(m, p).map { it.address }.let { assertEquals(it.toSet().size, it.size) }
        // Nissan e Renault recenti: motore a 29 bit, ABS e airbag ancora a 11.
        assertTrue(Ecus.slots("Nissan", "7").map { it.address.rx }.containsAll(listOf("760", "772")))
        assertTrue("785" in Ecus.slots("Mitsubishi", "6").map { it.address.rx })
        fun name(make: String, model: String) = Ev.of(make, model)?.names?.first()?.second
        assertEquals(listOf("ioniq plug", "ioniq", null, null, "golf", "xc40 t4", "polestar 2", "kona"), listOf(name("Hyundai", "Ioniq Plug-in"), name("Hyundai", "Ioniq"),
            name("Hyundai", "Kona Hybrid"), name("Volkswagen", "Golf GTE"), name("Volkswagen", "e-Golf"), name("Volvo", "XC40 T5 Recharge"), name("Volvo", "XC40 Recharge"), name("Kia", "Niro EV")))
        fun value(make: String, model: String, cmd: String, hex: String) = Ev.of(make, model)!!.reads.first { it.cmd == cmd }.fields[0].decode(DiagDecoder.hexBytes(hex))
        assertEquals(300.0, value("Volkswagen", "ID.3", "222AB6", "012C012C00000000")!!, 0.0)
        assertEquals(20.0, value("Polestar", "Polestar 2", "224945", "00003C")!!, 0.0)
        assertEquals(10.0, value("Volvo", "XC40 T5", "224802", "01F4")!!, 0.0001)
        fun pid(p: ObdPid, hex: String) = p.value(DiagDecoder.hexBytes(hex).toIntArray())
        assertNull(pid(ObdPid.ADBLUE_SENSOR, "04003C00"))
        assertEquals(100.0, pid(ObdPid.ADBLUE_SENSOR, "08003CFF")!!, 0.0)
        assertNull(pid(ObdPid.NOX_1, "01FFFF0000"))
        assertEquals(100.0, pid(ObdPid.NOX_1, "0100640000")!!, 0.0)
        assertEquals(listOf(null, null), listOf("JMZBN14L201000001", "NM0XXXTTFX1000001").map { Vin.decode(it)?.year })
    }

    @Test fun rifiuti() {
        // Accesso protetto: la centralina c'e', non e' un errore di lettura. Sui codici standard invece e' un errore.
        assertEquals(Outcome.UNSUPPORTED, DiagDecoder.parse(0x19, listOf("7F1933"), true).outcome)
        assertEquals(Outcome.FAILED, DiagDecoder.parse(0x03, listOf("7F0322"), true).outcome)
    }

    @Test fun testi() {
        fun t(s: String) = Ecus.text(DiagDecoder.hexBytes(s))
        assertEquals("8K0 907", t("384B302039303720202000"))
        assertNull(t("FFFFFF"))
        assertNull(t("0102AB"))
    }
}
