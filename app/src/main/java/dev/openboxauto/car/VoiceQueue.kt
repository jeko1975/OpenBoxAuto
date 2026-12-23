package dev.openboxauto.car

/** Chi parla: il piu' importante passa davanti. */
enum class VoiceLevel {
    /** Un messaggio letto ad alta voce: puo' aspettare. */
    MESSAGE,
    /** Un avviso che non e' un pericolo (pausa, sosta che scade, ghiaccio). */
    NOTICE,
    /** Un pericolo o un guasto grave: interrompe chi sta parlando, che riprende dopo. */
    SEVERE,
}

/** Com'e' finita una frase. */
enum class VoiceEnd {
    SPOKEN,
    /** Il navigatore o una telefonata non hanno mai lasciato il posto. */
    SKIPPED,
    /** Cominciata, ma coperta troppe volte. */
    INTERRUPTED,
    /** Sintesi vocale assente o guasta. */
    FAILED,
    CANCELLED,
}

/**
 * Una voce alla volta: la fila di quello che l'app dice in auto. Senza Android, per i test; la parte
 * vera e' [CarVoice]. Non parla sopra il navigatore ne' sopra una telefonata ([Output.busy]): aspetta, e
 * se l'attesa supera quella della frase la salta. Se qualcun altro comincia mentre si parla
 * ([interrupted]) si ferma subito e ridice la frase da capo quando tocca di nuovo a lei.
 *
 * In un [Dialogue] (la risposta dettata) parlano solo le sue frasi: gli avvisi normali aspettano, uno
 * grave lo chiude.
 *
 * Tutto su un solo thread, quello principale.
 */
class VoiceQueue(
    private val out: Output,
    private val now: () -> Long,
    private val later: (Long, () -> Unit) -> Unit,
) {

    interface Output {
        /** Sta parlando un navigatore, un assistente o qualcuno al telefono. */
        fun busy(): Boolean
        /** Dice [text] e alla fine chiama [done]; false se adesso non puo' (audio negato): si riprova. */
        fun speak(text: String, done: (Boolean) -> Unit): Boolean
        fun stop()
        /** Un dialogo comincia o finisce: la musica resta in pausa finche' dura. */
        fun dialogue(on: Boolean)
    }

    /** Conversazione aperta; [onPreempted]: un avviso grave l'ha chiusa. */
    class Dialogue internal constructor(internal val onPreempted: () -> Unit)

    private class Item(
        val id: Int, val text: String, val level: VoiceLevel, val dialogue: Dialogue?,
        var until: Long, val waitMs: Long, val onEnd: (VoiceEnd) -> Unit,
    ) {
        var tries = 0
        val rank get() = if (level == VoiceLevel.SEVERE) 3 else if (dialogue != null) 2 else level.ordinal
    }

    private val waiting = mutableListOf<Item>()
    private var current: Item? = null
    /** Cambia a ogni frase detta o fermata: la fine in ritardo di una vecchia non conta. */
    private var turn = 0
    private var lastId = 0
    private var ticking = false
    private var notBefore = 0L

    var dialogue: Dialogue? = null
        private set

    val speaking: Boolean get() = current != null

    /** Mette in fila [text]; aspetta al massimo [waitMs] che l'audio si liberi. Restituisce l'id per [cancel]. */
    fun say(text: String, level: VoiceLevel = VoiceLevel.NOTICE, waitMs: Long = WAIT_MS, dialogue: Dialogue? = null, onEnd: (VoiceEnd) -> Unit = {}): Int {
        val item = Item(++lastId, text, level, dialogue, now() + waitMs, waitMs, onEnd)
        if (text.isBlank() || (dialogue != null && dialogue !== this.dialogue)) {
            onEnd(VoiceEnd.CANCELLED)
            return item.id
        }
        val at = waiting.indexOfFirst { it.rank < item.rank }.takeIf { it >= 0 } ?: waiting.size
        waiting.add(at, item)
        if (level == VoiceLevel.SEVERE) {
            this.dialogue?.let { d -> endDialogue(d); d.onPreempted() }
            current?.takeIf { it.rank < item.rank }?.let { halt(); requeue(it) }
        }
        pump()
        return item.id
    }

    fun cancel(id: Int) {
        val c = current?.takeIf { it.id == id }
        if (c != null) halt()
        val item = c ?: waiting.firstOrNull { it.id == id } ?: return
        waiting.remove(item)
        item.onEnd(VoiceEnd.CANCELLED)
        pump()
    }

    /** Apre una conversazione (una sola per volta: null se ce n'e' gia' una). Chi stava leggendo un messaggio smette. */
    fun beginDialogue(onPreempted: () -> Unit): Dialogue? {
        if (dialogue != null) return null
        val d = Dialogue(onPreempted)
        dialogue = d
        current?.takeIf { it.level == VoiceLevel.MESSAGE }?.let { cancel(it.id) }
        out.dialogue(true)
        return d
    }

    fun endDialogue(d: Dialogue) {
        if (dialogue !== d) return
        dialogue = null
        val mine = waiting.filter { it.dialogue === d } + listOfNotNull(current?.takeIf { it.dialogue === d })
        if (current?.dialogue === d) halt()
        waiting.removeAll(mine)
        out.dialogue(false)
        mine.forEach { it.onEnd(VoiceEnd.CANCELLED) }
        pump()
    }

    /** Il navigatore, una telefonata o un altro suono hanno preso l'audio mentre si parlava. */
    fun interrupted() {
        val c = current ?: return
        halt()
        notBefore = now() + AGAIN_MS
        if (++c.tries >= MAX_TRIES) c.onEnd(VoiceEnd.INTERRUPTED) else {
            c.until = maxOf(c.until, now() + c.waitMs) // riprova: l'attesa ricomincia
            requeue(c)
        }
        pump()
    }

    fun clear() {
        val all = waiting + listOfNotNull(current)
        if (current != null) halt()
        waiting.clear()
        dialogue?.let { dialogue = null; out.dialogue(false) }
        all.forEach { it.onEnd(VoiceEnd.CANCELLED) }
    }

    private fun halt() {
        current = null
        turn++
        out.stop()
    }

    private fun requeue(item: Item) {
        val at = waiting.indexOfFirst { it.rank <= item.rank }.takeIf { it >= 0 } ?: waiting.size
        waiting.add(at, item)
    }

    private fun pump() {
        while (current == null) {
            val t = now()
            val expired = waiting.filter { it.until < t }
            if (expired.isNotEmpty()) {
                waiting.removeAll(expired)
                expired.forEach { it.onEnd(VoiceEnd.SKIPPED) }
                continue
            }
            val next = waiting.firstOrNull { dialogue == null || it.dialogue === dialogue || it.level == VoiceLevel.SEVERE }
            if (next == null || t < notBefore || out.busy()) break
            waiting.remove(next)
            current = next
            val mine = ++turn
            val started = out.speak(next.text) { ok ->
                if (turn == mine && current === next) {
                    current = null
                    next.onEnd(if (ok) VoiceEnd.SPOKEN else VoiceEnd.FAILED)
                    pump()
                }
            }
            if (!started && current === next) {
                current = null
                waiting.add(0, next)
                break
            }
        }
        if (current == null && waiting.isNotEmpty() && !ticking) {
            ticking = true
            later(TICK_MS) { ticking = false; pump() }
        }
    }

    companion object {
        const val WAIT_MS = 20_000L
        const val TICK_MS = 400L
        const val AGAIN_MS = 700L
        const val MAX_TRIES = 3
    }
}
