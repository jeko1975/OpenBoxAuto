package dev.openboxauto.car

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.widget.GridView

/**
 * L'elenco delle radio. Con [sortable] le righe si spostano dalla maniglia in fondo ([grip] punti): il gesto lo segue l'elenco e
 * non la riga, perche' a ogni scambio le righe si riusano. Stesso file in OpenRadioTuner e in OpenBoxAuto.
 */
internal class SortGrid(context: Context) : GridView(context) {
    var sortable = false
        set(v) { field = v; if (!v) release() }
    var grip = 0
    /** La riga passa da un posto all'altro. */
    var onMove: (Int, Int) -> Unit = { _, _ -> }
    /** Lasciata: true se l'ordine nuovo vale, false se il gesto e' stato interrotto. */
    var onDrop: (Boolean) -> Unit = {}
    /** La riga in mano, -1 se nessuna. */
    var held = -1
        private set
    private var y = 0f
    /** Dal centro della riga al dito. */
    private var grab = 0f
    private val density = resources.displayMetrics.density

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN && sortable && e.x >= width - paddingRight - grip) {
            val i = pointToPosition(e.x.toInt(), e.y.toInt())
            val row = getChildAt(i - firstVisiblePosition)
            if (i != INVALID_POSITION && row != null) {
                smoothScrollBy(0, 0) // se scorreva ancora si ferma
                parent.requestDisallowInterceptTouchEvent(true)
                held = i
                y = e.y
                grab = y - (row.top + row.bottom) / 2f
                lift()
                postOnAnimation(roll)
                return true
            }
        }
        if (held < 0) return super.dispatchTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> { y = e.y; step() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { release(); onDrop(e.actionMasked == MotionEvent.ACTION_UP) }
        }
        return true
    }

    /** Vicino ai bordi l'elenco scorre da solo. */
    private val roll = object : Runnable {
        override fun run() {
            if (held < 0) return
            val edge = minOf(56 * density, height / 4f)
            val by = if (y < edge) y - edge else if (y > height - edge) y - height + edge else 0f
            if (by != 0f && canScrollList(if (by > 0) 1 else -1)) { scrollListBy((by / 5).toInt().coerceIn(-(14 * density).toInt(), (14 * density).toInt())); step() }
            postOnAnimation(this)
        }
    }

    private fun step() {
        if (childCount == 0) return
        val at = (y - grab).toInt()
        val row = (0 until childCount).firstOrNull { at < getChildAt(it).bottom } ?: (childCount - 1)
        val to = firstVisiblePosition + row
        if (to != held) { val from = held; held = to; onMove(from, to) }
        lift()
    }

    /** La riga in mano sta sotto il dito, le altre al loro posto. */
    private fun lift() {
        for (n in 0 until childCount) {
            val v: View = getChildAt(n)
            val on = firstVisiblePosition + n == held
            if (!on && v.translationZ == 0f) continue
            v.translationY = if (on) (y - grab - (v.top + v.bottom) / 2f).coerceIn(-v.top.toFloat(), maxOf(0, height - v.bottom).toFloat()) else 0f
            v.translationZ = if (on) 8 * density else 0f
            if (on) v.setBackgroundColor(0xFF2A333F.toInt()) else v.background = null
        }
    }

    private fun release() {
        if (held < 0) return
        held = -1
        removeCallbacks(roll)
        lift()
    }

    override fun layoutChildren() { super.layoutChildren(); lift() }
}
