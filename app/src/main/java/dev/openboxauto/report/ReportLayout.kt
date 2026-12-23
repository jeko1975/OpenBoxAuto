package dev.openboxauto.report

/**
 * Impaginazione del rapporto su fogli A4, senza Android (test: ReportLayoutTest): dai blocchi di testo alle
 * righe con la loro posizione. Le misure delle lettere le da' chi chiama ([Measurer]); le disegna [ReportPdf].
 * Misure in punti (1/72 di pollice), y verso il basso.
 */
enum class TextStyle(val size: Float, val bold: Boolean = false, val mono: Boolean = false) {
    TITLE(20f, bold = true),
    HEADING(12.5f, bold = true),
    CODE(13f, bold = true, mono = true),
    STRONG(10f, bold = true),
    BODY(10f),
    SMALL(8.5f);

    val leading get() = size * 1.32f
}

fun interface Measurer { fun width(text: String, style: TextStyle): Float }

/** Colori per la carta: si devono leggere anche stampati in bianco e nero. */
object Ink {
    const val TEXT = 0xFF1B1F24.toInt()
    const val MUTED = 0xFF5B6570.toInt()
    const val ACCENT = 0xFF9A4B00.toInt()
    const val BAD = 0xFFB3261E.toInt()
    const val GOOD = 0xFF1B6E3C.toInt()
    const val RULE = 0xFFC9CED4.toInt()
    const val SHADE = 0xFFF1F3F5.toInt()
}

sealed interface Block {
    data class Title(val text: String, val lines: List<String>) : Block
    /** Non resta mai da solo in fondo a una pagina. */
    data class Heading(val text: String) : Block
    data class Paragraph(val text: String, val style: TextStyle = TextStyle.BODY, val color: Int = Ink.TEXT) : Block
    /** Etichetta e valore, su due colonne. */
    data class Field(val label: String, val value: String, val color: Int = Ink.TEXT) : Block
    /** Le colonne in [right] sono allineate a destra (numeri); con [repeatHead] l'intestazione torna in cima a ogni pagina. */
    data class Table(val head: List<String>, val rows: List<List<Cell>>, val weights: List<Float>, val right: Set<Int> = emptySet(),
                     val repeatHead: Boolean = false) : Block
    /** Titoletto di quello che segue, con una nota sotto; come [Heading] non resta da solo. */
    data class Sub(val text: String, val note: String? = null) : Block
    /** Un codice: a destra lo stato, sotto la descrizione e la storia. Se ci sta in una pagina non si divide. */
    data class Fault(val code: String, val status: String, val color: Int, val text: String, val notes: List<String>) : Block
    /** Etichette e valori, due coppie per riga, sotto un titoletto; se ci sta in una pagina non si divide. */
    data class Values(val title: String, val note: String, val pairs: List<Pair<String, String>>) : Block
    data class Gap(val height: Float) : Block
    /** Riquadro con l'avvertenza. */
    data class Box(val text: String) : Block
}

/** Basta una cella [strong] per mettere la riga in grassetto (totali). */
data class Cell(val text: String, val color: Int = Ink.TEXT, val strong: Boolean = false)

sealed interface Op {
    data class Text(val x: Float, val baseline: Float, val text: String, val style: TextStyle, val color: Int) : Op
    data class Rect(val x: Float, val y: Float, val w: Float, val h: Float, val color: Int) : Op
}

data class Page(val ops: List<Op>)

class ReportLayout(private val measurer: Measurer, private val footer: String, private val pageLabel: (Int, Int) -> String) {

    companion object {
        const val WIDTH = 595
        const val HEIGHT = 842
        const val MARGIN = 44f
        const val RIGHT = WIDTH - MARGIN
        const val TOP = 46f
        /** Sotto comincia il pie' di pagina. */
        const val BOTTOM = HEIGHT - 58f
        const val BODY = RIGHT - MARGIN
        private const val LABEL = 0.36f
        private const val VALUES = 0.68f
        private const val CELL = 6f
    }

    /** Un pezzo che non si divide fra due pagine: la sua altezza e i segni, con y dal suo bordo di sopra. */
    private class Piece(val height: Float, val keepNext: Boolean = false, val ops: List<Op>)

    fun pages(blocks: List<Block>): List<Page> {
        val pages = mutableListOf(mutableListOf<Op>())
        var y = TOP
        fun turn() { pages += mutableListOf<Op>(); y = TOP }
        for (b in blocks) {
            if (b is Block.Gap) { if (y > TOP) y += b.height; continue }
            val own = pieces(b)
            val again = own.first().takeIf { b is Block.Table && b.repeatHead }
            pending += own
            if (pending.last().keepNext) continue // un titolo aspetta quello che viene dopo
            // Il titolo con almeno il primo pezzo del blocco; un blocco corto (un codice) tutto insieme.
            while (pending.isNotEmpty()) {
                val group = if ((b is Block.Fault || b is Block.Values) && pending.sumOf { it.height.toDouble() } <= BOTTOM - TOP) pending.toList() else {
                    val n = pending.indexOfFirst { !it.keepNext }.let { if (it < 0) pending.size else it + 1 }
                    pending.take(n)
                }
                // Lo spazio dopo un blocco non apre una pagina da solo.
                if (y > TOP && y + group.sumOf { it.height.toDouble() } > BOTTOM && group.any { it.ops.isNotEmpty() }) {
                    turn()
                    if (again != null && again !in group) { pages.last() += again.ops.map { shift(it, y) }; y += again.height }
                }
                for (p in group) {
                    if (y == TOP && p.ops.isEmpty()) continue // niente spazio vuoto in cima a una pagina
                    pages.last() += p.ops.map { shift(it, y) }
                    y += p.height
                }
                repeat(group.size) { pending.removeAt(0) }
            }
        }
        for (p in pending) { pages.last() += p.ops.map { shift(it, y) }; y += p.height }
        pending.clear()
        return pages.mapIndexed { i, ops -> Page(ops + foot(i + 1, pages.size)) }
    }

    private val pending = mutableListOf<Piece>()

    private fun foot(n: Int, of: Int): List<Op> {
        val style = TextStyle.SMALL
        val number = pageLabel(n, of)
        val w = measurer.width(number, style)
        val left = wrap(footer, style, BODY - w - 16f).first()
        val base = HEIGHT - 34f
        return listOf(Op.Rect(MARGIN, HEIGHT - 48f, BODY, 0.6f, Ink.RULE), Op.Text(MARGIN, base, left, style, Ink.MUTED),
            Op.Text(RIGHT - w, base, number, style, Ink.MUTED))
    }

    private fun shift(o: Op, y: Float): Op = when (o) {
        is Op.Text -> o.copy(baseline = o.baseline + y)
        is Op.Rect -> o.copy(y = o.y + y)
    }

    // ---- blocchi ----

    private fun pieces(b: Block): List<Piece> = when (b) {
        is Block.Gap -> emptyList()
        is Block.Title -> {
            val title = lines(b.text, TextStyle.TITLE, Ink.TEXT, MARGIN, BODY)
            title + b.lines.flatMap { lines(it, TextStyle.BODY, Ink.MUTED, MARGIN, BODY) } + space(4f)
        }
        is Block.Heading -> {
            val text = lines(b.text, TextStyle.HEADING, Ink.ACCENT, MARGIN, BODY, keepNext = true)
            listOf(space(14f, true)) + text + Piece(6f, true, listOf(Op.Rect(MARGIN, 2f, BODY, 0.8f, Ink.RULE)))
        }
        is Block.Paragraph -> lines(b.text, b.style, b.color, MARGIN, BODY) + space(2f)
        is Block.Field -> listOf(row(listOf(b.label, b.value), listOf(MARGIN to BODY * LABEL - 8f, MARGIN + BODY * LABEL to BODY * (1 - LABEL)),
            TextStyle.BODY, listOf(Ink.MUTED, b.color), 1.5f))
        is Block.Table -> table(b)
        is Block.Sub -> sub(b.text, b.note)
        is Block.Values -> sub(b.title, b.note) + b.pairs.chunked(2).map { two ->
            val half = BODY / 2
            val columns = two.indices.flatMap { i -> (MARGIN + half * i).let { x -> listOf(x to half * VALUES - 8f, x + half * VALUES to half * (1 - VALUES) - 8f) } }
            row(two.flatMap { listOf(it.first, it.second) }, columns, TextStyle.BODY, two.flatMap { listOf(Ink.MUTED, Ink.TEXT) }, 1.5f)
        }
        is Block.Fault -> fault(b)
        is Block.Box -> {
            val inner = wrap(b.text, TextStyle.BODY, BODY - 20f)
            val h = inner.size * TextStyle.BODY.leading + 16f
            listOf(space(12f), Piece(h, false, listOf(Op.Rect(MARGIN, 0f, BODY, h, Ink.SHADE), Op.Rect(MARGIN, 0f, 3f, h, Ink.ACCENT)) +
                inner.mapIndexed { i, t -> Op.Text(MARGIN + 12f, 8f + baseline(TextStyle.BODY, i), t, TextStyle.BODY, Ink.TEXT) }))
        }
    }

    private fun sub(text: String, note: String?): List<Piece> = listOf(space(6f, true)) + lines(text, TextStyle.STRONG, Ink.TEXT, MARGIN, BODY, keepNext = true) +
        note?.let { lines(it, TextStyle.SMALL, Ink.MUTED, MARGIN, BODY, keepNext = true) }.orEmpty() + space(3f, true)

    private fun space(h: Float, keepNext: Boolean = false) = Piece(h, keepNext, emptyList())

    private fun baseline(style: TextStyle, line: Int) = line * style.leading + style.size

    private fun lines(text: String, style: TextStyle, color: Int, x: Float, width: Float, keepNext: Boolean = false): List<Piece> =
        wrap(text, style, width).map { Piece(style.leading, keepNext, listOf(Op.Text(x, style.size, it, style, color))) }

    /** Celle affiancate, ognuna a capo per conto suo: la riga e' alta come la piu' lunga e non si divide. */
    private fun row(cells: List<String>, columns: List<Pair<Float, Float>>, style: TextStyle, colors: List<Int>, pad: Float,
                    shade: Boolean = false, keepNext: Boolean = false, right: Set<Int> = emptySet()): Piece {
        val wrapped = cells.mapIndexed { i, c -> wrap(c, style, columns[i].second) }
        val h = wrapped.maxOf { it.size } * style.leading + pad * 2
        val ops = if (shade) listOf<Op>(Op.Rect(MARGIN, 0f, BODY, h, Ink.SHADE)) else emptyList()
        return Piece(h, keepNext, ops + wrapped.flatMapIndexed { i, l ->
            val (x, w) = columns[i]
            l.mapIndexed { n, t -> Op.Text(if (i in right) x + w - measurer.width(t, style) else x, pad + baseline(style, n), t, style, colors[i]) }
        })
    }

    private fun table(t: Block.Table): List<Piece> {
        val total = t.weights.sum()
        var x = MARGIN
        val columns = t.weights.map { w -> (BODY * w / total).let { full -> (x + CELL to full - CELL * 2).also { x += full } } }
        return listOf(row(t.head, columns, TextStyle.STRONG, t.head.map { Ink.TEXT }, 3f, shade = true, keepNext = true, right = t.right)) + t.rows.map { r ->
            val p = row(r.map { it.text }, columns, if (r.any { it.strong }) TextStyle.STRONG else TextStyle.BODY, r.map { it.color }, 2.5f, right = t.right)
            Piece(p.height, false, p.ops + Op.Rect(MARGIN, p.height - 0.5f, BODY, 0.5f, Ink.RULE))
        } + space(3f)
    }

    private fun fault(f: Block.Fault): List<Piece> {
        val code = measurer.width(f.code, TextStyle.CODE) + 14f
        val status = wrap(f.status, TextStyle.STRONG, BODY - code)
        val head = Piece(maxOf(TextStyle.CODE.leading, status.size * TextStyle.STRONG.leading + 2f), true,
            listOf(Op.Text(MARGIN, TextStyle.CODE.size, f.code, TextStyle.CODE, Ink.TEXT)) +
                status.mapIndexed { i, s -> Op.Text(MARGIN + code, 2.5f + baseline(TextStyle.STRONG, i), s, TextStyle.STRONG, f.color) })
        return listOf(space(5f, true), head) + lines(f.text, TextStyle.BODY, Ink.TEXT, MARGIN, BODY) +
            f.notes.flatMap { lines(it, TextStyle.SMALL, Ink.MUTED, MARGIN, BODY) } +
            Piece(6f, false, listOf(Op.Rect(MARGIN, 4f, BODY, 0.5f, Ink.RULE)))
    }

    // ---- a capo ----

    /** A capo fra le parole; una parola piu' lunga della riga si spezza. Mai una lista vuota. */
    internal fun wrap(text: String, style: TextStyle, width: Float): List<String> {
        val out = mutableListOf<String>()
        for (par in text.split('\n')) {
            var line = ""
            for (word in par.split(' ').filter { it.isNotEmpty() }) {
                val joined = if (line.isEmpty()) word else "$line $word"
                if (measurer.width(joined, style) <= width) { line = joined; continue }
                if (line.isNotEmpty()) out += line
                line = word
                while (line.length > 1 && measurer.width(line, style) > width) {
                    var n = line.length - 1
                    while (n > 1 && measurer.width(line.substring(0, n), style) > width) n--
                    if (line[n - 1].isHighSurrogate() && n > 1) n--
                    out += line.substring(0, n)
                    line = line.substring(n)
                }
            }
            out += line
        }
        return out
    }
}
