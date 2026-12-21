package dev.openboxauto.car

import android.app.Presentation
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import dev.openboxauto.Diag
import dev.openboxauto.ShizukuBridge

/**
 * Riceve da Android Auto la superficie dello schermo dell'auto e ci aggancia un display virtuale.
 *
 * - Con il servizio Shizuku pronto (prototipo 2): il display lo crea il servizio (utente shell),
 *   ci avvia il launcher dell'auto e poi le app vere; i gesti vengono iniettati nel display.
 * - Senza Shizuku (prototipo 1): display privato dell'app con la pagina di prova.
 */
class SurfaceRenderer(
    private val carContext: CarContext,
    lifecycle: Lifecycle,
) : SurfaceCallback, DefaultLifecycleObserver {

    // Modalita' app vere (Shizuku)
    private var serviceDisplayId = -1

    // Modalita' prova (senza Shizuku)
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var view: CarTestView? = null

    private var width = 0
    private var height = 0
    private var container: SurfaceContainer? = null

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    // Il servizio Shizuku spesso si collega dopo che Android Auto ha gia' dato la superficie:
    // appena e' pronto si lascia la pagina di prova e si passa al display del servizio.
    private val serviceListener: () -> Unit = {
        mainHandler.post {
            val c = container
            if (c != null && serviceDisplayId < 0 && ShizukuBridge.service != null) {
                Diag.log("Servizio pronto: passo alle app vere")
                onSurfaceAvailable(c)
            }
        }
    }

    private val touch = TouchBridge { down, time, action, x, y -> sendMotion(down, time, action, x, y) }

    init {
        lifecycle.addObserver(this)
    }

    override fun onCreate(owner: LifecycleOwner) {
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(this)
        ShizukuBridge.addListener(serviceListener)
        Diag.log("Sessione auto avviata (Car API ${carContext.carAppApiLevel}), attendo la superficie")
    }

    override fun onDestroy(owner: LifecycleOwner) {
        ShizukuBridge.removeListener(serviceListener)
        container = null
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
        container = surfaceContainer
        width = surfaceContainer.width
        height = surfaceContainer.height
        val dpi = surfaceContainer.dpi
        touch.setAnchor(width / 2f, height / 2f)
        Diag.log("Superficie dell'auto: ${width}x$height, $dpi dpi")

        val service = ShizukuBridge.service
        if (service != null) {
            try {
                serviceDisplayId = service.createDisplay(surface, width, height, dpi)
                Diag.log("Display auto ${serviceDisplayId} creato dal servizio")
                goHome()
                return
            } catch (t: Throwable) {
                Diag.error("display del servizio, ripiego sulla pagina di prova", t)
                serviceDisplayId = -1
            }
        } else {
            Diag.log("Servizio Shizuku non pronto: pagina di prova (${ShizukuBridge.status()})")
        }
        showTestPage(surface, dpi)
    }

    private fun showTestPage(surface: android.view.Surface, dpi: Int) {
        try {
            val dm = carContext.getSystemService(DisplayManager::class.java)
            val vd = dm.createVirtualDisplay(
                "OpenBoxAuto-test", width, height, dpi, surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
            )
            virtualDisplay = vd
            val p = Presentation(
                carContext, vd.display,
                android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen
            )
            p.window?.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
            val v = CarTestView(p.context, "${width}x$height · $dpi dpi · ${ShizukuBridge.status()}")
            p.setContentView(v)
            p.show()
            presentation = p
            view = v
        } catch (t: Throwable) {
            Diag.error("creazione della pagina di prova", t)
            release()
        }
    }

    /** Riporta il launcher OpenBoxAuto in primo piano sullo schermo dell'auto. */
    fun goHome() {
        val service = ShizukuBridge.service ?: return
        val id = serviceDisplayId
        if (id < 0) return
        // `am start` impiega fino a un secondo: fuori dal thread principale.
        Thread {
            runCatching { service.launch(id, "dev.openboxauto/.car.CarLauncherActivity") }
                .onFailure { Diag.error("avvio del launcher auto", it) }
        }.start()
    }

    fun back() {
        val service = ShizukuBridge.service ?: return
        if (serviceDisplayId < 0) return
        runCatching { service.injectKey(serviceDisplayId, KeyEvent.KEYCODE_BACK) }
            .onFailure { Diag.error("tasto indietro", it) }
    }

    fun reset() {
        view?.reset()
    }

    private fun sendMotion(down: Long, time: Long, action: Int, x: Float, y: Float) {
        val service = ShizukuBridge.service
        if (serviceDisplayId >= 0 && service != null) {
            runCatching { service.injectMotion(serviceDisplayId, action, x, y, down, time) }
                .onFailure { Diag.error("iniezione tocco", it) }
            return
        }
        val target = presentation?.window?.decorView ?: return
        val ev = MotionEvent.obtain(down, time, action, x, y, 0)
        ev.source = InputDevice.SOURCE_TOUCHSCREEN
        target.dispatchTouchEvent(ev)
        ev.recycle()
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
        container = null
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

    private fun release() {
        touch.cancel()
        if (serviceDisplayId >= 0) {
            val id = serviceDisplayId
            serviceDisplayId = -1
            runCatching { ShizukuBridge.service?.releaseDisplay(id) }
                .onFailure { Diag.error("rilascio del display auto", it) }
        }
        try {
            presentation?.dismiss()
        } catch (t: Throwable) {
            Diag.error("chiusura della pagina di prova", t)
        }
        presentation = null
        view = null
        virtualDisplay?.release()
        virtualDisplay = null
    }
}
