package dev.openboxauto

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.car.app.connection.CarConnection
import dev.openboxauto.adb.ServiceStarter

/**
 * Avvisa sul telefono quando il servizio di OpenBoxAuto e' fermo. Il processo del servizio non
 * sopravvive a un riavvio del telefono: dopo l'accensione l'app lo riavvia da sola appena c'e'
 * il Wi-Fi ([ServiceStarter.scheduleBootStart]); se non ci riesce (niente Wi-Fi, Debug wireless
 * spento, accoppiamento revocato) lo dice qui, invece di farsene accorgere in auto dalla pagina
 * d'attesa ([dev.openboxauto.car.CarStartView]).
 *
 * Controlli:
 * - dopo l'accensione del telefono ([BootReceiver] → [ServiceCheckJob], ~45 s dopo);
 * - quando l'auto si collega: dalla sessione di Android Auto e, se il processo e' vivo (lo tiene
 *   vivo l'accesso alle notifiche della scheda Musica), dal cambio di [CarConnection].
 * Prima di avvisare prova ad avviarlo. La notifica apre [ServiceGuideActivity] e sparisce da
 * sola appena il servizio si collega.
 */
object ServiceWatch {

    private const val CHANNEL = "service"
    private const val OLD_CHANNEL = "shizuku"
    private const val NOTIFICATION_ID = 7301
    private const val JOB_ID = 7302
    private const val WAIT_BINDER_MS = 6_000L

    private val handler = Handler(Looper.getMainLooper())
    private var lastConnected: Boolean? = null

    /** Dall'Application: toglie la notifica appena il servizio torna e segue il collegamento dell'auto. */
    fun init(app: Context) {
        ServiceBridge.addListener {
            if (ServiceBridge.isRunning()) handler.post { cancel(app) }
        }
        // Processo dell'app appena nato senza servizio: un processo shell vivo lo riconsegna da
        // solo in un paio di secondi; altrimenti, se c'e' il Debug wireless, lo avviamo noi.
        handler.postDelayed({
            if (!ServiceBridge.isRunning() && ServiceStarter.paired(app)) ServiceStarter.startAsync(app, "apertura dell'app")
        }, 4_000L)
        runCatching {
            CarConnection(app).type.observeForever { type ->
                val connected = type == CarConnection.CONNECTION_TYPE_PROJECTION ||
                    type == CarConnection.CONNECTION_TYPE_NATIVE
                dev.openboxauto.crash.CrashLog.carConnected = connected
                if (connected && lastConnected != true) checkLater(app, "auto collegata")
                lastConnected = connected
            }
        }.onFailure { Diag.error("osservazione del collegamento dell'auto", it) }
    }

    /**
     * Controlla fra qualche secondo: in un processo appena partito il binder del servizio arriva
     * poco dopo (lo consegna il processo shell tramite [ShellBinderProvider]).
     */
    fun checkLater(context: Context, reason: String, delayMs: Long = WAIT_BINDER_MS) {
        val app = context.applicationContext
        handler.postDelayed({ checkNow(app, reason) }, delayMs)
    }

    /** Se il servizio non c'e' prova ad avviarlo e, se non riesce, mostra la notifica. */
    fun checkNow(context: Context, reason: String) {
        val app = context.applicationContext
        if (ServiceBridge.isRunning()) {
            Diag.log("Controllo del servizio ($reason): attivo")
            cancel(app)
            return
        }
        ServiceStarter.startAsync(app, reason) { ok ->
            if (ok) {
                Diag.log("Controllo del servizio ($reason): avviato")
                cancel(app)
            } else {
                Diag.log("Controllo del servizio ($reason): fermo, avviso sul telefono")
                notifyDown(app)
            }
        }
    }

    /** Dopo l'accensione: un lavoro di JobScheduler, perche' il processo puo' chiudersi prima. */
    fun scheduleBootCheck(context: Context, latencyMs: Long = 45_000L) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, ServiceCheckJob::class.java))
            .setMinimumLatency(latencyMs)
            .setOverrideDeadline(latencyMs + 60_000L)
            .build()
        val ok = js.schedule(job) == JobScheduler.RESULT_SUCCESS
        Diag.log("Controllo del servizio dopo l'accensione fra ${latencyMs / 1000} s: ${if (ok) "programmato" else "rifiutato"}")
    }

    private fun channel(context: Context): NotificationManager {
        val nm = context.getSystemService(NotificationManager::class.java)
        // Il canale delle versioni con Shizuku: sostituito da questo.
        if (nm.getNotificationChannel(OLD_CHANNEL) != null) nm.deleteNotificationChannel(OLD_CHANNEL)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL,
                context.getString(R.string.service_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.service_channel_desc)
            })
        }
        return nm
    }

    fun notifyDown(context: Context) {
        val nm = channel(context)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val guide = PendingIntent.getActivity(context, 0,
            Intent(context, ServiceGuideActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags)
        val builder = android.app.Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_link)
            .setColor(PhoneUi.AMBER)
            .setContentTitle(context.getString(R.string.service_notif_title))
            .setContentText(ServiceStarter.statusText())
            .setStyle(android.app.Notification.BigTextStyle().bigText(
                ServiceStarter.statusText() + "\n" + context.getString(R.string.service_notif_text)))
            .setContentIntent(guide)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setCategory(android.app.Notification.CATEGORY_STATUS)
        builder.addAction(android.app.Notification.Action.Builder(null,
            context.getString(R.string.service_notif_guide), guide).build())
        if (!notificationsAllowed(context)) {
            Diag.log("Avviso «servizio fermo» non mostrato: notifiche di OpenBoxAuto spente (si accendono da \"Da sistemare\")")
            return
        }
        nm.notify(NOTIFICATION_ID, builder.build())
    }

    /**
     * Le notifiche dell'app (e del canale) sono accese? Su ColorOS le app installate da adb o
     * fuori dal Play Store partono spesso con le notifiche spente (importance NONE).
     */
    fun notificationsAllowed(context: Context, channel: String = CHANNEL): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) return false
        if (!nm.areNotificationsEnabled()) return false
        return nm.getNotificationChannel(channel)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    /** Dove accenderle: il permesso (Android 13+) o le impostazioni delle notifiche dell'app. */
    fun notificationSettingsIntent(context: Context): Intent =
        Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }
}

/**
 * Accensione del telefono. LOCKED_BOOT_COMPLETED arriva solo ai componenti direct boot aware:
 * questo non lo e', quindi in pratica conta BOOT_COMPLETED (dopo il primo sblocco), che e'
 * anche il momento in cui l'utente puo' fare qualcosa. Su ColorOS serve che l'app abbia
 * l'«Avvio automatico» consentito (Impostazioni → App), altrimenti il sistema non la sveglia.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Diag.log("Telefono acceso (${intent.action?.substringAfterLast('.')})")
        ServiceWatch.scheduleBootCheck(context)
        ServiceStarter.scheduleBootStart(context)
    }
}

/** Il controllo programmato dopo l'accensione: aspetta qualche secondo il binder e decide. */
class ServiceCheckJob : JobService() {
    private val handler = Handler(Looper.getMainLooper())

    override fun onStartJob(params: JobParameters): Boolean {
        handler.postDelayed({
            ServiceWatch.checkNow(this, "dopo l'accensione")
            jobFinished(params, false)
        }, 6_000L)
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        handler.removeCallbacksAndMessages(null)
        return false
    }
}
