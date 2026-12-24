package dev.openboxauto.car

import java.text.Normalizer
import kotlin.math.abs

/**
 * Il campo di testo attivo in un riquadro, letto da `dumpsys input_method`. Serve solo dove la tastiera del
 * telefono sui riquadri non si vede: Android 11 la rifiuta (OpenBoxService.showImeHere), e col telefono bloccato
 * Android la nasconde. Li' la mostra Android Auto ([KeyboardScreen]) e il testo si manda all'app come tasti.
 */
data class TextField(
    val inputType: Int,
    val imeOptions: Int,
    val fieldId: String,
    /** Ultima volta che l'app ha chiesto la tastiera, in SystemClock.uptimeMillis; 0 se non si sa. */
    val asked: Long = 0,
) {

    private val variation get() = inputType and 0xff0 // TYPE_MASK_VARIATION
    private val kind get() = inputType and 0xf // TYPE_MASK_CLASS

    /** Le password no: sullo schermo dell'auto si leggerebbero in chiaro. */
    val password: Boolean
        get() = kind == 1 && variation in setOf(0x80, 0x90, 0xe0) || kind == 2 && variation == 0x10

    /**
     * Dopo il testo si preme Invio solo dove cerca o apre (barra degli indirizzi, ricerche). In una chat no:
     * il messaggio partirebbe senza che nessuno l'abbia riletto.
     */
    val enter: Boolean
        get() = imeOptions and 0x40000000 == 0 && (imeOptions and 0xff) in 2..3 // NO_ENTER_ACTION; GO, SEARCH

    /** Come viaggia fra il servizio e l'app. */
    fun pack() = "$inputType $imeOptions $asked $fieldId"

    companion object {
        fun unpack(s: String?): TextField? {
            val p = s?.split(' ', limit = 4)?.takeIf { it.size == 4 } ?: return null
            return TextField(
                p[0].toIntOrNull() ?: return null, p[1].toIntOrNull() ?: return null, p[3], p[2].toLongOrNull() ?: return null,
            )
        }

        // Android 11: «mCurClient», «displayId»; Android 17: «curClient», «mSelfReportedDisplayId».
        private val client = Regex("""^\s*m?[cC]urClient=.*[dD]isplayId=(\d+)""")
        private val info = Regex("""^\s*(mCurrentTextBoxAttribute|mCurrentEditorInfo|curEditorInfo):""")
        private val attribute = Regex("""inputType=0x([0-9a-f]+) imeOptions=0x([0-9a-f]+)""")
        private val field = Regex("""packageName=(\S+).*\bfieldId=(-?\w+)""")
        // Lo storico delle richieste di tastiera: ora, motivo e chi l'ha chiesta, su tre righe.
        private val time = Regex("""\btime=.*\(timestamp=(\d+)\)""")
        private val request = Regex("""^\s*requestClient=.*[dD]isplayId=(\d+)""")

        /**
         * Il campo del display, se l'app che ha la tastiera sta li' e l'ha chiesta. L'ordine cambia: Android 11 dice
         * prima se la tastiera e' chiesta, Android 17 prima il campo. Legge solo fin dove serve: piu' avanti c'e' lo
         * stato della tastiera, lungo e con dati che non ci riguardano.
         */
        fun parse(lines: Sequence<String>, displayId: Int): TextField? {
            var here = false
            var shown = false
            var inInfo = false
            var type: MatchResult? = null
            var found: TextField? = null
            var at = 0L
            var show = false
            var asked = 0L
            for (line in lines) {
                time.find(line)?.let { at = it.groupValues[1].toLong(); show = false }
                if ("reason=SHOW_SOFT_INPUT" in line) show = true
                if (show && request.find(line)?.groupValues?.get(1) == displayId.toString()) asked = at
                if (!here) {
                    val id = client.find(line)?.groupValues?.get(1) ?: continue
                    if (id != displayId.toString()) return null
                    here = true
                } else if (!shown && "mInputShown=" in line) {
                    if ("mInputShown=true" !in line) return null
                    shown = true
                } else if (found != null) {
                    continue
                } else if (!inInfo) {
                    inInfo = info.containsMatchIn(line)
                } else if (type == null) {
                    type = attribute.find(line) ?: return null
                } else {
                    val f = field.find(line) ?: continue
                    val (t, o) = type.destructured
                    found = TextField(t.toLong(16).toInt(), o.toLong(16).toInt(), f.groupValues[1] + "/" + f.groupValues[2])
                }
                if (shown && found != null) return found.takeIf { it.inputType != 0 }?.copy(asked = asked)
            }
            return null
        }

        /**
         * La tastiera e' sul display ma il blocco del telefono la nasconde (`dumpsys window InputMethod`): succede
         * con le app che non si dichiarano visibili sopra il blocco, cioe' quasi tutte.
         */
        fun hiddenByLock(windows: Sequence<String>, displayId: Int): Boolean {
            var here = false
            for (line in windows) {
                windowDisplay.find(line)?.let { here = it.groupValues[1] == displayId.toString() }
                if (here && "mPolicyVisibility=" in line) return "mPolicyVisibility=false" in line
            }
            return false
        }

        private val windowDisplay = Regex("""^\s*mDisplayId=(\d+)""")

        /** Per i tasti virtuali: l'accento va prima della lettera ("è" → accento grave, e). */
        fun deadKeysFirst(c: Char): String {
            val d = Normalizer.normalize(c.toString(), Normalizer.Form.NFD)
            return if (d.length == 2) "${d[1]}${d[0]}" else c.toString()
        }
    }
}

/**
 * Quando aprire la tastiera dell'auto dopo un tocco. Con la tastiera gia' chiesta dall'app, un tocco altrove (il
 * tasto Invia di una chat) non deve riaprirla; un secondo tocco sullo stesso punto si'.
 */
class KeyboardTrigger(private val near: Float) {
    private var last: TextField? = null
    private var x = Float.NaN
    private var y = Float.NaN
    private var again = false
    private var at = Long.MAX_VALUE

    /** [at]: quando si e' toccato, in SystemClock.uptimeMillis. */
    fun tap(x: Float, y: Float, at: Long) {
        this.at = at
        again = abs(x - this.x) <= near && abs(y - this.y) <= near // NaN la prima volta: falso
        this.x = x
        this.y = y
    }

    /** L'app ha chiuso il campo senza un tocco (Invio, Indietro): il prossimo tocco li' lo riapre. */
    fun closed() {
        last = null
    }

    /**
     * Il campo visto dopo il tocco; true se va aperta la tastiera. Conta anche una richiesta fatta dall'app dopo il
     * tocco: la casella al centro della scheda nuova di Chrome attiva lo stesso campo della barra degli indirizzi.
     */
    fun seen(field: TextField?): Boolean {
        val same = field?.copy(asked = 0)
        val new = field != null && (same != last || again || field.asked >= at)
        last = same
        if (new) again = false
        return new
    }
}
