package dev.openboxauto

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.concurrent.TimeUnit

/**
 * Promemoria delle scadenze del [Garage] sul telefono: una notifica quando mancano 30, 7 e 1
 * giorno, il giorno stesso e quando e' passata, una volta per soglia ([KEY_NOTIFIED]). Toccata
 * apre l'auto. Il controllo e' un lavoro periodico di JobScheduler (persistente: resta dopo un
 * riavvio) e si rifa' subito quando si cambia una scadenza.
 */
object GarageReminder {
    private const val CHANNEL = "garage"
    private const val JOB_ID = 7310
    /** Soglie gia' avvisate: "id auto|scadenza|data|soglia". Stato, fuori dal backup. */
    const val KEY_NOTIFIED = "garage_notified"

    /** Dall'Application: programma il controllo periodico se non c'e' gia'. */
    fun schedule(context: Context) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (js.getPendingJob(JOB_ID) != null) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, GarageReminderJob::class.java))
            .setPeriodic(TimeUnit.HOURS.toMillis(12), TimeUnit.HOURS.toMillis(2))
            .setPersisted(true)
            .build()
        val ok = js.schedule(job) == JobScheduler.RESULT_SUCCESS
        Diag.log("Garage: controllo delle scadenze ogni 12 ore ${if (ok) "programmato" else "rifiutato"}")
    }

    /** Soglia raggiunta dalla scadenza, o null se e' ancora lontana. */
    private fun stage(daysLeft: Long): String? = when {
        daysLeft < 0 -> "passata"
        daysLeft == 0L -> "0"
        daysLeft <= 1 -> "1"
        daysLeft <= 7 -> "7"
        daysLeft <= Garage.WARN_DAYS -> "30"
        else -> null
    }

    private fun notificationId(car: Garage.Car, d: Garage.Deadline) = (car.id + "|" + d.json).hashCode()

    /** Avvisa delle soglie nuove e toglie le notifiche di scadenze cambiate o tolte. */
    fun check(context: Context) {
        val app = context.applicationContext
        val prefs = LauncherPrefs.prefs(app)
        val nm = channel(app)
        val notified = prefs.getStringSet(KEY_NOTIFIED, emptySet()).orEmpty()
        val keep = mutableSetOf<String>()
        var shown = 0
        for (car in Garage.cars(app)) for (d in Garage.Deadline.entries) {
            val date = car.deadlines[d]
            val st = date?.let { stage(Garage.daysLeft(it)) }
            if (date == null || st == null) {
                nm.cancel(notificationId(car, d))
                continue
            }
            val key = "${car.id}|${d.json}|$date|$st"
            keep += key
            if (key in notified) continue
            if (!ServiceWatch.notificationsAllowed(app, CHANNEL)) {
                Diag.log("Garage: promemoria non mostrato, notifiche di OpenBoxAuto spente")
                return
            }
            nm.notify(notificationId(car, d), build(app, car, d, date))
            shown++
        }
        // Solo le chiavi ancora valide: le vecchie (date cambiate, auto tolte) se ne vanno.
        prefs.edit().putStringSet(KEY_NOTIFIED, keep).apply()
        if (shown > 0) Diag.log("Garage: $shown promemoria di scadenze")
    }

    private fun build(context: Context, car: Garage.Car, d: Garage.Deadline, date: java.time.LocalDate): Notification {
        val open = PendingIntent.getActivity(context, notificationId(car, d),
            Intent(context, GarageCarActivity::class.java)
                .putExtra(GarageCarActivity.EXTRA_CAR, car.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title = context.getString(d.labelRes) + " · " + car.title(context) +
            (if (car.plate.isNotBlank()) " (" + car.plate + ")" else "")
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_event)
            .setColor(if (Garage.daysLeft(date) < 0) PhoneUi.CORAL else PhoneUi.AMBER)
            .setContentTitle(title)
            .setContentText(GarageUi.dueText(context, date))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .build()
    }

    private fun channel(context: Context): NotificationManager {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL,
                context.getString(R.string.garage_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.garage_channel_desc)
            })
        }
        return nm
    }
}

/** Il controllo periodico delle scadenze ([GarageReminder]). */
class GarageReminderJob : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        runCatching { GarageReminder.check(this) }.onFailure { Diag.error("promemoria del garage", it) }
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = false
}
