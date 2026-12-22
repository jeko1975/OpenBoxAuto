package dev.openboxauto.car

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import dev.openboxauto.Diag
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.ServiceBridge
import java.util.concurrent.Executors

/**
 * Riavvio delle app che tornano dall'auto al telefono.
 *
 * Alcune app (eWeLink, provato sul Pixel 7 il 22/12/2026) misurano lo schermo una volta sola,
 * quando parte il processo. Aperte in un riquadro dell'auto (fino a 1200x600 dp con i riquadri
 * grandi) e poi sul telefono, restano impaginate come su un monitor: elementi enormi e tagliati,
 * anche se Android passa loro le misure giuste. Si sistemano solo chiudendole e riaprendole.
 *
 * Per le app scelte sul telefono («Riavvia al ritorno sul telefono»):
 * - mentre l'auto e' collegata, ogni [PERIOD_MS] si guarda quali app sono nei riquadri; se una
 *   di quelle passate dall'auto compare sullo schermo del telefono (display 0) e non e' piu' in
 *   un riquadro, si chiude (`am force-stop`) e si riapre sul telefono;
 * - a fine sessione quelle passate dall'auto si chiudono, se non sono sul telefono in quel
 *   momento: alla prossima apertura ripartono con le misure del telefono.
 * Le altre app non si toccano: chi si adatta da solo perderebbe lo stato per niente.
 */
class PhoneReturn(private val context: Context, private val panes: () -> List<Int>) {

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    /** App viste in un riquadro dell'auto in questa sessione. */
    private val fromCar = mutableSetOf<String>()
    @Volatile private var running = false

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            worker.execute { check() }
            main.postDelayed(this, PERIOD_MS)
        }
    }

    fun start() {
        if (running) return
        running = true
        main.post(tick)
    }

    /** Fine sessione: chiude le app scelte passate dall'auto che non sono sul telefono. */
    fun stop() {
        if (!running) return
        running = false
        main.removeCallbacks(tick)
        worker.execute {
            runCatching {
                val chosen = chosen(context)
                val pending = synchronized(fromCar) { fromCar.filter { it in chosen }.also { fromCar.clear() } }
                if (pending.isEmpty()) return@runCatching
                val service = ServiceBridge.service ?: return@runCatching
                val onPhone = top(service)[PHONE_DISPLAY]
                for (pkg in pending) {
                    if (pkg == onPhone) continue // la sta usando sul telefono: la si lascia
                    if (service.forceStop(pkg)) Diag.log("Auto scollegata: $pkg chiusa, si riaprira' con le misure del telefono")
                }
            }.onFailure { Diag.error("riavvio delle app tornate sul telefono", it) }
        }
        worker.shutdown()
    }

    private fun check() {
        val chosen = chosen(context)
        if (chosen.isEmpty()) return
        val service = ServiceBridge.service ?: return
        val top = runCatching { top(service) }.getOrNull() ?: return
        val paneIds = panes().filter { it >= 0 }.toSet()
        val inPanes = top.filterKeys { it in paneIds }.values.toSet()
        synchronized(fromCar) { fromCar += inPanes.filter { it != context.packageName } }
        val onPhone = top[PHONE_DISPLAY] ?: return
        val back = synchronized(fromCar) { onPhone in fromCar } && onPhone in chosen && onPhone !in inPanes
        if (!back) return
        synchronized(fromCar) { fromCar -= onPhone }
        val launch = context.packageManager.getLaunchIntentForPackage(onPhone)?.component
        runCatching {
            if (!service.forceStop(onPhone)) return
            if (launch != null) service.launch(PHONE_DISPLAY, launch.flattenToString())
            Diag.log("$onPhone tornata dall'auto al telefono: riavviata con le misure del telefono")
        }.onFailure { Diag.error("riavvio di $onPhone", it) }
    }

    /** Righe "displayId pacchetto" di [dev.openboxauto.IOpenBoxService.topPackages]. */
    private fun top(service: dev.openboxauto.IOpenBoxService): Map<Int, String> =
        service.topPackages().lines().mapNotNull { line ->
            val parts = line.trim().split(' ')
            val id = parts.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
            parts.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let { id to it }
        }.toMap()

    companion object {
        const val KEY = "restart_on_phone"
        private const val PHONE_DISPLAY = 0
        private const val PERIOD_MS = 2_000L

        /** Pacchetti scelti per il riavvio (vuoto di base). */
        fun chosen(context: Context): Set<String> =
            LauncherPrefs.prefs(context).getString(KEY, null).orEmpty()
                .split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()

        fun setChosen(context: Context, packages: Collection<String>) {
            LauncherPrefs.prefs(context).edit().putString(KEY, packages.sorted().joinToString(",")).apply()
        }

        /** App con un'icona nel launcher, escluso OpenBoxAuto: pacchetto e nome, per nome. */
        fun launcherApps(context: Context): List<Pair<String, String>> {
            val pm = context.packageManager
            return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .filter { it.activityInfo.packageName != context.packageName }
                .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
                .distinctBy { it.first }
                .sortedBy { it.second.lowercase() }
        }
    }
}
