package dev.openboxauto.obd

/** Auto finte per la diagnosi (DebugObdActivity --es diag <nome minuscolo>). */
enum class SimScenario {
    /** Benzina con guasti: codici di tutti e tre i tipi, dati salvati, un test fuori limite. */
    FAULTS,
    /** Benzina senza guasti, controlli completati. */
    CLEAN,
    /** Auto che prevede solo i codici memorizzati: il resto e' rifiutato o senza risposta. */
    UNSUPPORTED,
    /** Diesel: controlli diversi, filtro antiparticolato con guasto. */
    DIESEL,
    /** Due centraline (motore e cambio) che rispondono insieme. */
    MULTI,
    /** Due centraline con tanti codici ciascuna: i frame si intrecciano, li separa l'intestazione. */
    MIXED,
    /** Come MIXED, con un adattatore clone che rifiuta ATH1: i frame non si possono separare. */
    CLONE,
    /** Come MULTI, su CAN a 29 bit. */
    CAN29,
    /** Protocolli non CAN (KWP2000 e ISO 9141): altro formato, niente permanenti ne' test interni. */
    KLINE,
    ISO,
}

/**
 * Risposte dell'auto finta ai mode 02, 03, 06, 07 e 0A e ai PID 01 e 41, nel formato dell'ELM327
 * senza spazi, con le intestazioni se [headers]. Dopo la cancellazione ([cleared]) i codici spariscono e i
 * controlli ripartono da zero, ma i permanenti restano: come su un'auto vera.
 */
class SimulatedDiag(private val scenario: SimScenario, private val cleared: Boolean, private val headers: Boolean = false,
    /** Codici memorizzati in [SimScenario.FAULTS]. */
    private val codes: List<String> = listOf("P0133", "P0420"),
    /** Spia motore; null = accesa se ci sono codici. */
    private val milOn: Boolean? = null) {

    /** Risposta della centralina numero [ecu] (0 motore, 1 cambio), in esadecimale. */
    class Msg(val ecu: Int, val hex: String)

    /** Protocollo come lo dice ATDPN. */
    val protocol = when (scenario) { SimScenario.KLINE -> "A5"; SimScenario.ISO -> "A3"; SimScenario.CAN29 -> "A7"; else -> "A6" }
    val refusesHeaders = scenario == SimScenario.CLONE

    private val none = emptyList<Msg>()
    private val bus = scenario == SimScenario.KLINE || scenario == SimScenario.ISO
    private val faulty = scenario != SimScenario.CLEAN && scenario != SimScenario.UNSUPPORTED

    /** Righe della risposta a [cmd]. */
    fun answer(cmd: String): List<String> = messages(cmd)?.let { render(it) } ?: listOf("?")

    private fun messages(cmd: String): List<Msg>? = when {
        cmd == "0101" -> status(false)
        cmd == "0141" -> status(true)
        cmd == "03" -> codes(3, stored())
        cmd == "07" -> if (scenario == SimScenario.UNSUPPORTED) listOf(Msg(0, "7F0711")) else codes(7, pending())
        cmd == "0A" -> if (scenario == SimScenario.UNSUPPORTED || bus) none else codes(10, permanent())
        cmd.length == 6 && cmd.startsWith("02") -> freeze(cmd.substring(2, 4).toInt(16))
        cmd.length == 4 && cmd.startsWith("06") -> tests(cmd.substring(2, 4).toInt(16))
        else -> null
    }

    /** Codici per centralina, in esadecimale. */
    private fun stored(): List<List<String>> = if (cleared) List(ecus) { emptyList() } else when (scenario) {
        SimScenario.FAULTS -> listOf(codes.map { hex(it) })
        SimScenario.KLINE, SimScenario.ISO -> listOf(listOf("0133", "0420"))
        SimScenario.DIESEL -> listOf(listOf("2002"))
        SimScenario.MULTI, SimScenario.CAN29 -> listOf(listOf("0133", "0420", "0171", "1456"), listOf("0700"))
        SimScenario.MIXED, SimScenario.CLONE -> listOf(listOf("0133", "0420", "0171"), listOf("0700", "0730", "C100"))
        else -> listOf(emptyList())
    }

    private fun pending(): List<List<String>> = if (cleared) List(ecus) { emptyList() } else when (scenario) {
        SimScenario.FAULTS -> listOf(listOf("0171"))
        SimScenario.DIESEL -> listOf(listOf("0401"))
        SimScenario.MULTI, SimScenario.CAN29 -> listOf(listOf("0302"), emptyList())
        else -> List(ecus) { emptyList() }
    }

    private fun permanent(): List<List<String>> = when (scenario) {
        SimScenario.FAULTS, SimScenario.MULTI, SimScenario.CAN29 -> listOf(listOf("0420")) + List(ecus - 1) { emptyList() }
        else -> List(ecus) { emptyList() }
    }

    private val ecus get() = if (scenario in listOf(SimScenario.MULTI, SimScenario.MIXED, SimScenario.CLONE, SimScenario.CAN29)) 2 else 1

    private fun codes(mode: Int, perEcu: List<List<String>>): List<Msg> {
        val head = "%02X".format(mode + 0x40)
        if (bus) {
            // Tre codici per riga; senza codici questa centralina tace.
            if (perEcu.all { it.isEmpty() }) return none
            return perEcu.flatten().chunked(3).map { Msg(0, head + it.joinToString("").padEnd(12, '0')) }
        }
        return perEcu.mapIndexed { i, c -> Msg(i, head + "%02X".format(c.size) + c.joinToString("")) }
    }

    /**
     * Righe come le stampa l'ELM327. CAN: lunghezza, "0:" con 6 byte, poi 7 per riga, oppure con le
     * intestazioni i frame interi, riempiti fino a 8 byte; con piu' centraline si alternano.
     */
    fun render(messages: List<Msg>): List<String> {
        if (messages.isEmpty()) return listOf("NO DATA")
        val split = messages.map { m ->
            val hex = m.hex
            val bytes = hex.length / 2
            if (headers && bus) {
                val head = if (scenario == SimScenario.KLINE) "%02XF110".format(0x80 or bytes) else "486B10"
                val sum = DiagDecoder.hexBytes(head + hex).sum() and 0xFF
                listOf(head + hex + "%02X".format(sum))
            } else if (headers) {
                val id = if (scenario == SimScenario.CAN29) "18DAF1%02X".format(0x10 + 8 * m.ecu) else "7E%X".format(8 + m.ecu)
                if (bytes <= 7) listOf(id + "%02X".format(bytes) + hex.padEnd(14, 'A'))
                else listOf(id + "1%03X".format(bytes) + hex.take(12)) +
                    hex.drop(12).chunked(14).mapIndexed { i, part -> id + "2%X".format((i + 1) % 16) + part.padEnd(14, 'A') }
            } else if (bytes <= 7) listOf(hex) else buildList {
                add("%03X".format(bytes))
                add("0:" + hex.take(12))
                hex.drop(12).chunked(14).forEachIndexed { i, part -> add("%X:".format((i + 1) % 16) + part.padEnd(14, '0')) }
            }
        }
        return (0 until split.maxOf { it.size }).flatMap { i -> split.mapNotNull { it.getOrNull(i) } }
    }

    private fun status(trip: Boolean): List<Msg> {
        val pid = if (trip) "41" else "01"
        val diesel = scenario == SimScenario.DIESEL
        val present = if (diesel) 0xEA else 0xE5
        val common = if (diesel) 0x0F else 0x07
        val missing = when {
            cleared -> present
            trip -> present and 0x85
            !faulty || bus -> 0
            diesel -> 0x42
            else -> 0x05
        }
        val b = if (cleared) common or 0x70 else common
        val count = stored().first().size
        val a = if (trip) 0 else (if (milOn ?: (count > 0)) 0x80 else 0) or count
        val engine = "41$pid%02X%02X%02X%02X".format(a, b, present, missing)
        if (ecus == 1) return listOf(Msg(0, engine))
        val gearbox = "41$pid%02X040000".format(if (trip || cleared) 0 else stored()[1].size)
        return listOf(Msg(0, engine), Msg(1, gearbox))
    }

    private fun freeze(pid: Int): List<Msg> {
        if (scenario == SimScenario.UNSUPPORTED) return listOf(Msg(0, "7F0212"))
        val code = if (cleared || !faulty) null else stored().first().lastOrNull()
        if (pid == 2) return listOf(Msg(0, "420200" + (code ?: "0000")))
        if (code == null) return none
        val data = if (pid % 0x20 == 0) bitmap(pid, FREEZE.keys + 2) else FREEZE[pid]
        return if (data == null) none else listOf(Msg(0, "42%02X00".format(pid) + data))
    }

    private fun tests(mid: Int): List<Msg> {
        if (scenario == SimScenario.UNSUPPORTED || bus) return none
        val all = if (scenario == SimScenario.DIESEL) DIESEL_TESTS else PETROL_TESTS
        if (mid % 0x20 == 0) return bitmap(mid, all.keys)?.let { listOf(Msg(0, "46%02X".format(mid) + it)) } ?: none
        val list = all[mid] ?: return none
        return listOf(Msg(0, "46" + list.joinToString("") { t ->
            val good = if (!faulty) t.replace("C2AA", "4C00") else t
            "%02X".format(mid) + if (cleared) t.take(4) + "000000000000" else good
        }))
    }

    private fun bitmap(base: Int, present: Set<Int>): String? {
        if (base != 0 && present.none { it > base }) return null
        var bits = 0L
        for (p in present) if (p in base + 1..base + 32) bits = bits or (1L shl (32 - (p - base)))
        if (present.any { it > base + 32 }) bits = bits or 1L
        return "%08X".format(bits)
    }

    companion object {
        /** "P1435" -> "1435", "U0118" -> "C118". */
        fun hex(code: String): String = "%X%s".format(("PCBU".indexOf(code[0]) shl 2) or code[1].digitToInt(), code.substring(2))

        /** Valori al momento del guasto: 87 km/h, 2250 giri, motore caldo. */
        private val FREEZE = mapOf(0x04 to "6B", 0x05 to "82", 0x06 to "86", 0x07 to "8F", 0x0B to "3D", 0x0C to "2328",
            0x0D to "57", 0x0E to "9A", 0x0F to "3E", 0x11 to "33", 0x1F to "0474", 0x2F to "8C", 0x33 to "63", 0x42 to "3728")

        /** MID -> prove: TID, unita', valore, minimo, massimo. Il 21 (catalizzatore) e' fuori limite. */
        private val PETROL_TESTS = sortedMapOf(
            0x01 to listOf("010B01C201C201C2", "05100032000000C8", "800B02EE025803E8"),
            0x02 to listOf("070B006400000190", "080B030202580FFF"),
            0x21 to listOf("801EC2AA00009A00"),
            0x3C to listOf("8117000000000000"),
            0x41 to listOf("8114000A00040020"),
            0xA2 to listOf("0B24000000000032", "0C24000200000032"),
            0xA3 to listOf("0B24000000000032", "0C24000000000032"),
            0xE1 to listOf("A075123400002000"), // del costruttore, unita' sconosciuta
        )
        private val DIESEL_TESTS = sortedMapOf(
            0x31 to listOf("80AFFC18F83007D0"),
            0x85 to listOf("8117012C00000BB8", "82FDFF38FC1803E8"),
            0xB0 to listOf("8017C2AA00009A00"),
        )
    }
}
