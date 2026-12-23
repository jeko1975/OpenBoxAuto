package dev.openboxauto.obd

import android.os.SystemClock
import java.io.IOException

/**
 * Protocollo dell'ELM327 (testo ASCII, comandi chiusi da CR, risposta chiusa dal prompt '>').
 *
 * SOLA LETTURA: ogni comando passa da [ReadOnly.check], che lascia passare solo i comandi AT
 * di impostazione dell'adattatore elencati e le richieste "01xx" (dati correnti), "03"
 * (codici memorizzati) e "0902" (numero di telaio, mode 09 = informazioni sul veicolo). Nessun altro mode puo' partire: in particolare il 04 (cancella i
 * codici e azzera i monitor) e i mode che scrivono nella centralina non sono nel codice.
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
        val reset = send("ATZ", 4000)
        version = reset.lastOrNull { it.contains("ELM", ignoreCase = true) } ?: reset.lastOrNull().orEmpty()
        for (cmd in listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATSP0")) send(cmd, 2000)
    }

    /**
     * PID supportati (mode 01, PID 00/20/40): bitmap di 32 bit, il bit piu' alto e' il PID
     * successivo alla base. L'ultimo bit dice se esiste la pagina dopo. La prima richiesta
     * fa partire la ricerca del protocollo, che puo' durare una decina di secondi.
     * Vuoto se l'auto non risponde (quadro spento).
     */
    fun supportedPids(): Set<Int> {
        val out = sortedSetOf<Int>()
        for (base in listOf(0x00, 0x20, 0x40)) {
            if (base != 0 && base !in out) break
            val data = mode01(base, if (base == 0) 15000 else 3000)
            if (data.isEmpty()) break
            // Piu' centraline possono rispondere: si uniscono le loro bitmap.
            for (bytes in data) {
                if (bytes.size < 4) continue
                val bits = (bytes[0].toLong() shl 24) or (bytes[1].toLong() shl 16) or (bytes[2].toLong() shl 8) or bytes[3].toLong()
                for (i in 0 until 32) if (bits and (1L shl (31 - i)) != 0L) out += base + i + 1
            }
        }
        if (out.isNotEmpty()) protocol = runCatching { send("ATDPN", 2000).firstOrNull().orEmpty() }.getOrDefault("")
        return out
    }

    /** Valore di un PID della scheda; null se l'auto non lo da' in questo momento. */
    fun read(pid: ObdPid): Double? {
        val bytes = mode01(pid.pid, 2000).firstOrNull { it.size >= pid.bytes } ?: return null
        return pid.decode(bytes)
    }

    /** Primo byte di dati di un PID del mode 01 (codici come il tipo di carburante); null se non risponde. */
    fun readByte(pid: Int): Int? = mode01(pid, 2000).firstOrNull { it.isNotEmpty() }?.get(0)

    /** PID 01: spia motore accesa e numero di codici memorizzati; null se non risponde. */
    fun monitorStatus(): Pair<Boolean, Int>? {
        val a = mode01(ObdPid.MONITOR_STATUS, 2000).firstOrNull { it.isNotEmpty() }?.get(0) ?: return null
        return (a and 0x80 != 0) to (a and 0x7F)
    }

    /**
     * Codici di errore memorizzati (mode 03), di tutte le centraline che rispondono.
     * CAN: "43 <quanti> <codici>", con piu' codici in piu' frame ("0: 43 ...", "1: ...").
     * Altri protocolli: "43" e tre codici per riga, i posti vuoti a 0000.
     */
    fun readDtcs(): List<String> {
        val lines = send("03", 5000)
        if (lines.any { it.startsWith("NODATA") }) return emptyList()
        // Messaggi: un "43..." apre un messaggio, le righe "n:" con n > 0 lo continuano.
        val messages = mutableListOf<StringBuilder>()
        for (raw in lines) {
            if (!HEX_OR_FRAME.matches(raw)) continue
            if (raw.length <= 3 && !raw.contains(':')) continue // lunghezza del messaggio multi-frame
            val frame = raw.substringBefore(':', "").toIntOrNull(16)
            val hex = raw.substringAfter(':')
            if ((frame == null || frame == 0) && hex.startsWith("43")) messages += StringBuilder(hex)
            else if (frame != null && frame > 0) messages.lastOrNull()?.append(hex)
        }
        val out = mutableListOf<String>()
        for (m in messages) {
            val bytes = hexBytes(m.toString()).drop(1) // via il 43
            val codes = if (isCan) bytes.drop(1).take((bytes.firstOrNull() ?: 0) * 2) else bytes
            for (i in 0 until codes.size / 2) Dtc.decode(codes[i * 2], codes[i * 2 + 1])?.let { out += it }
        }
        return out.distinct()
    }

    /**
     * Numero di telaio (VIN, mode 09 PID 02): 17 caratteri ASCII. CAN: "014", "0: 49 02 01 ...",
     * "1: ...", "2: ..."; altri protocolli: cinque righe "49 02 <n> <4 byte>", i primi tre a 00.
     * Null se l'auto non lo da' (molte prima del 2005, alcune anche dopo).
     */
    fun vin(): String? {
        val lines = send("0902", 5000)
        if (lines.any { it.startsWith("NODATA") || it.startsWith("UNABLETOCONNECT") }) return null
        val hex = StringBuilder()
        for (raw in lines) {
            if (!HEX_OR_FRAME.matches(raw)) continue
            if (raw.length <= 3 && !raw.contains(':')) continue // lunghezza del messaggio multi-frame
            var h = raw.substringAfter(':')
            if (h.startsWith("4902")) h = h.substring(minOf(6, h.length)) // 49 02 e numero d'ordine
            hex.append(h)
        }
        val text = hexBytes(hex.toString()).filter { it in 0x30..0x39 || it in 0x41..0x5A }
            .joinToString("") { it.toChar().toString() }
        return VIN.find(text)?.value
    }

    // ---- basso livello ----

    /** Risposte "41 <pid> <dati>" alla richiesta del mode 01: solo i byte di dati, una per centralina. */
    private fun mode01(pid: Int, timeoutMs: Long): List<IntArray> {
        val prefix = "41%02X".format(pid)
        val lines = send("01%02X".format(pid), timeoutMs)
        if (lines.any { it.startsWith("UNABLETOCONNECT") }) throw NoCarException()
        return lines.filter { it.startsWith(prefix) && HEX.matches(it) }
            .map { hexBytes(it.substring(prefix.length)).toIntArray() }
    }

    /**
     * Invia un comando e restituisce le righe della risposta senza spazi, eco e messaggi di
     * servizio ("SEARCHING...", "BUS INIT: ...OK"). Il prompt '>' chiude la risposta.
     */
    fun send(cmd: String, timeoutMs: Long): List<String> {
        ReadOnly.check(cmd)
        return exchange(cmd, timeoutMs)
    }

    /**
     * Cancella i codici di errore e spegne la spia (mode 04): l'unico comando che cambia qualcosa
     * nell'auto, fuori dalla lista di [ReadOnly]. Lo chiama solo [Obd] dopo il pulsante con la
     * doppia conferma, rileggendo prima velocita' (0) e giri (motore spento o al minimo).
     * True se l'auto conferma ("44").
     */
    fun clearDtcs(): Boolean = exchange(CLEAR_DTCS, 5000).any { it.startsWith("44") }

    private fun exchange(cmd: String, timeoutMs: Long): List<String> {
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
            .map { it.replace(" ", "").uppercase() }
            .filter { it.isNotEmpty() && it != echo && !it.startsWith("SEARCHING") && !it.startsWith("BUSINIT") }
    }

    /** L'adattatore risponde ma l'auto no ("UNABLE TO CONNECT": quadro spento o protocollo non trovato). */
    class NoCarException : IOException("l'auto non risponde")

    /**
     * Elenco chiuso dei comandi che possono partire verso l'adattatore con [send]. Qualsiasi
     * altro comando (mode 04 che cancella i codici, mode 08/2E/2F/31/3B che scrivono o comandano
     * attuatori, AT che riprogrammano l'adattatore...) solleva un'eccezione prima di essere
     * inviato. Il mode 04 parte solo da [clearDtcs].
     */
    object ReadOnly {
        private val AT = setOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0", "ATDPN")
        /** Mode 09 solo per il numero di telaio: legge e basta. */
        private const val VIN_REQUEST = "0902"
        private val MODE01 = Regex("01[0-9A-F]{2}")

        fun allowed(cmd: String): Boolean {
            val c = cmd.replace(" ", "").uppercase()
            return c in AT || MODE01.matches(c) || c == "03" || c == VIN_REQUEST
        }

        fun check(cmd: String) {
            if (!allowed(cmd)) throw IllegalArgumentException("Comando OBD non ammesso (sola lettura): $cmd")
        }
    }

    companion object {
        private const val CLEAR_DTCS = "04"
        private val HEX = Regex("[0-9A-F]+")
        /** 17 caratteri, senza I, O e Q (esclusi dallo standard per non confonderli con 1 e 0). */
        private val VIN = Regex("[A-HJ-NPR-Z0-9]{17}")
        private val HEX_OR_FRAME = Regex("([0-9A-F]:)?[0-9A-F]+")

        private fun hexBytes(s: String): List<Int> =
            (0 until s.length / 2).map { s.substring(it * 2, it * 2 + 2).toInt(16) }
    }
}
