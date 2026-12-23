package dev.openboxauto

import android.os.IBinder
import dev.openboxauto.adb.ServiceStarter

/**
 * Collegamento con il servizio privilegiato di OpenBoxAuto ([dev.openboxauto.service.OpenBoxService],
 * utente shell). Vive nel processo dell'app: lo usano la schermata del telefono, la parte
 * Android Auto e il launcher sullo schermo dell'auto.
 *
 * Il servizio gira in un processo a parte ([dev.openboxauto.service.ShellMain]) che l'app lancia
 * da sola dalla shell di adb ([ServiceStarter], Debug wireless accoppiato una volta) o che si
 * lancia dal PC con adb. Il processo consegna il binder a [ShellBinderProvider], che lo passa qui.
 * Nessuna app esterna: niente Shizuku.
 */
object ServiceBridge {

    @Volatile
    private var current: IOpenBoxService? = null

    /**
     * Solo per le prove (DebugServiceActivity, build di debug): finge il servizio fermo per
     * notifica, guida e pagina d'attesa, senza chiudere il vero processo.
     */
    @Volatile
    var debugDown = false

    /** Il servizio, se il processo shell e' vivo e collegato. */
    val service: IOpenBoxService?
        get() = if (debugDown) null else current

    fun isRunning(): Boolean = service != null

    private val listeners = mutableListOf<() -> Unit>()

    /**
     * Binder consegnato dal processo shell. Se il processo muore il servizio sparisce; se muore
     * l'app, il processo shell glielo riconsegna appena si riapre.
     */
    fun onShellBinder(binder: IBinder, version: Int) {
        val old = current
        if (old != null && old.asBinder() != binder) runCatching { old.asBinder().unlinkToDeath(death, 0) }
        try {
            binder.linkToDeath(death, 0)
        } catch (t: Throwable) {
            Diag.error("collegamento al servizio", t)
            return
        }
        val s = IOpenBoxService.Stub.asInterface(binder)
        current = s
        val who = runCatching { s.whoami() }.getOrElse { it.message }
        Diag.log("Servizio collegato (versione $version): $who")
        if (version != BuildConfig.VERSION_CODE) Diag.log("Il processo del servizio e' di un'altra versione dell'app")
        dev.openboxauto.crash.CrashLog.serviceConnected(s)
        notifyListeners()
    }

    private val death = IBinder.DeathRecipient {
        dev.openboxauto.crash.CrashLog.serviceDied()
        current = null
        Diag.log("Il processo del servizio si e' chiuso")
        notifyListeners()
    }

    fun status(): String = when {
        service != null -> tr(R.string.setup_service_ready)
        else -> ServiceStarter.statusText()
    }

    fun addListener(l: () -> Unit) = synchronized(listeners) { listeners.add(l) }
    fun removeListener(l: () -> Unit) = synchronized(listeners) { listeners.remove(l) }

    fun notifyListeners() {
        val copy = synchronized(listeners) { listeners.toList() }
        copy.forEach { it() }
    }
}
