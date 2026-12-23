package dev.openboxauto

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Registro diagnostico in memoria: lo mostra la schermata del telefono e finisce anche in logcat. */
object Diag {
    private const val TAG = "OpenBoxAuto"
    private const val MAX_LINES = 300
    private val lines = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.ITALY)

    fun log(msg: String) {
        Log.i(TAG, msg)
        synchronized(lines) {
            lines.addLast("${fmt.format(Date())}  $msg")
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
        dev.openboxauto.obd.ObdLog.onLine(msg)
        dev.openboxauto.crash.CrashLog.onLine(msg)
    }

    fun error(what: String, t: Throwable) {
        Log.e(TAG, what, t)
        log("ERRORE $what: ${t.javaClass.simpleName}: ${t.message}")
    }

    fun text(): String = synchronized(lines) { lines.reversed().joinToString("\n") }
}
