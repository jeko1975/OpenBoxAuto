package dev.openboxauto.calls

import org.json.JSONArray
import org.json.JSONObject

/**
 * Un contatto della scheda «Chiamate», scelto dall'utente. Nome e numero sono di un'altra persona: mai nel registro, nel backup o
 * nelle schermate del repo. [color] e' il posto nella tavolozza della scheda.
 *
 * Senza numero e' un contatto **di prova** (solo build di debug): non c'e' niente da chiamare, quindi non puo' partire una telefonata vera.
 */
class CallContact(val id: String, val name: String, val number: String, val color: Int) {
    val trial: Boolean get() = number.isEmpty()

    /** Senza nome e numero: se finisce in un registro non dice di chi e'. */
    override fun toString() = "CallContact($id)"
}

/** Regole senza Android, provate in CallRulesTest. */
object CallRules {

    const val MAX_CONTACTS = 6
    const val MAX_NAME = 24
    const val COLORS = 8

    /** Il numero come lo si compone, senza spazi e trattini; null se non e' un numero di telefono (vuoto, indirizzo SIP, lettere). */
    fun clean(raw: String?): String? {
        val t = raw.orEmpty().filterNot { it.isWhitespace() || it in "-./()\u00A0\u2010\u2011\u2013\u202A\u202C" }
        return t.takeIf { it.length <= 40 && it.any { c -> c in '0'..'9' } && it.withIndex().all { (i, c) -> c in '0'..'9' || c in "*#,;" || (c == '+' && i == 0) } }
    }

    /**
     * Si puo' chiamare con un tocco? No, solo il tastierino, per i numeri fino a 4 cifre (emergenza e soccorso, anche col prefisso
     * davanti), i 116xxx europei, i codici con * e # (potrebbero cambiare le impostazioni della linea) e i numeri con pause. I numeri
     * d'emergenza del paese in cui si e' li aggiunge il telefono ([Calls.direct]).
     */
    fun direct(number: String): Boolean {
        val digits = number.removePrefix("+")
        if (digits.isEmpty() || !digits.all { it in '0'..'9' }) return false
        // Con il prefisso internazionale nessun numero vero e' cosi' corto: +39 112 si'.
        val international = number.startsWith("+") || digits.startsWith("00")
        return if (international) digits.removePrefix("00").length > 6 else digits.length > 4 && !(digits.length == 6 && digits.startsWith("116"))
    }

    /**
     * Un tocco e la conferma bastano: [allowed] e' il permesso vero, e per un contatto vero conta solo quello. [fake] e' il permesso finto delle
     * prove, a cui credono solo i contatti di prova: senza numero, non c'e' niente da chiamare.
     */
    fun direct(c: CallContact, allowed: Boolean, fake: Boolean, emergency: (String) -> Boolean): Boolean =
        if (c.trial) allowed || fake else allowed && direct(c.number) && !emergency(c.number)

    /** Le iniziali delle prime due parole; vuoto se il nome non ne ha (solo simboli). */
    fun initials(name: String): String = name.split(' ', '-', '.', '\'').mapNotNull { w ->
        w.codePoints().toArray().firstOrNull { Character.isLetterOrDigit(it) }?.let { String(Character.toChars(it)).uppercase() }
    }.take(2).joinToString("")

    /** Nome pulito, non piu' lungo di [MAX_NAME] e senza spezzare un'emoji a meta'. */
    fun cleanName(raw: String?): String {
        val t = raw.orEmpty().replace(Regex("\\s+"), " ").trim()
        if (t.length <= MAX_NAME) return t
        return t.substring(0, if (t[MAX_NAME - 1].isHighSurrogate()) MAX_NAME - 1 else MAX_NAME).trim()
    }

    /** Le ultime cifre, per distinguere due numeri della stessa persona senza mostrarli interi. */
    fun tail(number: String): String = "··· " + number.takeLast(3)

    /** Il primo colore non ancora usato. */
    fun freeColor(contacts: List<CallContact>): Int = (0 until COLORS).firstOrNull { c -> contacts.none { it.color == c } } ?: 0

    fun move(contacts: List<CallContact>, id: String, dir: Int): List<CallContact> {
        val i = contacts.indexOfFirst { it.id == id }
        if (i < 0 || i + dir !in contacts.indices) return contacts
        return contacts.toMutableList().apply { add(i + dir, removeAt(i)) }
    }

    fun toJson(contacts: List<CallContact>): String = JSONArray().apply {
        contacts.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("number", it.number).put("color", it.color)) }
    }.toString()

    /** [trials]: tiene anche i contatti di prova, senza numero (build di debug). */
    fun fromJson(text: String, trials: Boolean = false): List<CallContact> {
        val a = JSONArray(text)
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val raw = o.optString("number")
            val number = if (raw.isEmpty() && trials) "" else clean(raw) ?: return@mapNotNull null
            val id = o.optString("id").ifEmpty { return@mapNotNull null }
            CallContact(id, cleanName(o.optString("name")), number, Math.floorMod(o.optInt("color"), COLORS))
        }.distinctBy { it.id }.take(MAX_CONTACTS)
    }
}

/** La linea del telefono, per quanto si vede senza permessi. */
enum class Line { FREE, RINGING, BUSY }

/**
 * Cosa mostra la scheda. Android non dice a un'app com'e' andata la telefonata che ha chiesto: si guarda se la linea si occupa, e se
 * dopo un po' non succede lo si dice, invece di far credere che stia chiamando.
 */
class CallTracker {
    enum class Phase { IDLE, STARTING, RINGING, IN_CALL, NOT_STARTED }

    var phase = Phase.IDLE
        private set
    /** Chi si sta chiamando, solo in [Phase.STARTING]: una volta occupata la linea puo' essere un'altra telefonata. */
    var id: String? = null
        private set
    private var since = 0L

    val free: Boolean get() = phase == Phase.IDLE || phase == Phase.NOT_STARTED

    fun started(id: String, now: Long) = set(Phase.STARTING, id, now)

    /** true se e' cambiato qualcosa da mostrare. */
    fun tick(line: Line, now: Long): Boolean {
        val next = when (line) {
            // Suona un'altra telefonata proprio mentre si chiama: si vede quella.
            Line.RINGING -> Phase.RINGING
            Line.BUSY -> Phase.IN_CALL
            Line.FREE -> when (phase) {
                Phase.STARTING -> if (now - since < START_MS) Phase.STARTING else Phase.NOT_STARTED
                Phase.NOT_STARTED -> if (now - since < NOTE_MS) Phase.NOT_STARTED else Phase.IDLE
                else -> Phase.IDLE
            }
        }
        if (next == phase) return false
        set(next, null, now)
        return true
    }

    private fun set(p: Phase, who: String?, now: Long) { phase = p; id = who; since = now }

    companion object {
        /** Il tempo di scegliere la SIM sul telefono, se la chiede. */
        const val START_MS = 15_000L
        const val NOTE_MS = 8_000L
    }
}
