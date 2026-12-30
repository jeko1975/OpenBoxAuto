package dev.openboxauto.obd

import android.os.SystemClock
import java.io.IOException

/**
 * Protocollo dell'ELM327 (testo ASCII, comandi chiusi da CR, risposta chiusa dal prompt '>').
 *
 * SOLA LETTURA: ogni comando passa da [ReadOnly.check], che lascia passare solo i comandi AT
 * di impostazione dell'adattatore elencati e le richieste che leggono: "01xx" (dati correnti),
 * "02xx00" (dati salvati al momento del guasto), "03", "07" e "0A" (codici memorizzati, in attesa
 * e permanenti), "06xx" (esito dei test interni), "0902" (numero di telaio) e i pochi "22xxxx"
 * elencati in [Psa] piu' "190209" (dati e guasti delle auto PSA, solo dentro [psa]); dentro [at], a una centralina sola,
 * le letture di [Ecus] e di [Ev] (servizi 19, 21 e 22). Nessun altro mode
 * puo' partire con [send]: il 04 (cancella i codici e azzera i controlli) sta solo in
 * [clearDtcs], quelli che scrivono nella centralina o comandano attuatori non sono nel codice.
 */
class Elm327(private val transport: ObdTransport) {

    /** Versione dichiarata dall'adattatore ("ELM327 v1.5"). */
    var version = ""
        private set

    /** Protocollo scelto dall'adattatore dopo la ricerca automatica ("6" = CAN 11 bit 500k). */
    var protocol = ""
        private set

    val isCan: Boolean get() = protocol.lastOrNull()?.let { it in "6789ABC" } == true

    private val buf = ByteArray(256)

    /** Inizializzazione: reset, niente eco/a capo/spazi/intestazioni, protocollo automatico. */
    fun init() {
        settle()
        val reset = send("ATZ", 4000)
        version = reset.lastOrNull { it.contains("ELM", ignoreCase = true) } ?: reset.lastOrNull().orEmpty()
        // Senza OK la risposta era di un comando prima (un saluto arrivato tardi): le altre sarebbero tutte spostate di uno.
        for (i in 1..3) if (send("ATE0", 2000).any { "OK" in it }) break else settle()
        for (cmd in listOf("ATL0", "ATS0", "ATH0", "ATSP0")) send(cmd, 2000)
    }

    /** Butta quello che l'adattatore manda da se' appena collegato (certi Wi-Fi e Bluetooth salutano), fino al prompt o a 300 ms. */
    private fun settle() {
        val input = transport.input
        val end = SystemClock.elapsedRealtime() + 300
        while (SystemClock.elapsedRealtime() < end) {
            val n = input.available()
            if (n == 0) { Thread.sleep(8); continue }
            val read = input.read(buf, 0, minOf(buf.size, n))
            if (read < 0 || (0 until read).any { buf[it].toInt() == '>'.code }) return
        }
    }

    /**
     * PID supportati (mode 01, PID 00/20/40... fino ad A0): bitmap di 32 bit, il bit piu' alto e' il PID
     * successivo alla base. L'ultimo bit dice se esiste la pagina dopo. La prima richiesta
     * fa partire la ricerca del protocollo, che puo' durare una decina di secondi.
     * Vuoto se l'auto non risponde (quadro spento).
     */
    fun supportedPids(): Set<Int> {
        val out = sortedSetOf<Int>()
        var empty = false
        single.clear()
        for (base in 0x00..0xA0 step 0x20) {
            if (base != 0 && base !in out) break
            val data = mode01(base, if (base == 0) 15000 else 3000)
            if (data.isEmpty()) break
            val maps = data.map { DiagDecoder.bitmap(base, it.toList()).toSet() }.sortedBy { it.size }
            single += maps.last() - maps.dropLast(1).flatten().toSet()
            // Piu' centraline possono rispondere: si uniscono le loro bitmap.
            for (bytes in data) {
                if (bytes.size < 4) continue
                val bits = (bytes[0].toLong() shl 24) or (bytes[1].toLong() shl 16) or (bytes[2].toLong() shl 8) or bytes[3].toLong()
                if (base == 0) empty = true
                for (i in 0 until 32) if (bits and (1L shl (31 - i)) != 0L) out += base + i + 1
            }
        }
        if (out.isNotEmpty() || empty) protocol = findProtocol()
        together = protocol.lastOrNull() in '6'..'9'
        // Certe auto rispondono con l'elenco vuoto ma i valori li danno: si provano i soliti.
        if (out.isEmpty() && empty) for (p in USUAL) if (mode01(p, 2000).any { it.isNotEmpty() }) out += p
        fun first(pid: Int) = (if (pid in out) mode01(pid, 2000).firstOrNull { b -> b.any { it != 0 } } else null) ?: IntArray(0)
        scales = ObdScales(first(0x4F), first(0x50))
        addSensors(out)
        return out
    }

    /** L'adattatore non sa dire il protocollo: i codici si leggono in modo diverso su CAN, a indovinare se ne inventano. */
    private var protocolUnknown = false

    /** Il numero del protocollo; certi cloni non lo sanno (ATDPN: "0" o "?"), ma il nome si'. */
    private fun findProtocol(): String {
        fun ask(cmd: String) = try { send(cmd, 2000) } catch (e: IOException) { emptyList() }
        val number = ask("ATDPN").firstOrNull { PROTOCOL.matches(it) }
        val found = number ?: ask("ATDP").firstNotNullOfOrNull { protocolByName(it) }.orEmpty()
        protocolUnknown = found.isEmpty()
        return found
    }

    /** Dei PID con piu' valori ([ObdPid.at]) tiene solo quelli che l'auto ha: lo dice il primo byte della risposta. */
    private fun addSensors(have: MutableSet<Int>) {
        val shared = ObdPid.entries.filter { it.did == 0 && (it.bit != 0 || it.pid != it.request) && it.request in have }
        for ((request, values) in shared.groupBy { it.request }) {
            val data = if (values.all { it.bit == 0 }) null else mode01(request, 2000)
            for (p in values) if (if (p.bit == 0) true else data != null && data.any { p.present(it) }) have += p.pid else have -= p.pid
        }
    }

    /**
     * Certi cloni con la ricerca automatica non trovano l'auto anche se c'e': i protocolli uno per uno (ATTP: prova
     * senza salvarlo nell'adattatore), i CAN per primi. Come [supportedPids]; vuoto se non risponde con nessuno.
     * E' lunga: [Obd] la fa solo se la tensione dice che il motore gira.
     */
    fun supportedPidsOneByOne(): Set<Int> {
        for (p in PROTOCOLS) {
            if ("OK" !in send("ATTP$p", 2000)) continue
            val found = try { supportedPids() } catch (e: NoCarException) { emptySet() }
            if (found.isNotEmpty()) {
                if (protocolUnknown) { protocol = "$p"; protocolUnknown = false }
                return found
            }
        }
        send("ATSP0", 2000)
        return emptySet()
    }

    /** Massimi dichiarati dall'auto. */
    private var scales = ObdScales()
    /** Quanti valori ha ogni centralina: quella che ne ha di piu' e' sempre quella del motore. */
    private val rank = mutableMapOf<String, Int>()

    private var shared = -1
    private var sharedData: List<IntArray> = emptyList()
    private val served = mutableSetOf<Int>()

    /** Valore di un PID della scheda; null se l'auto non lo da' in questo momento. */
    fun read(pid: ObdPid): Double? {
        require(pid.did == 0) { "${pid.name} si legge con psa()" }
        // Piu' valori nella stessa risposta: finche' se ne leggono di diversi non la si richiede.
        if (pid.request != shared || !served.add(pid.pid)) {
            sharedData = best(pid, mode01(pid.request, 2000))
            shared = pid.request
            served.clear()
            served += pid.pid
        }
        return sharedData.firstNotNullOfOrNull { pid.value(it) }?.let { it * scales.of(pid) }
    }

    /** Piu' valori in una richiesta: solo su CAN, finche' auto e adattatore rispondono bene. */
    var together = false
    /** Valori che da' una centralina sola: gli altri si chiedono uno per volta, per scegliere quella giusta. */
    private val single = mutableSetOf<Int>()
    private var good = 0
    private var bad = 0
    /** L'adattatore a piu' valori insieme non ha mai risposto. */
    val togetherFailed: Boolean get() = bad > 0 && good == 0

    private fun easy(p: ObdPid) = together && p.request in single && p.request in SIZE

    /** Quante richieste servono per leggerli. */
    private fun cost(pids: List<ObdPid>): Int {
        val (a, b) = pids.partition { easy(it) }
        return (a.distinctBy { it.request }.size + TOGETHER - 1) / TOGETHER + b.distinctBy { it.request }.size
    }

    /** I valori lenti di questo giro, da [at] in poi: insieme ne entrano molti di piu' nello stesso tempo. */
    fun some(first: List<ObdPid>, slow: List<ObdPid>, at: Int, extra: Int): List<ObdPid> {
        val out = mutableListOf<ObdPid>()
        val limit = cost(first) + if (together) extra - 1 else extra
        for (i in slow.indices) {
            val p = slow[(at + i) % slow.size]
            if (cost(first + out + p) > limit) break
            out += p
        }
        return out
    }

    /** I valori di [pids] con meno richieste che si puo'; quelli da soli si leggono finche' [go]. */
    fun readAll(pids: List<ObdPid>, go: () -> Boolean = { true }, put: (ObdPid, Double?) -> Unit) {
        val got = mutableMapOf<Int, IntArray>()
        for (some in pids.filter { easy(it) }.map { it.request }.distinct().chunked(TOGETHER)) {
            if (some.size > 1 && together && go()) got += group(some)
        }
        for (p in pids) if (go()) put(p, got[p.request]?.let { b -> p.value(b)?.let { it * scales.of(p) } } ?: if (p.request in got) null else read(p))
    }

    private fun group(some: List<Int>): Map<Int, IntArray> {
        val lines = try {
            send("01" + some.joinToString("") { "%02X".format(it) }, 2000).filter { !it.startsWith("NODATA") }
        } catch (e: IOException) {
            bad++
            throw e
        }
        val whole = if (lines.size > 1 && lines.all { it.length == 3 || it[1] == ':' }) joined(lines) else lines.singleOrNull()
        val out = whole?.takeIf { HEX.matches(it) }?.let { split(it, some) }
        if (out == null) {
            bad++
            together = bad <= 2 + good / 20
            return emptyMap()
        }
        good++
        single -= some.toSet() - out.keys // chi manca si chiede da solo
        return out
    }

    /** Se piu' centraline danno valori diversi (ibride): per la velocita' il piu' alto, per il resto quella del motore. */
    private fun best(p: ObdPid, data: List<IntArray>): List<IntArray> {
        val have = data.mapNotNull { b -> p.value(b)?.let { it to b } }
        if (have.size < 2) return data
        val good = have.filter { p.credible(it.first) }.ifEmpty { have }
        val top = good.maxOf { it.first }
        val low = good.minOf { it.first }
        return when {
            p == ObdPid.SPEED -> good.sortedByDescending { it.first }.map { it.second }
            top - low > maxOf(3.0, 0.1 * maxOf(kotlin.math.abs(top), kotlin.math.abs(low))) -> engineFirst(p).ifEmpty { good.map { it.second } }
            else -> good.map { it.second }
        }
    }

    /** La stessa richiesta con le intestazioni: prima la centralina che ha piu' valori. */
    private fun engineFirst(p: ObdPid): List<IntArray> = try {
        diagnosis {
            if (!headers) return@diagnosis emptyList()
            if (rank.isEmpty()) for (base in listOf(0x00, 0x20, 0x40, 0x60)) {
                var more = false
                for (m in request(1, "01%02X".format(base)).messages) if (m.bytes.getOrNull(1) == base) {
                    val some = DiagDecoder.bitmap(base, m.bytes.drop(2))
                    rank[m.ecu] = (rank[m.ecu] ?: 0) + some.size
                    if (base + 0x20 in some) more = true
                }
                if (!more) break
            }
            request(1, "01%02X".format(p.request)).messages.filter { it.bytes.getOrNull(1) == p.request }
                .sortedWith(compareBy({ -(rank[it.ecu] ?: 0) }, { it.ecu })).map { it.bytes.drop(2).toIntArray() }
                .filter { b -> p.value(b)?.let { p.credible(it) } == true }
        }
    } catch (e: AdapterStateException) {
        throw IOException(e.message)
    }

    /** Primo byte di dati di un PID del mode 01 (codici come il tipo di carburante); null se non risponde. */
    fun readByte(pid: Int): Int? = mode01(pid, 2000).firstOrNull { it.isNotEmpty() }?.get(0)

    /**
     * Chilometri totali dal PID standard A6, se l'auto lo dichiara (poche, quasi tutte dal 2019 in poi);
     * null altrimenti.
     */
    fun odometer(supported: Set<Int>): Double? {
        if (ODOMETER !in supported) return null
        val b = mode01(ODOMETER, 2000).firstOrNull { it.size >= 4 } ?: return null
        return Psa.unsigned(b.copyOf(4)) / 10.0
    }

    /** L'adattatore non sa dire la tensione (alcuni cloni), o non ha risposto: non si riprova. */
    private var voltsRefused = false

    /** Tensione misurata dall'adattatore sulla presa OBD (ATRV, "12.4V"); null se non la da'. */
    fun adapterVolts(): Double? {
        if (voltsRefused || headers || psaAddress || target != null) return null
        val v = try {
            send("ATRV", 1000).firstNotNullOfOrNull { VOLTS.matchEntire(it)?.groupValues?.get(1)?.toDoubleOrNull() }
        } catch (e: IOException) { null }
        if (v == null) voltsRefused = true
        return v
    }

    /** PID 01: spia motore accesa e numero di codici memorizzati, di tutte le centraline; null se non risponde. */
    fun monitorStatus(): Pair<Boolean, Int>? {
        val a = mode01(ObdPid.MONITOR_STATUS, 2000).mapNotNull { it.firstOrNull() }.ifEmpty { return null }
        return a.any { it and 0x80 != 0 } to a.sumOf { it and 0x7F }
    }

    // ---- diagnosi (sola lettura) ----

    /** Intestazioni accese, o forse accese: finche' ATH0 non e' confermato resta vero. */
    private var headers = false
    /** L'adattatore non le sa stampare (alcuni cloni): niente piu' tentativi, si legge senza. */
    private var headersRefused = false

    /**
     * Tratto di diagnosi: con le intestazioni (ATH1) ogni risposta dice di che centralina e'. Le
     * altre letture non se le aspettano, quindi alla fine si torna sempre ad ATH0, anche con un
     * errore; se l'adattatore non lo conferma si lancia [AdapterStateException] e [Obd] chiude e
     * rifa' il collegamento. Le letture normali qui dentro passano solo da [plain].
     */
    fun <T> diagnosis(block: () -> T): T {
        try {
            headersOn()
            return block()
        } finally {
            headersOff()
        }
    }

    /** Letture normali (velocita', giri) in mezzo alla diagnosi: con le intestazioni spente. */
    fun <T> plain(block: () -> T): T {
        val was = headers
        headersOff()
        val r = block()
        if (was) headersOn()
        return r
    }

    private fun headersOn() {
        if (headers || headersRefused) return
        headers = true // da subito: se la risposta si perde potrebbero essere accese
        val said = send("ATH1", 2000)
        if ("OK" in said) return
        if (said == listOf("?")) headers = false // comando sconosciuto: di sicuro sono rimaste spente
        headersOff()
        headersRefused = true
    }

    private fun headersOff() {
        if (!headers) return
        // Due tentativi: dopo un timeout il primo comando puo' solo interrompere la risposta di prima.
        repeat(2) {
            val ok = try { "OK" in send("ATH0", 2000) } catch (e: IOException) { false }
            if (ok) { headers = false; return }
        }
        throw AdapterStateException()
    }

    /** L'adattatore non conferma un'impostazione: non si sa piu' come risponde, serve ripartire da capo. */
    class AdapterStateException(message: String = "l'adattatore non conferma ATH0") : Exception(message)

    // ---- dati PSA (sola lettura) ----

    /** Le richieste vanno (o forse vanno) alla centralina motore PSA e non a tutte: [exchange] fa passare solo quelle. */
    private var psaAddress = false

    /**
     * Tratto di letture PSA: le richieste vanno a 6A8 e si ascolta solo 688. Alla fine si torna sempre
     * alle richieste standard, anche con un errore; se l'adattatore non lo conferma si lancia
     * [AdapterStateException] e [Obd] rifa' il collegamento. Null se l'adattatore non sa farlo.
     */
    fun <T> psa(block: () -> T): T? {
        check(!headers) { "letture PSA con le intestazioni accese" }
        psaAddress = true // da subito: se la risposta si perde l'indirizzo potrebbe essere cambiato
        try {
            if (!PSA_ON.all { "OK" in send(it, 2000) }) return null
            return block()
        } finally {
            psaOff()
        }
    }

    private fun psaOff() {
        fun ok(cmd: String) = try { "OK" in send(cmd, 2000) } catch (e: IOException) { false }
        // Due tentativi, come headersOff. Filtro di ricezione automatico: ATAR, o ATCRA per chi non lo conosce.
        repeat(2) {
            if (ok("ATSH7DF") && (ok("ATAR") || ok("ATCRA"))) { psaAddress = false; return }
        }
        throw AdapterStateException("l'adattatore non torna alle richieste standard")
    }

    /** Byte di un dato PSA, solo dentro [psa]; null se la centralina non lo da'. */
    fun psaRead(did: Int): IntArray? {
        val prefix = "62%04X".format(did)
        val lines = send(Psa.request(did), 2000)
        if (lines.any { it.startsWith("UNABLETOCONNECT") }) throw NoCarException()
        return lines.firstOrNull { it.startsWith(prefix) && it.length > prefix.length && it.length % 2 == 0 && HEX.matches(it) }
            ?.let { hexBytes(it.substring(prefix.length)).toIntArray() }
    }

    /**
     * Guasti della centralina motore PSA ([Psa.FAULTS]), solo dentro [psa]. Con due codici la risposta non sta
     * piu' in un frame solo: per avere il resto l'adattatore deve dire «continua» (controllo di flusso) proprio a
     * 6A8, e da se' lo sa fare solo con gli indirizzi standard. Alla fine torna automatico, se no
     * [AdapterStateException]. Chi non sa farlo legge almeno il primo codice.
     */
    fun psaFaults(): UdsCodes {
        fun ok(cmd: String) = try { "OK" in send(cmd, 2000) } catch (e: IOException) { false }
        var manual = false
        try {
            if (FLOW_SETUP.all { "OK" in send(it, 2000) }) {
                manual = true // da subito: se la risposta si perde potrebbe essere acceso
                manual = "OK" in send(FLOW_MANUAL, 2000)
            }
            var lines = emptyList<String>()
            for (i in 1..3) {
                lines = send(Psa.FAULTS, 5000)
                if (lines.any { it.startsWith("UNABLETOCONNECT") }) throw NoCarException()
                // «Aspetta» (7F 19 78) e poi piu' niente: l'adattatore ha smesso di ascoltare, si richiede.
                if (DiagDecoder.UDS_WAIT !in lines || lines.any { it != DiagDecoder.UDS_WAIT && !it.startsWith("NODATA") }) break
            }
            return DiagDecoder.udsCodes(lines)
        } finally {
            if (manual && !ok(FLOW_AUTO) && !ok(FLOW_AUTO)) throw AdapterStateException("l'adattatore non torna al controllo di flusso automatico")
        }
    }

    // ---- una centralina alla volta (sola lettura) ----

    /** Le richieste vanno (o forse vanno) solo a questa centralina. */
    private var target: CanAddress? = null
    /** L'ultima [ask] ha avuto almeno un rifiuto. */
    private var answered = false

    /**
     * Protocollo con cui torna il filtro alla fine di [at], quando ATDPN non l'ha detto: un'auto elettrica che non
     * risponde alle richieste standard. Lo mette [choose].
     */
    fun choose(p: Char): Boolean {
        if ("OK" !in send("ATTP$p", 2000)) return false
        protocol = p.toString()
        return true
    }

    /**
     * Tratto di letture alla sola centralina [a]; alla fine si torna sempre alle richieste standard, anche con un
     * errore, e se l'adattatore non lo conferma si lancia [AdapterStateException]. Null se l'adattatore non sa farlo.
     */
    fun <T> at(a: CanAddress, block: () -> T): T? {
        check(!headers && !psaAddress && target == null) { "lettura a ${a.short} dentro un'altra" }
        val base = protocol.lastOrNull() ?: return null
        if (a.old) return if (base in Ecus.OLD_HEAD) atOld(a, base, block) else null
        if (base !in "6789") return null
        // Certe auto parlano a 11 e a 29 bit sugli stessi fili.
        val other = when { a.wide && base in "68" -> base + 1; !a.wide && base in "79" -> base - 1; else -> null }
        target = a // da subito: se la risposta si perde l'indirizzo potrebbe essere cambiato
        try {
            val setup = listOfNotNull(other?.let { "ATTP$it" }) + a.on + a.flow + FLOW_MANUAL
            if (!setup.all { "OK" in send(it, 2000) }) return null
            return block()
        } finally {
            leave(a, base, other != null)
        }
    }

    private fun leave(a: CanAddress, base: Char, switched: Boolean) {
        fun ok(cmd: String) = try { "OK" in send(cmd, 2000) } catch (e: IOException) { false }
        repeat(2) {
            // Tutti, anche se uno non riesce: chi non conosce ATFCSM non l'ha neanche acceso.
            val flow = ok(FLOW_AUTO)
            val ext = a.ext.isEmpty() || ok("ATCEA")
            val priority = !a.wide || ok("ATCP18")
            val back = !switched || ok("ATTP$base")
            val header = ok(if (base in "79") "ATSHDB33F1" else "ATSH7DF")
            val filter = ok("ATAR") || ok("ATCRA")
            if (flow && ext && priority && back && header && filter) { target = null; return }
        }
        throw AdapterStateException("l'adattatore non torna alle richieste standard")
    }

    private fun ok(cmd: String) = try { "OK" in send(cmd, 2000) } catch (e: IOException) { false }

    /**
     * Senza CAN l'adattatore apre il collegamento con la centralina da se', alla prima richiesta, con l'indirizzo
     * dell'intestazione (avvio rapido) o di ATIIA (avvio lento). Prima si chiude quello di prima, se no il nuovo non
     * partirebbe. ISO 9141 non ha un modo di chiamarne una sola: si prova l'avvio rapido del KWP.
     */
    private fun turnOld(a: CanAddress, base: Char): Boolean {
        val setup = (if (base == '3') listOf("ATTP5") else if (ok("ATPC")) emptyList() else listOf("ATTP$base")) + a.on +
            (if (base == '4') listOf("ATIIA${a.short}") else emptyList())
        return setup.all { "OK" in send(it, 2000) }
    }

    private fun <T> atOld(a: CanAddress, base: Char, block: () -> T): T? {
        target = a
        try {
            ok("ATAL") // risposte piu' lunghe di 7 byte; chi non lo conosce le taglia, e si vede
            return if (turnOld(a, base)) block() else null
        } finally {
            leaveOld(base)
        }
    }

    private fun leaveOld(base: Char) {
        repeat(2) {
            ok("ATPC")
            val back = ok("ATTP$base")
            val header = ok("ATSH" + Ecus.OLD_STANDARD.getValue(base))
            val slow = base != '4' || ok("ATIIA33")
            if (back && header && slow) {
                target = null
                if (base in "345") send("0100", 10_000) // il collegamento col motore si riapre adesso, con calma: le letture dopo hanno attese brevi
                return
            }
        }
        throw AdapterStateException("l'adattatore non torna alle richieste standard")
    }

    private fun presentOld(slots: List<Ecus.Slot>, base: Char): List<Ecus.Slot> {
        val out = mutableListOf<Ecus.Slot>()
        val cmd = Ecus.oldFaults(base).first()
        val yes = "%02X".format(cmd.take(2).toInt(16) + 0x40)
        try {
            for (s in slots) {
                target = s.address
                if (turnOld(s.address, base) && send(cmd, 10_000).any { it.startsWith(yes) || it.startsWith("7F" + cmd.take(2)) }) out += s
            }
        } finally {
            leaveOld(base)
        }
        return out
    }

    /** Come [ecu], senza CAN: le richieste sono di prima dell'UDS, e la prima che la centralina accetta basta. */
    private fun ecuOld(slot: Ecus.Slot): Ecu? = at(slot.address) {
        val base = protocol.last()
        var there = false
        var r = Reply(emptyList(), Outcome.NO_ANSWER)
        for (cmd in Ecus.oldFaults(base)) {
            r = ask(cmd)
            there = there || answered || r.messages.isNotEmpty() || r.refused
            if (!there && r.outcome != Outcome.FAILED) return@at null
            if (r.outcome != Outcome.UNSUPPORTED) break
        }
        val codes = r.messages.map { Ecus.oldCodes(base, it.bytes) }
        val info = linkedMapOf<Int, String>()
        if (base in "345") for ((cmd, did) in Ecus.OLD_INFO) {
            val m = ask(cmd).messages.firstOrNull { it.bytes.size > 2 && it.bytes[1] == cmd.drop(2).toInt(16) } ?: continue
            Ecus.text(m.bytes.drop(2))?.let { info[did] = it }
        }
        if (r.outcome == Outcome.FAILED && !there && info.isEmpty()) return@at null
        Ecu(slot.address, slot.kind, r.outcome, codes.flatMap { it.first }.distinct(), r.garbled || codes.any { it.second }, info)
    }

    /**
     * Quali di [slots] rispondono: un solo ritorno alle richieste standard per tutto il gruppo. Quelle che da qui non si
     * provano ([easy]) si danno per presenti.
     */
    fun present(slots: List<Ecus.Slot>): List<Ecus.Slot> {
        check(!headers && !psaAddress && target == null) { "ricerca dentro un'altra lettura" }
        val base = protocol.lastOrNull() ?: return emptyList()
        if (slots.firstOrNull()?.address?.old == true) return presentOld(slots, base)
        val (direct, extended) = slots.partition { easy(it.address) }
        if (direct.isEmpty()) return extended
        val out = mutableListOf<Ecus.Slot>()
        val last = direct.last().address
        target = last
        try {
            for (s in direct) {
                target = s.address
                if (!s.address.on.all { "OK" in send(it, 2000) }) continue
                val lines = send(Ecus.FAULTS, 5000)
                if (lines.any { it.startsWith("7F19") || it.startsWith("5902") || it.startsWith("0:59") }) out += s
            }
        } finally {
            leave(last, base, false)
        }
        return out + extended
    }

    /** Si prova cambiando solo l'indirizzo: no per le BMW (indirizzo nel messaggio) e per chi parla con un altro numero di bit. */
    private fun easy(a: CanAddress): Boolean = a.ext.isEmpty() && a.wide == (protocol.lastOrNull() in listOf('7', '9'))

    /** Risposta della centralina di [at] a [cmd]; «aspetta» (7F .. 78) e poi niente: si richiede. */
    fun ask(cmd: String): Reply {
        val old = checkNotNull(target) { "$cmd senza una centralina" }.old
        val mode = cmd.take(2).toInt(16)
        val wait = "7F%02X78".format(mode)
        var lines = emptyList<String>()
        for (i in 1..3) {
            lines = send(cmd, if (old) 10_000 else 5000)
            if ("7F%02X21".format(mode) in lines) { Thread.sleep(300); continue } // occupata
            if (wait !in lines || lines.any { it != wait && !it.startsWith("NODATA") }) break
        }
        answered = lines.any { it.startsWith("7F%02X".format(mode)) }
        return DiagDecoder.parse(mode, lines, can = !old)
    }

    /**
     * Guasti e nome del ricambio della centralina; null se a quell'indirizzo non c'e' nessuno. Anche un rifiuto dice che c'e'.
     */
    fun ecu(slot: Ecus.Slot): Ecu? = if (slot.address.old) ecuOld(slot) else at(slot.address) {
        val r = ask(Ecus.FAULTS)
        if (r.messages.isEmpty() && !r.refused && r.outcome != Outcome.FAILED) return@at null
        val there = answered // anche un rifiuto passeggero dice che c'e'
        val info = linkedMapOf<Int, String>()
        for (did in Ecus.INFO) {
            val m = ask("22%04X".format(did)).messages.firstOrNull { it.bytes.size > 3 && it.bytes[1] * 256 + it.bytes[2] == did } ?: continue
            Ecus.text(m.bytes.drop(3))?.let { info[did] = it }
        }
        // Un disturbo e nient'altro: se [present] non l'ha sentita non e' una centralina.
        if (r.outcome == Outcome.FAILED && info.isEmpty() && !there && !easy(slot.address)) return@at null
        val good = r.messages.filter { it.bytes.size >= 3 && it.bytes[1] == 0x02 }
        val outcome = if (r.outcome == Outcome.OK && good.isEmpty()) Outcome.FAILED else r.outcome
        Ecu(slot.address, slot.kind, outcome, good.flatMap { Ecus.faults(it.bytes) }.distinct(),
            r.garbled || good.any { (it.bytes.size - 3) % 4 != 0 }, info)
    }

    /** Valori di una richiesta di [Ev], solo dentro [at]; vuoto se la centralina non risponde. */
    fun ev(read: Ev.Read): Map<ObdPid?, Double> {
        val echo = DiagDecoder.hexBytes(read.cmd).let { listOf(it[0] + 0x40) + it.drop(1) }
        val data = ask(read.cmd).messages.firstOrNull { it.bytes.take(echo.size) == echo }?.bytes?.drop(echo.size) ?: return emptyMap()
        val out = linkedMapOf<ObdPid?, Double>()
        // Lo stesso valore puo' avere piu' formati: vale il primo che da' un numero credibile.
        for (f in read.fields) if (f.pid !in out) f.decode(data)?.let { out[f.pid] = it }
        return out
    }

    /** Volt delle celle di una centralina, per numero. */
    fun cells(some: List<Ev.Cells>, go: () -> Boolean): Map<Int, Double> {
        val out = sortedMapOf<Int, Double>()
        at(some[0].address) {
            for ((cmd, mine) in some.groupBy { it.cmd }) {
                if (!go()) break
                val echo = DiagDecoder.hexBytes(cmd).let { listOf(it[0] + 0x40) + it.drop(1) }
                val data = ask(cmd).messages.firstOrNull { it.bytes.take(echo.size) == echo }?.bytes?.drop(echo.size)
                if (data == null && out.isEmpty() && mine[0].first > 3) break // le prime non ci sono: non e' quest'auto
                if (data != null) for (c in mine) out += c.decode(data)
            }
        }
        return out
    }

    private val headerKind: HeaderKind get() = when (protocol.lastOrNull()) {
        '7', '9' -> HeaderKind.CAN29
        else -> if (isCan) HeaderKind.CAN11 else HeaderKind.BUS
    }

    /**
     * Codici di tutte le centraline che rispondono: [mode] 03 memorizzati, 07 in attesa (visti nel
     * viaggio in corso o in quello prima, non ancora confermati), 0A permanenti (solo CAN: li
     * toglie la centralina quando il controllo torna a posto, non la cancellazione).
     */
    fun codes(mode: Int): CodeList {
        if (protocolUnknown) return CodeList(Outcome.FAILED)
        if (mode == MODE_PERMANENT && !isCan) return CodeList(Outcome.UNSUPPORTED)
        return DiagDecoder.codes(request(mode, "%02X".format(mode)), isCan)
    }

    /**
     * Valori salvati quando la centralina ha memorizzato un codice (mode 02, il frame 00: gli
     * altri sono facoltativi). [pids] = quelli che si sanno mostrare. [breathe] fra una richiesta e
     * l'altra, per non fermare velocita' e giri.
     */
    fun freezeFrames(pids: Set<Int>, breathe: () -> Unit = {}): FreezeFrames {
        fun data(r: Reply, pid: Int) = r.messages.filter { it.bytes.size > 3 && it.bytes[1] == pid }
            .map { EcuMessage(it.ecu, it.bytes.drop(3)) }
        val first = request(2, "020200")
        // Nessuna risposta: certe auto fanno cosi' quando non c'e' niente di salvato.
        if (first.outcome != Outcome.OK) return FreezeFrames(
            if (first.outcome == Outcome.UNSUPPORTED && !first.refused) Outcome.NO_ANSWER else first.outcome)
        val owners = data(first, 2).mapNotNull { m ->
            if (m.bytes.size < 2) null else Dtc.decode(m.bytes[0], m.bytes[1])?.let { m.ecu to it }
        }
        if (owners.isEmpty()) return FreezeFrames(Outcome.OK, partial = first.garbled)
        // Due centraline coi loro dati e nessun modo di dire di chi e' un valore: solo i codici.
        if (owners.map { it.first }.distinct().size < owners.size) {
            return FreezeFrames(Outcome.OK, owners.map { FreezeFrame(it.first, it.second, emptyMap()) }, partial = true)
        }
        var partial = first.garbled
        val supported = sortedSetOf<Int>()
        for (base in listOf(0x00, 0x20, 0x40)) {
            if (base != 0 && base !in supported) break
            breathe()
            val r = request(2, "02%02X00".format(base))
            if (r.outcome == Outcome.FAILED) partial = true
            data(r, base).forEach { supported += DiagDecoder.bitmap(base, it.bytes) }
        }
        val values = owners.associate { it.first to linkedMapOf<Int, List<Int>>() }
        for (pid in pids) {
            if (pid !in supported) continue
            breathe()
            val r = request(2, "02%02X00".format(pid))
            if (r.outcome == Outcome.FAILED) partial = true
            data(r, pid).forEach { m -> values[m.ecu]?.putIfAbsent(pid, m.bytes) }
        }
        return FreezeFrames(Outcome.OK, owners.map { (ecu, code) -> FreezeFrame(ecu, code, values.getValue(ecu).let { if (it.isEmpty()) it else it + scales.bytes }) }, partial)
    }

    /**
     * Controlli sulle emissioni: [pid] 01 da quando i codici sono stati cancellati, 41 in questo
     * viaggio. [diesel]: tipo di motore gia' saputo dal PID 01.
     */
    fun readiness(pid: Int, diesel: Boolean? = null): ReadinessList {
        val r = request(1, "01%02X".format(pid))
        if (r.outcome != Outcome.OK) return ReadinessList(r.outcome)
        val ecus = r.messages.filter { it.bytes.size > 2 && it.bytes[1] == pid }
            .mapNotNull { DiagDecoder.readiness(it.ecu, it.bytes.drop(2), diesel) }
        return ReadinessList(if (ecus.isEmpty()) Outcome.FAILED else Outcome.OK, ecus, r.garbled)
    }

    /**
     * Test interni (mode 06), solo CAN: sugli altri protocolli il formato e' diverso e quasi tutto
     * del costruttore. Una richiesta per ogni controllo che la centralina dichiara: puo' durare
     * diversi secondi, [breathe] fra l'una e l'altra.
     */
    fun selfTests(breathe: () -> Unit = {}): SelfTests {
        if (!isCan) return SelfTests(Outcome.UNSUPPORTED)
        val mids = sortedSetOf<Int>()
        var partial = false
        for (base in 0x00..0xE0 step 0x20) {
            if (base != 0 && base !in mids) break
            if (base != 0) breathe()
            val r = request(6, "06%02X".format(base))
            if (base == 0 && r.outcome != Outcome.OK) return SelfTests(r.outcome)
            if (r.outcome == Outcome.FAILED || r.garbled) partial = true
            r.messages.filter { it.bytes.size >= 6 && it.bytes[1] == base }
                .forEach { mids += DiagDecoder.bitmap(base, it.bytes.drop(2)) }
        }
        val tests = mutableListOf<SelfTest>()
        for (mid in mids) {
            if (mid % 0x20 == 0) continue // le pagine della bitmap
            breathe()
            val r = request(6, "06%02X".format(mid))
            if (r.outcome == Outcome.FAILED || r.garbled) partial = true
            r.messages.forEach { m -> tests += DiagDecoder.selfTests(m).filter { it.mid == mid } }
        }
        return SelfTests(Outcome.OK, tests, partial)
    }

    /** Una richiesta della diagnosi con le risposte di tutte le centraline. */
    private fun request(mode: Int, cmd: String): Reply {
        val wait = "7F%02X78".format(mode)
        var lines = emptyList<String>()
        for (i in 1..3) {
            lines = send(cmd, 5000)
            if (lines.any { it.startsWith("UNABLETOCONNECT") }) throw NoCarException()
            // Solo «aspetta» e poi piu' niente: l'adattatore ha smesso di ascoltare, si richiede.
            if (lines.none { wait in it } || lines.any { wait !in it && !it.startsWith("NODATA") }) break
        }
        // Intestazioni accese ma non stampate: un clone che dice OK a tutto.
        if (headers && (lines.any { DiagDecoder.hasHeader(it, headerKind) } || lines.any { it.startsWith("NODATA") })) {
            return DiagDecoder.parseHeaders(mode, lines, headerKind)
        }
        return DiagDecoder.parse(mode, lines, isCan)
    }

    /**
     * Numero di telaio (VIN, mode 09 PID 02): 17 caratteri ASCII. CAN: "014", "0: 49 02 01 ...",
     * "1: ...", "2: ..."; altri protocolli: cinque righe "49 02 <n> <4 byte>", i primi tre a 00.
     * Null se l'auto non lo da' (molte prima del 2005, alcune anche dopo).
     */
    fun vin(): String? {
        check(!headers) { "telaio con le intestazioni accese" }
        val lines = send("0902", 5000)
        if (lines.any { it.startsWith("NODATA") || it.startsWith("UNABLETOCONNECT") }) return null
        // Piu' centraline insieme: senza sapere di chi e' ogni pezzo ne verrebbe un telaio inventato.
        if (lines.count { "490201" in it } > 1) return vinByEcu()
        val hex = StringBuilder()
        for (raw in lines) {
            if (!HEX_OR_FRAME.matches(raw)) continue
            if (raw.length <= 3 && !raw.contains(':')) continue // lunghezza del messaggio multi-frame
            var h = raw.substringAfter(':')
            if (h.startsWith("4902")) h = h.substring(minOf(6, h.length)) // 49 02 e numero d'ordine
            hex.append(h)
        }
        return vinIn(hexBytes(hex.toString()))
    }

    private fun vinIn(bytes: List<Int>): String? =
        VIN.find(bytes.filter { it in 0x30..0x39 || it in 0x41..0x5A }.joinToString("") { it.toChar().toString() })?.value

    /** Il telaio della prima centralina che lo da' intero. Fuori dal CAN sono cinque messaggi: senza intestazioni non si sa di chi. */
    private fun vinByEcu(): String? {
        val all = diagnosis { request(9, "0902") }.messages
        val each = if (isCan) all.map { listOf(it) } else all.filter { it.ecu.isNotEmpty() }.groupBy { it.ecu }.values
        return each.firstNotNullOfOrNull { m -> vinIn(m.flatMap { it.bytes.drop(3) }) }
    }

    // ---- basso livello ----

    /** Risposte "41 <pid> <dati>" alla richiesta del mode 01: solo i byte di dati, una per centralina. */
    /**
     * Le risposte lunghe arrivano a pezzi, "00C", "0:4170...", "1:...": qui diventano una riga sola. Se ne sono
     * arrivate due intrecciate (due centraline) non si sa di chi e' ogni pezzo, e si lasciano perdere.
     */
    private fun joined(lines: List<String>): String? {
        val size = lines.singleOrNull { it.length == 3 && HEX.matches(it) }?.toInt(16) ?: return null
        val parts = lines.filter { it.length > 2 && it[1] == ':' }
        if (parts.withIndex().any { (i, p) -> p[0].digitToIntOrNull(16) != i % 16 }) return null
        return parts.joinToString("") { it.substring(2) }.takeIf { it.length >= size * 2 }?.take(size * 2)
    }

    private fun mode01(pid: Int, timeoutMs: Long): List<IntArray> {
        check(!headers) { "lettura normale con le intestazioni accese" }
        val prefix = "41%02X".format(pid)
        val lines = send("01%02X".format(pid), timeoutMs)
        if (lines.any { it.startsWith("UNABLETOCONNECT") }) throw NoCarException()
        return (lines + listOfNotNull(joined(lines))).filter { it.startsWith(prefix) && HEX.matches(it) }
            .map { hexBytes(it.substring(prefix.length)).toIntArray() }
            // Tutti FF e' «non disponibile»: se un'altra centralina ha il valore, vale quello.
            .sortedBy { b -> b.isNotEmpty() && b.all { it == 0xFF } }
    }

    /**
     * Invia un comando e restituisce le righe della risposta senza spazi, eco e messaggi di
     * servizio ("SEARCHING...", "BUS INIT: ...OK"). Il prompt '>' chiude la risposta.
     */
    fun send(cmd: String, timeoutMs: Long): List<String> {
        ReadOnly.check(cmd, target)
        return exchange(cmd, timeoutMs)
    }

    /**
     * Cancella i codici di errore e spegne la spia (mode 04): l'unico comando che cambia qualcosa
     * nell'auto, fuori dalla lista di [ReadOnly]. Lo chiama solo [Obd] dopo il pulsante con la
     * doppia conferma, rileggendo prima velocita' (0) e giri (motore spento o al minimo).
     * True se l'auto conferma ("44"). Se dice «aspetta», o una centralina conferma e un'altra rifiuta, il comando non si
     * ripete: lo dicono i codici riletti.
     */
    fun clearDtcs(): Boolean {
        check(!headers) { "cancellazione con le intestazioni accese" }
        val lines = exchange(CLEAR_DTCS, 5000)
        val done = lines.any { it.startsWith("44") }
        if (lines.none { it.startsWith("7F0478") } && !(done && lines.any { it.startsWith("7F04") })) return done
        Thread.sleep(1000)
        return diagnosis { codes(MODE_STORED) }.let { it.outcome == Outcome.OK && !it.partial && it.codes.isEmpty() }
    }

    private fun exchange(cmd: String, timeoutMs: Long): List<String> {
        // Una richiesta standard (o la cancellazione) non va mai alla sola centralina PSA, e viceversa.
        val bare = cmd.replace(" ", "").uppercase()
        val right = when {
            bare.startsWith("AT") -> true
            target != null -> bare in if (target?.old == true) Ecus.OLD_REQUESTS else ReadOnly.TARGETED
            psaAddress -> bare in Psa.REQUESTS
            else -> bare.startsWith("01") || bare !in Psa.REQUESTS && bare !in ReadOnly.TARGETED && bare !in Ecus.OLD_REQUESTS
        }
        check(right) { "$cmd all'indirizzo sbagliato" }
        val input = transport.input
        val output = transport.output
        // Avanzi di una risposta precedente (arrivata dopo un timeout) farebbero confusione.
        while (input.available() > 0) input.read(buf, 0, minOf(buf.size, input.available()))
        output.write("$cmd\r".toByteArray(Charsets.US_ASCII))
        output.flush()
        val text = StringBuilder()
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        loop@ while (true) {
            val n = input.available()
            if (n > 0) {
                val read = input.read(buf, 0, minOf(buf.size, n))
                if (read < 0) throw IOException("canale chiuso")
                for (i in 0 until read) {
                    val c = (buf[i].toInt() and 0xFF).toChar()
                    if (c == '>') break@loop
                    if (c == '\r' || c == '\n' || c in ' '..'~') text.append(c)
                }
            } else {
                if (SystemClock.elapsedRealtime() > deadline) throw IOException("nessuna risposta a $cmd")
                Thread.sleep(8)
            }
        }
        val echo = cmd.replace(" ", "").uppercase()
        return text.split('\r', '\n')
            // Si toglie solo il messaggio: certi cloni mettono la risposta sulla stessa riga.
            .map { it.replace(" ", "").uppercase().replaceFirst(SERVICE, "") }
            .filter { it.isNotEmpty() && it != echo }
    }

    /** L'adattatore risponde ma l'auto no ("UNABLE TO CONNECT": quadro spento o protocollo non trovato). */
    class NoCarException : IOException("l'auto non risponde")

    /**
     * Elenco chiuso dei comandi che possono partire verso l'adattatore con [send]. Qualsiasi
     * altro comando (mode 04 che cancella i codici, mode 08/2E/2F/31/3B che scrivono o comandano
     * attuatori, AT che riprogrammano l'adattatore...) solleva un'eccezione prima di essere
     * inviato. Il mode 04 parte solo da [clearDtcs].
     *
     * ATH1 e' ammesso anche se non e' una lettura dell'auto: cambia solo come l'adattatore stampa
     * le risposte (aggiunge chi ha risposto), non arriva all'auto e si usa solo in [diagnosis].
     * ATRV legge la tensione sulla presa OBD senza chiedere niente all'auto. I
     * comandi AT si elencano uno per uno, mai con un'espressione: di ATSH e ATCRA ci sono solo gli
     * indirizzi della centralina motore PSA e il ritorno a quello standard ([psa]); gli ATFC dicono solo come
     * chiedere il resto di una risposta lunga ([psaFaults]).
     */
    object ReadOnly {
        private val AT = setOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATH1", "ATSP0", "ATDPN", "ATDP", "ATRV",
            "ATSH6A8", "ATCRA688", "ATSH7DF", "ATAR", "ATCRA", "ATFCSH6A8", "ATFCSD30000A", "ATFCSM1", "ATFCSM0") +
            PROTOCOLS.map { "ATTP$it" }
        /** Letture di [Ecus] e [Ev]: solo dentro [at]. */
        val TARGETED: Set<String> = Ecus.REQUESTS + Ev.REQUESTS
        /** Indirizzi di quelle letture, e il ritorno a quelle standard. */
        private val ADDRESSES: Set<String> by lazy {
            (Ecus.ADDRESSES + Ev.ADDRESSES).flatMap { it.on + it.flow }.toSet() + setOf("ATCEA", "ATCP18", "ATSHDB33F1")
        }
        /** Mode 09 solo per il numero di telaio: legge e basta. */
        private const val VIN_REQUEST = "0902"
        private val MODE01 = Regex("01[0-9A-F]{2}")
        /** Piu' valori insieme ([readAll]): solo quelli di [SIZE]. */
        private val GROUP = Regex("01([0-9A-F]{2}){2,6}")
        /** Dati salvati al momento del guasto: solo il frame 00. */
        private val MODE02 = Regex("02[0-9A-F]{2}00")
        /** Test interni: chiede l'esito di prove gia' fatte, non le avvia (quello e' il mode 08). */
        private val MODE06 = Regex("06[0-9A-F]{2}")
        /** Codici memorizzati, in attesa, permanenti. */
        private val CODES = setOf("03", "07", "0A")

        fun allowed(cmd: String): Boolean {
            val c = cmd.replace(" ", "").uppercase()
            return c in AT || c in CODES || c == VIN_REQUEST || c in Psa.REQUESTS ||
                MODE01.matches(c) || MODE02.matches(c) || MODE06.matches(c) ||
                GROUP.matches(c) && c.drop(2).chunked(2).all { it.toInt(16) in SIZE }
        }

        /** Quelle che si possono scrivere a mano nel terminale: niente che cambi le impostazioni dell'adattatore. */
        fun typed(cmd: String): Boolean = cmd == "ATRV" || cmd == "ATDPN" || cmd in CODES || cmd == VIN_REQUEST ||
            MODE01.matches(cmd) || MODE02.matches(cmd) || MODE06.matches(cmd)

        /** In piu', ma solo mentre si parla a una centralina sola ([Elm327.at]): indirizzi e letture delle tabelle. */
        fun allowedAt(cmd: String): Boolean = cmd in TARGETED || cmd in ADDRESSES
        /** Lo stesso per un'auto senza CAN: le sue richieste, e solo quelle. */
        fun allowedOld(cmd: String): Boolean = cmd in Ecus.OLD_REQUESTS || cmd in Ecus.OLD_COMMANDS

        fun check(cmd: String, to: CanAddress? = null) {
            if (!allowed(cmd) && !(to != null && if (to.old) allowedOld(cmd) else allowedAt(cmd))) throw IllegalArgumentException("Comando OBD non ammesso (sola lettura): $cmd")
        }
    }

    companion object {
        private const val CLEAR_DTCS = "04"
        private const val ODOMETER = 0xA6
        /** Quanti valori ammette la norma in una richiesta. */
        private const val TOGETHER = 6
        /** Byte di risposta dei valori che si possono chiedere insieme (SAE J1979); se la lunghezza cambia da un'auto all'altra non ci sono. */
        internal val SIZE: Map<Int, Int> =
            ((0x04..0x0B) + (0x0D..0x0F) + 0x11 + (0x2C..0x30) + 0x33 + (0x45..0x4C) + listOf(0x52, 0x5A, 0x5B, 0x5C, 0x61, 0x62, 0x84, 0x8D, 0x8E)).associateWith { 1 } +
            (listOf(0x0C, 0x10, 0x1F, 0x21, 0x22, 0x23, 0x31, 0x32, 0x42, 0x43, 0x44, 0x4D, 0x4E, 0x53, 0x54, 0x59, 0x5D, 0x5E, 0x63, 0x9E, 0xA2) + (0x14..0x1B) + (0x3C..0x3F)).associateWith { 2 } +
            ((0x24..0x2B) + (0x34..0x3B) + 0x9D).associateWith { 4 }

        /** Da "410D320C0BE0...", la risposta a piu' valori insieme; null se non torna tutto fino all'ultimo byte. */
        internal fun split(text: String, asked: List<Int>): Map<Int, IntArray>? {
            val b = hexBytes(text)
            if (b.firstOrNull() != 0x41) return null
            val out = linkedMapOf<Int, IntArray>()
            var i = 1
            while (i < b.size) {
                val n = SIZE[b[i]]?.takeIf { _ -> b[i] in asked && b[i] !in out } ?: return null
                if (i + 1 + n > b.size) return null
                out[b[i]] = b.subList(i + 1, i + 1 + n).toIntArray()
                i += 1 + n
            }
            return out.takeIf { it.size > 1 }
        }
        /** Da provare se l'auto dice di non averne nessuno. */
        private val USUAL = listOf(0x01, 0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0F, 0x10, 0x11, 0x2F, 0x42, 0x46)
        private val PROTOCOL = Regex("A?[1-9A-C]")

        /** Da "AUTO, ISO 15765-4 (CAN 11/500)" (gia' senza spazi) al numero; null se non si riconosce. */
        internal fun protocolByName(name: String): String? = when {
            "15765" in name -> when { "29/250" in name -> "9"; "11/250" in name -> "8"; "29/500" in name -> "7"; "11/500" in name -> "6"; else -> null }
            "PWM" in name -> "1"
            "VPW" in name -> "2"
            "9141" in name -> "3"
            "14230" in name -> if ("FAST" in name) "5" else "4"
            else -> null
        }
        /** CAN a 500 e 250 kbit, poi KWP, ISO 9141 e J1850. */
        internal const val PROTOCOLS = "687954321"
        private val PSA_ON = listOf("ATSH6A8", "ATCRA688")
        /** Controllo di flusso verso 6A8: «manda tutto, 10 ms fra un frame e l'altro» (i cloni lenti ne perdono). */
        private val FLOW_SETUP = listOf("ATFCSH6A8", "ATFCSD30000A")
        private const val FLOW_MANUAL = "ATFCSM1"
        private const val FLOW_AUTO = "ATFCSM0"
        const val MODE_STORED = 0x03
        const val MODE_PENDING = 0x07
        const val MODE_PERMANENT = 0x0A
        private val HEX = Regex("[0-9A-F]+")
        /** "SEARCHING...", "BUSINIT:...OK", "BUSINIT:ERROR" in cima a una riga. */
        private val SERVICE = Regex("^(SEARCHING\\.*|BUSINIT:?\\.*(OK|ERROR)?)")
        private val VOLTS = Regex("([0-9]{1,2}\\.[0-9]{1,2})V?")
        /** 17 caratteri, senza I, O e Q (esclusi dallo standard per non confonderli con 1 e 0). */
        private val VIN = Regex("[A-HJ-NPR-Z0-9]{17}")
        private val HEX_OR_FRAME = Regex("([0-9A-F]:)?[0-9A-F]+")

        private fun hexBytes(s: String): List<Int> = DiagDecoder.hexBytes(s)
    }
}
