package dev.openboxauto.car

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View

/**
 * Android Auto non passa i tocchi grezzi: manda gesti (tocco, scorrimento, fling, pinch).
 * Qui li ricostruiamo come MotionEvent, come fa AnyAuto.
 * Prototipo 1: gli eventi vanno alla nostra vista. Prototipo 2: andranno al servizio root,
 * che li inietta nel display virtuale dove girano le app.
 *
 * Uno scorrimento diventa un trascinamento che parte dal punto di ancoraggio (il centro
 * dell'area visibile) e finisce 250 ms dopo l'ultimo evento, oppure al fling.
 */
class TouchBridge(private val target: () -> View?) {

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
        send(t, t, MotionEvent.ACTION_DOWN, x, y)
        send(t, t + 40, MotionEvent.ACTION_UP, x, y)
    }

    /** distance = posizione precedente - posizione attuale, come in GestureDetector. */
    fun scroll(distanceX: Float, distanceY: Float) {
        val now = SystemClock.uptimeMillis()
        if (!dragging) {
            dragging = true
            downTime = now
            dragX = anchorX
            dragY = anchorY
            send(downTime, now, MotionEvent.ACTION_DOWN, dragX, dragY)
        }
        dragX -= distanceX
        dragY -= distanceY
        send(downTime, now, MotionEvent.ACTION_MOVE, dragX, dragY)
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
        send(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, dragX, dragY)
    }

    private fun send(down: Long, time: Long, action: Int, x: Float, y: Float) {
        val v = target() ?: return
        val ev = MotionEvent.obtain(down, time, action, x, y, 0)
        ev.source = InputDevice.SOURCE_TOUCHSCREEN
        v.dispatchTouchEvent(ev)
        ev.recycle()
    }
}
