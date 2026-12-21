package dev.openboxauto

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import dev.openboxauto.service.OpenBoxService
import rikka.shizuku.Shizuku

/**
 * Collegamento con Shizuku e con il servizio privilegiato (OpenBoxService).
 * Vive nel processo dell'app: lo usano la schermata del telefono, la parte Android Auto e il
 * launcher sullo schermo dell'auto.
 */
object ShizukuBridge {

    private const val REQUEST_CODE = 4711

    @Volatile
    var service: IOpenBoxService? = null
        private set

    private val listeners = mutableListOf<() -> Unit>()

    private val args by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, OpenBoxService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("service")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder == null || !binder.pingBinder()) {
                Diag.log("Servizio Shizuku: binder non valido")
                return
            }
            val s = IOpenBoxService.Stub.asInterface(binder)
            service = s
            Diag.log("Servizio Shizuku collegato: ${runCatching { s.whoami() }.getOrElse { it.message }}")
            notifyListeners()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            Diag.log("Servizio Shizuku scollegato")
            notifyListeners()
        }
    }

    fun init() {
        Shizuku.addBinderReceivedListenerSticky {
            Diag.log("Shizuku disponibile (versione ${Shizuku.getVersion()})")
            if (hasPermission()) bind()
            notifyListeners()
        }
        Shizuku.addBinderDeadListener {
            service = null
            Diag.log("Shizuku si e' fermato")
            notifyListeners()
        }
        Shizuku.addRequestPermissionResultListener { code, result ->
            if (code != REQUEST_CODE) return@addRequestPermissionResultListener
            val ok = result == PackageManager.PERMISSION_GRANTED
            Diag.log("Permesso Shizuku: ${if (ok) "concesso" else "negato"}")
            if (ok) bind()
            notifyListeners()
        }
    }

    /**
     * Solo per le prove (DebugShizukuActivity, build di debug): finge Shizuku fermo per
     * notifica, guida e pagina d'attesa, senza fermare il vero Shizuku.
     */
    @Volatile
    var debugDown = false

    fun isRunning(): Boolean = !debugDown && Shizuku.pingBinder()

    fun hasPermission(): Boolean =
        isRunning() && !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    fun requestPermission() {
        if (!isRunning()) {
            Diag.log("Shizuku non e' attivo: avvialo dall'app Shizuku o dal PC")
            return
        }
        if (hasPermission()) bind() else Shizuku.requestPermission(REQUEST_CODE)
    }

    fun bind() {
        if (service != null) return
        try {
            Shizuku.bindUserService(args, connection)
        } catch (t: Throwable) {
            Diag.error("avvio del servizio Shizuku", t)
        }
    }

    fun status(): String = when {
        !isRunning() -> tr(R.string.setup_shizuku_not_running)
        !hasPermission() -> tr(R.string.setup_shizuku_need_permission)
        service == null -> tr(R.string.setup_shizuku_starting)
        else -> tr(R.string.setup_shizuku_ready)
    }

    fun addListener(l: () -> Unit) = synchronized(listeners) { listeners.add(l) }
    fun removeListener(l: () -> Unit) = synchronized(listeners) { listeners.remove(l) }

    private fun notifyListeners() {
        val copy = synchronized(listeners) { listeners.toList() }
        copy.forEach { it() }
    }
}
