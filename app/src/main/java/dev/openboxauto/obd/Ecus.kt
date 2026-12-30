package dev.openboxauto.obd

/**
 * Indirizzo di una centralina sul CAN, come lo vuole l'ELM327: a 11 bit ("7E4" e "7EC") o a 29 ("18DADBF1" e
 * "18DAF1DB"). [ext] e' il numero della centralina dentro il messaggio (BMW: tutte ascoltano 6F1).
 */
data class CanAddress(val tx: String, val rx: String, val ext: String = "") {
    val wide: Boolean get() = tx.length == 8

    /** Comandi che indirizzano l'adattatore a questa centralina sola. */
    val on: List<String> get() = buildList {
        if (wide) { add("ATCP${tx.take(2)}"); add("ATSH${tx.drop(2)}") } else add("ATSH$tx")
        add("ATCRA$rx")
        if (ext.isNotEmpty()) add("ATCEA$ext")
    }

    /** Come chiedere il resto di una risposta lunga: «manda tutto, 10 ms fra un frame e l'altro». */
    val flow: List<String> get() = listOf("ATFCSH$tx", "ATFCSD${ext}30000A")

    /** Nome corto: "7E4", "DB", "6F1/07". */
    val short: String get() = if (wide && tx.startsWith("18DA")) tx.substring(4, 6) else if (ext.isEmpty()) tx else "$tx/$ext"
}

/** Un guasto dal servizio 19: codice, tipo di guasto (terzo byte) e stato. */
data class UdsFault(val code: String, val type: Int, val status: Int) {
    /** Presente adesso, confermato in passato, o visto ma non ancora confermato. */
    val state: State get() = if (status and 0x01 != 0) State.PRESENT else if (status and 0x08 != 0) State.STORED else State.PENDING

    enum class State { PRESENT, STORED, PENDING }
}

/** Una centralina che ha risposto; [faults] vale solo con [outcome] OK. [info]: DID -> testo ([Ecus.INFO]). */
data class Ecu(val address: CanAddress, val kind: String, val outcome: Outcome, val faults: List<UdsFault> = emptyList(),
    val partial: Boolean = false, val info: Map<Int, String> = emptyMap())

/** Diagnosi di tutte le centraline: [done] indirizzi provati su [total]. */
data class EcuScan(val total: Int, val done: Int = 0, val found: List<Ecu> = emptyList(), val running: Boolean = true)

/**
 * Le centraline dell'auto oltre al motore: ABS, airbag, sterzo, quadro, batteria... Si chiede a ognuna l'elenco dei guasti
 * (UDS, servizio 19) e come si chiama il ricambio (servizio 22). Solo letture, nella sessione normale: chi le rifiuta
 * resta senza elenco, sessioni di diagnosi non se ne aprono. Gli indirizzi stanno in moduli.txt; se la marca non c'e' si
 * provano tutti quelli da 700 a 7DE con la risposta 8 numeri dopo, il caso piu' comune.
 */
object Ecus {
    /** Guasti presenti (01), in attesa (04) e confermati (08). */
    const val FAULTS = "19020D"
    const val MASK = 0x0D

    /** Ricambio, hardware, versione del software (due DID: del costruttore dell'auto e di chi fa la centralina). */
    val INFO: List<Int> = listOf(0xF187, 0xF191, 0xF189, 0xF195)
    val REQUESTS: Set<String> = INFO.map { "22%04X".format(it) }.toSet() + FAULTS

    class Slot(val address: CanAddress, val kind: String)

    private val lines = Ecus::class.java.getResourceAsStream("moduli.txt")!!.bufferedReader().use { r -> r.readLines() }
        .filter { it.isNotBlank() && it[0] != '#' }.map { it.split('|') }

    private val ENGINE = (0x7E0..0x7E7).map { slot("%03X".format(it) + when (it) { 0x7E0 -> ":engine"; 0x7E1 -> ":transmission"; else -> "" }) }
    private val ALL11: List<Slot> = ENGINE + ((0x700..0x7DE) - 0x740).map { slot("%03X".format(it)) } // la 740 delle MG puo' far suonare l'antifurto

    private val MAKES: Map<String, List<Slot>> = lines.filter { it[0] == "make" }.flatMap { l ->
        val slots = l[2].split(' ').flatMap { if (it == "*") ALL11 else listOf(slot(it)) }.distinctBy { it.address }
        l[1].split(';').map { it to slots }
    }.toMap()

    /** Terzo byte del codice -> tipo di guasto (R.string.fault_...). */
    val TYPES: Map<Int, String> = lines.filter { it[0] == "fault" }.flatMap { l -> l[1].split(' ').map { it.toInt(16) to l[2] } }.toMap()

    private fun slot(text: String): Slot {
        val (address, kind) = text.split(':').let { it[0] to it.getOrElse(1) { "" } }
        val (from, ext) = address.split('/').let { it[0] to it.getOrElse(1) { "" } }
        val tx = from.substringBefore('>')
        return Slot(CanAddress(tx, if ('>' in from) from.substringAfter('>') else "%03X".format(tx.toInt(16) + 8), ext), kind)
    }

    /** Indirizzi della norma ISO 15765 a 29 bit: solo questi hanno un nome che vale per piu' marche. */
    private val NAMES29 = mapOf(0x10 to "engine", 0x18 to "transmission", 0x28 to "abs", 0x30 to "steering", 0x40 to "body", 0x58 to "airbag", 0x60 to "cluster", 0x98 to "hvac")
    private val ALL29: List<Slot> = (0x01..0xEF).map { Slot(CanAddress("18DA%02XF1".format(it), "18DAF1%02X".format(it)), NAMES29[it].orEmpty()) }

    /** Quali centraline cercare; vuoto se l'auto non usa il CAN. [protocol] come lo dice ATDPN. */
    fun slots(make: String, protocol: String): List<Slot> = when (protocol.lastOrNull()) {
        '6', '8' -> MAKES[make.trim().lowercase()] ?: ALL11
        // A 29 bit le marche con un elenco loro tengono spesso altre centraline a 11 (Nissan, Renault); con "*" sarebbero troppe.
        '7', '9' -> (MAKES[make.trim().lowercase()].orEmpty().let { own -> own.filter { it.address.wide || own.size < ALL11.size } } + ALL29).distinctBy { it.address }
        else -> emptyList()
    }

    /** Tutti gli indirizzi che l'adattatore puo' ricevere da qui. */
    val ADDRESSES: Set<CanAddress> by lazy { (MAKES.values.flatten() + ALL11 + ALL29).map { it.address }.toSet() }

    /** Codice (3 byte) e stato, dopo 59 02 e la maschera. Quelli senza nessun bit di [MASK] non sono guasti. */
    fun faults(message: List<Int>): List<UdsFault> = message.drop(3).chunked(4).filter { it.size == 4 && it[3] and MASK != 0 }
        .mapNotNull { b -> Dtc.decode(b[0], b[1])?.let { UdsFault(it, b[2], b[3]) } }.distinct()

    /** Testo di un DID: solo caratteri leggibili; null se e' vuoto o non e' un testo. */
    fun text(data: List<Int>): String? {
        val b = data.dropLastWhile { it == 0 || it == 0xFF || it == 0x20 || it == 0xAA || it == 0x55 }.dropWhile { it == 0 || it == 0x20 }
        if (b.isEmpty() || b.any { it !in 0x20..0x7E }) return null
        return b.map { it.toChar() }.joinToString("").trim().takeIf { s -> s.length >= 2 && s.any { it.isLetterOrDigit() } }
    }
}
