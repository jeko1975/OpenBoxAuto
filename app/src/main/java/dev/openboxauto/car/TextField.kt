package dev.openboxauto.car

import java.text.Normalizer
import kotlin.math.abs

/**
 * Il campo di testo attivo in un riquadro, letto da `dumpsys input_method`. Serve solo sui telefoni in
 * cui Android rifiuta la tastiera sui riquadri (Android 11: vedi OpenBoxService.showImeHere): li' la tastiera
 * la mostra Android Auto ([KeyboardScreen]) e il testo si manda all'app come tasti.
 */
data class TextField(val inputType: Int, val imeOptions: Int, val fieldId: String) {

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
    fun pack() = "$inputType $imeOptions $fieldId"

    companion object {
        fun unpack(s: String?): TextField? {
            val p = s?.split(' ', limit = 3)?.takeIf { it.size == 3 } ?: return null
            return TextField(p[0].toIntOrNull() ?: return null, p[1].toIntOrNull() ?: return null, p[2])
        }

        private val client = Regex("""^\s*mCurClient=.*\bdisplayId=(\d+)""")
        private val attribute = Regex("""inputType=0x([0-9a-f]+) imeOptions=0x([0-9a-f]+)""")
        private val field = Regex("""packageName=(\S+).*\bfieldId=(-?\w+)""")

        /**
         * Il campo del display, se l'app che ha la tastiera sta li' e l'ha chiesta. Legge le righe solo fin dove
         * serve: piu' avanti c'e' lo stato della tastiera, lungo e con dati che non ci riguardano.
         */
        fun parse(lines: Sequence<String>, displayId: Int): TextField? {
            var here = false
            var shown = false
            var inAttribute = false
            var type: MatchResult? = null
            for (line in lines) {
                if (!here) {
                    val id = client.find(line)?.groupValues?.get(1) ?: continue
                    if (id != displayId.toString()) return null
                    here = true
                } else if (!shown) {
                    if ("mInputShown=" !in line) continue
                    if ("mInputShown=true" !in line) return null
                    shown = true
                } else if (!inAttribute) {
                    inAttribute = "mCurrentTextBoxAttribute:" in line
                } else if (type == null) {
                    type = attribute.find(line) ?: return null
                } else {
                    val f = field.find(line) ?: continue
                    val (t, o) = type.destructured
                    return TextField(t.toLong(16).toInt(), o.toLong(16).toInt(), f.groupValues[1] + "/" + f.groupValues[2])
                        .takeIf { it.inputType != 0 }
                }
            }
            return null
        }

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

    fun tap(x: Float, y: Float) {
        again = abs(x - this.x) <= near && abs(y - this.y) <= near // NaN la prima volta: falso
        this.x = x
        this.y = y
    }

    /** L'app ha chiuso il campo senza un tocco (Invio, Indietro): il prossimo tocco li' lo riapre. */
    fun closed() {
        last = null
    }

    /** Il campo visto dopo il tocco; true se va aperta la tastiera. */
    fun seen(field: TextField?): Boolean {
        val new = field != null && (field != last || again)
        last = field
        if (new) again = false
        return new
    }
}
