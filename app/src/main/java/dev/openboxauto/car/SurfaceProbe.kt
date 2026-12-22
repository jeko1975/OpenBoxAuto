package dev.openboxauto.car

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.os.IBinder
import android.os.Parcel
import android.view.Surface
import dev.openboxauto.Diag

/**
 * Controlla se la superficie dell'auto si puo' agganciare, e se resta agganciata a un processo
 * morto la stacca.
 *
 * Quando il processo dell'app muore mentre proietta (arresto forzato, aggiornamento dell'APK,
 * crash) Android Auto riavvia subito il CarAppService e gli ripassa la stessa superficie. Su
 * Android 17 (Pixel 7, 22/12/2026) la superficie resta agganciata con EGL al processo morto e
 * Android Auto non la stacca piu' (provato oltre 70 s):
 * - un display virtuale creato su di lei (la pagina d'attesa) fa fermare SurfaceFlinger: lo crea
 *   lo stesso («Unable to connect BQ producer: -22»), poi disegna nei buffer del vecchio
 *   produttore, che ha in cache come texture di sola lettura, e va in abort con «You can't
 *   generate an SkSurface for a read-only texture»: l'interfaccia del telefono si riavvia;
 * - con EGL invece l'aggancio fallisce nel nostro processo (EGL_BAD_ALLOC, «already connected»).
 * Lo stacco ([forceDisconnectEgl]) e' quello che Android Auto avrebbe dovuto fare alla morte
 * del processo.
 */
object SurfaceProbe {

    /** true se la superficie era libera (ora e' di nuovo libera); false se e' ancora occupata. */
    fun isFree(surface: Surface): Boolean {
        if (!surface.isValid) return false
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return false
        val v = IntArray(2)
        // Niente eglTerminate: il display EGL predefinito e' lo stesso del compositore.
        if (!EGL14.eglInitialize(display, v, 0, v, 1)) return false
        val attrs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, n, 0) || n[0] == 0) return false
        val w = EGL14.eglCreateWindowSurface(display, configs[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
        if (w == EGL14.EGL_NO_SURFACE) return false
        EGL14.eglDestroySurface(display, w)
        return true
    }

    /**
     * Aspetta che la superficie si liberi, fino a [timeoutMs]: true se libera, false se resta
     * occupata o se [stillWanted] diventa falso (superficie cambiata o pagina non piu' voluta).
     * Dopo [forceAfterMs] di occupazione stacca il produttore EGL: un display che si stacca da
     * solo (la pagina d'attesa) la libera in pochi millisecondi, un processo morto mai.
     */
    fun waitFree(
        surface: Surface,
        timeoutMs: Long = 3000,
        forceAfterMs: Long = 500,
        stillWanted: () -> Boolean,
    ): Boolean {
        val start = System.currentTimeMillis()
        var forced = false
        while (stillWanted()) {
            if (runCatching { isFree(surface) }.getOrDefault(false)) return true
            val elapsed = System.currentTimeMillis() - start
            if (elapsed >= timeoutMs) return false
            if (!forced && elapsed >= forceAfterMs) {
                forced = true
                val ok = runCatching { forceDisconnectEgl(surface) }
                    .onFailure { Diag.error("stacco della superficie dell'auto", it) }
                    .getOrDefault(false)
                Diag.log("Superficie dell'auto occupata da $elapsed ms: stacco del vecchio produttore EGL ${if (ok) "fatto" else "non riuscito"}")
            }
            Thread.sleep(50)
        }
        return false
    }

    /**
     * `IGraphicBufferProducer::disconnect(NATIVE_WINDOW_API_EGL)` sulla coda della superficie,
     * chiamato direttamente sul suo binder: con un'API esplicita BufferQueue non controlla chi
     * lo chiede (solo CURRENTLY_CONNECTED_API e' riservato al processo agganciato).
     * Il binder si legge dal Parcel della Surface (Surface.writeToParcel: nome, singolo buffer,
     * poi `IGraphicBufferProducer::exportToParcel`: un intero e il binder); si controlla che sia
     * davvero un IGraphicBufferProducer prima di usarlo.
     */
    fun forceDisconnectEgl(surface: Surface): Boolean {
        val producer = producerBinder(surface) ?: return false
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(IGBP_DESCRIPTOR)
            data.writeInt(NATIVE_WINDOW_API_EGL)
            data.writeInt(DISCONNECT_MODE_API)
            producer.transact(TRANSACTION_DISCONNECT, data, reply, 0)
            reply.readInt() == 0
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun producerBinder(surface: Surface): IBinder? {
        val p = Parcel.obtain()
        try {
            surface.writeToParcel(p, 0)
            p.setDataPosition(0)
            // Il binder e' il primo oggetto del Parcel: si scorre a passi di 4 byte cercandolo.
            val size = p.dataSize()
            var pos = 0
            while (pos < size) {
                p.setDataPosition(pos)
                val b = runCatching { p.readStrongBinder() }.getOrNull()
                if (b != null) {
                    val descriptor = runCatching { b.interfaceDescriptor }.getOrNull()
                    if (descriptor == IGBP_DESCRIPTOR) return b
                    Diag.log("Superficie dell'auto: binder inatteso ($descriptor)")
                    return null
                }
                pos += 4
            }
            Diag.log("Superficie dell'auto: binder della coda non trovato")
            return null
        } finally {
            p.recycle()
        }
    }

    private const val IGBP_DESCRIPTOR = "android.gui.IGraphicBufferProducer"
    // IGraphicBufferProducer.cpp: REQUEST_BUFFER = FIRST_CALL_TRANSACTION, poi DEQUEUE_BUFFER,
    // DETACH_BUFFER, DETACH_NEXT_BUFFER, ATTACH_BUFFER, QUEUE_BUFFER, CANCEL_BUFFER, QUERY,
    // CONNECT, DISCONNECT.
    private const val TRANSACTION_DISCONNECT = IBinder.FIRST_CALL_TRANSACTION + 9
    private const val NATIVE_WINDOW_API_EGL = 1
    private const val DISCONNECT_MODE_API = 0
}
