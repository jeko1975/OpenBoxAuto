package dev.openboxauto.crash

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Process
import dev.openboxauto.BuildConfig
import dev.openboxauto.Diag
import dev.openboxauto.IOpenBoxService
import dev.openboxauto.MediaRelay
import dev.openboxauto.MessageAlerts
import dev.openboxauto.ServiceBridge
import dev.openboxauto.TripLog
import dev.openboxauto.WheelKeys
import dev.openboxauto.WidgetPrefs
import dev.openboxauto.cams.SpeedCams
import dev.openboxauto.car.CarPaneState
import dev.openboxauto.car.ClusterNav
import dev.openboxauto.crash.CrashStore.Proc
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdRecorder
import java.io.File
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Registro delle chiusure improvvise dell'app e del suo servizio, da leggere in Diagnosi
 * ([dev.openboxauto.CrashLogActivity]). Resta sul telefono, fuori dal backup (no_backup/); esce solo con «Condividi».
 *
 * Da dove arriva:
 * - errori dell'app: il gestore di [install] scrive e poi lascia lavorare quello di Android;
 * - blocchi, errori nativi, memoria finita: alla riapertura, da ApplicationExitInfo (Android 11+);
 * - servizio: scrive nel suo processo ([dev.openboxauto.service.ShellCrash]) e consegna quando si ricollega.
 *
 * Il contesto (schermate, funzioni accese, ultimi messaggi) sta in memoria e, un secondo dopo ogni
 * cambio, in [RUNNING]: di un blocco o di una chiusura del sistema resta solo quello.
 * Cosa ci puo' entrare lo decide [CrashText].
 */
object CrashLog {

    private const val RUNNING = "running.txt"
    /** Non «openbox*»: quelle preferenze vanno nel backup. */
    internal const val PREFS = "crash_log"
    private const val KEY_EXIT = "exit_seen"
    private const val KEY_NOTICE = "notice_seen"
    private const val MAX_LINES = 60
    private const val NO_CONTEXT = "Contesto: non disponibile"
    /** Android finisce di scrivere il motivo un attimo dopo che l'app e' ripartita. */
    private const val EXIT_DELAY_MS = 3_000L

    private val CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    private val io = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "registro-errori").apply { isDaemon = true } }
    private val started = System.currentTimeMillis()
    private val writing = AtomicBoolean()
    private val saving = AtomicBoolean()

    @Volatile private var dir: File? = null
    @Volatile private var app: Context? = null
    // Letti dal gestore degli errori senza blocchi: si sostituiscono interi, non si modificano.
    @Volatile private var lines: List<String> = emptyList()
    @Volatile private var screens: Map<Int, String> = emptyMap()
    @Volatile private var functions = ""
    /** Memoria da restituire quando e' finita, per riuscire a scrivere. */
    @Volatile private var reserve: ByteArray? = null

    @Volatile var carConnected = false
        set(value) { if (field != value) { field = value; changed() } }
    @Volatile private var serviceDiedAt = 0L

    /** L'ultima chiusura che l'utente non ha ancora visto, per l'avviso sul telefono. */
    @Volatile internal var news: CrashStore.Entry? = null
        private set

    private fun store() = dir?.let { CrashStore(it) }

    // ---- errori dell'app ----

    /** Prima cosa del processo: anche un provider che si rompe all'avvio lascia traccia. */
    fun install(base: Context) {
        try {
            dir = File(base.noBackupFilesDir, "crash_log")
            reserve = ByteArray(128 * 1024)
            CrashText.clean("") // le classi che servono si caricano adesso, non mentre l'app si chiude
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                write(thread, error)
                previous?.uncaughtException(thread, error)
            }
        } catch (t: Throwable) {
            android.util.Log.e("OpenBoxAuto", "registro delle chiusure non attivo", t)
        }
    }

    /** Niente blocchi, preferenze o altri thread: qualunque problema qui si ignora e decide Android. */
    private fun write(thread: Thread, error: Throwable) {
        try {
            if (!writing.compareAndSet(false, true)) return
            reserve = null
            val now = System.currentTimeMillis()
            val context = try { context() } catch (_: Throwable) { NO_CONTEXT }
            val text = report(Proc.APP, CrashKind.JAVA, now, "Thread: ${CrashText.clean(thread.name)}\n\n" + CrashText.error(error), context)
            store()?.write(now, Proc.APP, CrashKind.JAVA, Process.myPid(), CrashText.signature(error), text)
        } catch (_: Throwable) {
        }
    }

    // ---- contesto ----

    /** Da [Diag.log], su qualunque thread. */
    fun onLine(msg: String) {
        val line = CrashText.line(msg) ?: return
        synchronized(this) {
            // Tocchi e tasti ripetuti: una riga basta.
            if (lines.lastOrNull()?.substringAfter("  ") == line) return
            lines = (lines + "${CLOCK.format(LocalTime.now())}  $line").takeLast(MAX_LINES)
        }
        changed()
    }

    private fun changed() {
        if (app == null || !saving.compareAndSet(false, true)) return
        io.schedule({ saving.set(false); save() }, 1, TimeUnit.SECONDS)
    }

    private fun save() {
        val d = dir ?: return
        runCatching {
            functions = app?.let { functions(it) }.orEmpty()
            d.mkdirs()
            val tmp = File(d, "$RUNNING.tmp")
            tmp.writeText(Running(Process.myPid(), carConnected || screens.isNotEmpty(), context()).write())
            tmp.renameTo(File(d, RUNNING))
        }
    }

    private fun context(): String = buildString {
        val rt = Runtime.getRuntime()
        append("App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})${if (BuildConfig.DEBUG) ", debug" else ""}, aperta dalle ${date(started)}\n")
        append("Telefono: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT})\n")
        append("Auto collegata: ${if (carConnected) "si'" else "no"}\n")
        append("Schermate aperte: ${screens.values.joinToString().ifEmpty { "nessuna" }}\n")
        append("Servizio: ${if (ServiceBridge.isRunning()) "collegato" else "fermo"}\n")
        append("OBD: ${Obd.state.status}${if (ObdRecorder.active) ", registrazione in corso" else ""}\n")
        append("Funzioni accese: ${functions.ifEmpty { "non note" }}\n")
        append("Memoria dell'app: ${(rt.totalMemory() - rt.freeMemory()) shr 20} di ${rt.maxMemory() shr 20} MB\n")
        append("\nUltimi messaggi dell'app:\n")
        lines.forEach { append(it).append('\n') }
        if (lines.isEmpty()) append("nessuno\n")
    }

    private fun functions(c: Context): String = listOfNotNull(
        "avvisi autovelox".takeIf { SpeedCams.enabled(c) },
        "avvisi dei messaggi".takeIf { MessageAlerts.enabled(c) },
        "tasti del volante".takeIf { MediaRelay.enabled(c) },
        "volante sui riquadri".takeIf { WheelKeys.enabled(c) },
        "quadro strumenti".takeIf { ClusterNav.enabled(c) },
        "diario dei viaggi".takeIf { TripLog.enabled(c) },
        "registrazione OBD a ogni viaggio".takeIf { ObdRecorder.auto(c) },
        // Solo le schede dell'app: i widget Android hanno id e nomi di altre app.
        "schede " + WidgetPrefs.enabledIds(c).filter { id -> id.all { it in 'a'..'z' } }.joinToString("/"),
    ).joinToString()

    private val lifecycle = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(a: Activity) {
            val where = if (CarPaneState.displayIdOf(a) == 0) "telefono" else "auto"
            screens = screens + (System.identityHashCode(a) to "${a.javaClass.simpleName} ($where)")
            changed()
        }
        override fun onActivityPaused(a: Activity) {
            screens = screens - System.identityHashCode(a)
            changed()
        }
        override fun onActivityCreated(a: Activity, b: Bundle?) {}
        override fun onActivityStarted(a: Activity) {}
        override fun onActivityStopped(a: Activity) {}
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        override fun onActivityDestroyed(a: Activity) {}
    }

    // ---- alla riapertura ----

    /** Dall'Application: segue le schermate e cerca le chiusure della volta prima. */
    fun start(context: Application) {
        app = context
        context.registerActivityLifecycleCallbacks(lifecycle)
        io.execute {
            val before = runCatching { Running.read(File(dir!!, RUNNING).readText()) }.getOrNull()
            save()
            refresh()
            io.schedule({ exits(context, before) }, EXIT_DELAY_MS, TimeUnit.MILLISECONDS)
        }
    }

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun refresh() {
        val c = app ?: return
        runCatching {
            val s = store() ?: return
            s.prune(System.currentTimeMillis())
            val seen = prefs(c).getLong(KEY_NOTICE, 0)
            news = s.list().firstOrNull()?.takeIf { it.at > seen }
        }
    }

    private fun exits(c: Context, before: Running?) {
        if (Build.VERSION.SDK_INT < 30) return
        runCatching {
            val p = prefs(c)
            val seen = p.getLong(KEY_EXIT, 0)
            // Prima volta: le chiusure di prima di questo registro non si raccontano.
            if (seen == 0L) { p.edit().putLong(KEY_EXIT, System.currentTimeMillis()).apply(); return }
            val am = c.getSystemService(ActivityManager::class.java)
            val fresh = am.getHistoricalProcessExitReasons(null, 0, 0)
                .filter { it.timestamp > seen && it.processName == c.packageName }.sortedBy { it.timestamp }
            if (fresh.isEmpty()) return
            val updated = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).lastUpdateTime }.getOrDefault(0)
            fresh.forEach { e -> runCatching { exit(e, before?.takeIf { it.pid == e.pid }, updated) }.onFailure { Diag.error("motivo della chiusura", it) } }
            p.edit().putLong(KEY_EXIT, fresh.last().timestamp).apply()
            refresh()
        }.onFailure { Diag.error("chiusure dell'app", it) }
    }

    @androidx.annotation.RequiresApi(30)
    private fun exit(e: ApplicationExitInfo, before: Running?, updated: Long) {
        val s = store() ?: return
        val inUse = before?.inUse == true || e.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        val kind = CrashKind.ofExit(e.reason, e.status, inUse, CrashKind.duringUpdate(e.timestamp, updated))
        Diag.log("Chiusura precedente: ${kind?.text ?: "normale"} (motivo ${e.reason}, stato ${e.status}, importanza ${e.importance})")
        if (kind == null) return
        // Gia' scritta dal gestore, con l'errore intero.
        if (kind == CrashKind.JAVA && s.list().any { it.proc == Proc.APP && it.kind == kind && it.pid == e.pid && Math.abs(it.at - e.timestamp) < 600_000 }) return
        val trace = if (kind != CrashKind.ANR) "" else runCatching {
            e.traceInputStream?.bufferedReader()?.useLines { CrashText.anrThreads(it) }
        }.getOrNull().orEmpty()
        val detail = buildString {
            append("Motivo di Android: ${e.reason}, stato ${e.status}, importanza ${e.importance}")
            e.description?.let { append("; ").append(CrashText.cleanMessage(it)) }
            append('\n')
            if (e.rss > 0) append("Memoria del processo: ${e.rss / 1024} MB\n") // 0 = Android non l'aveva misurata
            if (kind == CrashKind.SYSTEM && !ActivityManager.isLowMemoryKillReportSupported())
                append("Questo telefono non dice se la causa e' la memoria finita.\n")
            if (trace.isNotEmpty()) append('\n').append(trace)
        }
        s.write(e.timestamp, Proc.APP, kind, e.pid, CrashText.signature(trace.lineSequence().take(4).joinToString("")),
            report(Proc.APP, kind, e.timestamp, detail, before?.context ?: NO_CONTEXT))
    }

    // ---- servizio ----

    fun serviceDied() { serviceDiedAt = System.currentTimeMillis() }

    /** Servizio ricollegato: ha qualcosa da dire sulla volta prima? */
    fun serviceConnected(service: IOpenBoxService) {
        if (app == null) return
        io.execute {
            runCatching {
                val r = ServiceReport.read(service.takeCrash() ?: return@execute) ?: return@execute
                val at = r.at.takeIf { it > 0 } ?: serviceDiedAt.takeIf { it > 0 }
                val note = if (at == null) "Ora esatta non nota: l'app non era collegata al servizio.\n" else ""
                val t = at ?: System.currentTimeMillis()
                store()?.write(t, Proc.SERVICE, r.kind, r.pid, r.signature,
                    report(Proc.SERVICE, r.kind, t, note + r.body, "Al ricollegamento del servizio:\n" + context()))
                refresh()
            }.onFailure { Diag.error("chiusura del servizio", it) }
        }
    }

    // ---- per le schermate ----

    internal fun load(done: (List<CrashStore.Entry>) -> Unit) = io.execute { done(runCatching { store()?.list() }.getOrNull().orEmpty()) }

    internal fun read(name: String, done: (CrashStore.Entry?, String) -> Unit) = io.execute {
        val e = runCatching { store()?.find(name) }.getOrNull()
        done(e, e?.let { runCatching { it.file.readText() }.getOrNull() }.orEmpty())
    }

    /** L'utente le ha viste (o ha nascosto l'avviso). */
    fun markSeen() {
        news = null
        val c = app ?: return
        io.execute { runCatching { prefs(c).edit().putLong(KEY_NOTICE, maxOf(System.currentTimeMillis(), store()?.list()?.firstOrNull()?.at ?: 0)).apply() } }
    }

    /** Cancella una chiusura, o tutte con [name] null, e la copia preparata per la condivisione. */
    fun delete(name: String?, done: () -> Unit) = io.execute {
        runCatching { if (name == null) store()?.deleteAll() else store()?.delete(name) }
        app?.let { shareFile(it).delete() }
        refresh()
        done()
    }

    fun shareFile(c: Context) = File(File(c.cacheDir, "share").apply { mkdirs() }, "openboxauto-chiusura.txt")

    // ---- testo ----

    private fun date(ms: Long): String = DATE.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    private fun report(proc: Proc, kind: CrashKind, at: Long, detail: String, context: String): String =
        "Chiusura improvvisa ${if (proc == Proc.APP) "dell'app OpenBoxAuto" else "del servizio di OpenBoxAuto"}\n" +
            "Tipo: ${kind.text}\nOra: ${date(at)}\n${detail.trimEnd()}\n\n${context.trimEnd()}\n"
}

/** L'ultimo stato dell'app, da rileggere dopo una chiusura: pid, se era in uso, contesto. */
internal class Running(val pid: Int, val inUse: Boolean, val context: String) {
    fun write() = "$pid ${if (inUse) 1 else 0}\n$context"

    companion object {
        fun read(text: String): Running? {
            val (pid, use) = text.lineSequence().first().split(' ').takeIf { it.size == 2 } ?: return null
            return Running(pid.toIntOrNull() ?: return null, use == "1", text.substringAfter('\n'))
        }
    }
}

/** Quello che il servizio consegna di una sua chiusura; [at] 0 = ora non nota. */
internal class ServiceReport(val at: Long, val kind: CrashKind, val pid: Int, val signature: String, val body: String) {
    fun write() = "$at ${kind.key} $pid $signature\n$body"

    companion object {
        fun read(text: String): ServiceReport? {
            val h = text.substringBefore('\n').split(' ')
            if (h.size != 4) return null
            return ServiceReport(h[0].toLongOrNull() ?: return null, CrashKind.of(h[1]) ?: return null, h[2].toIntOrNull() ?: return null,
                h[3].takeIf { s -> s.matches(Regex("[0-9a-f]{1,8}")) } ?: return null, text.substringAfter('\n', ""))
        }
    }
}
