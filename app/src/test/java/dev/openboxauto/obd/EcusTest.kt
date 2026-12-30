package dev.openboxauto.obd

import dev.openboxauto.R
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

    /** Plug-in a benzina dal nome: la scheda Distributori sa cosa mostrare anche ad auto scollegata. */
    @Test fun plugInABenzina() {
        for ((make, model) in listOf("Geely" to "Starray EM-i Max+", "Geely" to "EX5 EM-i", "Volvo" to "XC60 T8", "Kia" to "Sportage PHEV", "Ford" to "Kuga Plug-in Hybrid"))
            assertTrue(model, Ev.petrolPlugIn(make, model))
        for ((make, model) in listOf("Geely" to "EX5", "Geely" to "Starray", "Mercedes-Benz" to "C 300 de plug-in", "Volvo" to "V60 D6 Plug-in", "Kia" to "Sportage mHEV", "Opel" to "Crossland X", "Volkswagen" to "Golf GTI"))
            assertFalse(model, Ev.petrolPlugIn(make, model))
    }

    /** Auto senza CAN: una centralina per volta, ognuna con la richiesta che capisce, e poi di nuovo le letture del motore. */
    @Test fun senzaCan() {
        val before = SimulatorTransport.scenario
        try {
            for (s in listOf(SimScenario.KLINE, SimScenario.ISO)) {
                SimulatorTransport.scenario = s
                val e = elm()
                val by = e.present(Ecus.slots("Opel", e.protocol)).mapNotNull { e.ecu(it) }.associateBy { it.address.short }
                assertEquals(mapOf("10" to "engine", "28" to "abs", "58" to "airbag", "60" to "cluster"), by.mapValues { it.value.kind })
                assertEquals(listOf(UdsFault("P0133", 0, 1), UdsFault("P0420", 0, 8)), by.getValue("10").faults)
                assertEquals(listOf(UdsFault("C0035", 0, 1)), by.getValue("28").faults)
                assertEquals(Outcome.OK to emptyList<UdsFault>(), by.getValue("58").let { it.outcome to it.faults })
                assertEquals(Outcome.UNSUPPORTED, by.getValue("60").outcome)
                assertEquals("SIM-ENGINE-01", by.getValue("10").info[0xF187])
                assertFalse(by.values.any { it.partial })
                assertNotNull(e.read(ObdPid.RPM))
            }
        } finally { SimulatorTransport.scenario = before }
        // Senza marca, o con codici di un'altra numerazione (gruppo Volkswagen) o messaggi di un altro formato (BMW), niente.
        for (make in listOf("", "Audi", "BMW")) assertTrue(make, Ecus.slots(make, "A5").isEmpty())
        assertEquals("817AF1", Ecus.slots("Dacia", "5")[0].address.tx)
        // J1850: Ford tre codici per messaggio, GM uno col suo stato.
        fun codes(p: Char, hex: String) = Ecus.oldCodes(p, DiagDecoder.hexBytes(hex)).let { (c, cut) -> c.map { it.code } to cut }
        assertEquals(listOf("P0133", "P0420") to false, codes('1', "53013304200000"))
        assertEquals(listOf("P0133") to false, codes('2', "590133A1"))
        assertEquals(emptyList<String>() to false, codes('2', "59000000"))
        assertEquals(listOf("P0133") to true, codes('5', "58020133600420"))
        // Le richieste di prima dell'UDS non vanno mai a tutte, ne' a una centralina CAN.
        for (c in Ecus.OLD_REQUESTS) {
            assertTrue(c, Regex("13|1[78][0-9A-F]*|19FFFF00|1A[0-9A-F]{2}").matches(c))
            assertFalse(c, Elm327.ReadOnly.allowed(c) || Elm327.ReadOnly.allowedAt(c))
        }
        for (c in listOf("14FF00", "04", "3101", "3B87", "82", "ATWM8110F13E")) assertFalse(c, Elm327.ReadOnly.allowedOld(c))
    }

    /** Cambio, gomme, energia (valori.txt): il simulatore da' ogni valore di ogni tabella. */
    @Test fun altriValori() {
        val e = elm()
        for (c in Ev.EXTRA) {
            SimulatorTransport.more = c.reads
            for (r in c.reads) assertTrue("${c.names} ${r.cmd}", e.at(r.address) { e.ev(r) }!!.keys.containsAll(r.fields.map { it.pid }))
        }
        SimulatorTransport.more = emptyList()
        fun ids(make: String, model: String) = Ev.others(make, model).flatMap { r -> r.fields.map { it.pid } }.toSet()
        assertTrue(ids("Ford", "F-150").containsAll(listOf(ObdPid.GEAR_OIL, ObdPid.TYRE_FL, ObdPid.TYRE_RR)))
        assertTrue(ObdPid.EV_ENERGY_IN in ids("Hyundai", "Kona Electric"))
        assertEquals(emptySet<ObdPid?>(), ids("Geely", "Starray EM-i"))
    }

    @Test fun celle() {
        SimulatorTransport.evCar = Ev.of("Nissan", "Leaf")
        val e = elm()
        for ((make, n) in listOf("Nissan" to 96, "Hyundai" to 64, "Volkswagen" to 108, "Toyota" to 96, "Honda" to 84)) {
            val got = e.cells(Ev.cellsOf(make)[0]) { true }
            assertEquals(make, (1..n).toList(), got.keys.toList())
            assertEquals(make, 37, got.minBy { it.value }.key)
            assertEquals(make, 3.71, got.getValue(37), 0.02)
        }
        assertTrue(Ev.cellsOf("Geely").isEmpty())
        SimulatorTransport.evCar = null
    }

    @Test fun controlloRapido() {
        fun of(vararg v: Pair<ObdPid, Double>, mil: Boolean? = false, d: Diagnosis? = Diagnosis(stored = CodeList(Outcome.OK))) =
            QuickCheck.of(v.associate { it.first.pid to it.second }, null, mil, d).associate { it.text to it.level }
        val ok = QuickCheck.Level.OK; val warn = QuickCheck.Level.WARN; val bad = QuickCheck.Level.BAD
        val warm = arrayOf(ObdPid.RPM to 800.0, ObdPid.COOLANT to 90.0)
        assertEquals(mapOf(R.string.qc_codes_none to ok, R.string.qc_normal to ok, R.string.qc_mix_ok to ok, R.string.qc_12v_ok to ok),
            of(*warm, ObdPid.TRIM_SHORT_1 to 3.0, ObdPid.TRIM_LONG_1 to -5.0, ObdPid.VOLTAGE to 14.1))
        assertEquals(bad, of(mil = true)[R.string.qc_codes_mil])
        assertEquals(warn, of(d = null)[R.string.qc_codes_unread])
        assertEquals(warn, of(*warm, ObdPid.TRIM_LONG_1 to 9.0, ObdPid.TRIM_SHORT_1 to 6.0)[R.string.qc_mix_lean])
        assertEquals(bad, of(*warm, ObdPid.TRIM_LONG_1 to 1.0, ObdPid.TRIM_LONG_2 to -27.0)[R.string.qc_mix_rich])
        // A motore freddo o spento la miscela non si giudica.
        assertTrue(of(ObdPid.RPM to 800.0, ObdPid.COOLANT to 40.0, ObdPid.TRIM_LONG_1 to 30.0).keys.none { it == R.string.qc_mix_lean })
        assertEquals(warn, of(ObdPid.RPM to 0.0, ObdPid.VOLTAGE to 12.1)[R.string.qc_12v_low])
        assertEquals(bad, of(ObdPid.RPM to 800.0, ObdPid.VOLTAGE to 12.0)[R.string.qc_12v_weak])
        assertEquals(warn, of(ObdPid.EV_SOH to 76.0)[R.string.qc_soh_low])
        assertEquals(null, of(ObdPid.EV_CELL_DELTA to 90.0, ObdPid.EV_POWER to -40.0)[R.string.qc_cells]) // sotto sforzo no
        assertEquals(warn, of(ObdPid.EV_CELL_DELTA to 90.0, ObdPid.EV_POWER to 0.4)[R.string.qc_cells])
        assertEquals(warn, of(ObdPid.TYRE_FL to 2.4, ObdPid.TYRE_FR to 2.0)[R.string.qc_tyre_diff])
        assertEquals(bad, of(ObdPid.TYRE_FL to 1.2, ObdPid.TYRE_FR to 2.4)[R.string.qc_tyre_low])
        assertEquals(warn, QuickCheck.verdict(QuickCheck.of(emptyMap(), 12.1, false, Diagnosis(stored = CodeList(Outcome.OK)))))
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
        val car = Ev.of("Geely", "Starray EM-i Max+")
        fun value(cmd: String, hex: String) = car.reads.first { it.cmd == cmd }.fields[0].decode(DiagDecoder.hexBytes(hex))!!
        assertEquals(36.628, value("224801", "478A"), 0.001)
        assertEquals(389.48, value("224803", "9824"), 0.001)
        assertEquals(0.0, value("224802", "4000"), 0.001)
        assertEquals(-61.0, value("224802", "3D9E"), 0.001)
        assertTrue(Ev.surely("Geely", "Starray EM-i Max+"))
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
        // La stessa auto coi nomi di altri mercati.
        for (m in listOf("EX5 EM-i", "Galaxy Starship 7", "Starship 7 EM-i Max", "Starray EMi", "EX5 PHEV", "E5 EM-i")) assertEquals(m, Ev.of("Geely", "Starray EM-i"), Ev.of("Geely", m))
        for ((a, m) in listOf("Geely Galaxy" to "Starship 7", "Proton" to "e.MAS 7 PHEV", "Proton" to "eMas 7")) assertEquals(m, Ev.of("Geely", "Starray EM-i"), Ev.of(a, m))
        // Tutte le marche hanno una tabella, l'ultima e' quella di tutte: il nome dice quale.
        for ((make, model, name) in listOf(Triple("Hyundai", "Ioniq Plug-in", "hyundai:ioniq plug"), Triple("Hyundai", "Ioniq", "hyundai:ioniq"), Triple("Hyundai", "Kona Hybrid", "hyundai:kona"), Triple("Volkswagen", "Golf GTE", "volkswagen:*"), Triple("Volkswagen", "e-Golf", "volkswagen:golf"),
            Triple("Volvo", "XC40 T5 Recharge", "volvo:xc40 t5"), Triple("Volvo", "XC40 Recharge", "volvo:xc40"), Triple("Kia", "Niro EV", "kia:niro"), Triple("BMW", "X3", "bmw:*"), Triple("BMW", "330e", "bmw:^3"),
            Triple("BMW", "iX2", "bmw:ix2"), Triple("Geely", "Starray", "*:*"), Triple("Ford", "Mustang", "ford:*"), Triple("Ford", "Kuga PHEV", "ford:kuga"), Triple("Hyundai", "", "hyundai:*"),
            Triple("", "", "*:*"), Triple("Omoda", "5 Hybrid", "*:*"), Triple("Toyota", "Yaris Cross", "toyota:yaris cross"), Triple("Toyota", "Yaris Hybrid", "toyota:yaris"), Triple("Toyota", "CHR", "toyota:*"),
            Triple("Toyota", "C HR", "toyota:c-hr"), Triple("Honda", "CR V e:HEV", "honda:cr-v"), Triple("Renault", "5 E-Tech", "renault:5 e"), Triple("Opel", "Ampera-e", "opel:ampera-e"), Triple("Opel", "Ampera", "opel:ampera"),
            Triple("Audi", "Q8 e-tron", "audi:q8 e-tron"), Triple("Audi", "Q8", "audi:q8"), Triple("Audi", "A6 e-tron", "audi:a6 e-tron"), Triple("Peugeot", "e-308", "peugeot:e-308"), Triple("Peugeot", "308 Hybrid", "peugeot:308"),
            Triple("Citroën", "ë-C4", "citroën:*"), Triple("Leapmotor", "B05", "leapmotor:*"), Triple("BYD", "Seal U DM-i", "byd:*"), Triple("Mercedes-Benz", "EQE", "mercedes-benz:^eq"), Triple("Lancia", "Ypsilon", "lancia:*"),
            Triple("Tesla", "Model 3", "*:*"))) assertTrue("$make $model", (name.substringBefore(':') to name.substringAfter(':')) in Ev.of(make, model).names)
        // Il nome basta a dire che e' elettrica o ibrida? Se no la batteria vale solo con una tensione vera.
        fun sure(n: String) = Ev.surely(n.substringBefore(' '), n.substringAfter(' '))
        for (n in ("Volkswagen Golf;Fiat 500;Opel Corsa;Peugeot 208;Hyundai Kona;MG ZS;Volkswagen up!;Volvo XC40;Mercedes-Benz E 220 d;Mercedes-Benz Classe E;Jaguar E-Pace;BMW 320d;Toyota Yaris;" +
            "Ford Puma Mild Hybrid;Geely Starray;Tesla ;Audi Q8 50 TDI").split(';')) assertFalse(n, sure(n))
        for (n in ("Volkswagen e-Golf;Fiat 500e;Opel Corsa-e;Peugeot e-208;Hyundai Kona Electric;MG ZS EV;Volkswagen e-up!;Volvo XC40 Recharge;Volkswagen ID.3;Hyundai IONIQ 5;Nissan Leaf;BMW 330e;" +
            "BMW X5 xDrive45e;Mercedes-Benz E 300 de;Mercedes-Benz EQA;Toyota Yaris Hybrid;Toyota Prius;Lexus NX 450h;Honda Jazz e:HEV;Jeep Compass 4xe;Audi Q5 TFSI e;Volvo XC60 T8;Volkswagen Tiguan eHybrid;Fiat Panda Ibrida;BYD Seal;Geely Starray EM-i").split(';')) assertTrue(n, sure(n))
        assertEquals(listOf(8, 15, 17, 21), listOf(null, 1, 4, 7, 8, 9, 15, 17, 21, 22).filter { Ev.electrified(it) })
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
        for (c in Elm327.ReadOnly.TARGETED) assertTrue(c, Regex("19020D|21[0-9A-F]{2}|22[0-9A-F]{4}|019A").matches(c))
        for (c in listOf("14FFFFFF", "1003", "2EF19000", "2F0000", "3101FF00", "3E00", "1902FF", "22F190", "ATSH123", "ATSP7", "ATPP0CSV23")) assertFalse(c, Elm327.ReadOnly.allowed(c))
        for (c in listOf("19020D", "22F187")) assertFalse(c, Elm327.ReadOnly.typed(c))
        for (c in Elm327.ReadOnly.TARGETED - Psa.REQUESTS - "019A" + listOf("ATSH7E4", "ATSHDA10F1", "ATCRA607", "ATCEA07", "ATCP18")) assertFalse(c, Elm327.ReadOnly.allowed(c))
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
        fun name(make: String, model: String) = Ev.of(make, model).names.first().second
        assertEquals(listOf("ioniq plug", "ioniq", "palisade", "*", "golf", "xc40 t4", "xc40", "kona"), listOf(name("Hyundai", "Ioniq Plug-in"), name("Hyundai", "Ioniq"),
            name("Hyundai", "Kona Hybrid"), name("Volkswagen", "Golf GTE"), name("Volkswagen", "e-Golf"), name("Volvo", "XC40 T5 Recharge"), name("Volvo", "XC40 Recharge"), name("Kia", "Niro EV")))
        fun value(make: String, model: String, cmd: String, hex: String) = Ev.of(make, model).reads.first { it.cmd == cmd }.fields[0].decode(DiagDecoder.hexBytes(hex))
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
