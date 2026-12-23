package dev.openboxauto

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.location.Location
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.format.DateUtils
import androidx.annotation.StringRes
import dev.openboxauto.ParkTimerPlan.Due
import dev.openboxauto.ParkTimerPlan.MINUTE
import dev.openboxauto.ParkTimerPlan.Stay
import kotlin.math.abs

/**
 * Scadenza della sosta a pagamento: un promemoria con un avviso prima e uno alla fine. Non parla
 * con nessun gestore: non paga e non prolunga la sosta (i testi lo dicono). I conti sono in
 * [ParkTimerPlan], i dialoghi in [ParkTimerDialog].
 *
 * Allarmi: `setAlarmClock`, l'unico che Android non rimanda in Doze e non limita in frequenza.
 * Da Android 14 il permesso degli allarmi esatti va concesso; senza, si ripiega su allarmi non
 * esatti ravvicinati ([ParkTimerPlan.inexactTrigger]). [refresh] da' gli avvisi dovuti e
 * programma il prossimo: lo chiamano l'allarme, l'accensione, l'aggiornamento dell'app, il cambio
 * di ora o fuso e l'avvio del processo, e chiamarlo due volte non ripete niente.
 *
 * Distanza a piedi: solo quando l'app e' aperta e conosce gia' la posizione ([seen]); si salvano i
 * minuti, non le coordinate. Dallo sfondo Android non da' la posizione e non la si chiede.
 */
object ParkTimer {

    /** Stato: comincia con [Parking.KEY_PREFIX], quindi resta fuori dal backup. */
    const val KEY_END = "park_timer_end"
    private const val KEY_SET = "park_timer_set"
    private const val KEY_AWAY = "park_timer_away"
    private const val KEY_WARNED = "park_timer_warned"
    private const val KEY_EXPIRED = "park_timer_expired"
    private const val KEY_WALK = "park_timer_walk"
    private const val KEY_WALK_AT = "park_timer_walk_at"
    /** Permesso degli allarmi esatti gia' spiegato su questo telefono. */
    private const val KEY_ASKED = "park_timer_asked"
    /** Il telefono ha creato muto il canale dell'avviso ([mutedByPhone]). */
    private const val KEY_MUTED = "park_timer_muted"

    /** Preferenze: nel backup. */
    const val KEY_LEAD = "parking_timer_lead"
    const val KEY_USE_WALK = "parking_timer_walk"
    const val DEFAULT_LEAD = 15
    val leads = listOf(5, 10, 15, 20, 30, 45)

    const val CHANNEL = "parking_timer"
    private const val STATUS_ID = 0x9A4D
    private const val ALERT_ID = 0x9A4E
    const val ACTION_ALARM = "dev.openboxauto.PARK_TIMER_ALARM"
    const val ACTION_BACK = "dev.openboxauto.PARK_TIMER_BACK"

    /** Auto collegata adesso (da [Parking.init]). */
    @Volatile private var connected = false
    private var alertedAt = -60_000L

    // ---- preferenze e stato ----

    fun lead(context: Context) = LauncherPrefs.prefs(context).getInt(KEY_LEAD, DEFAULT_LEAD).coerceIn(1, 120)
    fun useWalk(context: Context) = LauncherPrefs.prefs(context).getBoolean(KEY_USE_WALK, true)

    fun setLead(context: Context, minutes: Int) {
        val p = LauncherPrefs.prefs(context)
        p.edit().putInt(KEY_LEAD, minutes).apply()
        // Avviso gia' dato, ma quello nuovo e' piu' avanti: si da' anche quello.
        load(p)?.let { if (it.warned && !it.expired && System.currentTimeMillis() < warnAt(context, it)) save(p, it.copy(warned = false)) }
        updateStatus(context)
        refresh(context)
    }

    fun setUseWalk(context: Context, on: Boolean) {
        LauncherPrefs.prefs(context).edit().putBoolean(KEY_USE_WALK, on).apply()
        updateStatus(context)
        refresh(context)
    }

    /** Chiavi che cambiano da sole durante la sosta: il cruscotto non si ricostruisce per queste. */
    fun isQuiet(key: String) = key.startsWith("park_timer_") && key != KEY_END

    internal fun load(p: SharedPreferences): Stay? {
        val end = p.getLong(KEY_END, 0L)
        if (end <= 0L) return null
        return Stay(end, p.getLong(KEY_SET, end), p.getLong(KEY_AWAY, ParkTimerPlan.FROM_PHONE), p.getBoolean(KEY_WARNED, false),
            p.getBoolean(KEY_EXPIRED, false), p.getInt(KEY_WALK, -1), p.getLong(KEY_WALK_AT, 0L))
    }

    internal fun save(p: SharedPreferences, s: Stay?) {
        val e = p.edit()
        if (s == null) listOf(KEY_END, KEY_SET, KEY_AWAY, KEY_WARNED, KEY_EXPIRED, KEY_WALK, KEY_WALK_AT).forEach { e.remove(it) }
        else e.putLong(KEY_END, s.end).putLong(KEY_SET, s.set).putLong(KEY_AWAY, s.away).putBoolean(KEY_WARNED, s.warned)
            .putBoolean(KEY_EXPIRED, s.expired).putInt(KEY_WALK, s.walkMin).putLong(KEY_WALK_AT, s.walkAt)
        e.apply()
    }

    fun get(context: Context): Stay? =
        load(LauncherPrefs.prefs(context))?.takeIf { !ParkTimerPlan.forgotten(it, System.currentTimeMillis()) }

    fun warnAt(context: Context, s: Stay) = ParkTimerPlan.warnAt(s, lead(context), useWalk(context))

    // ---- comandi ----

    fun start(context: Context, end: Long) = put(context, ParkTimerPlan.start(end, System.currentTimeMillis(), connected), "impostata")

    fun extend(context: Context, ms: Long) {
        val s = get(context) ?: return
        put(context, ParkTimerPlan.extend(s, ms, System.currentTimeMillis(), connected), "prolungata")
    }

    private fun put(context: Context, s: Stay, what: String) {
        val app = context.applicationContext
        val nm = app.getSystemService(NotificationManager::class.java)
        nm?.cancel(ALERT_ID)
        nm?.let { channel(app, it) }
        save(LauncherPrefs.prefs(app), s)
        Diag.log("Sosta $what: scade fra ${ParkTimerPlan.minutes(s.end - System.currentTimeMillis())} min")
        Parking.lastSeen(app)?.let { seen(app, it) }
        Parking.cancelNotification(app)
        showStatus(app)
        refresh(app)
    }

    fun stop(context: Context, why: String) {
        val app = context.applicationContext
        val was = load(LauncherPrefs.prefs(app)) != null
        if (was) save(LauncherPrefs.prefs(app), null)
        app.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent(app))
        app.getSystemService(NotificationManager::class.java)?.let { it.cancel(STATUS_ID); it.cancel(ALERT_ID) }
        if (was) Diag.log("Sosta chiusa: $why")
    }

    // ---- agganci ----

    /** Dall'Application: gli allarmi spariscono con l'arresto forzato o togliendo il permesso. */
    fun init(app: Context) = refresh(app)

    fun onConnection(context: Context, now: Boolean) {
        connected = now
        val s = get(context) ?: return
        val after = ParkTimerPlan.onConnection(s, now, System.currentTimeMillis())
        if (after == null) stop(context, "auto ricollegata")
        else if (after != s) save(LauncherPrefs.prefs(context), after)
    }

    /** Posizione gia' nota con l'app aperta: se la distanza cambia di 2 minuti si rifa' il conto. */
    fun seen(context: Context, here: Location) {
        val s = get(context) ?: return
        // Ad auto collegata il posto salvato e' quello di prima.
        if (connected || s.warned || !useWalk(context) || System.currentTimeMillis() - here.time > SEEN_MAX_AGE_MS) return
        val spot = Parking.get(context) ?: return
        // Un posto salvato giorni fa non e' quello di questa sosta (auto parcheggiata senza Android Auto).
        if (abs(s.set - spot.time) > SPOT_MAX_AGE_MS) return
        val min = ParkTimerPlan.walkMinutes(Parking.distanceFrom(spot, here))
        if (s.walkMin >= 0 && abs(min - s.walkMin) < 2) return
        save(LauncherPrefs.prefs(context), s.copy(walkMin = min, walkAt = here.time))
        updateStatus(context)
        refresh(context)
    }

    // ---- allarmi ----

    /** Permesso per suonare all'ora giusta (fino ad Android 11 non serve). */
    fun exactAllowed(context: Context) = Build.VERSION.SDK_INT < 31 ||
        context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true

    fun exactAsked(context: Context) = LauncherPrefs.prefs(context).getBoolean(KEY_ASKED, false)
    fun setExactAsked(context: Context) = LauncherPrefs.prefs(context).edit().putBoolean(KEY_ASKED, true).apply()

    /** Le notifiche della scadenza si vedono? (ColorOS spegne di serie quelle delle app fuori dal Play Store) */
    fun notificationsAllowed(context: Context) = ServiceWatch.notificationsAllowed(context, CHANNEL)

    private fun alarmIntent(context: Context) = PendingIntent.getBroadcast(context, 0,
        Intent(context, ParkTimerReceiver::class.java).setAction(ACTION_ALARM), FLAGS)

    /** L'avviso e' ancora sullo schermo, o appena mandato (l'elenco di Android arriva dopo). */
    private fun alertShown(context: Context) = SystemClock.elapsedRealtime() - alertedAt < 10_000L ||
        context.getSystemService(NotificationManager::class.java)?.activeNotifications?.any { it.id == ALERT_ID } == true

    /** Da' gli avvisi dovuti e programma il prossimo. [restore] = le notifiche sono sparite col riavvio. */
    @Synchronized
    fun refresh(context: Context, restore: Boolean = false) {
        val app = context.applicationContext
        val p = LauncherPrefs.prefs(app)
        var s = load(p) ?: return
        val now = System.currentTimeMillis()
        if (ParkTimerPlan.forgotten(s, now)) { stop(app, "scaduta da tempo"); return }
        val warnAt = warnAt(app, s)
        val due = ParkTimerPlan.due(s, now, warnAt)
        if (due != Due.NOTHING) {
            s = ParkTimerPlan.mark(s, due)
            save(p, s)
            alert(app, s, due)
        } else if (restore && !s.expired && !alertShown(app)) showStatus(app)
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        val at = ParkTimerPlan.next(s, warnAt(app, s))
        if (at == null) { am.cancel(alarmIntent(app)); return }
        val exact = exactAllowed(app)
        runCatching {
            if (exact) am.setAlarmClock(AlarmManager.AlarmClockInfo(at, dialogIntent(app)), alarmIntent(app))
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ParkTimerPlan.inexactTrigger(at, now), alarmIntent(app))
        }.onFailure { Diag.error("allarme della sosta", it) }
    }

    // ---- testi ----

    /** "18:30", o "gio 08:00" se e' un altro giorno. */
    fun clock(context: Context, at: Long): String =
        if (DateUtils.isToday(at)) android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(at))
        else DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY)

    fun duration(minutes: Long): String = when {
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0L -> "${minutes / 60} h"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }

    /** Conto alla rovescia della scheda: "1 h 12 min", "42 min", "4:05" negli ultimi 5 minuti, "Scaduta da 3 min". */
    fun countdown(s: Stay, now: Long): String {
        val left = s.end - now
        return when {
            left <= -MINUTE -> tr(R.string.parkt_expired_since, duration(ParkTimerPlan.minutes(left)))
            left <= 0 -> tr(R.string.parkt_expired)
            left < 5 * MINUTE -> { val sec = (left + 999) / 1000; "%d:%02d".format(sec / 60, sec % 60) }
            else -> duration(ParkTimerPlan.minutes(left))
        }
    }

    /** Colore del conto: bianco, ambra dal primo avviso, rosso a sosta scaduta. */
    fun color(context: Context, s: Stay, now: Long) = when {
        now >= s.end -> PhoneUi.CORAL
        now >= warnAt(context, s) -> PhoneUi.AMBER
        else -> PhoneUi.TEXT
    }

    /** "Almeno 12 min a piedi in linea d'aria (stima, posizione delle 18:02)", o null se la distanza non conta. */
    fun walkText(context: Context, s: Stay): String? =
        if (s.walkMin <= 0) null else tr(R.string.parkt_walk_estimate, s.walkMin, clock(context, s.walkAt))

    // ---- notifiche ----

    private fun dialogIntent(context: Context) = PendingIntent.getActivity(context, 1,
        Intent(context, ParkTimerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), FLAGS)

    private fun action(context: Context, @StringRes label: Int, intent: PendingIntent) =
        Notification.Action.Builder(null, context.getString(label), intent).build()

    /** Azione «Imposta la scadenza» per la notifica «Posizione dell'auto salvata». */
    fun setAction(context: Context): Notification.Action = action(context, R.string.parkt_set, dialogIntent(context))

    private fun builder(context: Context, channel: String): Notification.Builder {
        val b = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_parking)
            .setColor(WidgetCenterActivity.PARK_COLOR)
            .setContentIntent(dialogIntent(context))
            .addAction(action(context, R.string.parkt_extend, dialogIntent(context)))
        Parking.get(context)?.let { spot ->
            b.addAction(action(context, R.string.parkt_take_me, PendingIntent.getActivity(context, 0,
                Parking.walkIntent(context, spot), FLAGS)))
        }
        return b.addAction(action(context, R.string.parkt_back, PendingIntent.getBroadcast(context, 1,
            Intent(context, ParkTimerReceiver::class.java).setAction(ACTION_BACK), FLAGS)))
    }

    /** Notifica silenziosa col conto alla rovescia, per prolungare o togliere senza aprire l'app. */
    fun showStatus(context: Context) {
        val s = get(context)?.takeIf { it.end > System.currentTimeMillis() } ?: return
        if (!ServiceWatch.notificationsAllowed(context, Parking.CHANNEL)) return
        runCatching {
            val nm = Parking.channel(context)
            val until = context.getString(R.string.parkt_until, clock(context, s.end))
            nm.notify(STATUS_ID, builder(context, Parking.CHANNEL)
                .setContentTitle(until)
                .setContentText(if (s.warned) context.getString(R.string.parkt_reminder_only)
                    else context.getString(R.string.parkt_alert_at, clock(context, warnAt(context, s))))
                .setSubText(Parking.get(context)?.address)
                .setUsesChronometer(true).setChronometerCountDown(true).setShowWhen(true).setWhen(s.end)
                .setOnlyAlertOnce(true)
                .setTimeoutAfter(s.end - System.currentTimeMillis())
                .setCategory(Notification.CATEGORY_STATUS)
                .build())
        }.onFailure { Diag.error("notifica della sosta", it) }
    }

    /** L'ora dell'avviso e' cambiata: si riscrive la notifica, se non e' stata tolta. */
    private fun updateStatus(context: Context) {
        if (context.getSystemService(NotificationManager::class.java)?.activeNotifications?.any { it.id == STATUS_ID } == true) showStatus(context)
    }

    private fun alert(context: Context, s: Stay, due: Due) {
        val now = System.currentTimeMillis()
        val late = (now - if (due == Due.EXPIRY) s.end else warnAt(context, s)) / 1000
        Diag.log("Sosta: ${if (due == Due.EXPIRY) "scaduta" else "avviso prima della scadenza"} (ritardo $late s)")
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        channel(context, nm)
        nm.cancel(STATUS_ID)
        if (!notificationsAllowed(context)) { Diag.log("Sosta: notifiche spente, avviso non mostrato"); return }
        runCatching {
            val text = if (due == Due.EXPIRY) context.getString(R.string.parkt_expired_at, clock(context, s.end))
                else context.getString(R.string.parkt_left, duration(ParkTimerPlan.minutes(s.end - now)))
            val walk = walkText(context, s).takeIf { due == Due.WARNING && useWalk(context) }
            val b = builder(context, CHANNEL)
                .setContentTitle(if (due == Due.EXPIRY) context.getString(R.string.parkt_expired_title)
                    else context.getString(R.string.parkt_until, clock(context, s.end)))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(
                    listOfNotNull(text, walk, context.getString(R.string.parkt_reminder_only)).joinToString("\n")))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setShowWhen(true)
            if (due == Due.WARNING) b.setUsesChronometer(true).setChronometerCountDown(true).setWhen(s.end)
            // Via la precedente: aggiornandola alcuni telefoni non risuonano.
            nm.cancel(ALERT_ID)
            nm.notify(ALERT_ID, b.build())
            alertedAt = SystemClock.elapsedRealtime()
            if (mutedByPhone(context, nm)) ring(context)
        }.onFailure { Diag.error("avviso della sosta", it) }
    }

    /** Il canale dell'avviso. Nasce quando si imposta la sosta: vedi [mutedByPhone]. */
    private fun channel(context: Context, nm: NotificationManager) =
        nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.parkt_channel),
            NotificationManager.IMPORTANCE_HIGH).apply {
            description = context.getString(R.string.parkt_channel_desc)
            enableVibration(true)
        })

    /**
     * ColorOS toglie suono e vibrazione ai canali delle app installate fuori dal Play Store, poco dopo che sono nati
     * (visto il 23/12/2026 su Android 11): il promemoria arriverebbe in silenzio. Se al primo avviso il
     * canale e' gia' muto e' stato il telefono, e suona l'app. Dopo, se nelle impostazioni gli si
     * da' un suono o lo si abbassa, decide lui; un canale ammutolito piu' tardi l'ha voluto l'utente.
     */
    private fun mutedByPhone(context: Context, nm: NotificationManager): Boolean {
        val c = nm.getNotificationChannel(CHANNEL) ?: return false
        val p = LauncherPrefs.prefs(context)
        if (!p.contains(KEY_MUTED)) p.edit().putBoolean(KEY_MUTED, c.sound == null).apply()
        return p.getBoolean(KEY_MUTED, false) && c.sound == null && c.importance >= NotificationManager.IMPORTANCE_HIGH
    }

    /** Suono delle notifiche e vibrazione, secondo la suoneria del telefono; durante una telefonata vibra soltanto. */
    private fun ring(context: Context) {
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        val nm = context.getSystemService(NotificationManager::class.java)
        Diag.log("Sosta: suono dato dall'app, suoneria ${audio.ringerMode}, non disturbare ${nm?.currentInterruptionFilter}, audio ${audio.mode}")
        if (audio.ringerMode == AudioManager.RINGER_MODE_SILENT ||
            nm?.currentInterruptionFilter.let { it != null && it > NotificationManager.INTERRUPTION_FILTER_ALL }) return
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        runCatching {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)?.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 350, 200, 350), -1), attrs)
        }.onFailure { Diag.error("vibrazione della sosta", it) }
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL || audio.mode != AudioManager.MODE_NORMAL) return
        runCatching {
            val uri = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_NOTIFICATION)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ringtone = RingtoneManager.getRingtone(context, uri)?.also { it.audioAttributes = attrs; it.play() }
            if (ringtone?.isPlaying != true) Diag.log("Sosta: il suono delle notifiche non e' partito")
        }.onFailure { Diag.error("suono della sosta", it) }
    }

    /** Riferimento tenuto: senza, il suono puo' essere raccolto e fermarsi a meta'. */
    private var ringtone: Ringtone? = null

    private const val SEEN_MAX_AGE_MS = 5 * MINUTE
    private const val SPOT_MAX_AGE_MS = 12 * 60 * MINUTE
    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
}

/**
 * Allarme della sosta, «Sono tornato», e tutto cio' che puo' averlo fatto perdere: accensione,
 * aggiornamento dell'app, cambio di ora o fuso, permesso degli allarmi appena dato. Dopo
 * l'accensione conta il primo sblocco: prima le preferenze non si leggono.
 */
class ParkTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ParkTimer.ACTION_BACK -> ParkTimer.stop(context, "sono tornato")
            ParkTimer.ACTION_ALARM -> {
                ParkTimer.refresh(context)
                // A telefono addormentato il processore resta acceso finche' il suono non e' finito.
                val pending = goAsync()
                Handler(Looper.getMainLooper()).postDelayed({ pending.finish() }, 4_000L)
            }
            else -> {
                if (ParkTimer.get(context) != null) Diag.log("Sosta: allarmi rifatti (${intent.action?.substringAfterLast('.')})")
                ParkTimer.refresh(context, restore = true)
            }
        }
    }
}
