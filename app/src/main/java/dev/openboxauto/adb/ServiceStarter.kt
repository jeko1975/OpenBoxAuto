package dev.openboxauto.adb

import android.Manifest
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import dev.openboxauto.BuildConfig
import dev.openboxauto.Diag
import dev.openboxauto.OpenBoxApp
import dev.openboxauto.R
import dev.openboxauto.ServiceBridge
import dev.openboxauto.ServiceWatch
import dev.openboxauto.service.ShellMain
import dev.openboxauto.tr
import java.util.concurrent.Executors

/**
 * Avvio del servizio privilegiato senza app esterne. OpenBoxAuto si accoppia una volta con il
 * Debug wireless del telefono stesso ([AdbPairing]); da li' in poi, finche' il Debug wireless e'
 * acceso, si collega all'adbd locale ([AdbClient]) e dalla shell lancia il proprio processo
 * ([ShellMain]) con app_process, che le consegna il binder.
 *
 * Il Debug wireless funziona solo con il telefono su una rete Wi-Fi (va bene anche un hotspot) e
 * Android lo spegne a ogni riavvio e quando il telefono lascia il Wi-Fi. Il processo shell invece
 * resta vivo finche' il telefono non si riavvia: una volta partito non serve piu' il Wi-Fi.
 *
 * Dopo un riavvio ([BootReceiver] → [ServiceStartJob], appena c'e' un Wi-Fi) l'app riaccende da
 * sola il Debug wireless se ha WRITE_SECURE_SETTINGS. Quel permesso se lo concede il processo
 * shell stesso (`pm grant`) al primo avvio.
 */
object ServiceStarter {

    private const val PREFS = "service_starter"
    private const val KEY_PAIRED = "paired"
    /** Ultima porta del Debug wireless da cui il servizio e' partito. */
    private const val KEY_PORT = "port"
    private const val JOB_ID = 7303
    private const val ADB_WIFI_ENABLED = "adb_wifi_enabled"

    enum class State { IDLE, PAIRING, STARTING, CONFIRM, NO_WIFI, NO_DEBUG, NOT_PAIRED, FAILED }

    @Volatile var state = State.IDLE
        private set
    @Volatile var lastError: String? = null
        private set

    private val executor = Executors.newSingleThreadExecutor { Thread(it, "avvio-servizio") }
    private val main = Handler(Looper.getMainLooper())

    val supported: Boolean get() = Build.VERSION.SDK_INT >= 30

    fun paired(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_PAIRED, false)

    private fun setPaired(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_PAIRED, value).apply()
    }

    private fun setState(s: State, error: String? = null) {
        state = s
        lastError = error
        ServiceBridge.notifyListeners()
    }

    fun statusText(): String {
        val ctx = OpenBoxApp.instance
        return when {
            state == State.PAIRING -> tr(R.string.adb_status_pairing)
            state == State.STARTING -> tr(R.string.adb_status_starting)
            state == State.CONFIRM -> tr(R.string.adb_status_confirm)
            !supported -> tr(R.string.adb_status_pc_only)
            !paired(ctx) || state == State.NOT_PAIRED -> tr(R.string.adb_status_not_paired)
            state == State.NO_WIFI -> tr(R.string.adb_status_no_wifi)
            state == State.NO_DEBUG -> tr(R.string.adb_status_no_debug)
            state == State.FAILED -> tr(R.string.adb_status_failed, lastError ?: "?")
            else -> tr(R.string.adb_status_stopped)
        }
    }

    // ---- condizioni ----

    fun wifiConnected(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.allNetworks.any {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    /**
     * Da Android 17 le app leggono sempre 0 per opzioni sviluppatore, debug USB e Debug wireless,
     * anche quando sono accesi (provato sul Pixel 7 il 22/12/2026: `settings get` dalla shell da'
     * 1, l'app 0). Li' l'interruttore non dice nulla.
     */
    val debugSettingsHidden: Boolean get() = Build.VERSION.SDK_INT >= 37

    /**
     * Debug wireless acceso. Con i valori nascosti ([debugSettingsHidden]) lo si riconosce dalla
     * porta che annuncia con mDNS: bloccante fino a 3 s, solo fuori dal thread principale.
     */
    fun wirelessDebuggingOn(context: Context): Boolean =
        if (debugSettingsHidden) AdbMdns.findPort(context, AdbMdns.CONNECT, 3_000) != null
        else Settings.Global.getInt(context.contentResolver, ADB_WIFI_ENABLED, 0) == 1

    fun canWriteSecureSettings(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Comando che avvia il processo del servizio dalla shell, da questo APK ([ShellMain.command]). */
    fun launchCommand(context: Context): String = ShellMain.command(context.applicationInfo.sourceDir)

    /** Lo stesso, da incollare nel terminale del PC (apici singoli: PowerShell non tocca i $). */
    fun pcCommand(context: Context): String = "adb shell '${launchCommand(context)}'"

    // ---- accoppiamento ----

    class PairingPortNotFound : Exception("finestra di accoppiamento non trovata")

    /**
     * Accoppia con il codice della finestra «Associa dispositivo con codice di accoppiamento».
     * La porta la cerchiamo in mDNS se non e' data. Bloccante.
     */
    fun pair(context: Context, code: String, port: Int?) {
        setState(State.PAIRING)
        try {
            val p = port ?: AdbMdns.findPort(context, AdbMdns.PAIRING, 12_000) ?: throw PairingPortNotFound()
            AdbPairing("127.0.0.1", p, AdbKey.get(context)).pair(code, "OpenBoxAuto")
            setPaired(context, true)
            Diag.log("Debug wireless: accoppiamento riuscito")
            setState(State.IDLE)
        } catch (t: Throwable) {
            Diag.error("accoppiamento con il Debug wireless", t)
            setState(State.FAILED, t.message ?: t.javaClass.simpleName)
            throw t
        }
    }

    // ---- avvio ----

    /** In sottofondo; [done] riceve true se alla fine il servizio e' collegato (thread principale). */
    fun startAsync(context: Context, reason: String, done: ((Boolean) -> Unit)? = null) {
        val app = context.applicationContext
        executor.execute {
            val ok = runCatching { start(app, reason) }.getOrDefault(false)
            done?.let { main.post { it(ok) } }
        }
    }

    /**
     * Avvia il processo del servizio se non e' gia' collegato. Bloccante, fuori dal thread
     * principale. Restituisce true se il servizio e' collegato.
     */
    fun start(context: Context, reason: String): Boolean {
        if (ServiceBridge.service != null) return true
        if (!supported) {
            setState(State.IDLE)
            return false
        }
        if (!paired(context)) {
            setState(State.NOT_PAIRED)
            return false
        }
        Diag.log("Avvio del servizio ($reason)")
        setState(State.STARTING)
        // Un processo gia' vivo (l'app si era chiusa) consegna il binder entro un paio di secondi.
        if (waitForService(3_000)) return finished(true)
        if (!wifiConnected(context)) {
            Diag.log("Avvio del servizio: niente Wi-Fi, il Debug wireless non puo' partire")
            setState(State.NO_WIFI)
            return false
        }
        // L'annuncio in mDNS puo' sparire mentre adbd resta in ascolto (vedi [reannounce]): prima la porta dell'ultima volta.
        val known = knownPort(context)
        if (known != null) {
            Diag.log("Avvio del servizio: provo la porta $known dell'ultima volta")
            when (launch(context, known)) {
                Launch.OK -> return finished(true)
                // Ha risposto adbd (TLS del Debug wireless) e la chiave non vale piu': spegnerlo e riaccenderlo non serve.
                Launch.NOT_PAIRED -> return notPaired(context)
                else -> Unit // puo' essere di un'altra app: si cerca in mDNS
            }
            prefs(context).edit().remove(KEY_PORT).apply()
        }
        var fresh = false // Debug wireless acceso adesso: si sta ancora annunciando
        if (!wirelessDebuggingOn(context)) {
            if (canWriteSecureSettings(context)) {
                fresh = true
                Diag.log("Avvio del servizio: accendo il Debug wireless")
                runCatching {
                    // Android 17: «spento» qui vuol dire solo «nessuna porta annunciata in mDNS».
                    // Dopo un riavvio dell'interfaccia (system_server ripartito, adbd no) il Debug
                    // wireless resta acceso ma il suo annuncio sparisce (Pixel 7, 22/12/2026):
                    // scrivere 1 non cambia nulla, lo si spegne prima e adbd si riannuncia.
                    if (debugSettingsHidden) {
                        Settings.Global.putInt(context.contentResolver, ADB_WIFI_ENABLED, 0)
                        Thread.sleep(1_500)
                    }
                    Settings.Global.putInt(context.contentResolver, ADB_WIFI_ENABLED, 1)
                }.onFailure { Diag.error("accensione del Debug wireless", it) }
                if (!waitForConfirmation(context)) {
                    setState(State.NO_DEBUG)
                    return false
                }
            } else {
                Diag.log("Avvio del servizio: Debug wireless spento e niente WRITE_SECURE_SETTINGS")
                setState(State.NO_DEBUG)
                return false
            }
        }
        val canRetry = !fresh && canWriteSecureSettings(context)
        var port = AdbMdns.findPort(context, AdbMdns.CONNECT, if (canRetry) 15_000 else 45_000)
        if (port == null && canRetry) {
            if (!reannounce(context)) {
                setState(State.NO_DEBUG)
                return false
            }
            port = AdbMdns.findPort(context, AdbMdns.CONNECT, 45_000)
        }
        if (port == null) {
            Diag.log("Avvio del servizio: porta del Debug wireless non trovata")
            setState(if (wirelessDebuggingOn(context)) State.FAILED else State.NO_DEBUG,
                tr(R.string.adb_error_no_port))
            return false
        }
        return when (launch(context, port)) {
            Launch.OK -> finished(true)
            Launch.NO_BINDER -> finished(false)
            Launch.NOT_PAIRED -> notPaired(context)
            Launch.ERROR -> {
                setState(State.FAILED, launchError)
                false
            }
        }
    }

    private fun notPaired(context: Context): Boolean {
        setPaired(context, false)
        setState(State.NOT_PAIRED)
        return false
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Porta dell'ultima volta, se qualcuno ci ascolta ancora. */
    private fun knownPort(context: Context): Int? =
        prefs(context).getInt(KEY_PORT, 0).takeIf { it > 0 && AdbMdns.listening(it) }

    /**
     * Debug wireless acceso ma senza annuncio: su Android 11 lo fa `mdnsd`, che il sistema ferma e riavvia a seconda di
     * chi lo usa, e adbd non si riannuncia (Realme, 28/12/2026: mdnsd ripartito alle 23:44, adbd acceso dal giorno prima).
     * Spento e riacceso, adbd riparte su un'altra porta e si annuncia. Un PC collegato col Debug wireless si scollega.
     */
    private fun reannounce(context: Context): Boolean {
        Diag.log("Avvio del servizio: il Debug wireless non si annuncia, lo spengo e lo riaccendo")
        runCatching {
            Settings.Global.putInt(context.contentResolver, ADB_WIFI_ENABLED, 0)
            Thread.sleep(1_500)
        }.onFailure { Diag.error("spegnimento del Debug wireless", it) }
        // Anche se qualcosa sopra e' andato storto: non deve restare spento.
        runCatching { Settings.Global.putInt(context.contentResolver, ADB_WIFI_ENABLED, 1) }
            .onFailure { Diag.error("accensione del Debug wireless", it) }
        return waitForConfirmation(context)
    }

    private enum class Launch { OK, NO_BINDER, NOT_PAIRED, ERROR }
    private var launchError = ""

    /** Dalla shell di adbd su [port] lancia il processo del servizio e aspetta che si colleghi. */
    private fun launch(context: Context, port: Int): Launch {
        // Due tentativi: il primo comando dopo un aggiornamento dell'app e' stato rifiutato da
        // adbd una volta (22/12), il secondo, due secondi dopo, e' andato.
        for (attempt in 1..2) {
            try {
                AdbClient("127.0.0.1", port, AdbKey.get(context)).use { adb ->
                    adb.connect()
                    prefs(context).edit().putInt(KEY_PORT, port).apply()
                    if (!canWriteSecureSettings(context)) {
                        val out = adb.shell("pm grant ${BuildConfig.APPLICATION_ID} ${Manifest.permission.WRITE_SECURE_SETTINGS} 2>&1").trim()
                        Diag.log("Permesso WRITE_SECURE_SETTINGS: ${out.ifEmpty { "concesso" }}")
                    }
                    val out = adb.shell(launchCommand(context)).trim()
                    if (out.isNotEmpty()) Diag.log("Avvio del processo del servizio: $out")
                }
                if (waitForService(10_000)) return Launch.OK
                if (attempt == 2) return Launch.NO_BINDER
                Diag.log("Avvio del servizio: il processo non risponde, riprovo")
            } catch (e: AdbClient.NotPairedException) {
                Diag.log("Avvio del servizio: adbd non riconosce la chiave (${e.message})")
                return Launch.NOT_PAIRED
            } catch (t: Throwable) {
                if (attempt == 2) {
                    Diag.error("avvio del servizio", t)
                    launchError = t.message ?: t.javaClass.simpleName
                    return Launch.ERROR
                }
                Diag.log("Avvio del servizio: ${t.message ?: t.javaClass.simpleName}, riprovo")
            }
            Thread.sleep(2_000)
        }
        return Launch.NO_BINDER
    }

    /**
     * Su una rete Wi-Fi non ancora fidata Android rimette subito a 0 l'interruttore e apre la
     * finestra «Consentire il debug wireless su questa rete?» (`WifiDebuggingActivity` di
     * SystemUI). Dopo un riavvio vale anche per la rete a cui si era detto solo «Consenti» senza
     * «Consenti sempre» (provato il 22/12). Aspettiamo la risposta fino a 2 minuti: la finestra
     * resta sul telefono, e intanto l'avviso spiega cosa toccare.
     */
    private fun waitForConfirmation(context: Context): Boolean {
        Thread.sleep(2_000)
        if (wirelessDebuggingOn(context)) return true
        Diag.log("Avvio del servizio: Android chiede di consentire il Debug wireless su questa rete")
        setState(State.CONFIRM)
        runCatching { dev.openboxauto.ServiceWatch.notifyDown(context) }
        val deadline = System.currentTimeMillis() + 120_000
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(1_000)
            if (wirelessDebuggingOn(context)) {
                Diag.log("Avvio del servizio: Debug wireless consentito su questa rete")
                setState(State.STARTING)
                return true
            }
        }
        Diag.log("Avvio del servizio: nessuna risposta alla richiesta per questa rete")
        return false
    }

    private fun finished(ok: Boolean): Boolean {
        if (ok) {
            Diag.log("Avvio del servizio: collegato")
            setState(State.IDLE)
        } else if (state == State.STARTING) {
            Diag.log("Avvio del servizio: il processo non ha consegnato il binder")
            setState(State.FAILED, tr(R.string.adb_error_no_binder))
        }
        return ok
    }

    private fun waitForService(timeoutMs: Long): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (ServiceBridge.service != null) return true
            Thread.sleep(200)
        }
        return ServiceBridge.service != null
    }

    // ---- dopo l'accensione ----

    /**
     * Appena il telefono e' su una rete senza consumo (il Wi-Fi): riaccende il Debug wireless e
     * avvia il servizio. JobScheduler aspetta la rete anche a lungo, senza tenere sveglia l'app.
     */
    fun scheduleBootStart(context: Context) {
        if (!supported || !paired(context)) return
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, ServiceStartJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
            // Lineare: con l'esponenziale, dopo una notte di tentativi falliti il prossimo era
            // fra ore (provato il 22/12: 10 tentativi, poi +3 h).
            .setBackoffCriteria(30_000L, JobInfo.BACKOFF_POLICY_LINEAR)
            .build()
        val ok = js.schedule(job) == JobScheduler.RESULT_SUCCESS
        Diag.log("Avvio del servizio al primo Wi-Fi: ${if (ok) "programmato" else "rifiutato"}")
    }
}

/** Il lavoro di [ServiceStarter.scheduleBootStart]: riprova piu' tardi se non riesce. */
class ServiceStartJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        ServiceStarter.startAsync(this, "dopo l'accensione") { ok ->
            if (ok) ServiceWatch.cancel(this)
            // NOT_PAIRED o Android troppo vecchio: inutile riprovare.
            val retry = !ok && ServiceStarter.state != ServiceStarter.State.NOT_PAIRED &&
                ServiceStarter.paired(this)
            jobFinished(params, retry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = ServiceBridge.service == null
}
