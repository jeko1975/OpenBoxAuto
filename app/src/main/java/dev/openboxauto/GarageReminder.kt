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
import kotlin.math.roundToLong

/**
 * Promemoria delle scadenze del [Garage] sul telefono: una notifica quando mancano 30, 7 e 1
 * giorno, il giorno stesso e quando e' passata, una volta per soglia ([KEY_NOTIFIED]). Toccata
 * apre l'auto. Il controllo e' un lavoro periodico di JobScheduler (persistente: resta dopo un
 * riavvio) e si rifa' subito quando si cambia una scadenza.
 *
 * Le voci di manutenzione ([Upkeep]) avvisano quando mancano i chilometri del preavviso e quando sono
 * passate, piu' le soglie in giorni se contano anche i mesi. Con l'auto collegata non si avvisa di
 * niente: si guida. Il controllo si rifa' alla fine del viaggio ([TripLog]).
 */
object GarageReminder {
    private const val CHANNEL = "garage"
    private const val JOB_ID = 7310
    /** Soglie gia' avvisate: "id auto|scadenza|data o km|soglia". Stato, fuori dal backup. */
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

    /** Una scadenza con le soglie raggiunte ([keys]); [id] e' "id auto|scadenza". */
    internal class Entry(val id: String, val car: Garage.Car, val keys: List<String>, val notice: GarageUi.Notice)

    private fun upkeepId(i: Upkeep.Item) = "${i.car.id}|u:${i.upkeep.id}"

    /** Soglie raggiunte da una voce di manutenzione: una per i chilometri, una per i giorni. */
    internal fun upkeepKeys(i: Upkeep.Item, warnKm: Double): List<String> {
        val left = i.due.kmLeft?.roundToLong()
        val km = if (left == null || left > warnKm) null
            else "${upkeepId(i)}|${i.upkeep.dueKm?.roundToLong()} km|${if (left < 0) "passata" else "vicina"}"
        return listOfNotNull(km, i.due.daysLeft?.let(::stage)?.let { "${upkeepId(i)}|${i.due.date}|$it" })
    }

    /** Tutto quello che c'e' da segnalare adesso, a data e a chilometri. */
    internal fun entries(context: Context): List<Entry> = Garage.cars(context).flatMap { car ->
        Garage.Deadline.entries.mapNotNull { d ->
            val date = car.deadlines[d] ?: return@mapNotNull null
            val st = stage(Garage.daysLeft(date)) ?: return@mapNotNull null
            val id = "${car.id}|${d.json}"
            Entry(id, car, listOf("$id|$date|$st"), GarageUi.Notice(car, context.getString(d.labelRes), GarageUi.dueText(context, date), Garage.daysLeft(date) < 0))
        } + Upkeep.of(context, car).filter { it.due.state >= Upkeep.State.SOON }.map { i ->
            Entry(upkeepId(i), car, upkeepKeys(i, Upkeep.warnKm(context)), GarageUi.Notice(car, i.upkeep.title(context), UpkeepUi.dueText(context, i), i.due.state == Upkeep.State.OVER))
        }
    }

    /**
     * Quali scadenze ([now]: id e soglie raggiunte) avvisano adesso, e le soglie da ricordare come avvisate. Con
     * l'auto collegata nessuna: le soglie nuove non si segnano, cosi' l'avviso arriva alla fine.
     */
    internal fun choose(now: Map<String, List<String>>, notified: Set<String>, connected: Boolean): Pair<Set<String>, Set<String>> {
        val all = now.values.flatten().toSet()
        if (connected) return emptySet<String>() to all.intersect(notified)
        return now.filterValues { keys -> keys.any { it !in notified } }.keys to all
    }

    /** Avvisa delle soglie nuove e toglie le notifiche di scadenze cambiate o tolte. */
    @Synchronized
    fun check(context: Context) {
        val app = context.applicationContext
        val prefs = LauncherPrefs.prefs(app)
        val nm = channel(app)
        val notified = prefs.getStringSet(KEY_NOTIFIED, emptySet()).orEmpty()
        var shown = 0
        val now = entries(app)
        // Scadenze rimandate, tolte o di auto tolte: la notifica di prima non vale piu'.
        (notified.map { it.split("|").take(2).joinToString("|") }.toSet() - now.map { it.id }.toSet()).forEach { nm.cancel(it.hashCode()) }
        val (show, keep) = choose(now.associate { it.id to it.keys }, notified, Trip.running)
        for (e in now) {
            if (e.id !in show) continue
            if (!ServiceWatch.notificationsAllowed(app, CHANNEL)) {
                Diag.log("Garage: promemoria non mostrato, notifiche di OpenBoxAuto spente")
                return
            }
            nm.notify(e.id.hashCode(), build(app, e))
            shown++
        }
        // Solo le chiavi ancora valide: le vecchie (date cambiate, auto tolte) se ne vanno.
        prefs.edit().putStringSet(KEY_NOTIFIED, keep).apply()
        if (shown > 0) Diag.log("Garage: $shown promemoria di scadenze")
    }

    private fun build(context: Context, e: Entry): Notification {
        val car = e.car
        val open = PendingIntent.getActivity(context, e.id.hashCode(),
            Intent(context, GarageCarActivity::class.java)
                .putExtra(GarageCarActivity.EXTRA_CAR, car.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title = e.notice.what + " · " + car.title(context) +
            (if (car.plate.isNotBlank()) " (" + car.plate + ")" else "")
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_event)
            .setColor(e.notice.color)
            .setContentTitle(title)
            .setContentText(UpkeepUi.sentence(e.notice.text))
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
