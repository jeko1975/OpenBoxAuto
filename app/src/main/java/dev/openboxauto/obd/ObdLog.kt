package dev.openboxauto.obd

import android.content.Context
import android.os.Build
import android.os.SystemClock
import dev.openboxauto.BuildConfig
import dev.openboxauto.Diag
import dev.openboxauto.Garage
import dev.openboxauto.OpenBoxApp
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Registro OBD su file: le righe «OBD: ...» di [Diag], che in memoria si perdono quando l'app si chiude.
 * Serve a capire dopo un viaggio cosa ha risposto l'auto (dati PSA, codici, adattatore). Resta sul
 * telefono; esce solo col pulsante «Condividi registro OBD».
 *
 * Le righe si puliscono prima di scriverle ([clean]): niente telaio, indirizzi Bluetooth e di rete, nome
 * dell'adattatore. Due file da [MAX_BYTES]: pieno il primo, prende il posto del vecchio.
 */
object ObdLog {
    private const val MAX_BYTES = 256 * 1024L
    /** Con l'adattatore spento gli stessi messaggi tornano ogni 30 s: si scrivono una volta ogni tanto. */
    private const val REPEAT_MS = 10 * 60_000L

    private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    internal val MAC = Regex("(?i)\\b[0-9a-f]{2}(?:[:-][0-9a-f]{2}){5}\\b")
    internal val IP = Regex("\\b\\d{1,3}(?:\\.\\d{1,3}){3}\\b")
    /** 17 caratteri esatti: i byte grezzi delle risposte sono sempre in numero pari e non ci cascano. */
    internal val VIN = Regex("\\b(?=[A-Z0-9]*\\d)[A-HJ-NPR-Z0-9]{17}\\b")

    private val seen = HashMap<String, Long>()

    /** Da [Diag.log], su qualunque thread. */
    fun onLine(msg: String) {
        if (!wanted(msg)) return
        val context = runCatching { OpenBoxApp.instance }.getOrNull() ?: return // prove, o app non ancora partita
        val at = LocalDateTime.now()
        val now = SystemClock.elapsedRealtime()
        val adapter = ObdPrefs.sourceName(context)
        ObdHistory.run("registro OBD") {
            if (!fresh(msg, now)) return@run
            append(dir(context), "${TIME.format(at)}  ${clean(msg, adapter)}\n", MAX_BYTES)
        }
    }

    internal fun wanted(msg: String) = msg.startsWith("OBD: ") || msg.startsWith("Avviso OBD: ")

    /** False per un messaggio di collegamento gia' scritto da poco. Un collegamento riuscito azzera il conto. */
    internal fun fresh(msg: String, now: Long): Boolean {
        if (msg.startsWith("OBD: collegato a ")) seen.clear()
        if (!msg.startsWith("OBD: stato ") && "; riprovo fra " !in msg) return true
        val key = msg.substringBefore("; riprovo fra ")
        val last = seen[key]
        if (last != null && now - last < REPEAT_MS) return false
        seen[key] = now
        return true
    }

    /** Toglie quello che identifica auto, telefono e adattatore. */
    internal fun clean(msg: String, adapter: String): String {
        val head = msg.substringBefore(": ") + ": "
        var s = msg.removePrefix(head)
        if (adapter.isNotBlank()) s = s.replace(adapter.trim(), "adattatore")
        s = s.replace(MAC, "<indirizzo>").replace(IP, "<rete>").replace(VIN, "<telaio>")
        return head + s
    }

    internal fun append(dir: File, line: String, max: Long) {
        dir.mkdirs()
        val f = File(dir, "log.txt")
        if (f.length() >= max) File(dir, "old.txt").let { it.delete(); f.renameTo(it) }
        f.appendText(line)
    }

    private fun dir(context: Context) = File(context.filesDir, "obd_log")

    /** Registro da mostrare o condividere, con in testa app, telefono e auto; "" se non c'e' ancora niente. Su [done] un altro thread. */
    fun report(context: Context, done: (String) -> Unit) {
        val app = context.applicationContext
        val s = Obd.state
        ObdHistory.run("registro OBD") {
            val lines = listOf("old.txt", "log.txt").map { File(dir(app), it) }.filter { it.exists() }.joinToString("") { it.readText() }
            done(if (lines.isEmpty()) "" else header(app, s) + "\n" + lines)
        }
    }

    private fun header(context: Context, s: Obd.State): String {
        val car = Garage.current(context)
        val source = ObdPrefs.source(context).kind
        return buildString {
            appendLine("Registro OBD di OpenBoxAuto ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Telefono: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
            // Marca, modello e anno: non il nome dato all'auto, la targa o il telaio.
            appendLine("Auto: " + ObdVehicle.describe(context).ifEmpty { "?" } + (car?.fuel?.takeIf { it.isNotEmpty() }?.let { ", $it" } ?: "") +
                (car?.engineCc?.takeIf { it > 0 }?.let { ", $it cm3" } ?: ""))
            appendLine("Adattatore: $source")
            if (s.status == Obd.Status.CONNECTED) appendLine("Adesso: ${s.adapter}, protocollo ${s.protocol}, PID " +
                s.supported.orEmpty().sorted().joinToString(" ") { "%02X".format(it) })
        }
    }

    /** File da dare a un'altra app: nella cache, uno solo, riscritto ogni volta. */
    fun shareFile(context: Context, text: String): File =
        File(File(context.cacheDir, "share").apply { mkdirs() }, "openboxauto-obd.txt").apply { writeText(text) }
}
