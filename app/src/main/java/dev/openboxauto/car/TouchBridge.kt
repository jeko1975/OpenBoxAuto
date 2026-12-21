package dev.openboxauto.car

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent

/**
 * Android Auto non passa i tocchi grezzi: manda gesti (tocco, scorrimento, fling, pinch).
 * Qui li ricostruiamo come sequenze DOWN/MOVE/UP, come fa AnyAuto, e li passiamo a `sink`:
 * la nostra vista (prototipo 1) o il servizio Shizuku che li inietta nel display (prototipo 2).
 *
 * Uno scorrimento diventa un trascinamento che parte dal punto di ancoraggio (il centro
 * dell'area visibile) e finisce 250 ms dopo l'ultimo evento, oppure al fling.
 */
class TouchBridge(
    private val sink: (downTime: Long, eventTime: Long, action: Int, x: Float, y: Float) -> Unit,
) {

    private val handler = Handler(Looper.getMainLooper())
    private var anchorX = 0f
    private var anchorY = 0f
    private var dragging = false
    private var downTime = 0L
    private var dragX = 0f
    private var dragY = 0f
    private val endDrag = Runnable { finishDrag() }

    fun setAnchor(x: Float, y: Float) {
        anchorX = x
        anchorY = y
    }

    fun tap(x: Float, y: Float) {
        finishDrag()
        val t = SystemClock.uptimeMillis()
        sink(t, t, MotionEvent.ACTION_DOWN, x, y)
        sink(t, t + 40, MotionEvent.ACTION_UP, x, y)
    }

    /** distance = posizione precedente - posizione attuale, come in GestureDetector. */
    fun scroll(distanceX: Float, distanceY: Float) {
        val now = SystemClock.uptimeMillis()
        if (!dragging) {
            dragging = true
            downTime = now
            dragX = anchorX
            dragY = anchorY
            sink(downTime, now, MotionEvent.ACTION_DOWN, dragX, dragY)
        }
        dragX -= distanceX
        dragY -= distanceY
        sink(downTime, now, MotionEvent.ACTION_MOVE, dragX, dragY)
        handler.removeCallbacks(endDrag)
        handler.postDelayed(endDrag, 250)
    }

    fun fling() {
        finishDrag()
    }

    fun cancel() {
        handler.removeCallbacks(endDrag)
        dragging = false
    }

    private fun finishDrag() {
        handler.removeCallbacks(endDrag)
        if (!dragging) return
        dragging = false
        sink(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, dragX, dragY)
    }
}
