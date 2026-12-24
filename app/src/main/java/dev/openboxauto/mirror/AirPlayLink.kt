package dev.openboxauto.mirror

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Surface
import dev.openboxauto.Diag

/** La schermata verso [AirPlayService]. Le chiamate di [ui] arrivano sul thread principale, su cui si usa anche questa classe. */
class AirPlayLink(private val context: Context, private val name: String, private val ui: Ui) {

    interface Ui {
        fun airReady()
        /** Vuoto: troppi codici sbagliati. */
        fun airCode(code: String)
        fun airShowing(name: String)
        fun airSize(width: Int, height: Int)
        fun airFinished()
    }

    private val main = Handler(Looper.getMainLooper())
    private var remote: IAirPlay? = null
    private var surface: Surface? = null
    private var closed = false
    private var falls = 0

    private fun post(what: () -> Unit) { main.post { if (!closed) what() } }

    private val events = object : IAirPlayEvents.Stub() {
        override fun ready() = post { ui.airReady() }
        override fun code(code: String) = post { ui.airCode(code) }
        override fun showing(name: String) = post { ui.airShowing(name) }
        override fun size(width: Int, height: Int) = post { ui.airSize(width, height) }
        override fun finished() = post { ui.airFinished() }
        override fun log(line: String) = Diag.log("AirPlay: $line")
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName, binder: IBinder) {
            if (closed) return
            remote = IAirPlay.Stub.asInterface(binder)
            runCatching {
                remote?.setSurface(surface)
                remote?.start(events, name)
            }.onFailure { Diag.error("AirPlay", it) }
        }

        /** Il processo e' caduto: Android lo riavvia e si torna in [onServiceConnected]. */
        override fun onServiceDisconnected(n: ComponentName) {
            remote = null
            if (closed) return
            falls++
            Diag.log("AirPlay: ricevitore caduto ($falls), riparte")
            ui.airFinished()
        }
    }

    fun start() {
        val ok = runCatching {
            context.bindService(Intent(context, AirPlayService::class.java), connection, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
        }.getOrDefault(false)
        if (!ok) Diag.log("AirPlay: servizio non partito")
    }

    /** Al ritorno la superficie di prima e' libera. */
    fun setSurface(s: Surface?) {
        if (surface === s) return
        surface = s
        runCatching { remote?.setSurface(s) }
    }

    fun close() {
        if (closed) return
        setSurface(null)
        closed = true
        runCatching { remote?.stop(events) }
        runCatching { context.unbindService(connection) }
        remote = null
    }
}
