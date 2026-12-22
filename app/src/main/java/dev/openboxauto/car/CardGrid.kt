package dev.openboxauto.car

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import kotlin.math.roundToInt

/**
 * Griglia delle schede della schermata a widget: colonne di uguale larghezza e righe alte
 * [cellH], o di piu' se [availableHeight] lascia spazio (sull'auto le righe riempiono lo schermo).
 * Con [fixedRows] > 0 l'altezza disponibile si divide sempre in quel numero di righe (scelta
 * dell'utente: le righe in piu' si vedono scorrendo, o finiscono nella pagina dopo).
 * Una scheda occupa 1 cella, ma i widget Android grandi possono prenderne 2 in larghezza
 * e/o 2 in altezza, e la scheda Preferiti fino a 3 in larghezza o in altezza ([Span]). Le schede seguono l'ordine scelto sul telefono, riga per riga:
 * ognuna va nel primo posto libero dall'alto in cui sta, quindi accanto a una scheda alta le
 * successive riempiono anche la seconda riga, e il buco lasciato da una scheda larga che non
 * stava in fondo a una riga lo riempie la prima scheda dopo che ci sta.
 *
 * Schede ingrandite: con [zoomH] > 0, una scheda in una cella piu' grande della sua misura
 * naturale (alta [zoomH], larga almeno [zoomMinW]) non si allunga e basta, lasciando testi e
 * icone piccoli in mezzo al vuoto: si impagina alla misura naturale e si ingrandisce tutta, in
 * proporzione, fino a riempire la cella ([Span.zoom]). Mai rimpicciolita: nelle celle piccole
 * resta com'era. I widget Android ([Span.scalable] false) si adattano da soli alla cella.
 */
class CardGrid(
    context: Context,
    private val cols: Int,
    private val cellH: Int,
    private val gap: Int,
    private val fixedRows: Int = 0,
    /** Altezza minima di una riga con [fixedRows]: sotto, le schede non si leggono piu'. */
    private val minRowH: Int = 0,
    /** Altezza naturale di una scheda per l'ingrandimento (0 = schede mai ingrandite). */
    private val zoomH: Int = 0,
    /** Larghezza naturale minima di una scheda: l'ingrandimento non la stringe sotto questa. */
    private val zoomMinW: Int = 0,
) : ViewGroup(context) {

    /** Celle occupate da una scheda. */
    class Span(val colSpan: Int = 1, val rowSpan: Int = 1, val scalable: Boolean = true) :
        ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT) {
        internal var col = 0
        internal var row = 0
        internal var w = 1
        internal var h = 1
        /** Ingrandimento della scheda (1 = nessuno): scala di base per chi la anima. */
        var zoom = 1f
            internal set
        /** Cella in pixel, per la posizione in onLayout. */
        internal var cellW = 0
        internal var cellHPx = 0
        /** Scala gia' messa sulla vista (le viste nascono a 1). */
        internal var applied = 1f
    }

    /**
     * Ingrandimento di una scheda in una cella [w]x[h]: quanto serve per riempire l'altezza
     * naturale, senza stringerla sotto la larghezza naturale minima; mai sotto 1.
     */
    private fun zoomFor(lp: Span, w: Int, h: Int): Float {
        if (zoomH <= 0 || !lp.scalable) return 1f
        val naturalH = lp.h * zoomH + (lp.h - 1) * gap
        val byH = h.toFloat() / naturalH
        val byW = if (zoomMinW > 0) w.toFloat() / (lp.w * zoomMinW) else byH
        return minOf(byH, byW).coerceAtLeast(1f)
    }

    /** Posto di una scheda trovato da [arrange]. */
    class Cell(val page: Int, val row: Int, val col: Int, val w: Int, val h: Int)

    private var rows = 0

    /** Altezza da riempire (0 = righe alte [cellH]). La chiede onMeasure a ogni misura. */
    var availableHeight: () -> Int = { 0 }

    /** Altezza delle righe: [cellH], allungata se tutte le righe stanno nello spazio dato. */
    private var rowH = cellH

    /** Una riga piu' lo spazio sotto: il passo dello scorrimento a righe ([RowSnapScrollView]). */
    val rowStep: Int get() = rowH + gap

    /** Righe intere che si vedono insieme (0 = altezza da riempire non data, come sul telefono). */
    var visibleRows = 0
        private set

    private fun rowHeight(): Int {
        val avail = availableHeight() - paddingTop - paddingBottom
        if (fixedRows > 0) {
            visibleRows = fixedRows
            if (avail <= 0) return cellH
            return maxOf(minRowH, (avail - gap * (fixedRows - 1)) / fixedRows)
        }
        visibleRows = 0
        if (rows <= 0 || avail <= 0) return cellH
        val stretched = (avail - gap * (rows - 1)) / rows
        if (stretched >= cellH) { visibleRows = rows; return stretched }
        // Piu' righe di quante ne stanno: prima le righe restavano alte cellH e l'ultima visibile
        // usciva tagliata a meta' (DHU, 22/12/2026). Ora tante righe intere quante ne stanno
        // (arrotondando, purche' non scendano sotto 4/5 di cellH), allungate fino a riempire
        // esattamente l'altezza; le altre si vedono scorrendo, a righe intere.
        var fit = ((avail + gap).toFloat() / (cellH + gap)).roundToInt().coerceAtLeast(1)
        if (fit > 1 && (avail - gap * (fit - 1)) / fit < cellH * 4 / 5) fit--
        visibleRows = fit
        return (avail - gap * (fit - 1)) / fit
    }

    private fun place() {
        val children = (0 until childCount).map { getChildAt(it) }.filter { it.visibility != View.GONE }
        // Righe fisse: niente pagine qui (in scorrimento si va oltre, le pagine le divide il
        // cruscotto), ma con 1 riga sola una scheda alta 2 si abbassa come in [arrange].
        val maxH = if (fixedRows > 0) fixedRows else MAX_ROW_SPAN
        val cells = arrange(children.map { (it.layoutParams as Span).let { lp -> lp.colSpan to lp.rowSpan.coerceAtMost(maxH) } }, cols)
        children.forEachIndexed { i, child ->
            val lp = child.layoutParams as Span
            val cell = cells[i]
            lp.col = cell.col; lp.row = cell.row; lp.w = cell.w; lp.h = cell.h
        }
        rows = cells.maxOfOrNull { it.row + it.h } ?: 0
    }

    companion object {
        /** Righe al massimo di una scheda (i Preferiti 3x verticali; i widget Android ne chiedono 2). */
        const val MAX_ROW_SPAN = 3

        /**
         * Posti delle schede, nell'ordine: ognuna nel primo posto libero, dall'alto della pagina,
         * in cui sta. Prima si partiva dalla scheda precedente, e una scheda larga 2 o 3 che non
         * stava in fondo a una riga lasciava li' un buco vuoto (Preferiti 2x, DHU, 22/12/2026).
         * Con [pageRows] > 0 le schede vanno a pagine di quelle righe: una scheda che non sta
         * nelle righe rimaste apre la pagina dopo (e una alta 2 con 1 riga per pagina si abbassa).
         * La griglia di una pagina, con solo le sue schede, ritrova gli stessi posti.
         */
        fun arrange(spans: List<Pair<Int, Int>>, cols: Int, pageRows: Int = 0): List<Cell> {
            val out = mutableListOf<Cell>()
            var busy = mutableListOf<BooleanArray>()
            fun free(r: Int, c: Int) = r >= busy.size || !busy[r][c]
            var page = 0
            var r = 0
            var c = 0
            for ((colSpan, rowSpan) in spans) {
                val w = colSpan.coerceIn(1, cols)
                val h = rowSpan.coerceIn(1, if (pageRows > 0) minOf(MAX_ROW_SPAN, pageRows) else MAX_ROW_SPAN)
                r = 0; c = 0
                while (true) {
                    if (c + w > cols) { r++; c = 0; continue }
                    if (pageRows > 0 && r + h > pageRows) {
                        // Non sta in questa pagina: si riparte in alto nella successiva.
                        page++; busy = mutableListOf(); r = 0; c = 0
                        continue
                    }
                    if ((r until r + h).all { rr -> (c until c + w).all { cc -> free(rr, cc) } }) break
                    c++
                }
                while (busy.size < r + h) busy.add(BooleanArray(cols))
                for (rr in r until r + h) for (cc in c until c + w) busy[rr][cc] = true
                out.add(Cell(page, r, c, w, h))
            }
            return out
        }
    }

    private fun colWidth(width: Int): Float =
        ((width - paddingLeft - paddingRight - gap * (cols - 1)).toFloat() / cols).coerceAtLeast(0f)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        place()
        val colW = colWidth(width)
        rowH = rowHeight()
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            val lp = child.layoutParams as Span
            val w = (lp.w * colW + (lp.w - 1) * gap).toInt()
            val h = lp.h * rowH + (lp.h - 1) * gap
            // Ingrandita: si impagina piu' piccola della cella, la scala la riporta a riempirla.
            val z = zoomFor(lp, w, h)
            lp.zoom = z
            lp.cellW = w
            lp.cellHPx = h
            child.measure(
                MeasureSpec.makeMeasureSpec((w / z).toInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((h / z).toInt(), MeasureSpec.EXACTLY),
            )
        }
        val height = paddingTop + paddingBottom + if (rows > 0) rows * rowH + (rows - 1) * gap else 0
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val colW = colWidth(r - l)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            val lp = child.layoutParams as Span
            val x = paddingLeft + (lp.col * (colW + gap)).toInt()
            val y = paddingTop + lp.row * (rowH + gap)
            // Centrata nella cella: con il perno al centro (quello di serie) la scala la allarga
            // fino ai bordi della cella, e le animazioni del trascinamento restano centrate.
            val l = x + (lp.cellW - child.measuredWidth) / 2
            val t = y + (lp.cellHPx - child.measuredHeight) / 2
            child.layout(l, t, l + child.measuredWidth, t + child.measuredHeight)
            // Solo quando cambia: non si toglie la scala di una scheda presa in modifica.
            if (lp.applied != lp.zoom) {
                lp.applied = lp.zoom
                child.scaleX = lp.zoom
                child.scaleY = lp.zoom
            }
        }
    }

    override fun checkLayoutParams(p: ViewGroup.LayoutParams?) = p is Span
    override fun generateDefaultLayoutParams(): ViewGroup.LayoutParams = Span()
    override fun generateLayoutParams(p: ViewGroup.LayoutParams?): ViewGroup.LayoutParams = Span()
    override fun generateLayoutParams(attrs: AttributeSet?): ViewGroup.LayoutParams = Span()
}
