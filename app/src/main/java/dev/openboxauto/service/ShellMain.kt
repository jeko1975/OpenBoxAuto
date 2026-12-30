package dev.openboxauto.service

import android.content.AttributionSource
import android.content.Context
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log
import dev.openboxauto.BuildConfig
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlin.system.exitProcess

/**
 * Processo privilegiato di OpenBoxAuto senza Shizuku. Lo lancia l'app stessa dalla shell di adb
 * (vedi [dev.openboxauto.adb.InternalStarter]):
 *
 *     CLASSPATH=<apk> setsid app_process /system/bin --nice-name=openboxauto_shell \
 *         dev.openboxauto.service.ShellMain
 *
 * Gira quindi come utente shell (uid 2000), lo stesso del servizio avviato da Shizuku, e ospita
 * lo stesso [OpenBoxService]. Il binder lo consegna all'app chiamando il suo ContentProvider
 * ([dev.openboxauto.ShellBinderProvider], che accetta solo uid 0 e 2000) con
 * getContentProviderExternal, come fa Shizuku.
 *
 * Sopravvive all'app: se il processo dell'app muore aspetta che rinasca (lo cerca in /proc ogni
 * 2 s, senza avviarlo) e le riconsegna il binder. Cosi' in auto, dove spesso non c'e' Wi-Fi e
 * quindi niente Debug wireless, l'app ritrova il servizio senza doverlo rilanciare. Si chiude da
 * solo quando l'APK da cui e' partito non esiste piu' (app aggiornata o disinstallata).
 */
object ShellMain {

    private const val TAG = "OpenBoxShell"
    const val PROCESS_NAME = "openboxauto_shell"
    const val AUTHORITY = "${BuildConfig.APPLICATION_ID}.shell"
    const val METHOD_SEND_BINDER = "sendBinder"
    const val EXTRA_BINDER = "binder"
    const val EXTRA_VERSION = "version"
    const val EXTRA_TOKEN = "token"

    /**
     * Comando che avvia il processo del servizio dalla shell (anche quella di `adb shell` dal
     * PC, per Android 10 o senza Wi-Fi). setsid lo stacca dalla sessione di adb, cosi'
     * sopravvive alla chiusura della connessione. Il comando pero' aspetta (fino a 5 s) che il
     * processo abbia preso il suo nome: se sh finisce subito, adbd chiude la sessione e puo'
     * uccidere il figlio prima che setsid lo abbia staccato (succedeva con la connessione
     * interna, piu' veloce di quella dal PC). Il nome va cercato solo all'inizio (`^`): finche' non
     * si e' staccato, sh e setsid lo hanno gia' fra gli argomenti e l'attesa finiva subito (Pixel 7,
     * 30/12/2026: due avvii su tre uccisi). Se setsid si sdoppia, il processo sorvegliato sparisce appena
     * l'altro si e' staccato: basta anche quello, se no si aspettano 8 s per niente (Realme). Niente virgolette: passa anche da [dev.openboxauto.adb.ServiceStarter.pcCommand].
     */
    fun command(apk: String): String =
        "CLASSPATH=$apk setsid /system/bin/app_process /system/bin " +
            "--nice-name=$PROCESS_NAME ${ShellMain::class.java.name} </dev/null >/dev/null 2>&1 & " +
            "p=\$!; i=0; while [ \$i -lt 50 ] && [ -e /proc/\$p ] && ! grep -q ^$PROCESS_NAME /proc/\$p/cmdline 2>/dev/null; " +
            "do sleep 0.1; i=\$((i+1)); done"

    @JvmStatic
    fun main(args: Array<String>) {
        ShellCrash.install()
        Log.i(TAG, "avvio: uid=${Process.myUid()} pid=${Process.myPid()} sdk=${Build.VERSION.SDK_INT}")
        val replaced = killOtherInstances()
        Looper.prepareMainLooper()
        val context = runCatching { systemContext() }
            .onFailure { Log.w(TAG, "contesto di sistema non disponibile: ${it.message}", it) }
            .getOrNull()
        val service = if (context != null) OpenBoxService(context) else OpenBoxService()
        val apk = System.getenv("CLASSPATH")?.split(':')?.firstOrNull()
        ShellCrash.begin(apk, replaced)
        Thread({ deliverLoop(service, apk) }, "consegna").apply { isDaemon = true }.start()
        Looper.loop()
    }

    /** Uno solo alla volta: un nuovo avvio sostituisce il precedente (e i suoi display). */
    private fun killOtherInstances(): Set<Int> {
        val me = Process.myPid()
        val killed = mutableSetOf<Int>()
        File("/proc").listFiles()?.forEach { dir ->
            val pid = dir.name.toIntOrNull() ?: return@forEach
            if (pid == me) return@forEach
            if (cmdline(pid) == PROCESS_NAME) {
                Log.i(TAG, "chiudo l'istanza precedente $pid")
                Process.killProcess(pid)
                killed += pid
            }
        }
        return killed
    }

    private fun cmdline(pid: Int): String? = runCatching {
        File("/proc/$pid/cmdline").readBytes().takeWhile { it != 0.toByte() }.toByteArray().toString(Charsets.UTF_8)
    }.getOrNull()

    private fun appRunning(): Boolean =
        File("/proc").listFiles()?.any { d ->
            d.name.toIntOrNull()?.let { cmdline(it) == BuildConfig.APPLICATION_ID } == true
        } == true

    private fun deliverLoop(service: OpenBoxService, apk: String?) {
        var lastError = ""
        while (true) {
            if (apk != null && !File(apk).exists()) {
                Log.i(TAG, "l'APK $apk non c'e' piu' (app aggiornata o disinstallata): esco")
                service.destroy()
            }
            if (appRunning()) {
                try {
                    val token = deliver(service)
                    if (token != null) {
                        lastError = ""
                        Log.i(TAG, "binder consegnato all'app")
                        val dead = CountDownLatch(1)
                        token.linkToDeath({ dead.countDown() }, 0)
                        dead.await()
                        Log.i(TAG, "l'app si e' chiusa: aspetto che si riapra")
                        service.releaseAll("app chiusa")
                    }
                } catch (t: Throwable) {
                    // Il sistema si e' riavviato senza spegnere il telefono (system_server
                    // nuovo): l'ActivityManager che conosciamo e' morto e i nostri display con
                    // lui. Restare vivi non serve a nulla: l'app ci rilancia.
                    if (t is DeadObjectException || t.cause is DeadObjectException) {
                        Log.i(TAG, "il sistema si e' riavviato: esco")
                        ShellCrash.end()
                        exitProcess(0)
                    }
                    val msg = "${t.javaClass.simpleName}: ${t.message ?: t.cause?.message}"
                    if (msg != lastError) Log.w(TAG, "consegna del binder non riuscita: $msg", t)
                    lastError = msg
                }
            }
            Thread.sleep(2_000)
        }
    }

    /** Consegna il binder al ContentProvider dell'app; restituisce il gettone dell'app o null. */
    private fun deliver(service: OpenBoxService): IBinder? {
        val am = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null)!!
        val token = Binder()
        val amClass = Class.forName("android.app.IActivityManager")
        val holder = amClass.getMethod("getContentProviderExternal", String::class.java,
            Int::class.javaPrimitiveType, IBinder::class.java, String::class.java)
            .invoke(am, AUTHORITY, 0, token, PROCESS_NAME)
            ?: throw IllegalStateException("provider $AUTHORITY non trovato")
        try {
            val provider = holder.javaClass.getField("provider").get(holder)!!
            val extras = Bundle().apply {
                putBinder(EXTRA_BINDER, service)
                putInt(EXTRA_VERSION, BuildConfig.VERSION_CODE)
            }
            val result = callProvider(provider, extras)
            return result?.getBinder(EXTRA_TOKEN)
        } finally {
            runCatching {
                amClass.getMethod("removeContentProviderExternalAsUser", String::class.java,
                    IBinder::class.java, Int::class.javaPrimitiveType).invoke(am, AUTHORITY, token, 0)
            }.recoverCatching {
                amClass.getMethod("removeContentProviderExternal", String::class.java, IBinder::class.java)
                    .invoke(am, AUTHORITY, token)
            }
        }
    }

    /** IContentProvider.call cambia firma fra le versioni di Android: la scegliamo per tipi. */
    private fun callProvider(provider: Any, extras: Bundle): Bundle? {
        val iface = Class.forName("android.content.IContentProvider")
        val call = iface.methods.filter { it.name == "call" && it.parameterTypes.lastOrNull() == Bundle::class.java }
        val pkg = "com.android.shell"
        for (m in call) {
            val p = m.parameterTypes
            val args: Array<Any?> = when {
                Build.VERSION.SDK_INT >= 31 && p.size == 5 && p[0] == AttributionSource::class.java ->
                    arrayOf(AttributionSource.Builder(Process.myUid()).setPackageName(pkg).build(),
                        AUTHORITY, METHOD_SEND_BINDER, null, extras)
                p.size == 6 && p.all { it == String::class.java || it == Bundle::class.java } ->
                    arrayOf(pkg, null, AUTHORITY, METHOD_SEND_BINDER, null, extras)
                p.size == 5 && p.all { it == String::class.java || it == Bundle::class.java } ->
                    arrayOf(pkg, AUTHORITY, METHOD_SEND_BINDER, null, extras)
                else -> continue
            }
            return m.invoke(provider, *args) as Bundle?
        }
        throw NoSuchMethodException("IContentProvider.call: ${call.map { it.parameterTypes.toList() }}")
    }

    /**
     * Contesto di sistema senza ActivityThread.systemMain() (troppo pesante fuori da
     * system_server): come scrcpy, un ActivityThread vuoto marcato come di sistema.
     */
    private fun systemContext(): Context {
        val at = Class.forName("android.app.ActivityThread")
        val ctor = at.getDeclaredConstructor().apply { isAccessible = true }
        val thread = ctor.newInstance()
        at.getDeclaredField("sCurrentActivityThread").apply { isAccessible = true }.set(null, thread)
        at.getDeclaredField("mSystemThread").apply { isAccessible = true }.setBoolean(thread, true)
        return at.getDeclaredMethod("getSystemContext").apply { isAccessible = true }.invoke(thread) as Context
    }
}
