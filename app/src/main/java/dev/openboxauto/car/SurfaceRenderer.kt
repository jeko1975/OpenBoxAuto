package dev.openboxauto.car

import android.app.Presentation
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Handler
import android.os.SystemClock
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.WindowManager
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.car.app.CarToast
import dev.openboxauto.smarthome.SmartHome
import dev.openboxauto.smarthome.SmartAction
import dev.openboxauto.tr
import dev.openboxauto.Diag
import dev.openboxauto.DockPrefs
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.PhonePanel
import dev.openboxauto.R
import dev.openboxauto.WidgetPrefs
import dev.openboxauto.ZoomPrefs
import dev.openboxauto.ServiceBridge

/**
 * Riceve da Android Auto la superficie dello schermo dell'auto.
 *
 * - Con il servizio pronto: un [Compositor] disegna sulla superficie uno o due display
 *   virtuali (schermo diviso) creati dal servizio; in ognuno gira un launcher e poi le app vere.
 *   I gesti di Android Auto vengono iniettati nel display del riquadro toccato.
 * - Senza servizio (prototipo 1): display privato dell'app con la pagina di prova.
 *
 * Gesti nello schermo diviso: Android Auto manda tocchi e scorrimenti, ma lo scorrimento non dice
 * dove e' cominciato. Quindi: un tocco sceglie il riquadro attivo (linea blu in basso) e gli
 * scorrimenti vanno a lui; un tocco sulla barra la "prende" (diventa blu), poi lo scorrimento
 * orizzontale la sposta e un altro tocco la lascia.
 */
class SurfaceRenderer(
    private val carContext: CarContext,
    lifecycle: Lifecycle,
) : SurfaceCallback, DefaultLifecycleObserver {

    // Modalita' app vere (servizio)
    private var compositor: Compositor? = null
    private var gesturePane = 0

    // Pagina d'attesa (servizio non ancora pronto)
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var view: CarStartView? = null
    /** Cambia a ogni pagina d'attesa chiesta o tolta: quella in attesa della superficie decade. */
    @Volatile private var testPageToken = 0
    /** Compositore ritentato dopo aver liberato la superficie: oltre [MAX_COMPOSITOR_RETRIES] basta. */
    private var compositorRetries = 0

    private var width = 0
    private var height = 0
    private var anchorY = 0f
    private var container: SurfaceContainer? = null
    private var panelAutoDone = false
    private var surfaceDpi = 160

    /** Zoom cambiato dal telefono: si applica subito ai display dei riquadri. */
    private val zoomListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != ZoomPrefs.KEY) return@OnSharedPreferenceChangeListener
        val c = compositor ?: return@OnSharedPreferenceChangeListener
        val dpi = ZoomPrefs.dpi(carContext, surfaceDpi)
        Thread {
            runCatching { c.setDpi(dpi) }.onFailure { Diag.error("zoom", it) }
            Diag.log("Zoom dei riquadri: ${ZoomPrefs.percent(carContext)}% ($dpi dpi)")
        }.start()
    }

    /** Risoluzione dei riquadri cambiata dal telefono: si applica subito ([RenderScale]). */
    private val scaleListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        val c = compositor ?: return@OnSharedPreferenceChangeListener
        if (key == RenderScale.LARGE_KEY) {
            val on = RenderScale.large(carContext)
            Thread {
                runCatching { c.setLarge(on) }.onFailure { Diag.error("riquadri grandi", it) }
                Diag.log("Riquadri grandi: ${if (on) "accesi" else "spenti"}")
            }.start()
            return@OnSharedPreferenceChangeListener
        }
        if (key != RenderScale.KEY) return@OnSharedPreferenceChangeListener
        val k = RenderScale.factor(carContext)
        Thread {
            runCatching { c.setScale(k) }.onFailure { Diag.error("risoluzione dei riquadri", it) }
            Diag.log("Risoluzione dei riquadri: x$k")
        }.start()
    }

    /** Dock acceso o spento dal telefono: si applica subito, ridimensionando i riquadri. */
    private val dockListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != DockPrefs.KEY) return@OnSharedPreferenceChangeListener
        val on = DockPrefs.enabled(carContext)
        rail.setDock(on)
        val c = compositor ?: return@OnSharedPreferenceChangeListener
        keyboard.setReserve(dockReserve(on))
        reservePanes(c)
        Diag.log(if (on) "Dock acceso: ${dockReserve(on)}px a destra" else "Dock spento")
    }

    /** Pixel a destra coperti da un'altra app affiancata da Android Auto. */
    private fun coveredRight(): Int = visible?.let { KeyPad.hiddenRight(width, it.left, it.right) } ?: 0

    /**
     * Pixel a destra che i riquadri lasciano liberi: il dock e cio' che copre Android Auto. Senza dock arrivano fino al
     * bordo vero, oltre il margine dell'area visibile, come a schermo intero (col dock quel bordo lo riempie lui).
     */
    private fun paneReserve(): Int {
        val dock = dockReserve()
        val covered = coveredRight()
        if (dock > 0 || covered == 0) return dock + covered
        return covered - rim
    }
    /** Lo stesso a sinistra, dove il dock non c'e' mai: OpenBoxAuto nel riquadro di destra di Android Auto. */
    private fun paneReserveLeft(): Int =
        ((visible?.let { KeyPad.hiddenLeft(width, it.left, it.right) } ?: 0) - rim).coerceAtLeast(0)
    /** Ultimo margine conosciuto ([KeyPad.rim]): i pulsanti di Android Auto che vanno e vengono non muovono i riquadri. */
    @Volatile private var rim = 0

    /** I riquadri si stringono o si allargano per far posto al dock e all'app affiancata da Android Auto. */
    private fun reservePanes(c: Compositor) {
        banner.setReserve(paneReserve())
        Thread {
            synchronized(reserveLock) {
                runCatching { c.setReserved(paneReserveLeft(), paneReserve()) }.onFailure { Diag.error("dock", it) }
            }
            mainHandler.post { if (compositor === c) youTube.onLayout() }
        }.start()
    }
    private val reserveLock = Any()

    /** Pixel lasciati liberi a destra per il dock, alla densita' vera dello schermo dell'auto. */
    private fun dockReserve(on: Boolean = DockPrefs.enabled(carContext)): Int =
        if (on) NavRail.dockWidth(surfaceDpi) else 0

    private val mainHandler = Handler(Looper.getMainLooper())

    // ---- video in movimento ----

    private val motion = MotionMonitor(carContext) {
        refreshVideoGuard()
        banner.refresh() // in movimento l'avviso del messaggio perde il testo
        keyboard.onMotion()
    }

    /** Interruttore "Mostra video in movimento" cambiato dal telefono. */
    private val videoListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == dev.openboxauto.DrivingPrefs.KEY) mainHandler.post { refreshVideoGuard() }
    }

    /** App che tornano dall'auto al telefono: riavvio di quelle scelte ([PhoneReturn]). */
    private val phoneReturn = PhoneReturn(carContext) {
        val c = compositor
        if (c == null) emptyList() else (0 until c.paneCount()).map { c.displayId(it) }
    }

    /** I video scelti in YouTube, a schermo intero. */
    private val youTube = YouTubeFull(carContext)

    private val guardExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var guardMessageSent = false
    private var guardActive = false

    private val guardTick = object : Runnable {
        override fun run() {
            if (!guardActive) return
            guardExecutor.execute { checkVideoPanes() }
            mainHandler.postDelayed(this, GUARD_PERIOD_MS)
        }
    }

    /** I video vanno nascosti adesso? Auto in movimento e interruttore spento. */
    private val videoRestricted: Boolean
        get() = motion.moving && !dev.openboxauto.DrivingPrefs.videoInMotion(carContext)

    private fun refreshVideoGuard() {
        val on = videoRestricted && compositor != null
        if (on == guardActive) return
        guardActive = on
        mainHandler.removeCallbacks(guardTick)
        if (on) {
            Diag.log("Video nascosti: auto in movimento")
            mainHandler.post(guardTick)
        } else {
            val c = compositor
            if (c != null) for (pane in 0..1) if (c.isCovered(pane)) c.setCovered(pane, false, null)
        }
    }

    /** Sul thread del controllo: quale app c'e' in ogni riquadro, e copre quelli con un video. */
    private fun checkVideoPanes() {
        val c = compositor ?: return
        val service = ServiceBridge.service ?: return
        val top = runCatching { service.topPackages() }
            .onFailure { Diag.error("app in primo piano", it) }.getOrNull() ?: return
        val byDisplay = top.lines().mapNotNull { line ->
            val parts = line.trim().split(' ')
            parts.getOrNull(0)?.toIntOrNull()?.let { it to parts.getOrElse(1) { "" } }
        }.toMap()
        val restricted = videoRestricted
        for (pane in 0 until c.paneCount()) {
            val pkg = byDisplay[c.displayId(pane)] ?: continue
            val cover = restricted && (dev.openboxauto.DrivingPrefs.isVideoApp(carContext, pkg) ||
                pkg == carContext.packageName && CarMirrorActivity.showsOn(c.displayId(pane)))
            if (cover == c.isCovered(pane)) continue
            val message = if (cover && !guardMessageSent) coverMessage().also { guardMessageSent = true } else null
            c.setCovered(pane, cover, message)
            Diag.log(if (cover) "Riquadro ${pane + 1} coperto: $pkg e' un video" else "Riquadro ${pane + 1} scoperto ($pkg)")
        }
        // Un solo riquadro: quello che resta oltre paneCount non va coperto.
        if (c.paneCount() == 1 && c.isCovered(1)) c.setCovered(1, false, null)
    }

    /** Avviso al centro del riquadro coperto, alla densita' vera dello schermo dell'auto. */
    private fun coverMessage(): android.graphics.Bitmap {
        val d = surfaceDpi / 160f
        val w = (340 * d).toInt()
        val h = (150 * d).toInt()
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val cv = android.graphics.Canvas(bmp)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF1A1F27.toInt()
        cv.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), 18 * d, 18 * d, p)
        p.textAlign = android.graphics.Paint.Align.CENTER
        // Le traduzioni possono essere piu' lunghe dell'italiano: il testo si stringe nel riquadro.
        val room = w - 24 * d
        fun fit(size: Float, text: String) {
            p.textSize = size
            val tw = p.measureText(text)
            if (tw > room) p.textSize = size * room / tw
        }
        p.color = 0xFFFFB547.toInt()
        p.textSize = 34 * d
        cv.drawText("▶ ⏸", w / 2f, 48 * d, p)
        p.color = android.graphics.Color.WHITE
        p.typeface = android.graphics.Typeface.DEFAULT_BOLD
        val title = tr(R.string.car_video_paused_title)
        fit(19 * d, title)
        cv.drawText(title, w / 2f, 92 * d, p)
        p.color = 0xFF9AA4B0.toInt()
        p.typeface = android.graphics.Typeface.DEFAULT
        val hint = tr(R.string.car_video_paused_hint)
        fit(14 * d, hint)
        cv.drawText(hint, w / 2f, 122 * d, p)
        return bmp
    }

    /** Chiamato quando lo schermo diviso cambia, per aggiornare i pulsanti. */
    var onSplitChanged: (() -> Unit)? = null

    private val refreshPane = Runnable {
        rail.refresh()
        onSplitChanged?.invoke()
    }

    /**
     * Widget/griglia/modifica cambiati in un riquadro: pulsanti App/Widget e Modifica. Fra il cruscotto e
     * la griglia per un attimo non c'e' nessuno dei due («altra app»): si aspetta che la schermata nuova
     * compaia, se no i pulsanti cambiano due volte per un tocco.
     */
    private val paneListener: () -> Unit = {
        mainHandler.removeCallbacks(refreshPane)
        if (focusedShown() == CarPaneState.Shown.OTHER) mainHandler.postDelayed(refreshPane, PANE_SETTLE_MS)
        else refreshPane.run()
    }

    private val serviceListener: () -> Unit = {
        mainHandler.post { onServiceChanged() }
    }

    private val touch = TouchBridge { down, time, action, x, y -> sendMotion(down, time, action, x, y) }

    private val displayFactory = object : Compositor.Listener {
        override fun createDisplay(pane: Int, surface: Surface, width: Int, height: Int, dpi: Int): Int {
            val service = ServiceBridge.service ?: return -1
            return try {
                val id = service.createDisplay(surface, width, height, dpi)
                Diag.log("Riquadro ${pane + 1}: display $id ${width}x$height")
                launchOn(id, homeComponent(pane))
                id
            } catch (t: Throwable) {
                Diag.error("creazione del display del riquadro ${pane + 1}", t)
                -1
            }
        }

        override fun resizeDisplay(displayId: Int, width: Int, height: Int, dpi: Int) {
            runCatching { ServiceBridge.service?.resizeDisplay(displayId, width, height, dpi) }
                .onFailure { Diag.error("ridimensionamento del display $displayId", it) }
        }

        override fun releaseDisplay(displayId: Int) {
            runCatching { ServiceBridge.service?.releaseDisplay(displayId) }
                .onFailure { Diag.error("rilascio del display $displayId", it) }
        }
    }

    // Avvisi dei messaggi e dell'OBD: dichiarati prima di init, perche' addObserver chiama onCreate subito
    // (la sessione e' gia' CREATED) e onCreate registra messageListener.
    private val banner: MessageBanner = MessageBanner(carContext, { motion.moving }, { pkg -> openApp(pkg) }, { a -> openAlert(a) }) { bitmap, x, y ->
        val c = compositor
        if (c != null) c.setBanner(bitmap, x, y) else bitmap?.recycle()
    }

    /** Tastiera nostra (o di Android Auto: [dev.openboxauto.KeyboardPrefs]) per i campi di testo, dove quella del telefono sui riquadri non si vede. */
    val keyboard: CarKeyboard = CarKeyboard(carContext, { motion.moving }, { text ->
        runCatching { CarToast.makeText(carContext, tr(text), CarToast.LENGTH_LONG).show() }
    }) { bitmap, x, y ->
        val c = compositor
        if (c != null) c.setKeyboard(bitmap, x, y) else bitmap?.recycle()
    }

    /** Leggi e Rispondi sulla striscia dei messaggi. */
    private val messageVoice = MessageVoice(carContext, banner) { motion.moving }

    /** Il pulsante della domotica che compare arrivando a casa. */
    private val homeStrip = HomeStrip(carContext, banner)

    /** Messaggio nuovo: la striscia compare solo con le app vere (compositore pronto). */
    private val messageListener: (dev.openboxauto.MessageAlerts.Message) -> Unit = { msg ->
        // In inseguimento (K.I.T.T.) tacciono i messaggi; gli avvisi dei guasti no.
        if (!KittPanel.pursuitShown) {
            if (compositor != null) banner.show(msg)
            messageVoice.onMessage(msg)
        }
    }

    /**
     * Avviso OBD: subito sulla striscia; se Android Auto sta mostrando un'altra app (o le nostre
     * non sono pronte) appena si torna qui, purche' sia ancora fresco. Il suono parte comunque.
     */
    private val obdAlertListener: (dev.openboxauto.obd.ObdAlert) -> Unit = { a ->
        if (a.kind == dev.openboxauto.obd.ObdAlertKind.FUEL) findFuelStop()
        if (a.kind.severe) messageVoice.quiet() // un guasto grave: niente messaggi, una risposta a meta' non parte
        if (onScreen) banner.show(a) else {
            obdWaiting.removeAll { it.second.kind == a.kind }
            obdWaiting += android.os.SystemClock.elapsedRealtime() to a
        }
    }
    /**
     * Autovelox vicino o distanza cambiata. Anche in inseguimento (K.I.T.T.). Se si sta guardando
     * un'altra app di Android Auto si sente solo il suono; tornando qui, se e' ancora davanti, si vede.
     */
    private val camListener: (Boolean) -> Unit = { alert ->
        val a = dev.openboxauto.cams.SpeedCams.near
        if (alert && !onScreen) camMissed = true
        if (alert && onScreen && a != null) banner.show(a) else banner.move(a)
        if (a == null) camMissed = false
    }
    private var camMissed = false

    private val obdWaiting = mutableListOf<Pair<Long, dev.openboxauto.obd.ObdAlert>>()

    private fun showWaitingAlerts() {
        val now = android.os.SystemClock.elapsedRealtime()
        obdWaiting.filter { now - it.first < OBD_WAIT_MS }.forEach {
            if (it.second.kind == dev.openboxauto.obd.ObdAlertKind.FUEL) findFuelStop() // intanto ci si e' mossi
            banner.show(it.second)
        }
        obdWaiting.clear()
        if (camMissed) dev.openboxauto.cams.SpeedCams.near?.let { banner.show(it) }
        camMissed = false
    }

    /** Distributore proposto dall'avviso del carburante ([dev.openboxauto.obd.FuelStops]), con la scheda Distributori accesa. */
    private var fuelStop: dev.openboxauto.obd.FuelStop? = null

    /** Lo cerca a parte: la striscia compare subito e la seconda riga si aggiorna quando c'e'. */
    private fun findFuelStop() {
        fuelStop = null
        banner.fuelDetail = null
        dev.openboxauto.obd.FuelStops.forLowFuel(carContext) { stop ->
            fuelStop = stop
            banner.fuelDetail = stop?.let { tr(R.string.stations_alert, it.station.brand, FuelStopsCard.distance(carContext, it.km)) }
        }
    }

    /** Tocco su un avviso OBD: verso il distributore scritto sulla striscia, se no il cruscotto OBD. */
    private fun openAlert(a: dev.openboxauto.obd.ObdAlert) {
        if (!a.kind.car) return when {
            a.source == dev.openboxauto.drive.TempSource.WEATHER -> showOnFocused { CarWeatherActivity.component(it) }
            a.source == dev.openboxauto.drive.TempSource.CAR -> openObd()
            else -> Unit // niente da aprire: il tocco toglie la striscia
        }
        val stop = fuelStop.takeIf { a.kind == dev.openboxauto.obd.ObdAlertKind.FUEL } ?: return openObd()
        val id = compositor?.let { it.displayId(it.focusedPane) } ?: return
        val service = ServiceBridge.service ?: return
        if (id < 0) return
        dev.openboxauto.drive.RouteWeather.destination(stop.station.lat, stop.station.lon)
        launcher.execute {
            val out = runCatching { service.start(id, dev.openboxauto.Navigators.amArgs(carContext, stop.station.lat, stop.station.lon)) }
                .getOrElse { "errore: ${it.message}" }
            Diag.log("Navigazione verso un distributore su $id: ${dev.openboxauto.Navigators.withoutPlace(out)}")
        }
    }

    /** Il cruscotto OBD nel riquadro attivo. */
    private fun openObd() = showOnFocused { CarObdActivity.component(it) }

    init {
        lifecycle.addObserver(this)
    }

    // ---- ciclo di vita ----

    override fun onCreate(owner: LifecycleOwner) {
        // L'auto puo' staccarsi mentre la sessione parte. Il resto si registra lo stesso: lo toglie onDestroy.
        val connected = hostCall("superficie") { carContext.getCarService(AppManager::class.java).setSurfaceCallback(this) }
        ServiceBridge.addListener(serviceListener)
        CarPaneState.addListener(paneListener)
        LauncherPrefs.prefs(carContext).registerOnSharedPreferenceChangeListener(zoomListener)
        LauncherPrefs.prefs(carContext).registerOnSharedPreferenceChangeListener(scaleListener)
        LauncherPrefs.prefs(carContext).registerOnSharedPreferenceChangeListener(dockListener)
        LauncherPrefs.prefs(carContext).registerOnSharedPreferenceChangeListener(videoListener)
        motion.start()
        dev.openboxauto.MessageAlerts.addListener(messageListener)
        dev.openboxauto.obd.ObdAlerts.addListener(obdAlertListener)
        dev.openboxauto.cams.SpeedCams.addListener(camListener)
        current = this
        if (connected) Diag.log("Sessione auto avviata (Car API ${carContext.carAppApiLevel}), attendo la superficie")
    }

    override fun onDestroy(owner: LifecycleOwner) {
        ServiceBridge.removeListener(serviceListener)
        CarPaneState.removeListener(paneListener)
        mainHandler.removeCallbacks(refreshPane)
        LauncherPrefs.prefs(carContext).unregisterOnSharedPreferenceChangeListener(zoomListener)
        LauncherPrefs.prefs(carContext).unregisterOnSharedPreferenceChangeListener(scaleListener)
        LauncherPrefs.prefs(carContext).unregisterOnSharedPreferenceChangeListener(dockListener)
        LauncherPrefs.prefs(carContext).unregisterOnSharedPreferenceChangeListener(videoListener)
        motion.stop()
        dev.openboxauto.MessageAlerts.removeListener(messageListener)
        dev.openboxauto.obd.ObdAlerts.removeListener(obdAlertListener)
        dev.openboxauto.cams.SpeedCams.removeListener(camListener)
        messageVoice.release()
        homeStrip.release()
        keyboard.release()
        youTube.release()
        banner.release()
        guardActive = false
        mainHandler.removeCallbacks(guardTick)
        guardExecutor.shutdown()
        phoneReturn.stop()
        voice.release()
        rail.release()
        launcher.shutdown()
        if (current === this) current = null
        container = null
        touch.cancel()
        releaseTestPage()
        compositor?.release()
        compositor = null
        // Scollegata l'auto il telefono torna normale.
        if (PhonePanel.isOff) PhonePanel.set(true)
        Diag.log("Sessione auto chiusa")
    }

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        val surface = surfaceContainer.surface
        if (surface == null) {
            Diag.log("Superficie dell'auto nulla")
            return
        }
        touch.cancel()
        releaseTestPage()
        container = surfaceContainer
        CarScreen.shown = true
        dev.openboxauto.MediaRelay.onScreen() // tasti del volante per i riquadri (WheelKeys)
        if (width != surfaceContainer.width) visible = null // misure di un altro schermo
        width = surfaceContainer.width
        height = surfaceContainer.height
        anchorY = height / 2f
        val dpi = surfaceContainer.dpi
        touch.setAnchor(width / 2f, anchorY)
        Diag.log("Superficie dell'auto: ${width}x$height, $dpi dpi")

        if (ServiceBridge.service != null) {
            try {
                val c = compositor ?: Compositor(carContext, displayFactory).also { compositor = it }
                surfaceDpi = dpi
                // I riquadri usano la densita' dello zoom scelto; la linguetta quella vera.
                // Col dock acceso i riquadri lasciano libera la sua colonna a destra.
                val dockOn = DockPrefs.enabled(carContext)
                c.attach(surface, width, height, ZoomPrefs.dpi(carContext, dpi), paneReserve(), paneReserveLeft())
                compositorRetries = 0
                rail.setDock(dockOn)
                rail.setHidden(coveredRight())
                rail.setSurface(width, height, dpi)
                banner.setSurface(width, height, dpi, paneReserve())
                keyboard.setSurface(width, height, dpi, dockReserve(dockOn))
                showWaitingAlerts()
                runAutoStart()
                refreshVideoGuard()
                phoneReturn.start()
                onSplitChanged?.invoke() // la barra di Android Auto passa al solo microfono
                if (!panelAutoDone) {
                    panelAutoDone = true
                    if (PhonePanel.autoOff(carContext)) PhonePanel.set(false)
                }
                return
            } catch (t: Throwable) {
                Diag.error("compositore, ripiego sulla pagina di prova", t)
                compositor?.release()
                compositor = null
            }
        } else {
            Diag.log("Servizio non pronto: pagina di prova (${ServiceBridge.status()})")
        }
        showTestPage(surface, dpi)
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        // I display restano vivi: le app non si chiudono se Android Auto toglie la superficie.
        Diag.log("Superficie dell'auto rilasciata")
        container = null
        CarScreen.shown = false
        touch.cancel()
        compositor?.detach()
        releaseTestPage()
    }

    private fun onServiceChanged() {
        val c = compositor
        if (ServiceBridge.service == null) {
            c?.forgetDisplays()
            return
        }
        val surfaceContainer = container
        if (c == null) {
            if (surfaceContainer != null) {
                Diag.log("Servizio pronto: passo alle app vere")
                onSurfaceAvailable(surfaceContainer)
            }
        } else {
            val redone = c.recreateMissingDisplays()
            if (redone.isNotEmpty()) Diag.log("Display rifatti dopo il riavvio del servizio: $redone")
        }
    }

    // ---- pulsanti ----

    val isSplit: Boolean get() = compositor?.split == true
    val canSplit: Boolean get() = compositor != null

    /** OpenBoxAuto e' sullo schermo dell'auto (non la griglia di Android Auto o un'altra app). */
    val onScreen: Boolean get() = container != null && compositor != null

    fun toggleSplit() {
        val c = compositor ?: return
        keyboard.close()
        val on = !c.split
        val added = runCatching { c.setSplit(on) }
            .onFailure { Diag.error("schermo diviso", it) }.getOrDefault(-1)
        if (added >= 0) c.focusedPane = added
        if (!c.split) youTube.onLayout()
        Diag.log(if (c.split) "Schermo diviso" else "Schermo intero")
        dev.openboxauto.AutoStartPrefs.recordSplit(carContext, c.split)
        onSplitChanged?.invoke()
        rail.refresh()
    }

    /**
     * Tasti avanti/indietro del volante ([dev.openboxauto.WheelKeys]): nello schermo diviso
     * cambiano il riquadro attivo, a schermo intero la pagina del cruscotto. False = niente da
     * cambiare (un'app a schermo intero): il tasto va alla musica.
     */
    fun wheelStep(next: Boolean): Boolean {
        val c = compositor ?: return false
        if (c.split) {
            c.focusedPane = 1 - c.focusedPane
            c.flashFocus()
            Diag.log("Volante: riquadro ${if (c.focusedPane == 0) "sinistro" else "destro"}")
            refreshPane.run() // App/Widget e Modifica seguono il riquadro attivo
            return true
        }
        if (focusedShown() != CarPaneState.Shown.WIDGETS) return false
        val dash = CarPaneState.dashboard(c.displayId(c.focusedPane)) ?: return false
        return dash.wheelPage(next)
    }

    /**
     * Rapporto fisso dello schermo diviso (0.7 = 7:3). Senza schermo diviso prima divide, cosi'
     * "sette a tre" a voce funziona anche a schermo intero.
     */
    fun setRatio(r: Float) {
        val c = compositor ?: return
        c.setRatio(r)
        if (!c.split) toggleSplit() else youTube.onLayout()
        Diag.log("Rapporto dello schermo diviso: ${Compositor.ratioLabel(c.ratio)}")
        rail.refresh()
    }

    /** Pulsante del rapporto: 5:5 → 7:3 → 3:7 → 5:5. */
    fun nextRatio() {
        val c = compositor ?: return
        if (!c.split) return
        setRatio(Compositor.nextRatio(c.ratio))
    }

    /** Schermata iniziale di un riquadro: i widget o la griglia delle app (scelta sul telefono). */
    private fun homeComponent(pane: Int): String =
        if (WidgetPrefs.startWithWidgets(carContext)) CarDashboardActivity.component(pane)
        else CarLauncherActivity.component(pane)

    /** Riporta la schermata iniziale in primo piano nel riquadro attivo. */
    fun goHome() {
        val c = compositor ?: return
        val pane = c.focusedPane
        val id = c.displayId(pane)
        if (id >= 0) launchOn(id, homeComponent(pane))
    }

    private fun showOnFocused(component: (Int) -> String) {
        val c = compositor ?: return
        val pane = c.focusedPane
        val id = c.displayId(pane)
        if (id >= 0) launchOn(id, component(pane))
    }

    /** Cosa mostra il riquadro attivo (widget, griglia delle app o un'altra app). */
    private fun focusedShown(): CarPaneState.Shown {
        val c = compositor ?: return CarPaneState.Shown.OTHER
        return CarPaneState.get(c.displayId(c.focusedPane))
    }

    /**
     * True se il pulsante "altro" (barra di Android Auto e linguetta) porta alla griglia delle
     * app: sopra i widget «App», sopra la griglia «Widget»; sopra un'altra app la schermata che
     * non e' la Home scelta.
     */
    val otherShowsApps: Boolean
        get() = when (focusedShown()) {
            CarPaneState.Shown.WIDGETS -> true
            CarPaneState.Shown.APPS -> false
            CarPaneState.Shown.OTHER -> WidgetPrefs.startWithWidgets(carContext)
        }

    /**
     * True se nel riquadro attivo c'e' un'app (non i widget ne' la griglia): il pulsante in alto
     * della barra di Android Auto diventa «Indietro». Con lo schermo diviso conta il riquadro
     * attivo, cioe' quello toccato per ultimo.
     */
    val focusedShowsApp: Boolean
        get() {
            val c = compositor ?: return false
            if (c.displayId(c.focusedPane) < 0) return false
            return focusedShown() == CarPaneState.Shown.OTHER
        }

    /** Pulsante della barra di Android Auto e voce "altro" della linguetta. */
    fun openOther() {
        val apps = otherShowsApps
        Diag.log("Pulsante ${if (apps) "App" else "Widget"}")
        showOnFocused { if (apps) CarLauncherActivity.component(it) else CarDashboardActivity.component(it) }
    }

    /** Stato della modifica del cruscotto nel riquadro attivo: null = non ci sono widget. */
    val editState: Boolean?
        get() {
            val c = compositor ?: return null
            if (focusedShown() != CarPaneState.Shown.WIDGETS) return null
            return CarPaneState.dashboard(c.displayId(c.focusedPane))?.isEditing ?: false
        }

    /** «Modifica» della linguetta: accende o spegne la modifica del cruscotto nel riquadro attivo. */
    fun toggleEdit() {
        val c = compositor ?: return
        CarPaneState.dashboard(c.displayId(c.focusedPane))?.toggleEdit()
    }

    /** Apre l'assistente AI scelto nel riquadro attivo. */
    fun openAssistant() {
        val c = compositor ?: return
        val id = c.displayId(c.focusedPane)
        if (id >= 0) CarLauncherActivity.openAssistant(carContext, id)
    }

    fun back() {
        val c = compositor ?: return
        val id = c.displayId(c.focusedPane)
        if (id < 0) return
        if (keyboard.onBack()) return
        youTube.cancel(id)
        runCatching { ServiceBridge.service?.injectKey(id, KeyEvent.KEYCODE_BACK) }
            .onFailure { Diag.error("tasto indietro", it) }
    }

    fun reset() {
        // La pagina d'attesa non ha nulla da azzerare.
    }

    // `am start` impiega fino a un secondo: fuori dal thread principale, ma in fila, cosi'
    // "YouTube a destra" apre prima il launcher del nuovo riquadro e poi l'app.
    private val launcher = java.util.concurrent.Executors.newSingleThreadExecutor()

    private fun launchOn(displayId: Int, component: String) {
        youTube.cancel(displayId)
        mainHandler.post { keyboard.close() } // un'altra schermata: il campo di prima non c'e' piu'
        val service = ServiceBridge.service ?: return
        val target = CarMirrorActivity.forPane(component, if (compositor?.displayId(1) == displayId) 1 else 0)
        launcher.execute {
            runCatching { service.launch(displayId, target) }
                .onFailure { Diag.error("avvio di $component", it) }
        }
    }

    // ---- tasti dello stile K.I.T.T. ([KittPanel]) ----

    /** Riquadro dove aprire qualcosa dal cruscotto in [pane]: l'altro, se lo schermo e' o va diviso. */
    private fun besidePane(pane: Int, split: Boolean): Int {
        val c = compositor ?: return -1
        if (split && !c.split) toggleSplit()
        val target = if (c.split) 1 - pane else pane
        if (c.displayId(target) < 0) return -1
        c.focusedPane = target
        rail.refresh()
        return target
    }

    /** Apre l'app accanto al cruscotto; a schermo intero, senza [split], al suo posto. */
    fun openBeside(pane: Int, component: String, split: Boolean) {
        val target = besidePane(pane, split).takeIf { it >= 0 } ?: return
        LauncherPrefs.addRecent(carContext, component)
        dev.openboxauto.AutoStartPrefs.recordLaunch(carContext, target, component)
        launchOn(compositor?.displayId(target) ?: return, component)
    }

    /** Come [openBeside], sempre con lo schermo diviso, per il navigatore: Maps va centrato su dove si e'. */
    fun openBeside(pane: Int, nav: dev.openboxauto.Navigators.Launch) {
        val target = besidePane(pane, true).takeIf { it >= 0 } ?: return
        val id = compositor?.displayId(target) ?: return
        val component = nav.component.flattenToString()
        LauncherPrefs.addRecent(carContext, component)
        dev.openboxauto.AutoStartPrefs.recordLaunch(carContext, target, component)
        mainHandler.post { keyboard.close() }
        val service = ServiceBridge.service ?: return
        launcher.execute { nav.start(service, id) }
    }

    /** Come [openBeside], sempre con lo schermo diviso, con gli argomenti di `am start` (navigazione). */
    fun startBeside(pane: Int, args: List<String>) {
        val target = besidePane(pane, true).takeIf { it >= 0 } ?: return
        val id = compositor?.displayId(target) ?: return
        val service = ServiceBridge.service ?: return
        launcher.execute {
            runCatching { service.start(id, args) }.onFailure { Diag.error("avvio accanto al cruscotto", it) }
        }
    }

    /** Schermo intero per il cruscotto in [pane]: se era a destra si riapre a sinistra ([component]). */
    fun fullScreen(pane: Int, component: String) {
        val c = compositor ?: return
        if (!c.split) return
        toggleSplit()
        if (pane == 1) launchOn(c.displayId(0), component)
    }

    // ---- avvio automatico ----

    /** Una volta per sessione: non riparte quando Android Auto toglie e ridà la superficie. */
    private var autoStartDone = false

    /**
     * Avvio automatico scelto sul telefono (AutoStartPrefs), alla prima superficie con il
     * compositore pronto e il display del primo riquadro creato: divide lo schermo se serve e
     * apre le app, in fila dopo il launcher di ogni riquadro.
     */
    private fun runAutoStart() {
        val c = compositor ?: return
        if (autoStartDone || c.displayId(0) < 0) return
        autoStartDone = true
        val prefs = dev.openboxauto.AutoStartPrefs
        val plan = prefs.plan(carContext)
        // La sessione parte a schermo intero: da qui si registra lo stato vero per la prossima.
        prefs.recordSplit(carContext, false)
        if (plan == null) return
        runCatching {
            if (plan.split && !c.split) toggleSplit()
            val opened = listOfNotNull(plan.left?.let { 0 to it }, plan.right?.let { 1 to it })
            for ((pane, component) in opened) {
                val id = c.displayId(pane)
                if (id < 0) continue
                prefs.recordLaunch(carContext, pane, component)
                launchOn(id, component)
            }
            c.focusedPane = 0
            val names = opened.joinToString(" | ") { prefs.label(carContext, it.second) }
            Diag.log("Avvio automatico: ${names.ifEmpty { "schermo diviso" }}")
            if (names.isNotEmpty()) CarToast.makeText(carContext, tr(R.string.car_autostart_toast, names), CarToast.LENGTH_SHORT).show()
        }.onFailure { Diag.error("avvio automatico", it) }
    }

    // ---- comandi vocali ----

    private val voice = VoiceCommands(carContext, object : VoiceCommands.Actions {
        override fun openApp(pane: Int?, component: String, label: String, quiet: Boolean) {
            val c = compositor ?: return
            val target = pane ?: c.focusedPane
            if (target == 1 && !c.split) toggleSplit()
            if (target == 0 && pane == 0 && !c.split) toggleSplit()
            val id = c.displayId(target)
            if (id < 0) return
            c.focusedPane = target
            LauncherPrefs.addRecent(carContext, component)
            dev.openboxauto.AutoStartPrefs.recordLaunch(carContext, target, component)
            if (!quiet) notify(tr(R.string.car_voice_opening_app, label))
            launchOn(id, component)
        }
        override fun setSplit(on: Boolean) {
            if (isSplit != on) toggleSplit()
        }
        override fun setRatio(ratio: Float) {
            this@SurfaceRenderer.setRatio(ratio)
            notify(tr(R.string.car_voice_split_ratio, Compositor.ratioLabel(ratio)))
        }
        override fun home() = goHome()
        override fun widgets() = showOnFocused { CarDashboardActivity.component(it) }
        override fun apps() = showOnFocused { CarLauncherActivity.component(it) }
        override fun back() = this@SurfaceRenderer.back()
        override fun phonePanel(on: Boolean) = PhonePanel.set(on)
        override fun assistant() = openAssistant()
        override fun smartHome(action: SmartAction) {
            when (SmartHome.run(carContext, action.id) { notify(tr(R.string.smart_outcome, action.name, tr(it.label))) }) {
                SmartHome.Start.STARTED -> notify(tr(R.string.smart_outcome, action.name, tr(R.string.smart_sending)))
                // Cancelli e portoni non partono a voce: si tocca il pulsante e si conferma.
                SmartHome.Start.NEEDS_CONFIRM -> { widgets(); notify(tr(R.string.smart_voice_touch, action.name)) }
                SmartHome.Start.LOCKED -> notify(tr(R.string.smart_locked))
                SmartHome.Start.BUSY -> notify(tr(R.string.smart_busy))
                SmartHome.Start.MISSING -> {}
            }
        }
        override fun start(args: List<String>): Boolean {
            val id = compositor?.let { it.displayId(it.focusedPane) } ?: return false
            val service = ServiceBridge.service ?: return false
            if (id < 0) return false
            keyboard.close()
            launcher.execute {
                val out = runCatching { service.start(id, args) }.getOrElse { "errore: ${it.message}" }
                Diag.log("Navigazione a voce su $id: ${dev.openboxauto.Navigators.withoutPlace(out)}")
            }
            return true
        }
        override fun notify(text: String) {
            mainHandler.post {
                runCatching { CarToast.makeText(carContext, text, CarToast.LENGTH_SHORT).show() }
            }
        }
    })

    /** Microfono di OpenBoxAuto: comando vocale, o l'assistente AI se non e' un comando. */
    fun listen() {
        messageVoice.quiet() // un microfono solo: una risposta a meta' si chiude senza inviare
        voice.listen()
    }

    /** Comando gia' trascritto (prove senza voce: DebugVoiceActivity). */
    fun handleText(text: String) = voice.handle(text.split('|'))

    companion object {
        private const val GUARD_PERIOD_MS = 2_000L
        /** Un avviso OBD arrivato con un'altra app di Android Auto davanti vale ancora per cosi'. */
        private const val OBD_WAIT_MS = 5 * 60_000L
        private const val MAX_COMPOSITOR_RETRIES = 2
        /** Quanto puo' durare il passaggio fra cruscotto e griglia. */
        private const val PANE_SETTLE_MS = 600L

        /** Sessione dell'auto attiva, per DebugVoiceActivity. */
        @Volatile
        var current: SurfaceRenderer? = null
            private set
    }

    // ---- linguetta dei comandi ----

    private val rail = NavRail(carContext, object : NavRail.Actions {
        override fun home() = goHome()
        override fun other() = openOther()
        override fun edit() = toggleEdit()
        override val editState: Boolean? get() = this@SurfaceRenderer.editState
        override fun back() = this@SurfaceRenderer.back()
        override fun toggleSplit() = this@SurfaceRenderer.toggleSplit()
        override fun voice() = listen()
        override fun nextRatio() = this@SurfaceRenderer.nextRatio()
        override val isSplit: Boolean get() = this@SurfaceRenderer.isSplit
        override val otherIsApps: Boolean get() = otherShowsApps
        override val ratio: Float get() = compositor?.ratio ?: 0.5f
    }) { bitmap, x ->
        val c = compositor
        if (c != null) c.setOverlay(bitmap, x) else bitmap.recycle()
    }

    // ---- avviso dei messaggi ----

    /** Tocco sull'avviso: l'app del messaggio nel riquadro attivo. */
    private fun openApp(pkg: String) {
        val c = compositor ?: return
        val component = carContext.packageManager.getLaunchIntentForPackage(pkg)?.component?.flattenToString()
        if (component == null) {
            Diag.log("Avviso del messaggio: $pkg non ha una schermata da aprire")
            return
        }
        val id = c.displayId(c.focusedPane)
        if (id < 0) return
        LauncherPrefs.addRecent(carContext, component)
        dev.openboxauto.AutoStartPrefs.recordLaunch(carContext, c.focusedPane, component)
        launchOn(id, component)
    }

    // ---- gesti ----

    override fun onClick(x: Float, y: Float) {
        val c = compositor
        if (c != null && rail.onClick(x, y)) return
        if (c != null && banner.onClick(x, y)) return
        if (c != null && keyboard.onClick(x, y)) return
        if (c != null && c.split) {
            if (c.isOnDivider(x)) {
                c.dividerActive = !c.dividerActive
                Diag.log(if (c.dividerActive) "Barra presa: scorri per spostarla" else "Barra lasciata")
                if (!c.dividerActive) { rail.refresh(); youTube.onLayout() } // etichetta del rapporto dopo lo spostamento
                return
            }
            if (c.dividerActive) {
                c.dividerActive = false
                Diag.log("Barra lasciata")
                rail.refresh()
                youTube.onLayout()
                return
            }
            val pane = c.paneAt(x)
            if (pane != c.focusedPane) {
                c.focusedPane = pane
                refreshPane.run() // il riquadro attivo puo' mostrare altro: App o Widget
            }
        }
        if (c != null && c.isCovered(c.paneAt(x))) {
            Diag.log("Tocco su un video coperto: ignorato")
            return
        }
        Diag.log("Tocco ${x.toInt()},${y.toInt()}")
        if (c == null) return touch.tap(x, y)
        val id = c.displayId(c.paneAt(x))
        youTube.onTap(id) {
            val at = SystemClock.uptimeMillis()
            touch.tap(x, y)
            keyboard.onTap(id, x, y, at)
        }
    }

    override fun onScroll(distanceX: Float, distanceY: Float) {
        val c = compositor
        if (c != null) {
            if (c.dividerActive) {
                // distance = precedente - attuale: dito verso destra -> distanceX negativo
                c.moveDivider(-distanceX)
                return
            }
            touch.setAnchor(c.paneCenterX(c.focusedPane), anchorY)
            youTube.onScroll(c.displayId(c.focusedPane))
        }
        touch.scroll(distanceX, distanceY)
    }

    override fun onFling(velocityX: Float, velocityY: Float) {
        touch.fling()
    }

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
        if (compositor != null && keyboard.onQuickTaps(focusX, focusY)) return
        Diag.log("Pinch x$scaleFactor")
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        Diag.log("Area visibile: $visibleArea")
        view?.setVisibleArea(visibleArea, width, height)
        banner.setVisibleArea(visibleArea)
        keyboard.setVisibleArea(visibleArea)
        anchorY = visibleArea.exactCenterY()
        touch.setAnchor(visibleArea.exactCenterX(), anchorY)
        val before = paneReserveLeft() to paneReserve()
        visible = Rect(visibleArea)
        KeyPad.rim(width, visibleArea.left, visibleArea.right, (NavRail.EDGE_DP * surfaceDpi / 160f).toInt())?.let { rim = it }
        rail.setHidden(coveredRight())
        if (paneReserveLeft() to paneReserve() != before) compositor?.let { reservePanes(it) }
        CarPaneState.hiddenSides = ::hiddenSides
        CarPaneState.changed()
    }
    @Volatile private var visible: Rect? = null

    /** Vedi [CarPaneState.hiddenSides]. I pochi pixel del bordo di Android Auto non contano. */
    private fun hiddenSides(displayId: Int): Pair<Int, Int> {
        val c = compositor ?: return 0 to 0
        val area = visible ?: return 0 to 0
        val pane = (0 until c.paneCount()).firstOrNull { c.displayId(it) == displayId } ?: return 0 to 0
        val end = c.toPaneX(pane, width.toFloat())
        val left = c.toPaneX(pane, area.left.toFloat())
        val right = end - c.toPaneX(pane, area.right.toFloat())
        if (end - left - right < end / 4) return 0 to 0 // riquadro coperto quasi tutto: niente da salvare
        fun px(v: Float) = if (v < width / 6f) 0 else (v * c.displayScale()).toInt()
        // I riquadri finiscono gia' prima dell'altra app ([paneReserve]).
        return px(left) to if (paneReserve() > 0) 0 else px(right)
    }

    override fun onStableAreaChanged(stableArea: Rect) {
        Diag.log("Area stabile: $stableArea")
        // La linguetta resta sotto l'angolo dove Android Auto mette il suo pulsante.
        rail.setTop(stableArea.top)
    }

    private fun sendMotion(down: Long, time: Long, action: Int, x: Float, y: Float) {
        val c = compositor
        if (c != null) {
            // Il riquadro si decide all'inizio del gesto; i movimenti restano dentro di lui.
            if (action == MotionEvent.ACTION_DOWN) gesturePane = c.paneAt(x)
            if (c.isCovered(gesturePane)) return // video coperto in movimento: niente tocchi
            val id = c.displayId(gesturePane)
            val service = ServiceBridge.service
            if (id < 0 || service == null) return
            // Il display del riquadro puo' avere piu' pixel dello schermo ([RenderScale]).
            val s = c.displayScale()
            val lx = c.toPaneX(gesturePane, x) * s
            val ly = y.coerceIn(0f, (height - 1).toFloat()) * s
            runCatching { service.injectMotion(id, action, lx, ly, down, time) }
                .onFailure { Diag.error("iniezione tocco", it) }
            return
        }
        val target = presentation?.window?.decorView ?: return
        val ev = MotionEvent.obtain(down, time, action, x, y, 0)
        ev.source = InputDevice.SOURCE_TOUCHSCREEN
        target.dispatchTouchEvent(ev)
        ev.recycle()
    }

    // ---- pagina d'attesa (servizio non ancora pronto) ----

    /**
     * La pagina d'attesa e' un display virtuale sulla superficie dell'auto: prima si aspetta che la
     * superficie sia libera ([SurfaceProbe]), altrimenti dopo un crash dell'app SurfaceFlinger di
     * Android 17 si ferma e riavvia l'interfaccia del telefono.
     */
    private fun showTestPage(surface: Surface, dpi: Int) {
        val token = ++testPageToken
        val wanted = { testPageToken == token && compositor == null }
        Thread({
            val start = System.currentTimeMillis()
            val free = SurfaceProbe.waitFree(surface, stillWanted = wanted)
            val waited = System.currentTimeMillis() - start
            mainHandler.post {
                if (!wanted()) return@post
                if (!free) {
                    // Resta nera finche' Android Auto non da' un'altra superficie (un'altra app e
                    // ritorno): meglio che far ripartire l'interfaccia del telefono.
                    Diag.log("Superficie dell'auto ancora occupata dopo $waited ms: pagina d'attesa saltata")
                    return@post
                }
                if (waited >= 100) Diag.log("Superficie dell'auto libera dopo $waited ms")
                // Servizio pronto ma compositore fallito sulla superficie occupata (o servizio
                // arrivato nell'attesa): ora che e' libera ci riprova lui.
                val sc = container
                if (ServiceBridge.service != null && sc != null && sc.surface === surface &&
                    compositorRetries < MAX_COMPOSITOR_RETRIES
                ) {
                    compositorRetries++
                    onSurfaceAvailable(sc)
                    return@post
                }
                createTestPage(surface, dpi)
            }
        }, "obx-test-page").start()
    }

    private fun createTestPage(surface: Surface, dpi: Int) {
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
            val v = CarStartView(p.context)
            p.setContentView(v)
            p.show()
            presentation = p
            view = v
        } catch (t: Throwable) {
            Diag.error("creazione della pagina di prova", t)
            releaseTestPage()
        }
    }

    private fun releaseTestPage() {
        testPageToken++ // annulla una pagina d'attesa ancora in attesa della superficie
        try {
            presentation?.dismiss()
        } catch (t: Throwable) {
            Diag.error("chiusura della pagina di prova", t)
        }
        presentation = null
        view = null
        // Prima si stacca la superficie, cosi' il compositore puo' agganciarla subito dopo.
        virtualDisplay?.let { vd ->
            runCatching { vd.surface = null }
            vd.release()
        }
        virtualDisplay = null
    }
}
