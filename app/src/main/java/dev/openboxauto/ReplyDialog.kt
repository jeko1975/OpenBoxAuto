package dev.openboxauto

import java.text.Normalizer

/** Cosa ha sentito il microfono. */
sealed class Heard {
    /** Le ipotesi del riconoscimento, la piu' probabile per prima. */
    class Words(val list: List<String>) : Heard()
    /** Nessuno ha parlato, o non si e' capito niente. */
    object Silence : Heard()
    /** Riconoscimento fallito (rete, servizio occupato...). */
    object Error : Heard()
    /** Niente microfono o riconoscimento: si va avanti coi soli tocchi. */
    object Unavailable : Heard()
}

/** Com'e' andato l'invio, per quello che si puo' sapere. */
enum class Sent {
    /** L'app dei messaggi mostra la risposta nella chat. */
    SHOWN,
    /** Consegnata all'app dei messaggi: se sia partita non lo dice. */
    HANDED,
    /** L'app dei messaggi non l'ha presa. */
    FAILED,
    /** La notifica non c'e' piu': non si e' mandato niente. */
    GONE,
}

/**
 * La risposta a voce: si detta (o si tocca una risposta pronta), l'app la rilegge e chiede se inviare.
 * Parte SOLO dopo un «si'» chiaro o il tocco su Invia: silenzio, errori, parole non capite, una
 * telefonata o un avviso grave finiscono tutti in «non inviata». Senza Android, per i test.
 *
 * Il testo resta qui dentro finche' il dialogo e' aperto: non si salva e non va nel registro.
 */
class ReplyDialog(private val to: String, private val io: Io) {

    enum class Phase { DICTATE, CONFIRM, HELD, SENDING, DONE }

    enum class Result { SHOWN, HANDED, FAILED, GONE, CANCELLED, NOT_SENT, INTERRUPTED }

    interface Io {
        /** Dice [text]; false se non c'e' riuscito. */
        fun say(text: String, done: (Boolean) -> Unit)
        fun listen(done: (Heard) -> Unit)
        /** Zitti: voce e microfono. */
        fun quiet()
        /** La notifica c'e' ancora e si puo' rispondere a quella stessa chat. */
        fun reachable(): Boolean
        fun send(text: String, done: (Sent) -> Unit)
        fun later(ms: Long, run: () -> Unit)
        fun changed()
        /** Finito: [spoken] la frase da dire, se serve. */
        fun closed(result: Result, spoken: String?)
    }

    var phase = Phase.DICTATE
        private set
    /** Si puo' parlare adesso. */
    var listening = false
        private set
    /** Risposta da confermare. */
    var draft: String? = null
        private set

    /** Dettatura finita o assente: restano le risposte pronte. */
    var touchOnly = false
        private set

    /** Cambia a ogni passo: le risposte in ritardo di voce e microfono non contano piu'. */
    private var step = 0
    private var misses = 0
    private var aborted = false

    fun start() {
        if (!io.reachable()) return finish(Result.GONE)
        dictate(R.string.msgv_ask, first = true)
    }

    private fun dictate(prompt: Int, first: Boolean) {
        phase = Phase.DICTATE
        draft = null
        if (first) misses = 0
        ask(tr(prompt, to), needed = false) { heard ->
            when (heard) {
                is Heard.Words -> {
                    val text = heard.list.firstOrNull { it.isNotBlank() }?.trim()
                    when {
                        text == null -> notHeard()
                        ReplyWords.isCancel(text) -> finish(Result.CANCELLED)
                        else -> confirm(text)
                    }
                }
                Heard.Silence -> notHeard()
                // Restano le risposte pronte, col tocco.
                Heard.Error -> {
                    io.say(tr(R.string.msgv_mic_error)) {}
                    expire(Phase.DICTATE)
                }
                Heard.Unavailable -> expire(Phase.DICTATE)
            }
        }
    }

    private fun notHeard() {
        if (++misses > 1) finish(Result.NOT_SENT) else dictate(R.string.msgv_ask_again, first = false)
    }

    private fun confirm(text: String) {
        if (!io.reachable()) return finish(Result.GONE)
        phase = Phase.CONFIRM
        draft = text.take(MAX_CHARS).replaceFirstChar { it.uppercase() }
        misses = 0
        askToSend(tr(R.string.msgv_confirm, to, draft!!))
    }

    private fun askToSend(prompt: String) = ask(prompt, needed = true) { heard ->
        when (heard) {
            is Heard.Words -> when (ReplyWords.answer(heard.list)) {
                ReplyWords.Answer.YES -> send()
                ReplyWords.Answer.NO -> finish(Result.CANCELLED)
                ReplyWords.Answer.CHANGE -> dictate(R.string.msgv_ask, first = true)
                ReplyWords.Answer.UNCLEAR -> unclear()
            }
            Heard.Silence -> unclear()
            Heard.Error -> hold(true)
            Heard.Unavailable -> hold(false)
        }
    }

    private fun unclear() {
        if (++misses > 1) hold(true) else askToSend(tr(R.string.msgv_yes_or_no))
    }

    /** Nessuna conferma: non si invia. I pulsanti restano ancora un po', per chi vuole toccare. */
    private fun hold(say: Boolean) {
        phase = Phase.HELD
        step++
        if (say) io.say(tr(R.string.msgv_held)) {}
        expire(Phase.HELD)
    }

    /** Se nessuno tocca niente entro [TOUCH_MS] si chiude, senza inviare. */
    private fun expire(of: Phase) {
        listening = false
        touchOnly = true
        val mine = step
        io.changed()
        io.later(TOUCH_MS) { if (step == mine && phase == of) finish(Result.NOT_SENT) }
    }

    /** Dice [prompt], poi ascolta. Con [needed], se non e' riuscito a dirlo si chiude: non si invia alla cieca. */
    private fun ask(prompt: String, needed: Boolean, then: (Heard) -> Unit) {
        val mine = ++step
        listening = false
        touchOnly = false
        io.changed()
        io.say(prompt) { ok ->
            if (step != mine) return@say
            if (!ok && needed) return@say finish(Result.NOT_SENT)
            listening = true
            io.changed()
            io.listen { heard ->
                if (step != mine) return@listen
                listening = false
                then(heard)
            }
        }
    }

    // ---- tocchi ----

    fun touchSend() {
        if (phase == Phase.CONFIRM || phase == Phase.HELD) send()
    }

    fun touchCancel() {
        if (phase != Phase.SENDING && phase != Phase.DONE) finish(Result.CANCELLED)
    }

    fun touchAgain() {
        if (phase != Phase.CONFIRM && phase != Phase.HELD) return
        step++
        io.quiet()
        dictate(R.string.msgv_ask, first = true)
    }

    /** Risposta pronta: si rilegge e si conferma come una dettata. */
    fun touchQuick(text: String) {
        if (phase != Phase.DICTATE || text.isBlank()) return
        step++
        io.quiet()
        confirm(text)
    }

    // ---- da fuori ----

    /** La notifica e' sparita (letta sul telefono, chat cambiata): non si risponde piu'. */
    fun gone() {
        if (phase != Phase.SENDING && phase != Phase.DONE) finish(Result.GONE)
    }

    /** Telefonata, avviso grave, auto scollegata: si chiude senza inviare e senza parlare. */
    fun abort() {
        aborted = true
        // Gia' partita: si aspetta di sapere com'e' andata, in silenzio.
        if (phase != Phase.SENDING && phase != Phase.DONE) finish(Result.INTERRUPTED)
    }

    private fun send() {
        val text = draft ?: return
        step++
        listening = false
        io.quiet()
        if (!io.reachable()) return finish(Result.GONE)
        phase = Phase.SENDING
        io.changed()
        val mine = step
        io.send(text) { sent ->
            if (step == mine) finish(when (sent) {
                Sent.SHOWN -> Result.SHOWN
                Sent.HANDED -> Result.HANDED
                Sent.FAILED -> Result.FAILED
                Sent.GONE -> Result.GONE
            })
        }
    }

    private fun finish(result: Result) {
        if (phase == Phase.DONE) return
        step++
        phase = Phase.DONE
        listening = false
        draft = null
        io.quiet()
        io.closed(result, if (aborted) null else message(result))
    }

    companion object {
        const val TOUCH_MS = 15_000L
        const val MAX_CHARS = 500

        /** Una riga per la striscia e per la voce. */
        fun message(r: Result): String = tr(when (r) {
            Result.SHOWN -> R.string.msgv_sent
            Result.HANDED -> R.string.msgv_handed
            Result.FAILED -> R.string.msgv_failed
            Result.GONE -> R.string.msgv_gone
            Result.CANCELLED -> R.string.msgv_cancelled
            Result.NOT_SENT, Result.INTERRUPTED -> R.string.msgv_not_sent
        })
    }
}

/**
 * «Si'», «no» e «cambia» nelle cinque lingue insieme, qualunque sia quella del telefono. Il si' e' severo:
 * tutta la frase deve essere un si', e nessuna delle ipotesi del riconoscimento deve contenere un no.
 */
object ReplyWords {

    enum class Answer { YES, NO, CHANGE, UNCLEAR }

    fun answer(heard: List<String>): Answer {
        val all = heard.map { normalize(it) }.filter { it.isNotEmpty() }
        val first = all.firstOrNull() ?: return Answer.UNCLEAR
        return when {
            has(first, CHANGE) -> Answer.CHANGE
            has(first, NO) -> Answer.NO
            all.any { has(it, NO) || has(it, CHANGE) } -> Answer.UNCLEAR
            YES_RE.matches(first) && has(first, YES) -> Answer.YES
            else -> Answer.UNCLEAR
        }
    }

    /** Tutta la frase dettata e' «annulla»: non e' una risposta da mandare. */
    fun isCancel(text: String) = normalize(text) in CANCEL

    private fun has(phrase: String, words: Set<String>) = " $phrase ".let { p -> words.any { p.contains(" $it ") } }

    /** Minuscole, senza accenti e punteggiatura. */
    fun normalize(s: String): String =
        Normalizer.normalize(s.lowercase().replace("ß", "ss"), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "").replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    /** Le parole con cui finisce la domanda dell'app NON ci sono: il microfono potrebbe sentire lei ([ECHO]). */
    private val YES = setOf(
        "si", "certo", "certamente", "va bene", "ok", "okay", "okey", "invia", "inviala", "invialo", "manda", "mandala", "mandalo",
        "conferma", "confermo", "esatto", "giusto", "perfetto", "si si",
        "yes", "yeah", "yep", "sure", "send it", "correct", "confirm", "go ahead",
        "oui", "ouais", "envoie le", "envoie la", "vas y", "d accord", "confirme", "bien sur",
        "ja", "jawohl", "klar", "abschicken", "schick ab", "schick sie ab", "sende sie", "bestatigen", "genau",
        "vale", "claro", "envia", "envialo", "enviala", "de acuerdo", "confirmar",
    )
    /** Coda della domanda («Invio?», «Send?», «J'envoie ?», «Senden?», «¿Lo envío?»): da sola non e' un si'. */
    private val ECHO = setOf("invio", "send", "j envoie", "envoie", "senden", "lo envio", "envio")
    private val POLITE = setOf("grazie", "per favore", "prego", "pure", "please", "thanks", "merci", "s il te plait", "bitte", "danke", "gracias", "por favor")
    private val NO = setOf(
        "no", "annulla", "annullare", "cancella", "lascia stare", "lascia perdere", "aspetta", "ferma", "fermo", "non",
        "not", "nope", "don t", "dont", "cancel", "stop", "wait", "never mind",
        "annule", "annuler", "attends", "arrete", "laisse tomber", "pas",
        "nein", "nicht", "nee", "abbrechen", "warte", "halt", "vergiss es",
        "cancela", "cancelar", "espera", "para", "dejalo", "nada",
    )
    private val CHANGE = setOf(
        "cambia", "cambiala", "cambialo", "rifai", "rifalla", "ripeti", "correggi", "di nuovo", "da capo",
        "change", "change it", "again", "redo", "retry",
        "changer", "modifie", "modifier", "recommence", "refais", "encore",
        "andern", "nochmal", "noch mal", "neu",
        "cambiar", "repite", "repetir", "otra vez", "de nuevo", "corrige",
    )
    private val CANCEL = setOf(
        "annulla", "annullare", "cancella", "lascia stare", "lascia perdere", "cancel", "never mind", "annuler", "annule",
        "laisse tomber", "abbrechen", "vergiss es", "cancelar", "cancela", "dejalo",
    )
    private val YES_RE = (YES + ECHO + POLITE).sortedByDescending { it.length }.joinToString("|").let { Regex("(?:(?:$it)(?: |$))+") }
}
