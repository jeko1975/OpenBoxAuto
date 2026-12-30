package dev.openboxauto.adb

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.provider.Settings
import dev.openboxauto.Diag
import dev.openboxauto.PhoneUi
import dev.openboxauto.R
import dev.openboxauto.ServiceGuideActivity
import java.util.concurrent.Executors

/**
 * Notifica con risposta diretta per il codice di accoppiamento del Debug wireless. La finestra
 * con il codice e' nelle Impostazioni e si chiude se si cambia app: dalla tendina delle
 * notifiche invece si scrive il codice restando li'.
 */
object PairingNotification {

    private const val CHANNEL = "adb_pairing"
    private const val ID = 7304
    private const val KEY_CODE = "code"
    private const val KEY_PORT = "port"
    private const val JOB_ID = 7305

    private fun manager(context: Context): NotificationManager {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL,
                context.getString(R.string.adb_pair_channel), NotificationManager.IMPORTANCE_HIGH))
        }
        return nm
    }

    /** Mostra la notifica e apre la pagina del Debug wireless nelle opzioni sviluppatore. */
    fun startPairing(context: Context) {
        show(context, context.getString(R.string.adb_pair_notif_text), input = true)
        openWirelessDebugging(context)
    }

    fun openWirelessDebugging(context: Context) {
        // ":settings:fragment_args_key" evidenzia la voce «Debug wireless» nella pagina.
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { Diag.error("apertura delle opzioni sviluppatore", it) }
    }

    fun show(context: Context, text: String, input: Boolean, done: Boolean = false) {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT
        val guide = PendingIntent.getActivity(context, 0,
            Intent(context, ServiceGuideActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            flags or PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_link)
            .setColor(PhoneUi.ACCENT)
            .setContentTitle(context.getString(if (done) R.string.adb_pair_done_title else R.string.adb_pair_notif_title))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(guide)
            .setOnlyAlertOnce(true)
            .setAutoCancel(done)
            .setCategory(Notification.CATEGORY_STATUS)
        if (done) b.setTimeoutAfter(15_000)
        if (input) {
            val reply = PendingIntent.getBroadcast(context, 2,
                Intent(context, PairingReceiver::class.java),
                // La risposta diretta ha bisogno di una PendingIntent modificabile.
                flags or PendingIntent.FLAG_MUTABLE)
            val ri = RemoteInput.Builder(KEY_CODE).setLabel(context.getString(R.string.adb_pair_input_hint)).build()
            b.addAction(Notification.Action.Builder(null, context.getString(R.string.adb_pair_input), reply)
                .addRemoteInput(ri).build())
        }
        manager(context).notify(ID, b.build())
    }

    fun cancel(context: Context) = manager(context).cancel(ID)

    /** "123456" oppure "123456 37123" (codice e porta, se la ricerca automatica non la trova). */
    fun parse(text: String): Pair<String, Int?>? {
        val numbers = Regex("""\d+""").findAll(text).map { it.value }.toList()
        val code = numbers.firstOrNull { it.length == 6 } ?: return null
        val port = numbers.firstOrNull { it.length in 4..5 }?.toInt()?.takeIf { it in 1024..65535 }
        return code to port
    }

    internal fun codeFrom(intent: Intent): String? =
        RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_CODE)?.toString()

    private val executor = Executors.newSingleThreadExecutor { Thread(it, "accoppiamento") }

    /**
     * Accoppia e poi avvia il servizio, aggiornando la notifica a ogni passo. Ci vuole anche piu' di mezzo minuto, e a chi
     * riceve un broadcast Android da' 10 secondi, poi chiude l'app (ANR sul Pixel, 30/12/2026): lo fa [PairJob].
     */
    fun pairAndStart(context: Context, input: String) {
        val app = context.applicationContext
        val parsed = parse(input)
        if (parsed == null) {
            show(app, app.getString(R.string.adb_pair_bad_code), input = true)
            return
        }
        show(app, app.getString(R.string.adb_pair_working), input = false)
        val job = JobInfo.Builder(JOB_ID, ComponentName(app, PairJob::class.java))
            .setExtras(PersistableBundle().apply { putString(KEY_CODE, parsed.first); putInt(KEY_PORT, parsed.second ?: 0) })
            // Subito: il codice vale finche' la finestra e' aperta.
            .apply { if (Build.VERSION.SDK_INT >= 31) setExpedited(true) else setOverrideDeadline(0) }
            .build()
        val ok = runCatching { app.getSystemService(JobScheduler::class.java).schedule(job) == JobScheduler.RESULT_SUCCESS }
            .onFailure { Diag.error("lavoro dell'accoppiamento", it) }.getOrDefault(false)
        if (!ok) run(app, parsed.first, parsed.second) {}
    }

    internal fun run(app: Context, job: JobParameters, finish: () -> Unit) =
        run(app, job.extras.getString(KEY_CODE).orEmpty(), job.extras.getInt(KEY_PORT).takeIf { it > 0 }, finish)

    private fun run(app: Context, code: String, port: Int?, finish: () -> Unit) {
        executor.execute {
            try {
                ServiceStarter.pair(app, code, port)
                show(app, app.getString(R.string.adb_pair_starting), input = false)
                val ok = ServiceStarter.start(app, "dopo l'accoppiamento")
                show(app, if (ok) app.getString(R.string.adb_pair_done_text) else ServiceStarter.statusText(),
                    input = false, done = true)
            } catch (e: AdbPairing.WrongCodeException) {
                show(app, app.getString(R.string.adb_pair_wrong_code), input = true)
            } catch (e: ServiceStarter.PairingPortNotFound) {
                show(app, app.getString(R.string.adb_pair_no_dialog), input = true)
            } catch (t: Throwable) {
                show(app, app.getString(R.string.adb_pair_error, t.message ?: t.javaClass.simpleName), input = true)
            } finally {
                finish()
            }
        }
    }
}

/** Risposta diretta della notifica: il codice scritto dall'utente. */
class PairingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val code = PairingNotification.codeFrom(intent) ?: return
        PairingNotification.pairAndStart(context, code)
    }
}

/** L'accoppiamento e l'avvio del servizio di [PairingNotification.pairAndStart]: tiene viva l'app finche' non ha finito. */
class PairJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        PairingNotification.run(applicationContext, params) { jobFinished(params, false) }
        return true
    }

    /** Fermato da Android: il lavoro continua finche' l'app e' viva, riprovare con lo stesso codice non serve. */
    override fun onStopJob(params: JobParameters): Boolean = false
}
