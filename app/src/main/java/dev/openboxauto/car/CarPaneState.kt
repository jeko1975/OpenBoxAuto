package dev.openboxauto.car

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Cosa mostra ogni riquadro dell'auto (per display): i widget, la griglia delle app o un'altra
 * app. Lo scrivono il cruscotto e la griglia in onResume/onPause.
 *
 * Lo usano il pulsante della barra di Android Auto e la voce "altra" della linguetta: «App»
 * sopra i widget, «Widget» sopra la griglia. La linguetta mostra «Modifica» solo sopra i
 * widget, e lo stato di modifica del cruscotto passa di qui.
 */
object CarPaneState {

    enum class Shown { WIDGETS, APPS, OTHER }

    private val shown = ConcurrentHashMap<Int, Shown>()
    private val dashboards = ConcurrentHashMap<Int, WeakReference<CarDashboardActivity>>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun displayIdOf(a: Activity): Int =
        (if (Build.VERSION.SDK_INT >= 30) a.display?.displayId
        else @Suppress("DEPRECATION") a.windowManager.defaultDisplay?.displayId) ?: Display.INVALID_DISPLAY

    fun get(displayId: Int): Shown = shown[displayId] ?: Shown.OTHER

    fun set(displayId: Int, value: Shown) {
        if (displayId == Display.INVALID_DISPLAY) return
        if (shown.put(displayId, value) != value) changed()
    }

    /** Il cruscotto in primo piano sul display (o lo toglie con null). */
    fun setDashboard(displayId: Int, a: CarDashboardActivity?) {
        if (a == null) dashboards.remove(displayId) else dashboards[displayId] = WeakReference(a)
    }

    fun dashboard(displayId: Int): CarDashboardActivity? = dashboards[displayId]?.get()

    /**
     * Quanti pixel del display restano nascosti a sinistra e a destra quando Android Auto affianca un'altra app: la
     * superficie resta larga come tutto lo schermo e cambia solo l'area visibile. Lo sa [SurfaceRenderer].
     */
    @Volatile var hiddenSides: ((Int) -> Pair<Int, Int>)? = null

    fun hidden(displayId: Int): Pair<Int, Int> = hiddenSides?.invoke(displayId) ?: (0 to 0)

    /** Qualcosa e' cambiato (riquadro, modifica): pulsanti da ridisegnare. */
    fun changed() {
        main.post { listeners.forEach { it() } }
    }

    fun addListener(l: () -> Unit) = listeners.add(l)
    fun removeListener(l: () -> Unit) = listeners.remove(l)
}
