package dev.openboxauto.car

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.GLUtils
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import dev.openboxauto.Diag
import dev.openboxauto.LauncherPrefs
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch

/**
 * Compone sullo schermo dell'auto uno o due display virtuali affiancati, con una barra
 * verticale fra i due.
 *
 * Ogni riquadro ha una SurfaceTexture: il servizio ci aggancia un display virtuale
 * e le app ci disegnano dentro. Qui, su un thread OpenGL, le texture vengono copiate sulla
 * superficie di Android Auto. Cosi' i display non dipendono dalla superficie: se Android Auto
 * la toglie (cambio di app, perdita del fuoco video) le app restano aperte e alla nuova
 * superficie si riprende a disegnare.
 *
 * Con il dock dei comandi acceso ([setReserved]) i riquadri occupano lo schermo meno la
 * colonna del dock a destra, che resta nera sotto il livello disegnato da [NavRail].
 *
 * App bloccate in verticale: su Android 11 fanno ruotare il display virtuale del riquadro
 * (da 800x400 a 400x800), ma il buffer resta della misura del riquadro e SurfaceFlinger ci
 * mette dentro l'immagine ridotta al centro, con il nero ai lati gia' nei pixel. Il buffer non
 * dice nulla: la rotazione si legge dal display (e' pubblico, l'app lo vede) con un
 * [DisplayManager.DisplayListener]. Per i riquadri ruotati si disegna prima lo sfondo
 * dell'auto ([CarTheme.backdrop]) e poi l'immagine solo nel rettangolo che occupa davvero.
 *
 * Tutti i metodi pubblici sono sicuri da qualsiasi thread; il lavoro GL avviene su [thread].
 */
class Compositor(context: Context, private val listener: Listener) {

    interface Listener {
        /** Sul thread del compositore: crea il display per la superficie del riquadro. */
        fun createDisplay(pane: Int, surface: Surface, width: Int, height: Int, dpi: Int): Int
        fun resizeDisplay(displayId: Int, width: Int, height: Int, dpi: Int)
        fun releaseDisplay(displayId: Int)
    }

    class Pane(
        val texture: Int,
        val surfaceTexture: SurfaceTexture,
        val surface: Surface,
        var displayId: Int = -1,
        var width: Int = 0,
        var bufferWidth: Int = 0,
        /** Display ruotato di 90 o 270 gradi (app bloccata nell'altro verso): ha le bande. */
        var turned: Boolean = false,
    )

    private val thread = HandlerThread("OpenBoxCompositor").apply { start() }
    private val handler = Handler(thread.looper)

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglConfig: EGLConfig? = null
    private var pbuffer: EGLSurface = EGL14.EGL_NO_SURFACE
    private var window: EGLSurface = EGL14.EGL_NO_SURFACE

    private var program = 0
    private var aPos = 0
    private var aTex = 0
    private var uTex = 0
    private val texMatrix = FloatArray(16)
    private val quad = ByteBuffer.allocateDirect(4 * 16).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply {
            // x, y, u, v (striscia di due triangoli)
            put(floatArrayOf(-1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f, -1f, 1f, 0f, 1f, 1f, 1f, 1f, 1f))
            position(0)
        }

    // Stato letto e scritto solo sul thread del compositore.
    private val panes = mutableListOf<Pane>()
    @Volatile private var surfaceWidth = 0
    private var surfaceHeight = 0
    /** Larghezza riservata a destra al dock dei comandi (0 senza dock). */
    @Volatile private var reservedRight = 0
    /** Larghezza riservata a sinistra all'app che Android Auto affianca: li' comincia il primo riquadro. */
    @Volatile private var reservedLeft = 0
    /** Larghezza disponibile per i riquadri: lo schermo meno il dock e le parti coperte. */
    private val contentWidth get() = (surfaceWidth - reservedLeft - reservedRight).coerceAtLeast(0)
    private var dpi = 160
    private var drawPending = false
    /**
     * Fattore di risoluzione dei display dei riquadri ([RenderScale]): buffer, display e
     * densita' sono moltiplicati per [k]; il disegno sullo schermo dell'auto non cambia,
     * perche' la texture si stende sul rettangolo del riquadro qualunque sia la sua misura.
     */
    @Volatile private var k = RenderScale.factor(context)
    /** Riquadri «grandi» ([RenderScale.large]): densita' piu' bassa, lato corto di 600 dp. */
    @Volatile private var large = RenderScale.large(context)

    // Livello della linguetta dei comandi
    private var overlayProgram = 0
    private var oPos = 0
    private var oTex = 0
    private var overlayTex = 0
    private var overlayX = 0
    private var overlayW = 0
    private var overlayH = 0

    // Avviso di un messaggio ([MessageBanner]): bitmap con trasparenza sopra i riquadri.
    private var bannerTex = 0
    private var bannerX = 0
    private var bannerY = 0
    private var bannerW = 0
    private var bannerH = 0
    private var bannerOn = false

    // Tastiera dell'auto ([CarKeyboard]), in basso sopra i riquadri.
    private var keyboardTex = 0
    private var keyboardX = 0
    private var keyboardY = 0
    private var keyboardW = 0
    private var keyboardH = 0
    private var keyboardOn = false

    // Copertura dei riquadri con un video mentre l'auto si muove: fondo scuro + avviso al centro.
    private val covered = BooleanArray(2)
    private var coverTex = 0
    private var coverW = 0
    private var coverH = 0

    // Sfondo delle bande dei riquadri ruotati: si prepara solo quando serve la prima volta.
    private var backdropTex = 0
    private var backdropW = 0
    private var backdropH = 0
    private var backdropStale = true
    private val appContext: Context = context.applicationContext
    /**
     * Sfondo o velo notturno cambiati: le bande si rifanno. Le preferenze tengono gli
     * ascoltatori con riferimenti deboli: lo tiene il compositore.
     */
    private val backdropPrefs = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (CarTheme.isBackgroundKey(key)) refreshBackdrop()
    }

    // Rotazione dei display dei riquadri. Gli eventi arrivano su [handler], cioe' sul thread
    // del compositore, dove vivono i riquadri.
    private val displayManager = appContext.getSystemService(DisplayManager::class.java)
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            panes.forEachIndexed { i, p -> if (p.displayId == displayId) updateRotation(i, p) }
        }
    }

    // Stato condiviso con il thread principale (per i tocchi).
    @Volatile var split = false
        private set
    @Volatile var dividerX = 0
        private set
    @Volatile var focusedPane = 0
        set(value) { field = value; requestDraw() }
    /** Fino a quando (uptimeMillis) il riquadro attivo ha la cornice, vedi [flashFocus]. */
    @Volatile private var flashUntil = 0L

    /** Cornice chiara per un attimo sul riquadro attivo: cambiato dal volante, senza un tocco che dica quale. */
    fun flashFocus() {
        flashUntil = SystemClock.uptimeMillis() + FLASH_MS
        requestDraw()
        handler.postDelayed({ requestDraw() }, FLASH_MS + 20)
    }

    @Volatile var dividerActive = false
        set(value) { field = value; requestDraw() }
    /** Quota del riquadro di sinistra nello schermo diviso (0.5 = 5:5, 0.7 = 7:3). */
    @Volatile var ratio = 0.5f
        private set

    init {
        runSync { initEgl() }
        displayManager?.registerDisplayListener(displayListener, handler)
        LauncherPrefs.prefs(appContext).registerOnSharedPreferenceChangeListener(backdropPrefs)
    }

    // ---- API ----

    /**
     * Nuova superficie di Android Auto. Crea il primo riquadro se non c'e'.
     * [reserveRight]: pixel a destra lasciati al dock dei comandi (e all'app che Android Auto affianca), che i riquadri non
     * coprono; [reserveLeft]: lo stesso a sinistra.
     */
    fun attach(
        surface: Surface, width: Int, height: Int, dpi: Int, reserveRight: Int = reservedRight, reserveLeft: Int = reservedLeft,
    ) = runSync {
        detachWindow()
        // Se prima c'era la pagina di prova, il suo display virtuale si stacca dalla superficie
        // con un po' di ritardo: fino ad allora EGL risponde EGL_BAD_ALLOC ("already connected").
        var w = EGL14.EGL_NO_SURFACE
        for (attempt in 1..20) {
            w = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, surface, intArrayOf(EGL14.EGL_NONE), 0)
            if (w != EGL14.EGL_NO_SURFACE) {
                if (attempt > 1) Diag.log("Superficie dell'auto agganciata al tentativo $attempt")
                break
            }
            Thread.sleep(50)
        }
        if (w == EGL14.EGL_NO_SURFACE) {
            throw IllegalStateException("superficie dell'auto occupata (EGL 0x${Integer.toHexString(EGL14.eglGetError())})")
        }
        window = w
        surfaceWidth = width
        surfaceHeight = height
        reservedRight = reserveRight.coerceIn(0, width * 3 / 4)
        reservedLeft = reserveLeft.coerceIn(0, width * 3 / 4 - reservedRight)
        val dpiChanged = dpi != this.dpi
        this.dpi = dpi
        makeCurrent()
        if (panes.isEmpty()) addPane()
        layout(resizeDisplays = true)
        if (dpiChanged) {
            // Zoom cambiato mentre la superficie non c'era: i display gia' vivi lo prendono ora.
            for (p in panes) {
                if (p.displayId >= 0) resizeDisplay(p)
            }
        }
        drawNow()
    }

    /** Nuova risoluzione dei display ([RenderScale]): buffer e display dei riquadri si rifanno. */
    fun setScale(factor: Int) = runSync {
        if (factor == k) return@runSync
        k = factor
        for (p in panes) {
            p.surfaceTexture.setDefaultBufferSize(p.bufferWidth * k, surfaceHeight * k)
            if (p.displayId >= 0) resizeDisplay(p)
        }
        requestDraw()
    }

    /** Riquadri grandi accesi o spenti dal telefono: i display aperti cambiano densita'. */
    fun setLarge(on: Boolean) = runSync {
        if (on == large) return@runSync
        large = on
        for (p in panes) {
            if (p.displayId >= 0) resizeDisplay(p)
        }
    }

    /** Nuova densita' dei display (zoom): le app si ridisegnano alla stessa risoluzione. */
    fun setDpi(dpi: Int) = runSync {
        if (dpi == this.dpi) return@runSync
        this.dpi = dpi
        for (p in panes) {
            if (p.displayId >= 0) resizeDisplay(p)
        }
    }

    /**
     * Dock acceso o spento, o app affiancata da Android Auto, mentre l'auto e' collegata: i riquadri (e i loro
     * display) si allargano o si stringono subito per lasciare liberi [left] e [right] pixel ai lati.
     */
    fun setReserved(left: Int, right: Int) = runSync {
        val max = if (surfaceWidth > 0) surfaceWidth * 3 / 4 else Int.MAX_VALUE
        val r = right.coerceIn(0, max)
        val l = left.coerceIn(0, max - r)
        if (r == reservedRight && l == reservedLeft) return@runSync
        reservedRight = r
        reservedLeft = l
        handler.removeCallbacks(resizeLater)
        layout(resizeDisplays = true)
        drawNow()
    }

    /**
     * Rapporto fisso dello schermo diviso (0.7 = 7:3). Sposta la barra e ridimensiona subito i
     * display, senza bloccare chi chiama. Senza schermo diviso il rapporto vale per la prossima
     * divisione.
     */
    fun setRatio(r: Float) {
        ratio = r.coerceIn(0.2f, 0.8f)
        handler.removeCallbacks(resizeLater)
        handler.post { layout(resizeDisplays = true); drawNow() }
    }

    /** Android Auto ha tolto la superficie: i display restano vivi, si smette di disegnare. */
    fun detach() = runSync { detachWindow() }

    /** Indice del riquadro aggiunto, o -1. */
    fun setSplit(on: Boolean): Int {
        var added = -1
        runSync {
            if (on && panes.size == 1 && surfaceWidth > 0) {
                addPane()
                added = panes.size - 1
                split = true
                layout(resizeDisplays = true)
            } else if (!on && panes.size == 2) {
                val p = panes.removeAt(1)
                releasePane(p)
                split = false
                focusedPane = 0
                dividerActive = false
                layout(resizeDisplays = true)
            }
            drawNow()
        }
        return added
    }

    /** Sposta la barra di [dx] pixel. I display si ridimensionano quando la barra si ferma. */
    fun moveDivider(dx: Float) {
        val cw = contentWidth
        if (!split || cw == 0) return
        val r = ((dividerX - reservedLeft + dx) / cw).coerceIn(0.2f, 0.8f)
        ratio = r
        handler.post { layout(resizeDisplays = false); drawNow() }
        handler.removeCallbacks(resizeLater)
        handler.postDelayed(resizeLater, 150)
    }

    fun displayId(pane: Int): Int = panes.getOrNull(pane)?.displayId ?: -1
    fun paneCount(): Int = if (split) 2 else 1

    /** Riquadro sotto la x dello schermo dell'auto. */
    fun paneAt(x: Float): Int = if (split && x >= dividerX) 1 else 0

    /** Converte x dello schermo dell'auto in x locale al riquadro (mai sotto il dock). */
    fun toPaneX(pane: Int, x: Float): Float {
        val cw = contentWidth
        val from = reservedLeft
        if (!split) return (x - from).coerceIn(0f, (cw - 1).coerceAtLeast(0).toFloat())
        return if (pane == 0) (x - from).coerceIn(0f, (dividerX - from - BAR / 2f - 1).coerceAtLeast(0f))
        else (x - dividerX - BAR / 2f).coerceIn(0f, (from + cw - dividerX - BAR / 2f - 1).coerceAtLeast(0f))
    }

    /** Centro del riquadro, in coordinate dello schermo dell'auto. */
    fun paneCenterX(pane: Int): Float {
        val from = reservedLeft
        val end = from + contentWidth
        return if (!split) (from + end) / 2f
        else if (pane == 0) (from + dividerX - BAR / 2f) / 2f
        else (dividerX + BAR / 2f + end) / 2f
    }

    fun isOnDivider(x: Float): Boolean =
        split && x < reservedLeft + contentWidth && kotlin.math.abs(x - dividerX) <= GRAB

    /**
     * Livello sopra i riquadri (la linguetta dei comandi): [bitmap] alta quanto lo schermo,
     * disegnata con la trasparenza a partire da [x]. Il compositore ne diventa proprietario.
     */
    fun setOverlay(bitmap: Bitmap, x: Int) {
        handler.post {
            makeCurrent()
            if (overlayTex == 0) {
                val t = IntArray(1)
                GLES20.glGenTextures(1, t, 0)
                overlayTex = t[0]
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTex)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTex)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            overlayX = x
            overlayW = bitmap.width
            overlayH = bitmap.height
            bitmap.recycle()
            requestDraw()
        }
    }

    /**
     * Avviso di un messaggio: [bitmap] disegnata con la trasparenza a ([x], [y]) sopra i
     * riquadri e sotto la linguetta; null la toglie. Il compositore ne diventa proprietario.
     */
    fun setBanner(bitmap: Bitmap?, x: Int, y: Int) {
        handler.post {
            if (bitmap == null) {
                bannerOn = false
            } else {
                makeCurrent()
                bannerTex = uploadTexture(bannerTex, bitmap)
                bannerX = x
                bannerY = y
                bannerW = bitmap.width
                bannerH = bitmap.height
                bitmap.recycle()
                bannerOn = true
            }
            requestDraw()
        }
    }

    /** Tastiera dell'auto: [bitmap] a ([x], [y]) sopra i riquadri, sotto avvisi e comandi; null la toglie. */
    fun setKeyboard(bitmap: Bitmap?, x: Int, y: Int) {
        handler.post {
            if (bitmap == null) {
                keyboardOn = false
            } else {
                makeCurrent()
                keyboardTex = uploadTexture(keyboardTex, bitmap)
                keyboardX = x
                keyboardY = y
                keyboardW = bitmap.width
                keyboardH = bitmap.height
                bitmap.recycle()
                keyboardOn = true
            }
            requestDraw()
        }
    }

    /**
     * Copre o scopre il riquadro [pane] (video con l'auto in movimento). [message] e' l'avviso
     * disegnato al centro; il compositore ne diventa proprietario.
     */
    fun setCovered(pane: Int, on: Boolean, message: Bitmap?) {
        handler.post {
            if (message != null) {
                makeCurrent()
                coverTex = uploadTexture(coverTex, message)
                coverW = message.width
                coverH = message.height
                message.recycle()
            }
            if (pane in covered.indices && covered[pane] != on) {
                covered[pane] = on
                requestDraw()
            }
        }
    }

    fun isCovered(pane: Int): Boolean = covered.getOrElse(pane) { false }

    /**
     * Lo sfondo dell'auto o il velo notturno sono cambiati: lo sfondo delle bande si rifa'
     * alla prossima occasione (subito se c'e' un riquadro ruotato).
     */
    private fun refreshBackdrop() {
        handler.post {
            backdropStale = true
            if (panes.any { it.turned }) requestDraw()
        }
    }

    private fun uploadTexture(existing: Int, bitmap: Bitmap): Int {
        var tex = existing
        if (tex == 0) {
            val t = IntArray(1)
            GLES20.glGenTextures(1, t, 0)
            tex = t[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        return tex
    }

    /** Rilascia tutto: display e thread. */
    fun release() {
        displayManager?.unregisterDisplayListener(displayListener)
        LauncherPrefs.prefs(appContext).unregisterOnSharedPreferenceChangeListener(backdropPrefs)
        runSync {
            panes.forEach { releasePane(it) }
            panes.clear()
            if (backdropTex != 0) GLES20.glDeleteTextures(1, intArrayOf(backdropTex), 0)
            backdropTex = 0
            detachWindow()
            if (pbuffer != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, pbuffer)
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglTerminate(eglDisplay)
        }
        thread.quitSafely()
    }

    /** Il servizio e' morto: i display non esistono piu'. Si ripartira' da zero. */
    fun forgetDisplays() = runSync {
        panes.forEach { it.displayId = -1; it.turned = false }
    }

    /** Ricrea i display mancanti (dopo un riavvio del servizio). Restituisce i riquadri rifatti. */
    fun recreateMissingDisplays(): List<Int> {
        val redone = mutableListOf<Int>()
        runSync {
            panes.forEachIndexed { i, p ->
                if (p.displayId < 0 && p.width > 0) {
                    p.bufferWidth = p.width
                    p.displayId = createDisplay(i, p)
                    updateRotation(i, p)
                    if (p.displayId >= 0) redone.add(i)
                }
            }
        }
        return redone
    }

    /** Fattore di risoluzione dei display: le coordinate dei tocchi vanno moltiplicate per questo. */
    fun displayScale(): Int = k

    // ---- thread del compositore ----

    /** Display del riquadro alla risoluzione [k] volte quella del riquadro sullo schermo. */
    private fun createDisplay(index: Int, p: Pane): Int =
        listener.createDisplay(index, p.surface, p.bufferWidth * k, surfaceHeight * k, displayDpi(p))

    private fun resizeDisplay(p: Pane) =
        listener.resizeDisplay(p.displayId, p.bufferWidth * k, surfaceHeight * k, displayDpi(p))

    private fun displayDpi(p: Pane): Int =
        RenderScale.displayDpi(dpi * k, minOf(p.bufferWidth, surfaceHeight) * k, large)

    private val resizeLater = Runnable { layout(resizeDisplays = true); drawNow() }
    private val drawRunnable = Runnable { drawPending = false; drawNow() }

    private fun requestDraw() {
        handler.post {
            if (!drawPending) {
                drawPending = true
                handler.post(drawRunnable)
            }
        }
    }

    private fun addPane() {
        val tex = IntArray(1)
        GLES20.glGenTextures(1, tex, 0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex[0])
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val st = SurfaceTexture(tex[0])
        st.setOnFrameAvailableListener({ requestDraw() }, handler)
        val pane = Pane(tex[0], st, Surface(st))
        panes.add(pane)
        // La larghezza vera la decide layout(); qui si parte dalla meta' o dallo schermo intero.
        val w = if (panes.size == 1) contentWidth else contentWidth / 2
        pane.width = w
        pane.bufferWidth = w
        st.setDefaultBufferSize(w * k, surfaceHeight * k)
        pane.displayId = createDisplay(panes.size - 1, pane)
        updateRotation(panes.size - 1, pane)
    }

    /**
     * Rilegge la rotazione del display del riquadro. Un display virtuale nasce nel verso del
     * riquadro (rotazione 0): 90 o 270 vuol dire che l'app in primo piano e' bloccata nell'altro
     * verso e SurfaceFlinger la rimpicciolisce al centro del buffer, con le bande ai lati.
     */
    private fun updateRotation(index: Int, p: Pane) {
        val rotation = if (p.displayId < 0) Surface.ROTATION_0 else runCatching {
            displayManager?.getDisplay(p.displayId)?.rotation
        }.getOrNull() ?: Surface.ROTATION_0
        val turned = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
        if (turned == p.turned) return
        p.turned = turned
        Diag.log("Riquadro ${index + 1}: display ${p.displayId} " +
            if (turned) "ruotato (rotazione $rotation), bande con lo sfondo" else "di nuovo nel suo verso")
        requestDraw()
    }

    /**
     * Rettangolo dove SurfaceFlinger mette l'immagine di un display ruotato dentro il buffer
     * del riquadro (che comincia a [x]): x, y dal basso, larghezza, altezza in coordinate GL.
     * Null se il riquadro non e' ruotato o l'immagine riempie gia' il buffer.
     */
    private fun contentRect(p: Pane, x: Int): IntArray? {
        if (!p.turned) return null
        val pw = p.bufferWidth
        val ph = surfaceHeight
        if (pw <= 0 || ph <= 0) return null
        // Display ruotato: le misure logiche sono quelle del buffer scambiate.
        val lw = ph
        val lh = pw
        // Stessa aritmetica intera di LogicalDisplay.configureDisplayLocked (adatta e centra).
        val rw: Int
        val rh: Int
        if (pw * lh < ph * lw) { rw = pw; rh = pw * lh / lw } else { rw = ph * lw / lh; rh = ph }
        if (pw - rw < 2 && ph - rh < 2) return null
        var rx = x + (pw - rw) / 2
        var ry = (ph - rh) / 2
        var w = rw
        var h = rh
        // Un pixel dentro sul lato delle bande: un arrotondamento diverso da quello di
        // SurfaceFlinger lascerebbe una riga nera fra l'app e lo sfondo, peggio di un pixel
        // d'app in meno.
        if (rw < pw) { rx += 1; w -= 2 }
        if (rh < ph) { ry += 1; h -= 2 }
        return intArrayOf(rx, ry, w.coerceAtLeast(0), h.coerceAtLeast(0))
    }

    /** Prepara (o rifa') la texture dello sfondo delle bande. False se non c'e'. */
    private fun ensureBackdrop(): Boolean {
        // Gia' fatto per questa misura (anche se e' venuto null: non si riprova a ogni fotogramma).
        if (!backdropStale && backdropW == surfaceWidth && backdropH == surfaceHeight) return backdropTex != 0
        backdropStale = false
        backdropW = surfaceWidth
        backdropH = surfaceHeight
        // Lo sfondo scelto, piccolo, sfocato e scurito (anche col velo notturno se serve).
        val bmp = runCatching { CarTheme.backdrop(appContext, surfaceWidth, surfaceHeight) }
            .onFailure { Diag.error("sfondo delle bande", it) }
            .getOrNull()
        if (bmp == null) {
            if (backdropTex != 0) GLES20.glDeleteTextures(1, intArrayOf(backdropTex), 0)
            backdropTex = 0
            return false
        }
        backdropTex = uploadTexture(backdropTex, bmp)
        Diag.log("Sfondo delle bande pronto (${bmp.width}x${bmp.height} per ${surfaceWidth}x$surfaceHeight)")
        bmp.recycle()
        return true
    }

    private fun releasePane(p: Pane) {
        if (p.displayId >= 0) listener.releaseDisplay(p.displayId)
        p.surface.release()
        p.surfaceTexture.release()
        GLES20.glDeleteTextures(1, intArrayOf(p.texture), 0)
    }

    private fun layout(resizeDisplays: Boolean) {
        if (surfaceWidth == 0) return
        // Dock e parti coperte stanno fuori dai riquadri: si dimensiona tutto su contentWidth, da reservedLeft.
        val cw = contentWidth
        if (panes.size == 2) {
            val first = (cw * ratio).toInt()
            dividerX = reservedLeft + first
            panes[0].width = first - BAR / 2
            panes[1].width = cw - first - BAR / 2
        } else {
            dividerX = reservedLeft + cw
            panes.firstOrNull()?.width = cw
        }
        if (!resizeDisplays) return
        for (p in panes) {
            if (p.bufferWidth == p.width && p.displayId >= 0) continue
            p.bufferWidth = p.width
            p.surfaceTexture.setDefaultBufferSize(p.width * k, surfaceHeight * k)
            if (p.displayId >= 0) resizeDisplay(p)
        }
    }

    private fun drawNow() {
        // Le texture vanno aggiornate anche senza superficie, per non bloccare i display.
        makeCurrent()
        for (p in panes) runCatching { p.surfaceTexture.updateTexImage() }
        if (window == EGL14.EGL_NO_SURFACE) return

        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        // Riquadri ruotati (app bloccata nell'altro verso): prima lo sfondo su tutto il riquadro,
        // steso sull'intero schermo come una carta da parati, cosi' con lo schermo diviso le
        // bande dei due riquadri mostrano parti diverse dello stesso sfondo.
        val rects = arrayOfNulls<IntArray>(panes.size)
        var bx = reservedLeft
        panes.forEachIndexed { i, p ->
            rects[i] = contentRect(p, bx)
            if (i == 0) bx += p.width + BAR
        }
        if (rects.any { it != null } && ensureBackdrop()) {
            GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
            var sx = reservedLeft
            panes.forEachIndexed { i, p ->
                if (rects[i] != null) {
                    GLES20.glScissor(sx, 0, p.width, surfaceHeight)
                    drawTexture(backdropTex, 0, 0, surfaceWidth, surfaceHeight)
                }
                if (i == 0) sx += p.width + BAR
            }
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        }

        GLES20.glUseProgram(program)
        quad.position(0)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(aPos)
        quad.position(2)
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(aTex)

        // Ogni riquadro si disegna 1:1 alla dimensione reale del suo display, mai stirato:
        // mentre la barra si sposta (prima del ridimensionamento) il contenuto viene tagliato
        // o lascia un bordo nero, finche' il display non ha la nuova larghezza.
        // Nei riquadri ruotati il taglio si stringe al rettangolo dell'immagine: il nero delle
        // bande, che e' nei pixel del buffer, non copre lo sfondo appena disegnato.
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
        var x = reservedLeft
        panes.forEachIndexed { i, p ->
            p.surfaceTexture.getTransformMatrix(texMatrix)
            GLES20.glUniformMatrix4fv(uTex, 1, false, texMatrix, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p.texture)
            val r = rects[i]
            if (r == null || backdropTex == 0) {
                GLES20.glScissor(x, 0, p.width, surfaceHeight)
            } else {
                // Intersezione fra il rettangolo dell'immagine e il riquadro.
                val left = maxOf(r[0], x)
                val right = minOf(r[0] + r[2], x + p.width)
                GLES20.glScissor(left, r[1], (right - left).coerceAtLeast(0), r[3])
            }
            GLES20.glViewport(x, 0, p.bufferWidth, surfaceHeight)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            if (i == 0) x += p.width + BAR
        }
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)

        // Riquadri coperti (video in movimento): fondo pieno e avviso al centro.
        var cx = reservedLeft
        panes.forEachIndexed { i, p ->
            if (covered.getOrElse(i) { false }) {
                GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
                fill(cx, 0, p.width, surfaceHeight, COVER)
                GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
                if (coverTex != 0) {
                    val w = minOf(coverW, p.width)
                    val h = coverH * w / coverW.coerceAtLeast(1)
                    drawTexture(coverTex, cx + (p.width - w) / 2, (surfaceHeight - h) / 2, w, h)
                }
            }
            if (i == 0) cx += p.width + BAR
        }

        if (panes.size == 2) {
            GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
            // Barra
            fill(dividerX - BAR / 2, 0, BAR, surfaceHeight,
                if (dividerActive) ACTIVE else BAR_COLOR)
            // Maniglia al centro della barra
            fill(dividerX - 2, surfaceHeight / 2 - 30, 4, 60, HANDLE)
            // Riquadro attivo: linea sottile in basso
            val fx = if (focusedPane == 0) reservedLeft else dividerX + BAR / 2
            val fw = panes[focusedPane.coerceIn(0, 1)].width
            fill(fx, surfaceHeight - 3, fw, 3, ACTIVE)
            if (SystemClock.uptimeMillis() < flashUntil) {
                val px = maxOf(FLASH_PX, surfaceHeight / 80)
                fill(fx, 0, fw, px, FLASH)
                fill(fx, surfaceHeight - px, fw, px, FLASH)
                fill(fx, 0, px, surfaceHeight, FLASH)
                fill(fx + fw - px, 0, px, surfaceHeight, FLASH)
            }
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        }
        if (keyboardOn && keyboardTex != 0) drawTexture(keyboardTex, keyboardX, keyboardY, keyboardW, keyboardH)
        if (bannerOn && bannerTex != 0) drawTexture(bannerTex, bannerX, bannerY, bannerW, bannerH)
        drawOverlay()
        EGL14.eglSwapBuffers(eglDisplay, window)
    }

    private fun drawOverlay() {
        if (overlayTex == 0 || overlayW == 0) return
        drawTexture(overlayTex, overlayX, 0, overlayW, overlayH)
    }

    /** Bitmap con trasparenza nel rettangolo dato (y dall'alto come sullo schermo). */
    private fun drawTexture(tex: Int, x: Int, yTop: Int, w: Int, h: Int) {
        GLES20.glUseProgram(overlayProgram)
        quad.position(0)
        GLES20.glVertexAttribPointer(oPos, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(oPos)
        quad.position(2)
        GLES20.glVertexAttribPointer(oTex, 2, GLES20.GL_FLOAT, false, 16, quad)
        GLES20.glEnableVertexAttribArray(oTex)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glViewport(x, surfaceHeight - yTop - h, w, h)
        GLES20.glEnable(GLES20.GL_BLEND)
        // Le bitmap Android sono premoltiplicate.
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    /** Rettangolo pieno; y dall'alto come sullo schermo. */
    private fun fill(x: Int, yTop: Int, w: Int, h: Int, color: Int) {
        GLES20.glScissor(x, surfaceHeight - yTop - h, w, h)
        GLES20.glClearColor(
            ((color shr 16) and 0xFF) / 255f, ((color shr 8) and 0xFF) / 255f, (color and 0xFF) / 255f, 1f
        )
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    }

    private fun initEgl() {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2)
        EGL14.eglInitialize(eglDisplay, v, 0, v, 1)
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL_RECORDABLE_ANDROID, 1, // la superficie di Android Auto finisce in un codificatore video
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        EGL14.eglChooseConfig(eglDisplay, attribs, 0, configs, 0, 1, n, 0)
        eglConfig = configs[0] ?: error("nessuna configurazione EGL")
        eglContext = EGL14.eglCreateContext(
            eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0
        )
        pbuffer = EGL14.eglCreatePbufferSurface(
            eglDisplay, eglConfig, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0
        )
        makeCurrent()
        program = buildProgram()
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aTex = GLES20.glGetAttribLocation(program, "aTex")
        uTex = GLES20.glGetUniformLocation(program, "uTex")
        overlayProgram = buildOverlayProgram()
        oPos = GLES20.glGetAttribLocation(overlayProgram, "aPos")
        oTex = GLES20.glGetAttribLocation(overlayProgram, "aTex")
        Diag.log("Compositore pronto (EGL ${v[0]}.${v[1]})")
    }

    private fun makeCurrent() {
        val s = if (window != EGL14.EGL_NO_SURFACE) window else pbuffer
        EGL14.eglMakeCurrent(eglDisplay, s, s, eglContext)
    }

    private fun detachWindow() {
        if (window == EGL14.EGL_NO_SURFACE) return
        EGL14.eglMakeCurrent(eglDisplay, pbuffer, pbuffer, eglContext)
        EGL14.eglDestroySurface(eglDisplay, window)
        window = EGL14.EGL_NO_SURFACE
    }

    private fun buildProgram(): Int {
        val vs = """
            attribute vec4 aPos;
            attribute vec4 aTex;
            uniform mat4 uTex;
            varying vec2 vTex;
            void main() { gl_Position = aPos; vTex = (uTex * aTex).xy; }
        """.trimIndent()
        val fs = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTex;
            uniform samplerExternalOES sTex;
            void main() { gl_FragColor = texture2D(sTex, vTex); }
        """.trimIndent()
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs))
        GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs))
        GLES20.glLinkProgram(p)
        return p
    }

    /** Texture 2D normale; la bitmap ha la riga 0 in alto, quindi si capovolge la v. */
    private fun buildOverlayProgram(): Int {
        val vs = """
            attribute vec4 aPos;
            attribute vec4 aTex;
            varying vec2 vTex;
            void main() { gl_Position = aPos; vTex = vec2(aTex.x, 1.0 - aTex.y); }
        """.trimIndent()
        val fs = """
            precision mediump float;
            varying vec2 vTex;
            uniform sampler2D sTex;
            void main() { gl_FragColor = texture2D(sTex, vTex); }
        """.trimIndent()
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs))
        GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs))
        GLES20.glLinkProgram(p)
        return p
    }

    private fun shader(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) error("shader: ${GLES20.glGetShaderInfoLog(s)}")
        return s
    }

    private fun runSync(block: () -> Unit) {
        if (Thread.currentThread() == thread) {
            block(); return
        }
        val latch = CountDownLatch(1)
        var failure: Throwable? = null
        handler.post {
            try { block() } catch (t: Throwable) { failure = t } finally { latch.countDown() }
        }
        latch.await()
        failure?.let { throw it }
    }

    companion object {
        /** Larghezza della barra fra i due riquadri, in pixel dello schermo dell'auto. */
        const val BAR = 12
        /** Distanza dalla barra entro cui un tocco la "prende". */
        const val GRAB = 28
        private const val EGL_RECORDABLE_ANDROID = 0x3142
        private const val BAR_COLOR = 0x2A2F36
        private const val HANDLE = 0x9AA4B0
        private const val ACTIVE = 0x3D8BFF
        private const val FLASH = 0xFFFFFF
        private const val FLASH_PX = 5
        private const val FLASH_MS = 1_200L
        private const val COVER = 0x0B0E12

        /** Rapporti fissi dello schermo diviso, nell'ordine del pulsante: 5:5, 7:3, 3:7. */
        val RATIOS = floatArrayOf(0.5f, 0.7f, 0.3f)

        /** Rapporto successivo nel giro; da una posizione libera della barra si torna a 5:5. */
        fun nextRatio(current: Float): Float {
            val i = RATIOS.indexOfFirst { kotlin.math.abs(it - current) < 0.02f }
            return if (i < 0) RATIOS[0] else RATIOS[(i + 1) % RATIOS.size]
        }

        /** Etichetta in decimi, "7:3"; anche per la barra spostata a mano ("6:4"). */
        fun ratioLabel(r: Float): String {
            val left = Math.round(r * 10).coerceIn(1, 9)
            return "$left:${10 - left}"
        }
    }
}
