package dev.openboxauto.obd

import dev.openboxauto.TempUnit

/**
 * Diagnosi OBD secondo lo standard SAE J1979: dati e decodificatori, senza Android (si provano
 * coi test unitari, app/src/test). I testi stanno in [ObdDiagInfo], le richieste in [Elm327].
 */

/** Com'e' andata una lettura: «l'auto non la prevede» e' diverso da «non c'e' niente». */
enum class Outcome {
    /** Risposta valida (anche se vuota: nessun codice). */
    OK,
    /** La centralina non prevede questa lettura. */
    UNSUPPORTED,
    /** Nessuna risposta su un protocollo non CAN: li' puo' voler dire anche «nessun codice». */
    NO_ANSWER,
    /** Errore di comunicazione, o risposte mescolate che non si possono separare. */
    FAILED,
}

/** Risposta di una centralina: [bytes] comincia dal mode + 0x40. [ecu] vuoto se non si sa chi risponde. */
data class EcuMessage(val ecu: String, val bytes: List<Int>)

/** Risposte a una richiesta; [garbled] = c'erano anche frame illeggibili o di chissa' chi; [refused] = rifiuto esplicito. */
data class Reply(val messages: List<EcuMessage>, val outcome: Outcome, val garbled: Boolean = false, val refused: Boolean = false)

data class EcuCode(val code: String, val ecu: String)

/**
 * Codici di un tipo (memorizzati, in attesa, permanenti). [partial] = qualche risposta non era leggibile;
 * [ecus] = chi ha risposto, anche senza codici ("" se non si sa, vuoto se nessuno lo dice).
 */
data class CodeList(val outcome: Outcome, val codes: List<EcuCode> = emptyList(), val partial: Boolean = false, val ecus: Set<String> = emptySet())

/**
 * Codici letti col servizio 19 ([Psa.FAULTS]). [detail] per il registro: "P1435-13/2F" (codice, tipo di guasto,
 * stato), o le righe arrivate se non si capiscono.
 */
data class UdsCodes(val list: CodeList, val detail: String)

/** Valori salvati dalla centralina quando ha memorizzato [code] (mode 02): PID -> byte di dati. */
data class FreezeFrame(val ecu: String, val code: String, val values: Map<Int, List<Int>>)

data class FreezeFrames(val outcome: Outcome, val frames: List<FreezeFrame> = emptyList(), val partial: Boolean = false)

/** Controlli sulle emissioni (PID 01 e 41). I primi tre valgono per tutti i motori. */
enum class Monitor {
    MISFIRE, FUEL, COMPONENTS,
    // Accensione comandata (benzina, gas).
    CATALYST, HEATED_CATALYST, EVAP, SECONDARY_AIR, GPF_OR_AC, O2_SENSOR, O2_HEATER,
    // Accensione spontanea (diesel).
    NMHC_CATALYST, NOX, BOOST, EXHAUST_SENSOR, PARTICULATE,
    // Tutti e due.
    EGR_VVT;
}

/** Controlli di una centralina: [done] = completati o no; quelli non previsti dall'auto non ci sono. */
data class Readiness(
    val ecu: String,
    val mil: Boolean,
    val storedCount: Int,
    val diesel: Boolean,
    val done: Map<Monitor, Boolean>,
)

data class ReadinessList(val outcome: Outcome, val ecus: List<Readiness> = emptyList(), val partial: Boolean = false)

/**
 * Test interno della centralina (mode 06, CAN). [mid] = cosa si controlla, [tid] = quale prova,
 * [unit] = unita' e scala (UASID); valore e limiti grezzi, a 16 bit.
 */
data class SelfTest(val ecu: String, val mid: Int, val tid: Int, val unit: Int, val value: Int, val min: Int, val max: Int) {
    enum class Result { PASSED, FAILED, NOT_RUN }

    /** Tutto a zero: la centralina prevede la prova ma non l'ha ancora fatta. Se no conta il confronto coi limiti. */
    val result: Result get() = when {
        value == 0 && min == 0 && max == 0 -> Result.NOT_RUN
        num(value) in num(min)..num(max) -> Result.PASSED
        else -> Result.FAILED
    }

    /** Unita' da 0x80 in su: numeri con segno. */
    private fun num(raw: Int) = if (unit >= 0x80 && raw >= 0x8000) raw - 0x10000 else raw

    /** Valore nella sua unita'; null se l'unita' non e' fra quelle note. */
    fun scaled(raw: Int): Double? = Uas.of(unit)?.let { num(raw) * it.scale + it.offset }
}

data class SelfTests(val outcome: Outcome, val tests: List<SelfTest> = emptyList(), val partial: Boolean = false)

/**
 * Tutta la diagnosi letta dall'auto. Le parti a null non sono (ancora) state lette. E' solo dati:
 * la usa la pagina delle anomalie e la puo' riusare chi un domani ne fa un rapporto.
 */
data class Diagnosis(
    val stored: CodeList? = null,
    /** Codici chiesti alla centralina motore PSA ([Psa.FAULTS]), anche quelli che ci sono gia' in [stored]; null se non e' una PSA. */
    val maker: CodeList? = null,
    val pending: CodeList? = null,
    val permanent: CodeList? = null,
    val freeze: FreezeFrames? = null,
    /** Controlli da quando i codici sono stati cancellati (PID 01). */
    val sinceClear: ReadinessList? = null,
    /** Controlli in questo viaggio (PID 41). */
    val thisTrip: ReadinessList? = null,
    val tests: SelfTests? = null,
)

/** Unita' e scala del mode 06 (Unit And Scaling ID, SAE J1979 allegato E); [unit] vuota = numero puro. */
class Uas(val scale: Double, val unit: String, val offset: Double = 0.0) {
    companion object {
        private val TABLE: Map<Int, Uas> = mapOf(
            0x01 to Uas(1.0, ""), 0x02 to Uas(0.1, ""), 0x03 to Uas(0.01, ""), 0x04 to Uas(0.001, ""),
            0x05 to Uas(0.0000305, ""), 0x06 to Uas(0.000305, ""), 0x07 to Uas(0.25, "rpm"),
            0x08 to Uas(0.01, "km/h"), 0x09 to Uas(1.0, "km/h"), 0x0A to Uas(0.122, "mV"),
            0x0B to Uas(0.001, "V"), 0x0C to Uas(0.01, "V"), 0x0D to Uas(0.00390625, "mA"),
            0x0E to Uas(0.001, "A"), 0x0F to Uas(0.01, "A"), 0x10 to Uas(1.0, "ms"), 0x11 to Uas(0.1, "s"),
            0x12 to Uas(1.0, "s"), 0x13 to Uas(1.0, "mΩ"), 0x14 to Uas(1.0, "Ω"), 0x15 to Uas(1.0, "kΩ"),
            0x16 to Uas(0.1, TempUnit.CELSIUS.symbol, -40.0), 0x17 to Uas(0.01, "kPa"), 0x18 to Uas(0.0117, "kPa"),
            0x19 to Uas(0.079, "kPa"), 0x1A to Uas(1.0, "kPa"), 0x1B to Uas(10.0, "kPa"), 0x1C to Uas(0.01, "°"),
            0x1D to Uas(0.5, "°"), 0x1E to Uas(0.0000305, ""), 0x1F to Uas(0.05, ""), 0x20 to Uas(0.00390625, ""),
            0x21 to Uas(0.001, "Hz"), 0x22 to Uas(1.0, "Hz"), 0x23 to Uas(1.0, "kHz"), 0x24 to Uas(1.0, ""),
            0x25 to Uas(1.0, "km"), 0x26 to Uas(0.1, "mV/ms"), 0x27 to Uas(0.01, "g/s"), 0x28 to Uas(1.0, "g/s"),
            0x29 to Uas(0.25, "Pa/s"), 0x2A to Uas(0.001, "kg/h"), 0x2B to Uas(1.0, ""), 0x2C to Uas(0.01, "g"),
            0x2D to Uas(0.01, "mg"), 0x2F to Uas(0.01, "%"), 0x30 to Uas(0.001526, "%"), 0x31 to Uas(0.001, "l"),
            0x33 to Uas(0.00024414, ""), 0x34 to Uas(1.0, "min"), 0x35 to Uas(10.0, "ms"), 0x36 to Uas(0.01, "g"),
            0x37 to Uas(0.1, "g"), 0x38 to Uas(1.0, "g"), 0x39 to Uas(0.01, "%", -327.68),
            0x81 to Uas(1.0, ""), 0x82 to Uas(0.1, ""), 0x83 to Uas(0.01, ""), 0x84 to Uas(0.001, ""),
            0x85 to Uas(0.0000305, ""), 0x86 to Uas(0.000305, ""), 0x8A to Uas(0.122, "mV"), 0x8B to Uas(0.001, "V"),
            0x8C to Uas(0.01, "V"), 0x8D to Uas(0.00390625, "mA"), 0x8E to Uas(0.001, "A"), 0x90 to Uas(1.0, "ms"),
            0x96 to Uas(0.1, TempUnit.CELSIUS.symbol), 0x99 to Uas(0.1, "kPa"), 0x9C to Uas(0.01, "°"), 0x9D to Uas(0.5, "°"),
            0xA8 to Uas(1.0, "g/s"), 0xA9 to Uas(0.25, "Pa/s"), 0xAD to Uas(0.01, "mg"), 0xAE to Uas(0.1, "mg"),
            0xAF to Uas(0.01, "%"), 0xB0 to Uas(0.003052, "%"), 0xB1 to Uas(2.0, "mV/s"), 0xFC to Uas(0.01, "kPa"),
            0xFD to Uas(0.001, "kPa"), 0xFE to Uas(0.25, "Pa"),
        )

        fun of(id: Int): Uas? = TABLE[id]
    }
}

/** Come l'adattatore scrive chi risponde, con le intestazioni accese (ATH1). */
enum class HeaderKind {
    /** CAN a 11 bit: "7E8", poi il controllo di frame. */
    CAN11,
    /** CAN a 29 bit: "18DAF110" (l'ultimo byte e' la centralina), poi il controllo di frame. */
    CAN29,
    /** J1850, ISO 9141 e KWP2000: tre byte, il terzo e' la centralina, e in fondo il controllo. */
    BUS,
}

/** Dalle righe dell'ELM327 ai messaggi delle centraline, e dai messaggi ai dati. */
object DiagDecoder {
    private val CAN11 = Regex("7E[89A-F]([0-9A-F]{2})+")
    private val CAN29 = Regex("18DAF1([0-9A-F]{2})+")

    /** La riga comincia con l'intestazione attesa? (Certi cloni accettano ATH1 e non la stampano.) */
    fun hasHeader(line: String, kind: HeaderKind): Boolean = when (kind) {
        HeaderKind.CAN11 -> line.length >= 7 && CAN11.matches(line)
        HeaderKind.CAN29 -> line.length >= 12 && CAN29.matches(line)
        HeaderKind.BUS -> HEX.matches(line) && line.length >= 10 && hexBytes(line.take(4)).let { (a, b) ->
            (b == 0x6B && (a == 0x48 || a == 0x41)) || (b == 0xF1 && a >= 0x80)
        }
    }

    /**
     * Come [parse], ma con le intestazioni: ogni frame dice di che centralina e', quindi i messaggi
     * lunghi si ricompongono anche se arrivano intrecciati.
     */
    fun parseHeaders(mode: Int, lines: List<String>, kind: HeaderKind): Reply {
        class Open(val length: Int, first: List<Int>) { val bytes = first.toMutableList(); var next = 1 }
        val whole = mutableListOf<EcuMessage>()
        val open = linkedMapOf<String, Open>()
        var noData = false
        var error = false
        for (line in lines) {
            if (line.startsWith("NODATA")) { noData = true; continue }
            if (!hasHeader(line, kind)) { error = true; continue }
            if (kind == HeaderKind.BUS) {
                val b = hexBytes(line)
                val ecu = "%02X".format(b[2])
                // KWP: la lunghezza sta nei 6 bit bassi del primo byte, o a zero nel byte dopo.
                val kwp = b[1] == 0xF1
                val from = if (kwp && b[0] and 0x3F == 0) 4 else 3
                val length = if (!kwp) b.size - 4 else if (from == 4) b[3] else b[0] and 0x3F
                if (length < 1 || b.size < from + length) error = true
                else whole += EcuMessage(ecu, b.subList(from, from + length))
                continue
            }
            val idLength = if (kind == HeaderKind.CAN11) 3 else 8
            val ecu = if (kind == HeaderKind.CAN11) line.take(3) else line.substring(6, 8)
            val b = hexBytes(line.substring(idLength))
            when (b[0] shr 4) {
                0 -> if (b[0] == 0 || b.size < b[0] + 1) error = true else whole += EcuMessage(ecu, b.subList(1, b[0] + 1))
                1 -> {
                    if (b.size < 3) { error = true; continue }
                    if (open.remove(ecu) != null) error = true // il messaggio prima non e' mai finito
                    open[ecu] = Open((b[0] and 0x0F) * 256 + b[1], b.drop(2))
                }
                2 -> {
                    val o = open[ecu]
                    if (o == null || o.next % 16 != b[0] and 0x0F) { // un frame perso: il messaggio non vale
                        error = true
                        open.remove(ecu)
                        continue
                    }
                    o.bytes += b.drop(1)
                    o.next++
                    if (o.bytes.size >= o.length) {
                        whole += EcuMessage(ecu, o.bytes.take(o.length))
                        open.remove(ecu)
                    }
                }
                3 -> {} // controllo di flusso
                else -> error = true
            }
        }
        if (open.isNotEmpty()) error = true
        var refused = false
        val messages = mutableListOf<EcuMessage>()
        for (m in whole) when (refusal(mode, m.bytes)) {
            null -> if (m.bytes.first() == mode + 0x40) messages += m
            Refusal.NOT_SUPPORTED -> refused = true
            Refusal.WAIT -> {}
            Refusal.OTHER -> error = true
        }
        return reply(messages, error, refused, noData, can = kind != HeaderKind.BUS)
    }

    private enum class Refusal { NOT_SUPPORTED, WAIT, OTHER }

    /** 7F <mode> <motivo>: 78 = «aspetta», 10-12, 31, 7E e 7F = non previsto (o non senza una sessione di diagnosi); null se non e' un rifiuto. */
    private fun refusal(mode: Int, b: List<Int>): Refusal? {
        if (b.size < 3 || b[0] != 0x7F || b[1] != mode) return null
        return when (b[2]) {
            0x10, 0x11, 0x12, 0x31, 0x7E, 0x7F -> Refusal.NOT_SUPPORTED
            0x78 -> Refusal.WAIT
            // A una centralina sola: c'e', ma cosi' non risponde (accesso protetto). Il 22 (condizioni) e' passeggero.
            0x13, 0x14, 0x33, 0x80 -> if (mode >= 0x19) Refusal.NOT_SUPPORTED else Refusal.OTHER
            else -> Refusal.OTHER
        }
    }

    private fun reply(messages: List<EcuMessage>, garbled: Boolean, refused: Boolean, noData: Boolean, can: Boolean): Reply {
        val outcome = when {
            messages.isNotEmpty() -> Outcome.OK
            garbled -> Outcome.FAILED
            refused -> Outcome.UNSUPPORTED
            noData -> if (can) Outcome.UNSUPPORTED else Outcome.NO_ANSWER
            else -> Outcome.FAILED
        }
        return Reply(messages, outcome, garbled && messages.isNotEmpty(), refused)
    }

    private val HEX = Regex("[0-9A-F]+")
    private val FRAME = Regex("([0-9A-F]):([0-9A-F]+)")

    fun hexBytes(s: String): List<Int> =
        (0 until s.length / 2).map { s.substring(it * 2, it * 2 + 2).toInt(16) }

    /**
     * Messaggi di risposta alla richiesta del mode [mode], da righe senza spazi e senza intestazioni
     * (ripiego per gli adattatori che rifiutano ATH1; se no [parseHeaders]).
     *
     * CAN: un messaggio corto sta su una riga ("43010133"); uno lungo arriva come lunghezza
     * ("00A"), "0:4304...", "1:...". Con piu' centraline i frame di messaggi diversi possono
     * alternarsi: ognuno va al messaggio che aspetta quel numero; se sono in due ad aspettarlo
     * non si puo' sapere di chi e', e quei messaggi si scartano ([Reply.garbled]).
     * Altri protocolli: ogni riga e' un messaggio.
     */
    fun parse(mode: Int, lines: List<String>, can: Boolean): Reply {
        class Open(val length: Int?) {
            val bytes = mutableListOf<Int>()
            var frames = 0
            var bad = false
            val full get() = length != null && bytes.size >= length
        }
        val single = mutableListOf<EcuMessage>()
        val open = mutableListOf<Open>()
        val lengths = ArrayDeque<Int>()
        var refused = false
        var noData = false
        var error = false
        val answer = mode + 0x40
        for (line in lines) {
            if (line.startsWith("NODATA")) { noData = true; continue }
            val frame = FRAME.matchEntire(line)
            if (frame != null) {
                val index = frame.groupValues[1].toInt(16)
                val bytes = hexBytes(frame.groupValues[2])
                val waiting = open.filter { !it.full && it.frames > 0 && it.frames % 16 == index }
                if (index == 0 && bytes.firstOrNull() == answer && waiting.isEmpty()) {
                    open += Open(lengths.removeFirstOrNull()).apply { this.bytes += bytes; frames = 1 }
                    continue
                }
                if (waiting.isEmpty()) { error = true; continue }
                if (waiting.size > 1) waiting.forEach { it.bad = true }
                // Il primo ad aspettarlo va avanti comunque: serve a riconoscere i frame che seguono.
                waiting.first().apply { this.bytes += bytes; frames++ }
                continue
            }
            if (!HEX.matches(line)) { error = true; continue } // "CANERROR", "BUFFERFULL", "?"...
            if (line.length == 3) { lengths.addLast(line.toInt(16)); continue }
            val bytes = hexBytes(line)
            when {
                bytes.firstOrNull() == answer -> single += EcuMessage("", bytes)
                else -> when (refusal(mode, bytes)) {
                    Refusal.NOT_SUPPORTED -> refused = true
                    Refusal.OTHER -> error = true
                    Refusal.WAIT, null -> {}
                }
            }
        }
        val good = open.filter { !it.bad && (it.length == null || it.full) }
        val garbled = good.size < open.size || error
        val messages = single + good.map { EcuMessage("", if (it.length != null) it.bytes.take(it.length) else it.bytes) }
        return reply(messages, garbled, refused, noData, can)
    }

    /**
     * Codici dei mode 03, 07 e 0A. CAN: dopo il mode c'e' quanti sono; altri protocolli: tre codici
     * per messaggio, i posti vuoti a 0000.
     */
    fun codes(reply: Reply, can: Boolean): CodeList {
        if (reply.outcome != Outcome.OK) return CodeList(reply.outcome)
        val out = mutableListOf<EcuCode>()
        var short = false
        for (m in reply.messages) {
            var data = m.bytes.drop(1)
            if (can) {
                val count = data.firstOrNull() ?: 0
                data = data.drop(1)
                if (data.size < count * 2) short = true
                data = data.take(count * 2)
            }
            for (i in 0 until data.size / 2) Dtc.decode(data[i * 2], data[i * 2 + 1])?.let { out += EcuCode(it, m.ecu) }
        }
        return CodeList(Outcome.OK, out.distinct(), reply.garbled || short, reply.messages.map { it.ecu }.toSet())
    }

    const val UDS_WAIT = "7F1978"

    /**
     * Guasti del servizio 19, tipo 02: 59 02, maschera, poi quattro byte l'uno (due di codice, tipo di guasto,
     * stato). Se arriva solo il primo pezzo di una risposta lunga il primo codice si legge lo stesso.
     */
    fun udsCodes(lines: List<String>): UdsCodes {
        val reply = parse(0x19, lines, can = true)
        val out = mutableListOf<EcuCode>()
        val detail = mutableListOf<String>()
        var short = reply.garbled
        for (m in reply.messages) {
            if (m.bytes.size < 3 || m.bytes[1] != 0x02) { short = true; continue }
            for (b in m.bytes.drop(3).chunked(4)) {
                if (b.size < 4) { short = true; continue }
                val code = Dtc.decode(b[0], b[1]) ?: continue
                detail += "%s-%02X/%02X".format(code, b[2], b[3])
                if (b[3] and Psa.FAULT_MASK != 0) out += EcuCode(code, "")
            }
        }
        if (reply.outcome != Outcome.OK) {
            val head = lines.firstOrNull { it.startsWith("0:5902") && it.length >= 12 && HEX.matches(it.drop(2)) }?.let { hexBytes(it.drop(2)) }
            val code = head?.let { Dtc.decode(it[3], it[4]) }
            if (code != null) return UdsCodes(CodeList(Outcome.OK, listOf(EcuCode(code, "")), partial = true), "$code, poi interrotta")
            // Aveva detto «aspetta»: la richiesta la conosce, e' la risposta che non e' arrivata.
            val outcome = if (UDS_WAIT in lines && !reply.refused) Outcome.FAILED else reply.outcome
            return UdsCodes(CodeList(outcome), lines.joinToString(" ").take(40))
        }
        return UdsCodes(CodeList(Outcome.OK, out.distinct(), short), detail.joinToString(" "))
    }

    /** PID presenti in una bitmap di 32 bit: il bit piu' alto e' [base] + 1. */
    fun bitmap(base: Int, bytes: List<Int>): Set<Int> {
        if (bytes.size < 4) return emptySet()
        val out = sortedSetOf<Int>()
        for (i in 0 until 32) if (bytes[i / 8] and (0x80 shr (i % 8)) != 0) out += base + i + 1
        return out
    }

    private val COMMON = listOf(Monitor.MISFIRE, Monitor.FUEL, Monitor.COMPONENTS)
    private val SPARK = listOf(Monitor.CATALYST, Monitor.HEATED_CATALYST, Monitor.EVAP, Monitor.SECONDARY_AIR,
        Monitor.GPF_OR_AC, Monitor.O2_SENSOR, Monitor.O2_HEATER, Monitor.EGR_VVT)
    private val COMPRESSION = listOf(Monitor.NMHC_CATALYST, Monitor.NOX, null, Monitor.BOOST,
        null, Monitor.EXHAUST_SENSOR, Monitor.PARTICULATE, Monitor.EGR_VVT)

    /**
     * Byte A-D dei PID 01 e 41. A: spia e numero di codici (solo PID 01). B: bit 0-2 controlli
     * previsti, 4-6 non completati, bit 3 = motore ad accensione spontanea. C e D: gli altri
     * otto controlli, previsti e non completati, con significato diverso fra benzina e diesel.
     * [knownDiesel]: il tipo di motore gia' saputo dal PID 01, che vale anche per il 41.
     */
    fun readiness(ecu: String, d: List<Int>, knownDiesel: Boolean? = null): Readiness? {
        if (d.size < 4) return null
        val diesel = knownDiesel ?: (d[1] and 0x08 != 0)
        val done = linkedMapOf<Monitor, Boolean>()
        COMMON.forEachIndexed { i, m -> if (d[1] and (1 shl i) != 0) done[m] = d[1] and (0x10 shl i) == 0 }
        (if (diesel) COMPRESSION else SPARK).forEachIndexed { i, m ->
            if (m != null && d[2] and (1 shl i) != 0) done[m] = d[3] and (1 shl i) == 0
        }
        return Readiness(ecu, d[0] and 0x80 != 0, d[0] and 0x7F, diesel, done)
    }

    /** Test del mode 06 su CAN: dopo il 46, blocchi di 9 byte (MID, TID, unita', valore, minimo, massimo). */
    fun selfTests(m: EcuMessage): List<SelfTest> = m.bytes.drop(1).chunked(9).filter { it.size == 9 }.map { b ->
        SelfTest(m.ecu, b[0], b[1], b[2], b[3] * 256 + b[4], b[5] * 256 + b[6], b[7] * 256 + b[8])
    }
}
