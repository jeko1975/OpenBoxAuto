package dev.openboxauto.obd

import android.content.Context
import dev.openboxauto.Diag
import java.io.File
import java.time.Instant
import java.time.ZoneId

/**
 * Storico della batteria per auto del garage: una riga di testo per accensione ([Ignition.encode]) in
 * obd_history/auto/battery/<id auto>.txt. Si aggiunge in fondo a ogni novita' e ogni minuto, con lo stesso
 * inizio: vale l'ultima riga di ogni accensione, cosi' se Android chiude l'app non si perde niente.
 * Le regole stanno in [BatteryTracker]; qui tutto gira sul thread di [ObdHistory].
 */
object BatteryHistory {
    const val KEY_ON = "obd_battery_history"
    private const val SAVE_MS = 60_000L
    /** Circa due anni. */
    private const val KEEP_DAYS = 730L

    fun enabled(context: Context) = ObdHistory.prefs(context).getBoolean(KEY_ON, true)
    fun setEnabled(context: Context, on: Boolean) {
        ObdHistory.prefs(context).edit().putBoolean(KEY_ON, on).apply()
        Diag.log("Storico della batteria: ${if (on) "acceso" else "spento"}")
    }

    private var tracker: BatteryTracker? = null
    private var key = ""
    private var simulated = false
    private var saved: Ignition? = null
    private var savedAt = 0L
    private val seen = HashMap<Int, Long>()
    private var adapterSeen = 0L

    /**
     * Prima dell'avviamento servono giri e tensione a ogni giro: la finestra e' di pochi secondi.
     * Dopo basta la lettura lenta degli avvisi ([ObdAlerts.watch]).
     */
    @Volatile
    var waitingStart = true
        private set

    internal fun onState(context: Context, s: Obd.State, sim: Boolean, clock: Long) {
        if (s.status != Obd.Status.CONNECTED && s.status != Obd.Status.NO_CAR) return
        // Con l'auto muta il telaio non si e' letto: vale l'auto in uso.
        val k = ObdHistory.carKey(context, sim)
        if (tracker == null || k != key || sim != simulated) {
            flush(context)
            key = k; simulated = sim; saved = null; savedAt = 0L
            seen.clear(); adapterSeen = 0L
            tracker = BatteryTracker(read(file(context, k, sim)).maxOfOrNull { it.lastOn } ?: 0L)
        }
        val t = tracker ?: return
        val events = ArrayList<Pair<Long, (Long) -> Unit>>()
        for (p in listOf(ObdPid.RPM, ObdPid.VOLTAGE, ObdPid.SPEED)) {
            val v = s.values[p.pid] ?: continue
            val at = s.readAt[p.pid] ?: continue
            if (at <= (seen[p.pid] ?: 0L)) continue
            seen[p.pid] = at
            events += at to { w ->
                when (p) {
                    ObdPid.RPM -> t.rpm(w, v)
                    ObdPid.VOLTAGE -> t.volts(VoltSource.ECU, w, v)
                    else -> t.speed(w, v)
                }
            }
        }
        val av = s.adapterVolts
        if (av != null && s.adapterVoltsAt > adapterSeen) {
            adapterSeen = s.adapterVoltsAt
            events += s.adapterVoltsAt to { w -> t.volts(VoltSource.ADAPTER, w, av) }
            if (s.status == Obd.Status.NO_CAR) events += s.adapterVoltsAt + 1 to { w -> t.mute(w) }
        }
        for ((at, feed) in events.sortedBy { it.first }) {
            val wall = at + clock
            if (t.startsNew(wall)) { flush(context); saved = null }
            feed(wall)
        }
        if (events.isEmpty()) return
        waitingStart = t.waitingStart(System.currentTimeMillis())
        val now = t.current() ?: return
        // Subito cio' che potrebbe non tornare piu' (riposo, avviamento, prima carica), il resto ogni minuto.
        val old = saved
        val news = old == null || old.start != now.start || old.firstOn != now.firstOn || old.offCharging != now.offCharging ||
            now.volts.any { (src, v) ->
                val o = old.volts[src]
                (o?.rest == null) != (v.rest == null) || o?.low != v.low || (o?.charge == null) != (v.charge == null)
            }
        if (news || System.currentTimeMillis() - savedAt >= SAVE_MS) flush(context)
    }

    private fun flush(context: Context) {
        val now = tracker?.current() ?: return
        if (now == saved) return
        // Un collegamento senza niente di misurato non e' un'accensione da ricordare (il motore acceso si': serve alla sosta).
        if (now.volts.isEmpty() && now.firstOn == 0L && !now.offCharging) return
        val f = file(context, key, simulated)
        f.parentFile?.mkdirs()
        f.appendText(now.encode() + "\n")
        if (saved == null) Diag.log("Batteria: accensione nello storico")
        saved = now
        savedAt = System.currentTimeMillis()
    }

    private fun file(context: Context, car: String, sim: Boolean) = File(ObdHistory.root(context, sim), "battery/$car.txt")

    /** Dal piu' vecchio, una per accensione; se le righe ripetute sono tante il file si riscrive. */
    private fun read(f: File): List<Ignition> {
        if (!f.exists()) return emptyList()
        val lines = f.readLines().filter { it.isNotBlank() }
        val all = parse(lines)
        val from = System.currentTimeMillis() - KEEP_DAYS * 86_400_000
        val kept = all.filter { it.start >= from }
        if (lines.size > kept.size * 2 + 50) {
            val tmp = File(f.path + ".tmp")
            tmp.writeText(kept.joinToString("") { it.encode() + "\n" })
            if (!tmp.renameTo(f)) tmp.delete()
        }
        return kept
    }

    internal fun parse(lines: List<String>): List<Ignition> =
        lines.mapNotNull { Ignition.decode(it) }.associateBy { it.start }.values.sortedBy { it.start }

    /** Legge lo storico di un'auto e lo passa a [done] sul thread di [ObdHistory]. */
    fun load(context: Context, car: String, sim: Boolean, done: (List<Ignition>) -> Unit) {
        val app = context.applicationContext
        ObdHistory.run("storico della batteria") {
            if (car == key && sim == simulated) flush(app)
            done(read(file(app, car, sim)))
        }
    }

    /** Cancella lo storico di un'auto (dopo la conferma nella schermata, o auto tolta dal garage). */
    fun clear(context: Context, car: String, sim: Boolean, done: () -> Unit = {}) {
        val app = context.applicationContext
        ObdHistory.run("storico della batteria") {
            if (car == key && sim == simulated) { tracker = null; saved = null }
            file(app, car, sim).delete()
            Diag.log("Batteria: storico cancellato")
            done()
        }
    }

    /** Solo prove: righe gia' pronte nello storico del simulatore. */
    internal fun seedSimulator(context: Context, list: List<Ignition>) {
        val app = context.applicationContext
        ObdHistory.run("storico della batteria") {
            if (simulated) { tracker = null; saved = null }
            val f = file(app, ObdHistory.SIM, true)
            f.parentFile?.mkdirs()
            f.writeText(list.joinToString("") { it.encode() + "\n" })
        }
    }

    fun dayOf(ms: Long): Long = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
}
