package dev.openboxauto.service

import android.os.Process
import dev.openboxauto.BuildConfig
import dev.openboxauto.crash.CrashKind
import dev.openboxauto.crash.CrashText
import dev.openboxauto.crash.ServiceReport
import java.io.File

/**
 * Chiusure improvvise del processo del servizio. L'utente shell non puo' scrivere nella cartella dell'app, e
 * l'app non puo' leggere la sua: l'errore resta in [CRASH] finche' il servizio riparte, e l'app lo ritira con
 * IOpenBoxService.takeCrash ([dev.openboxauto.crash.CrashLog.serviceConnected]).
 *
 * [RUN] dice che il processo e' vivo e si toglie nelle uscite volute: trovarlo alla partenza vuol dire che il
 * precedente e' stato chiuso senza un errore da scrivere (errore nativo, sistema).
 */
internal object ShellCrash {

    private val CRASH = File("/data/local/tmp/openboxauto_shell.crash")
    private val RUN = File("/data/local/tmp/openboxauto_shell.run")
    private const val MAX = 32_000

    /** Prima cosa del processo; poi decide il gestore di Android, come prima. */
    fun install() {
        runCatching { CrashText.clean("") } // le classi si caricano adesso, non durante l'errore
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val body = "Servizio: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\nThread: ${CrashText.clean(thread.name)}\n\n" + CrashText.error(error)
                CRASH.writeText(ServiceReport(System.currentTimeMillis(), CrashKind.JAVA, Process.myPid(), CrashText.signature(error), body).write().take(MAX))
                RUN.delete()
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Alla partenza: [replaced] sono le istanze appena chiuse da questa. */
    fun begin(apk: String?, replaced: Set<Int>) {
        runCatching {
            val boot = File("/proc/sys/kernel/random/boot_id").readText().trim()
            val old = runCatching { Mark.read(RUN.readText()) }.getOrNull()
            if (old != null && !CRASH.exists() && abrupt(old, boot, replaced, File(old.apk).exists()))
                CRASH.writeText(ServiceReport(0, CrashKind.SYSTEM, old.pid, CrashText.signature("shell"),
                    "Nessun errore scritto: chiuso dal sistema, o errore nativo.\n").write())
            RUN.writeText(Mark(Process.myPid(), boot, apk.orEmpty()).write())
        }
    }

    /** Uscita voluta (app aggiornata, sistema riavviato, arresto dall'app). */
    fun end() { runCatching { RUN.delete() } }

    /** Consegna una volta sola. */
    fun take(): String? = runCatching {
        if (CRASH.exists()) CRASH.readText().also { CRASH.delete() } else null
    }.getOrNull()

    class Mark(val pid: Int, val boot: String, val apk: String) {
        fun write() = "$pid\n$boot\n$apk"

        companion object {
            fun read(text: String): Mark? = text.split('\n').takeIf { it.size == 3 }?.let { (p, b, a) -> p.toIntOrNull()?.let { Mark(it, b, a) } }
        }
    }

    /** Non contano: telefono riavviato, istanza sostituita da una nuova, app aggiornata (il suo APK non c'e' piu'). */
    fun abrupt(old: Mark, boot: String, replaced: Set<Int>, apkExists: Boolean): Boolean =
        old.boot == boot && old.pid !in replaced && apkExists
}
