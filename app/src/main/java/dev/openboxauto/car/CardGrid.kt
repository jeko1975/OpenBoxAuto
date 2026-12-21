package dev.openboxauto.car

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup

/**
 * Griglia delle schede della schermata a widget: colonne di uguale larghezza e righe alte
 * [cellH], o di piu' se [availableHeight] lascia spazio (sull'auto le righe riempiono lo schermo). Una scheda occupa 1 cella, ma i widget Android grandi possono prenderne 2 in larghezza
 * e/o 2 in altezza ([Span]). Le schede seguono l'ordine scelto sul telefono, riga per riga:
 * ognuna va nel primo posto libero dopo la precedente, quindi accanto a una scheda alta le
 * successive riempiono anche la seconda riga.
 */
class CardGrid(
    context: Context,
    private val cols: Int,
    private val cellH: Int,
    private val gap: Int,
) : ViewGroup(context) {

    /** Celle occupate da una scheda. */
    class Span(val colSpan: Int = 1, val rowSpan: Int = 1) :
        ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT) {
        internal var col = 0
        internal var row = 0
        internal var w = 1
        internal var h = 1
    }

    private var rows = 0

    /** Altezza da riempire (0 = righe alte [cellH]). La chiede onMeasure a ogni misura. */
    var availableHeight: () -> Int = { 0 }

    /** Altezza delle righe: [cellH], allungata se tutte le righe stanno nello spazio dato. */
    private var rowH = cellH

    private fun rowHeight(): Int {
        val avail = availableHeight() - paddingTop - paddingBottom
        if (rows <= 0 || avail <= 0) return cellH
        return maxOf(cellH, (avail - gap * (rows - 1)) / rows)
    }

    private fun place() {
        val busy = mutableListOf<BooleanArray>()
        fun free(r: Int, c: Int) = r >= busy.size || !busy[r][c]
        var r = 0
        var c = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            val lp = child.layoutParams as Span
            val w = lp.colSpan.coerceIn(1, cols)
            val h = lp.rowSpan.coerceIn(1, 2)
            while (true) {
                if (c + w > cols) { r++; c = 0; continue }
                if ((r until r + h).all { rr -> (c until c + w).all { cc -> free(rr, cc) } }) break
                c++
            }
            while (busy.size < r + h) busy.add(BooleanArray(cols))
            for (rr in r until r + h) for (cc in c until c + w) busy[rr][cc] = true
            lp.col = c; lp.row = r; lp.w = w; lp.h = h
            c += w
        }
        rows = busy.size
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
            child.measure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY),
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
            child.layout(x, y, x + child.measuredWidth, y + child.measuredHeight)
        }
    }

    override fun checkLayoutParams(p: ViewGroup.LayoutParams?) = p is Span
    override fun generateDefaultLayoutParams(): ViewGroup.LayoutParams = Span()
    override fun generateLayoutParams(p: ViewGroup.LayoutParams?): ViewGroup.LayoutParams = Span()
    override fun generateLayoutParams(attrs: AttributeSet?): ViewGroup.LayoutParams = Span()
}
