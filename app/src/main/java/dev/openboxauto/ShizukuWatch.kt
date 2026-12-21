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

/**
 * Avvisa sul telefono quando Shizuku e' fermo. Senza root Shizuku non sopravvive a un riavvio
 * del telefono (su Android 11 e 12 non ha l'avvio automatico) e prima ce ne si accorgeva solo
 * in auto, dalla pagina d'attesa ([dev.openboxauto.car.CarStartView]).
 *
 * Controlli:
 * - dopo l'accensione del telefono ([ShizukuBootReceiver] → [ShizukuCheckJob], ~45 s dopo, per
 *   lasciare a Shizuku avviato da root o dall'avvio automatico di Android 13+ il tempo di partire);
 * - quando l'auto si collega: dalla sessione di Android Auto e, se il processo e' vivo (lo tiene
 *   vivo l'accesso alle notifiche della scheda Musica), dal cambio di [CarConnection].
 * La notifica apre [ShizukuGuideActivity] e sparisce da sola appena Shizuku risponde.
 */
object ShizukuWatch {

    private const val CHANNEL = "shizuku"
    private const val NOTIFICATION_ID = 7301
    private const val JOB_ID = 7302
    private const val WAIT_BINDER_MS = 6_000L

    private val handler = Handler(Looper.getMainLooper())
    private var lastConnected: Boolean? = null

    /** Dall'Application: toglie la notifica appena Shizuku torna e segue il collegamento dell'auto. */
    fun init(app: Context) {
        ShizukuBridge.addListener {
            if (ShizukuBridge.isRunning()) handler.post { cancel(app) }
        }
        runCatching {
            CarConnection(app).type.observeForever { type ->
                val connected = type == CarConnection.CONNECTION_TYPE_PROJECTION ||
                    type == CarConnection.CONNECTION_TYPE_NATIVE
                if (connected && lastConnected != true) checkLater(app, "auto collegata")
                lastConnected = connected
            }
        }.onFailure { Diag.error("osservazione del collegamento dell'auto", it) }
    }

    /**
     * Controlla fra qualche secondo: in un processo appena partito il binder di Shizuku arriva
     * poco dopo (lo consegna Shizuku tramite il provider).
     */
    fun checkLater(context: Context, reason: String, delayMs: Long = WAIT_BINDER_MS) {
        val app = context.applicationContext
        handler.postDelayed({ checkNow(app, reason) }, delayMs)
    }

    /** Se Shizuku non risponde mostra la notifica, altrimenti la toglie. */
    fun checkNow(context: Context, reason: String) {
        if (ShizukuBridge.isRunning()) {
            Diag.log("Controllo Shizuku ($reason): attivo")
            cancel(context)
        } else {
            Diag.log("Controllo Shizuku ($reason): fermo, avviso sul telefono")
            notifyDown(context)
        }
    }

    /** Dopo l'accensione: un lavoro di JobScheduler, perche' il processo puo' chiudersi prima. */
    fun scheduleBootCheck(context: Context, latencyMs: Long = 45_000L) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, ShizukuCheckJob::class.java))
            .setMinimumLatency(latencyMs)
            .setOverrideDeadline(latencyMs + 60_000L)
            .build()
        val ok = js.schedule(job) == JobScheduler.RESULT_SUCCESS
        Diag.log("Controllo di Shizuku dopo l'accensione fra ${latencyMs / 1000} s: ${if (ok) "programmato" else "rifiutato"}")
    }

    private fun channel(context: Context): NotificationManager {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL,
                context.getString(R.string.shizuku_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.shizuku_channel_desc)
            })
        }
        return nm
    }

    private fun notifyDown(context: Context) {
        val nm = channel(context)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val guide = PendingIntent.getActivity(context, 0,
            Intent(context, ShizukuGuideActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags)
        val builder = android.app.Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_link)
            .setColor(PhoneUi.AMBER)
            .setContentTitle(context.getString(R.string.shizuku_notif_title))
            .setContentText(context.getString(R.string.shizuku_notif_text))
            .setStyle(android.app.Notification.BigTextStyle().bigText(context.getString(R.string.shizuku_notif_text)))
            .setContentIntent(guide)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setCategory(android.app.Notification.CATEGORY_STATUS)
        ShizukuGuideActivity.shizukuLaunchIntent(context)?.let { open ->
            builder.addAction(android.app.Notification.Action.Builder(null,
                context.getString(R.string.shizuku_open_app),
                PendingIntent.getActivity(context, 1, open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags)).build())
        }
        builder.addAction(android.app.Notification.Action.Builder(null,
            context.getString(R.string.shizuku_notif_guide), guide).build())
        if (!notificationsAllowed(context)) {
            Diag.log("Avviso Shizuku non mostrato: notifiche di OpenBoxAuto spente (si accendono da \"Da sistemare\")")
            return
        }
        nm.notify(NOTIFICATION_ID, builder.build())
    }

    /**
     * Le notifiche dell'app (e del canale) sono accese? Su ColorOS le app installate da adb o
     * fuori dal Play Store partono spesso con le notifiche spente (importance NONE).
     */
    fun notificationsAllowed(context: Context): Boolean {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) return false
        if (!nm.areNotificationsEnabled()) return false
        return nm.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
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
class ShizukuBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Diag.log("Telefono acceso (${intent.action?.substringAfterLast('.')})")
        ShizukuWatch.scheduleBootCheck(context)
    }
}

/** Il controllo programmato dopo l'accensione: aspetta qualche secondo il binder e decide. */
class ShizukuCheckJob : JobService() {
    private val handler = Handler(Looper.getMainLooper())

    override fun onStartJob(params: JobParameters): Boolean {
        handler.postDelayed({
            ShizukuWatch.checkNow(this, "dopo l'accensione")
            jobFinished(params, false)
        }, 6_000L)
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        handler.removeCallbacksAndMessages(null)
        return false
    }
}
