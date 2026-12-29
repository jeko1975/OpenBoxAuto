package dev.openboxauto.car

/** I tasti della tastiera dell'auto: quali e dove. Solo conti, il disegno sta in [CarKeyboard]. */
object KeyPad {

    const val SHIFT = "shift"
    const val DELETE = "delete"
    const val PAGE = "page"
    const val HIDE = "hide"
    const val DONE = "done"
    private val commands = setOf(SHIFT, DELETE, PAGE, HIDE, DONE)

    /** [id]: il carattere da scrivere o uno dei comandi qui sopra. */
    data class Key(val id: String, val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val command get() = id in commands
    }

    const val ROWS = 5

    /** Le righe per la lingua dell'app ([lang], "it"); [symbols]: la seconda pagina, con accenti e simboli. */
    fun rows(lang: String, symbols: Boolean): List<List<String>> {
        fun keys(s: String) = s.map { it.toString() }
        val digits = keys("1234567890")
        val last = listOf(PAGE, ",", " ", ".", "-", HIDE, DONE)
        if (symbols) {
            val accents = when (lang) {
                "it" -> "àèéìòùç€£\$"
                "fr" -> "éèêàâçùôî€"
                "de" -> "äöüßéèà€£§"
                "es" -> "áéíóúüñ€¿¡"
                else -> "éèàçñü€£§°"
            }
            return listOf(digits, keys(accents), keys("@#&%+=()/*"), listOf(SHIFT) + keys("!?:;_\"'\\") + DELETE, last)
        }
        val (a, b, c) = when (lang) {
            "fr" -> Triple("azertyuiop", "qsdfghjklm", "wxcvbn'")
            "de" -> Triple("qwertzuiopü", "asdfghjklöä", "yxcvbnm")
            "es" -> Triple("qwertyuiop", "asdfghjklñ", "zxcvbnm")
            else -> Triple("qwertyuiop", "asdfghjkl", "zxcvbnm'")
        }
        return listOf(digits, keys(a), keys(b), listOf(SHIFT) + keys(c) + DELETE, last)
    }

    /**
     * Da dove a dove sta la tastiera in uno schermo largo [width] con [reserve] pixel a destra per la barra dei comandi:
     * se Android Auto affianca un'altra app, dentro la parte che si vede ([areaLeft]..[areaRight]). I pochi pixel del
     * bordo di Android Auto non contano.
     */
    fun span(width: Int, reserve: Int, areaLeft: Int, areaRight: Int): IntRange {
        val left = if (areaLeft >= width / 6) areaLeft else 0
        val right = width - hiddenRight(width, areaLeft, areaRight) - reserve
        return if (right - left < width / 6) 0..width - reserve else left..right // quasi tutto coperto: niente da salvare
    }

    /** Pixel a destra coperti da un'altra app di Android Auto; 0 se resta visibile troppo poco per starci. */
    fun hiddenRight(width: Int, areaLeft: Int, areaRight: Int): Int =
        (width - areaRight).takeIf { it >= width / 6 && areaRight - areaLeft >= width / 4 } ?: 0

    /** Come [hiddenRight], a sinistra: OpenBoxAuto sta nel riquadro di destra di Android Auto. */
    fun hiddenLeft(width: Int, areaLeft: Int, areaRight: Int): Int =
        areaLeft.takeIf { it >= width / 6 && areaRight - areaLeft >= width / 4 } ?: 0

    /**
     * Margine che Android Auto toglie all'area visibile su ogni lato: oltre si vede ancora per altrettanto. Si legge a
     * sinistra ([areaLeft]) o, se li' c'e' un'altra app, a destra; oltre [max] c'e' altro (i suoi pulsanti) e non si sa (null).
     */
    fun rim(width: Int, areaLeft: Int, areaRight: Int, max: Int): Int? =
        (if (areaLeft >= width / 6) width - areaRight else areaLeft).takeIf { it in 0..max }

    private fun weight(id: String) = when (id) {
        " " -> 3.5f
        PAGE, DONE -> 1.25f
        else -> 1f
    }

    /** I tasti nel rettangolo largo [width] che comincia a [top]; ogni riga e' alta [rowHeight] e centrata. */
    fun layout(rows: List<List<String>>, width: Float, top: Float, rowHeight: Float): List<Key> {
        val unit = width / rows.maxOf { r -> r.sumOf { weight(it).toDouble() } }.toFloat()
        return rows.flatMapIndexed { i, row ->
            var x = (width - row.sumOf { weight(it).toDouble() }.toFloat() * unit) / 2
            row.map { id ->
                Key(id, x, top + i * rowHeight, x + weight(id) * unit, top + (i + 1) * rowHeight).also { x = it.right }
            }
        }
    }

    /** Il tasto toccato: quello della riga piu' vicino in orizzontale, perche' in auto si tocca al volo. */
    fun at(keys: List<Key>, x: Float, y: Float): Key? =
        keys.filter { y >= it.top && y < it.bottom }.minByOrNull { maxOf(it.left - x, x - it.right, 0f) }

    /** Minuscole → una maiuscola → bloccate → minuscole. */
    fun nextShift(shift: Int) = (shift + 1) % 3
}
