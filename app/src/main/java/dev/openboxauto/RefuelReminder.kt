package dev.openboxauto

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdPid
import dev.openboxauto.obd.ObdPrefs
import dev.openboxauto.obd.ObdSource
import kotlin.math.roundToInt

/**
 * Livelli del serbatoio in un viaggio, contro quello alla fine del viaggio prima ([before]). Il galleggiante si muove
 * con le curve e all'accensione puo' salire piano: vale la mediana di piu' letture, e si guarda solo l'inizio.
 */
class FuelLevelWatch(private val before: Double?) {
    private val last = ArrayDeque<Double>()
    private var count = 0
    private var found = false

    /** Si sa gia' se il livello e' salito: da qui in poi quello di adesso puo' prendere il posto di prima. */
    val settled: Boolean get() = found || count >= WINDOW

    /** Livello di adesso; null con troppo poche letture. */
    val level: Double? get() = if (last.size < MEDIAN) null else last.sorted()[MEDIAN / 2]

    /** Una lettura in percentuale; true, una volta sola, se da prima e' salito molto. */
    fun add(pct: Double): Boolean {
        if (pct <= 0 || pct > 100) return false // zero lo da' anche chi il livello non ce l'ha
        count++
        last.addLast(pct)
        if (last.size > MEDIAN) last.removeFirst()
        val now = level
        if (settled || before == null || now == null || now - before < RISE) return false
        found = true
        return true
    }

    companion object {
        /** Punti percentuali: meno di cosi' puo' essere un parcheggio in pendenza. */
        const val RISE = 15.0
        private const val MEDIAN = 5
        private const val WINDOW = 15
    }
}

/**
 * «Hai fatto rifornimento?»: se fra due viaggi il livello letto dall'OBD e' salito molto e nel registro non c'e' niente,
 * a viaggio finito (auto scollegata, quindi fermi) una notifica apre il rifornimento da scrivere. Spento di base; col
 * simulatore non guarda niente.
 */
object RefuelReminder {
    const val KEY_ON = "refuel_ask"
    /** Solo prove: vale anche col simulatore, come la correzione della stima. */
    const val KEY_TEST = "refuel_test"
    /** Livello alla fine dell'ultimo viaggio, per auto: stato, fuori dal backup come la domanda in sospeso. */
    const val LEVEL_PREFIX = "refuel_level_"
    const val KEY_PENDING = "refuel_pending"

    private const val CHANNEL = "refuel"
    private const val ID = 7320
    /** I valori lenti si rileggono ogni 10-15 s: piu' spesso sarebbe sempre lo stesso. */
    private const val EVERY_MS = 10_000L
    private const val SAVE_MS = 60_000L

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ON, false)

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ON, on).apply()
        Diag.log("Rifornimenti: promemoria ${if (on) "acceso" else "spento"}")
    }

    /** I dati dell'adattatore sono di un'auto vera (o di una prova). */
    fun real(context: Context): Boolean =
        (ObdPrefs.source(context).kind != ObdSource.Kind.SIMULATOR && DrivingPrefs.simulatedKmh(context) < 0) || prefs(context).getBoolean(KEY_TEST, false)

    // ---- la domanda in sospeso ----

    /** Un rifornimento visto dal livello e non ancora scritto: [at] e' l'inizio del viaggio in cui si e' visto. */
    data class Pending(val carId: String, val at: Long, val km: Double?, val kmGuess: Boolean, val before: Int, val after: Int,
                       /** La notifica c'e' gia' stata: resta solo nella pagina dei rifornimenti. */
                       val asked: Boolean = false) {
        fun encode() = listOf(1, carId, at, km ?: "", kmGuess, before, after, asked).joinToString(";")

        companion object {
            fun decode(s: String?): Pending? = runCatching {
                val p = s!!.split(";")
                Pending(p[1], p[2].toLong(), p[3].toDoubleOrNull(), p[4].toBoolean(), p[5].toInt(), p[6].toInt(), p[7].toBoolean()).takeIf { p[0] == "1" }
            }.getOrNull()
        }
    }

    fun pending(context: Context, carId: String): Pending? = Pending.decode(prefs(context).getString(KEY_PENDING, null))?.takeIf { it.carId == carId }

    /** Scritto, o l'utente dice di no. */
    fun dismiss(context: Context) {
        prefs(context).edit().remove(KEY_PENDING).apply()
        context.getSystemService(NotificationManager::class.java)?.cancel(ID)
    }

    fun forget(context: Context, carId: String) {
        prefs(context).edit().remove(LEVEL_PREFIX + carId).apply()
        if (pending(context, carId) != null) dismiss(context)
    }

    // ---- durante il viaggio (da MotionMonitor, thread principale) ----

    private var watch: FuelLevelWatch? = null
    private var car = ""
    private var startWall = 0L
    private var beforeAt = 0L
    private var before = 0.0
    private var nextAt = 0L
    private var savedAt = 0L

    fun onSessionStart() { watch = null; car = ""; startWall = System.currentTimeMillis(); nextAt = 0L; savedAt = 0L }

    fun onObd(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (now < nextAt || !enabled(context)) return
        val s = Obd.state
        val pct = s.values[ObdPid.FUEL.pid]?.takeIf { s.status == Obd.Status.CONNECTED } ?: return
        nextAt = now + EVERY_MS
        onLevel(context, pct, now)
    }

    internal fun onLevel(context: Context, pct: Double, now: Long) {
        if (!real(context)) return
        val c = Garage.current(context)?.takeIf(Refuels::fits) ?: return
        if (c.id != car) { // anche quando il telaio dice che l'auto e' un'altra
            car = c.id
            val old = prefs(context).getString(LEVEL_PREFIX + car, null)?.split(";")
            before = old?.getOrNull(0)?.toDoubleOrNull() ?: 0.0
            beforeAt = old?.getOrNull(1)?.toLongOrNull() ?: 0L
            watch = FuelLevelWatch(before.takeIf { beforeAt > 0 })
        }
        val w = watch ?: return
        if (w.add(pct)) {
            val km = CarKm.of(context, car)
            val p = Pending(car, startWall, km?.km, km?.origin == CarKm.Origin.ESTIMATE, before.roundToInt(), w.level!!.roundToInt())
            if (!written(context, p, beforeAt)) prefs(context).edit().putString(KEY_PENDING, p.encode()).apply()
            Diag.log("Rifornimenti: livello dal ${p.before} % al ${p.after} % fra due viaggi")
        }
        if (w.settled && now - savedAt >= SAVE_MS) saveLevel(context, now)
    }

    private fun saveLevel(context: Context, now: Long) {
        val l = watch?.level ?: return
        savedAt = now
        prefs(context).edit().putString(LEVEL_PREFIX + car, "$l;${System.currentTimeMillis()}").apply()
    }

    /** Nel registro c'e' gia', fatto dopo [since]. */
    private fun written(context: Context, p: Pending, since: Long) = Refuels.load(context, p.carId).any { it.at >= since && it.at <= p.at + 86_400_000L }

    /** Auto scollegata: si chiede adesso. */
    fun onSessionStop(context: Context) {
        saveLevel(context, SystemClock.elapsedRealtime())
        watch = null
        if (!enabled(context)) return
        val p = Pending.decode(prefs(context).getString(KEY_PENDING, null)) ?: return
        if (p.asked) return
        val c = Garage.get(context, p.carId)
        if (c == null || written(context, p, p.at)) return dismiss(context)
        notify(context, c, p)
        prefs(context).edit().putString(KEY_PENDING, p.copy(asked = true).encode()).apply()
    }

    private fun notify(context: Context, c: Garage.Car, p: Pending) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.refuel_title), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.refuel_ask_on)
            })
        }
        if (!ServiceWatch.notificationsAllowed(context, CHANNEL)) {
            Diag.log("Rifornimenti: domanda non mostrata, notifiche di OpenBoxAuto spente")
            return
        }
        nm.notify(ID, Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_fuel)
            .setColor(PhoneUi.BLUE)
            .setContentTitle(context.getString(R.string.refuel_ask_title))
            .setContentText(context.getString(R.string.refuel_ask_text, p.before, p.after))
            .setContentIntent(PendingIntent.getActivity(context, ID, RefuelActivity.intent(context, c.id, ask = true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .build())
    }
}
