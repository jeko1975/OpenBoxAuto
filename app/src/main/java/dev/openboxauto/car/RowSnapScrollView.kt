package dev.openboxauto.car

import android.content.Context
import android.view.MotionEvent
import android.widget.ScrollView
import kotlin.math.roundToInt

/**
 * ScrollView del cruscotto sull'auto: si ferma sempre su un bordo di riga, cosi' le schede non
 * restano tagliate in alto o in basso. [step] da' il passo (riga + spazio, [CardGrid.rowStep]) e
 * [page] le righe intere visibili ([CardGrid.visibleRows]); con step 0 scorre come una ScrollView
 * normale. Un lancio va avanti o indietro di una schermata, un trascinamento lasciato a meta'
 * torna alla riga piu' vicina.
 */
class RowSnapScrollView(context: Context) : ScrollView(context) {

    var step: () -> Int = { 0 }
    var page: () -> Int = { 1 }

    private var flung = false

    override fun fling(velocityY: Int) {
        val s = step()
        if (s <= 0) return super.fling(velocityY)
        flung = true
        val rows = page().coerceAtLeast(1)
        val target = if (velocityY > 0) (scrollY / s) + rows else ((scrollY + s - 1) / s) - rows
        smoothScrollTo(0, (target * s).coerceAtLeast(0))
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val end = ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL
        if (end) flung = false
        val handled = super.onTouchEvent(ev)
        if (end && !flung) snap()
        return handled
    }

    /** Alla riga piu' vicina (smoothScrollTo resta dentro i limiti dello scorrimento). */
    private fun snap() {
        val s = step()
        if (s <= 0) return
        val target = (scrollY.toFloat() / s).roundToInt() * s
        if (target != scrollY) smoothScrollTo(0, target)
    }
}
