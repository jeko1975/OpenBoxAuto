package dev.openboxauto.obd

import java.util.Locale
import kotlin.math.abs

/**
 * Dati propri delle auto PSA (Peugeot, Citroën, DS e le Opel nate su piattaforma PSA, come
 * Crossland X e Grandland X), oltre a quelli standard: carica della batteria, chilometri, olio, filtro
 * antiparticolato, AdBlue. Li da' la centralina motore, che ascolta all'indirizzo 6A8 e risponde
 * dal 688, col servizio 22 (UDS, «leggi un dato»). Sola lettura e senza aprire sessioni di diagnosi.
 *
 * Le altre centraline (carrozzeria, ABS, airbag) su queste auto stanno sui pin 3 e 8 della presa,
 * che un normale ELM327 (pin 6 e 14) non tocca.
 *
 * Numeri e formule: progetto OBDb (Peugeot 208, 2008, 308, 3008; CC BY-SA 4.0) incrociato con le
 * tabelle pubbliche di altre tre centraline motore PSA. Qui ci sono solo i dati con la stessa formula in
 * tutte quelle che li hanno: temperatura e pressione dell'olio cambiano da una all'altra, quindi
 * finiscono solo nel registro ([LOG_ONLY]).
 */
object Psa {
    /** Dati della scheda letti col servizio 22. */
    val PIDS: List<ObdPid> = ObdPid.entries.filter { it.did in 1..0xFFFF }

    const val DID_RPM = 0xD400
    const val DID_COOLANT = 0xD40A

    /**
     * Letti una volta per collegamento e scritti nel registro cosi' come arrivano: olio (temperatura e
     * pressione), rigenerazione in corso, marcia, fuliggine in g/l, additivo (cerina) accumulato nel filtro,
     * tensione. Servono a capire
     * formula e codici di una centralina che non si e' ancora vista.
     */
    val LOG_ONLY: List<Int> = listOf(0xD47D, 0xD429, 0xD521, 0xD43D, 0xD54B, 0xD526, 0xD422)

    /**
     * Le stesse, rilette durante il viaggio: a motore freddo olio e liquido hanno la stessa temperatura e non si
     * capisce quale formula sia giusta. Con liquido e giri, per confronto.
     */
    val TRIP_LOG: List<Int> = listOf(DID_COOLANT, DID_RPM) + LOG_ONLY

    /** Righe del registro: "D47D=0123 D521=01", i byte come arrivano. */
    fun rawText(raw: Map<Int, IntArray>): String =
        raw.entries.joinToString(" ") { (did, b) -> "%04X=".format(did) + b.joinToString("") { "%02X".format(it) } }

    /**
     * Elenco dei guasti della centralina motore (servizio 19, UDS): quelli presenti (bit 0 dello stato) o
     * confermati (bit 3). Ci stanno anche i codici del costruttore che al mode 03 puo' non dare, come il P1435
     * della cerina. Legge e basta: a cancellare sarebbe il servizio 14, che qui non c'e'.
     */
    const val FAULTS = "190209"
    const val FAULT_MASK = 0x09

    /** Tutte e sole le richieste che possono partire verso la centralina PSA ([Elm327.ReadOnly]). */
    val REQUESTS: Set<String> =
        (listOf(DID_RPM, DID_COOLANT) + LOG_ONLY + PIDS.map { it.did }).map { request(it) }.toSet() + FAULTS

    fun request(did: Int): String = "22%04X".format(did)

    private val MAKES = setOf("peugeot", "citroën", "citroen", "ds", "opel", "vauxhall")

    /** Vale la pena di chiedere: marca del gruppo e CAN a 11 bit e 500 kbit/s ("6" o "A6"). */
    fun applies(make: String, protocol: String): Boolean =
        make.trim().lowercase(Locale.ROOT) in MAKES && protocol.endsWith("6")

    /**
     * La tabella vale per questa centralina? Liquido e giri si leggono anche in modo standard: se i due
     * modi non dicono la stessa cosa (o non c'e' niente da confrontare) i dati PSA non si mostrano.
     * [coolant] e [rpm] standard; [psaCoolant] e [psaRpm] i byte del servizio 22.
     */
    fun verified(coolant: Double?, rpm: Double?, psaCoolant: IntArray?, psaRpm: IntArray?): Boolean {
        val c = psaCoolant?.takeIf { it.size == 2 }?.let { signed(it).toDouble() }
        if (c != null && coolant != null) return abs(c - coolant) <= COOLANT_TOLERANCE
        val r = psaRpm?.takeIf { it.size == 2 }?.let { unsigned(it).toDouble() }
        // A motore spento zero e zero non provano niente.
        return r != null && rpm != null && rpm > 300 && abs(r - rpm) <= RPM_TOLERANCE
    }

    private const val COOLANT_TOLERANCE = 8.0
    private const val RPM_TOLERANCE = 250.0

    /** Valore di [p] dai byte della risposta; null se mancano byte, e' «non disponibile» (tutti FF) o non e' credibile. */
    fun decode(p: ObdPid, data: IntArray): Double? {
        if (data.size < p.bytes || data.all { it == 0xFF }) return null
        val v = p.decode(data)
        return v.takeIf { p.plausible == null || it in p.plausible }
    }

    /** Numero senza segno con tutti i byte che ci sono: i chilometri sono 3 o 4 byte secondo la centralina. */
    fun unsigned(b: IntArray): Long = b.fold(0L) { n, x -> (n shl 8) or x.toLong() }

    /** Numero col segno, in complemento a due sulla lunghezza dei byte. */
    fun signed(b: IntArray): Long {
        val n = unsigned(b)
        return if (b.isNotEmpty() && b[0] >= 0x80) n - (1L shl (8 * b.size)) else n
    }
}
