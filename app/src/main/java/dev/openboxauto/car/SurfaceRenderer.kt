package dev.openboxauto.car

import android.app.Presentation
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.view.WindowManager
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import dev.openboxauto.Diag

/**
 * Riceve da Android Auto la superficie dello schermo dell'auto e ci aggancia un display virtuale.
 *
 * Prototipo 1 (senza root): il display e' privato e ci mostriamo solo la nostra schermata di
 * prova (Presentation). Serve a verificare sullo Starray che l'app compaia, che l'immagine
 * resti fluida anche in marcia e che i tocchi arrivino.
 * Prototipo 2 (root): il display lo creera' il servizio privilegiato, "trusted" e "secure",
 * e ci gireranno le app vere.
 */
class SurfaceRenderer(
    private val carContext: CarContext,
    lifecycle: Lifecycle,
) : SurfaceCallback, DefaultLifecycleObserver {

    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var view: CarTestView? = null
    private var width = 0
    private var height = 0
    private val touch = TouchBridge { presentation?.window?.decorView }

    init {
        lifecycle.addObserver(this)
    }

    override fun onCreate(owner: LifecycleOwner) {
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(this)
        Diag.log("Sessione auto avviata, attendo la superficie")
    }

    override fun onDestroy(owner: LifecycleOwner) {
        release()
        Diag.log("Sessione auto chiusa")
    }

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        val surface = surfaceContainer.surface
        if (surface == null) {
            Diag.log("Superficie dell'auto nulla")
            return
        }
        release()
        width = surfaceContainer.width
        height = surfaceContainer.height
        val dpi = surfaceContainer.dpi
        Diag.log("Superficie dell'auto: ${width}x$height, $dpi dpi")
        try {
            val dm = carContext.getSystemService(DisplayManager::class.java)
            val vd = dm.createVirtualDisplay(
                "OpenBoxAuto-car", width, height, dpi, surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
            )
            virtualDisplay = vd
            val p = Presentation(
                carContext, vd.display,
                android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen
            )
            p.window?.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
            val v = CarTestView(p.context, "${width}x$height · $dpi dpi")
            p.setContentView(v)
            p.show()
            presentation = p
            view = v
            touch.setAnchor(width / 2f, height / 2f)
            Diag.log("Display virtuale ${vd.display.displayId} pronto")
        } catch (t: Throwable) {
            Diag.error("creazione del display per l'auto", t)
            release()
        }
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        Diag.log("Area visibile: $visibleArea")
        view?.setVisibleArea(visibleArea, width, height)
        touch.setAnchor(visibleArea.exactCenterX(), visibleArea.exactCenterY())
    }

    override fun onStableAreaChanged(stableArea: Rect) {
        Diag.log("Area stabile: $stableArea")
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        Diag.log("Superficie dell'auto rilasciata")
        release()
    }

    override fun onClick(x: Float, y: Float) {
        Diag.log("Tocco ${x.toInt()},${y.toInt()}")
        touch.tap(x, y)
    }

    override fun onScroll(distanceX: Float, distanceY: Float) {
        touch.scroll(distanceX, distanceY)
    }

    override fun onFling(velocityX: Float, velocityY: Float) {
        Diag.log("Fling ${velocityX.toInt()},${velocityY.toInt()}")
        touch.fling()
    }

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
        Diag.log("Pinch x$scaleFactor")
    }

    fun reset() {
        view?.reset()
    }

    private fun release() {
        touch.cancel()
        try {
            presentation?.dismiss()
        } catch (t: Throwable) {
            Diag.error("chiusura della schermata auto", t)
        }
        presentation = null
        view = null
        virtualDisplay?.release()
        virtualDisplay = null
    }
}
