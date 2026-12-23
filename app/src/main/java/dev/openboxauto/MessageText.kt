package dev.openboxauto

/**
 * Cosa si dice ad alta voce di un messaggio: testi ripuliti (emoji, collegamenti, asterischi della
 * formattazione), chi scrive e in che gruppo, i messaggi lunghi tagliati a una frase.
 */
object MessageText {

    /** Una riga della chat: chi l'ha scritta e cosa. */
    class Line(val who: String, val text: String)

    /** Oltre questa lunghezza il messaggio si taglia: il resto si legge da fermi. */
    const val MAX_CHARS = 400

    /**
     * La frase intera: "Mario, nel gruppo Calcetto, scrive: ...". Con [onlyName] solo chi scrive, per quando
     * ci sono passeggeri. In un gruppo, se hanno scritto in piu' d'uno, ognuno col suo nome.
     */
    fun spoken(name: String, group: String, lines: List<Line>, onlyName: Boolean): String {
        val who = person(name)
        val where = clean(group)
        if (onlyName) return if (where.isEmpty()) tr(R.string.msgv_name_only, who) else tr(R.string.msgv_name_only_group, who, where)
        // Righe di fila della stessa persona: un discorso solo.
        val turns = mutableListOf<Pair<String, MutableList<String>>>()
        for (l in lines) {
            val p = person(l.who)
            val t = body(l.text)
            if (turns.lastOrNull()?.first == p) turns.last().second += t else turns += p to mutableListOf(t)
        }
        if (turns.isEmpty()) turns += who to mutableListOf(tr(R.string.msgv_no_text))
        val first = turns.first()
        val out = StringBuilder(
            if (where.isEmpty()) tr(R.string.msgv_says, first.first, sentence(first.second))
            else tr(R.string.msgv_says_group, first.first, where, sentence(first.second)))
        for (t in turns.drop(1)) out.append(' ').append(tr(R.string.msgv_says, t.first, sentence(t.second)))
        val all = out.toString()
        return if (all.length <= MAX_CHARS) all else cut(all) + " " + tr(R.string.msgv_more)
    }

    private fun sentence(parts: List<String>) = parts.joinToString(" ") { if (it.last() in ENDS) it else "$it." }

    /** Il testo di un messaggio, mai vuoto. */
    private fun body(text: String): String {
        val t = clean(text)
        return when {
            t.any { it.isLetterOrDigit() } -> t
            text.isBlank() -> tr(R.string.msgv_no_text)
            hasEmoji(text) -> tr(R.string.msgv_only_emoji)
            else -> t.ifEmpty { tr(R.string.msgv_no_text) } // "?" e simili: li dice la sintesi
        }
    }

    /** Nome da dire: un numero di telefono letto cifra per cifra non serve a nessuno. */
    fun person(name: String): String {
        val t = clean(name).trimStart('~', ' ')
        return if (t.isEmpty() || PHONE.matches(t)) tr(R.string.msgv_unknown) else t
    }

    /** Titolo del gruppo senza il contatore che alcune app ci mettono ("Calcetto (3 messaggi)"). */
    fun groupTitle(title: String): String = title.trim().replace(COUNTER, "").trim()

    /** Via quello che non si dice: emoji, caratteri invisibili, formattazione, indirizzi web lunghi. */
    fun clean(text: String): String {
        var t = LINK.replace(text) { m ->
            val host = m.value.substringAfter("://").removePrefix("www.").substringBefore('/').substringBefore('?').substringBefore(':')
            // La punteggiatura attaccata al collegamento e' della frase.
            val tail = m.value.takeLastWhile { it in ".,;:!?)" }
            " " + tr(R.string.msgv_link, host.trimEnd('.', ',', ';', '!', ')')) + tail + " "
        }
        t = FORMAT.replace(t) { it.groupValues[2] }.replace("```", " ")
        val b = StringBuilder()
        var i = 0
        while (i < t.length) {
            val cp = t.codePointAt(i)
            i += Character.charCount(cp)
            when {
                isEmoji(cp) -> b.append(' ')
                cp in INVISIBLE -> Unit
                else -> b.appendCodePoint(cp)
            }
        }
        return b.lines().map { it.trim() }.filter { it.isNotEmpty() }
            .reduceOrNull { a, l -> if (a.last() in ENDS || a.last() == ',') "$a $l" else "$a. $l" }.orEmpty()
            .replace(REPEATED_MARK, "$1")
            .replace(REPEATED_LETTER, "$1")
            .replace(SPACES, " ")
            .replace(SPACE_BEFORE_MARK, "$1")
            .trim()
    }

    /** Taglia alla fine di una frase, se ce n'e' una nella seconda meta', se no fra due parole. */
    private fun cut(t: String): String {
        val s = t.take(MAX_CHARS)
        val stop = s.indexOfLast { it in ".!?…" }
        if (stop > MAX_CHARS / 2) return s.take(stop + 1)
        val space = s.lastIndexOf(' ')
        return s.take(if (space > MAX_CHARS / 2) space else MAX_CHARS).trimEnd(',', ';', ':', ' ') + "."
    }

    private fun hasEmoji(t: String) = t.codePoints().anyMatch { isEmoji(it) }

    private fun isEmoji(cp: Int) = cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF || cp in 0x2300..0x23FF ||
        cp in 0x2190..0x21FF || cp in 0xFE00..0xFE0F || cp == 0x20E3 || cp == 0x200D || cp in 0xE0000..0xE007F

    /** Direzione del testo e spazi di larghezza zero, che WhatsApp mette attorno ai nomi. */
    private val INVISIBLE = setOf(0x200B, 0x200C, 0x200E, 0x200F, 0x202A, 0x202B, 0x202C, 0x202D, 0x202E, 0x2060, 0x2066, 0x2067, 0x2068, 0x2069, 0xFEFF)

    private const val ENDS = ".!?…:;"
    private val LINK = Regex("(?i)\\b(?:https?://|www\\.)\\S+")
    /** *grassetto*, _corsivo_, ~barrato~: solo attaccati alle parole, 3*4 resta com'e'. */
    private val FORMAT = Regex("(?<![\\p{L}\\p{N}])([*_~])(?=\\S)(.+?)(?<=\\S)\\1(?![\\p{L}\\p{N}])")
    private val PHONE = Regex("[+0-9 ()\\-./]{6,}")
    private val COUNTER = Regex("\\s*\\(\\d+\\s[^)]*\\)$")
    private val REPEATED_MARK = Regex("([!?,;])\\1+")
    /** "ciaoooo": tre o piu' lettere uguali di fila; i numeri non si toccano. */
    private val REPEATED_LETTER = Regex("(\\p{L})\\1{2,}")
    private val SPACES = Regex("\\s+")
    private val SPACE_BEFORE_MARK = Regex(" +([.,;:!?])")
}
