package dev.openboxauto.obd

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.openboxauto.Diag
import dev.openboxauto.OpenBoxApp
import dev.openboxauto.R
import dev.openboxauto.tr

/**
 * Collegamento all'adattatore OBD e lettura dei valori, per la scheda «OBD» e i dettagli.
 *
 * Gira solo mentre serve: chi mostra i dati chiama [acquire] (la scheda quando e' visibile,
 * i dettagli, la configurazione sul telefono aperta) e [release] quando non li mostra piu'.
 * Senza nessuno il collegamento si chiude dopo [GRACE_MS] (cosi' un ritorno veloce ai widget
 * non lo rifa' da capo). Finche' qualcuno lo vuole si ricollega da solo: auto collegata e
 * cruscotto aperto = adattatore collegato. Un thread solo, con pause fra un giro e l'altro.
 */
object Obd {

    enum class Status {
        /** Nessuno guarda i dati: scollegato. */
        IDLE,
        /** Nessun adattatore scelto. */
        NOT_SET,
        NO_PERMISSION,
        BT_OFF,
        CONNECTING,
        /** Adattatore pronto, ricerca del protocollo dell'auto. */
        SEARCHING,
        CONNECTED,
        /** L'adattatore risponde, l'auto no (quadro spento?). */
        NO_CAR,
        /** Adattatore non raggiungibile o muto: si riprova. */
        ERROR,
    }

    data class State(
        val status: Status = Status.IDLE,
        /** Nome dell'adattatore scelto. */
        val device: String = "",
        /** Versione dichiarata dall'ELM327. */
        val adapter: String = "",
        val protocol: String = "",
        /** PID supportati dall'auto (null = non ancora letti). */
        val supported: Set<Int>? = null,
        val values: Map<Int, Double> = emptyMap(),
        /** Spia del motore (PID 01), null se non letta. */
        val mil: Boolean? = null,
        /** Codici memorizzati (mode 03), null se non letti. */
        val dtcs: List<String>? = null,
        val dtcReading: Boolean = false,
        val dtcFailed: Boolean = false,
        val error: String = "",
    )

    @Volatile
    var state = State()
        private set

    private const val GRACE_MS = 30_000L
    private const val PERIOD_MS = 1000L

    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<() -> Unit>()
    /** Chi guarda i dati -> vuole tutti i valori (dettagli) o solo quelli della scheda. */
    private val users = mutableMapOf<String, Boolean>()
    private val lock = Object()
    @Volatile private var generation = 0
    @Volatile private var worker: Thread? = null
    @Volatile private var transport: ObdTransport? = null
    @Volatile private var dtcRequested = false
    @Volatile private var sourceKey = ""

    fun addListener(l: () -> Unit) = synchronized(listeners) { listeners += l }
    fun removeListener(l: () -> Unit) = synchronized(listeners) { listeners -= l }

    /** [tag] mostra i dati; [all] = tutti i valori supportati, non solo quelli della scheda. */
    fun acquire(tag: String, all: Boolean = false) {
        main.removeCallbacks(stopLater)
        synchronized(users) { users[tag] = all }
        synchronized(lock) {
            if (worker == null) start()
            lock.notifyAll() // dai dettagli: tutti i valori subito
        }
    }

    fun release(tag: String) {
        val empty = synchronized(users) { users.remove(tag); users.isEmpty() }
        if (empty) {
            main.removeCallbacks(stopLater)
            main.postDelayed(stopLater, GRACE_MS)
        }
    }

    private val wantsAll: Boolean get() = synchronized(users) { users.values.any { it } }

    /** Rilegge spia e codici di errore (sola lettura, mode 03) al prossimo giro. */
    fun requestDtcs() {
        dtcRequested = true
        publish(state.copy(dtcReading = true, dtcFailed = false))
        synchronized(lock) { lock.notifyAll() }
    }

    /** Adattatore cambiato nella configurazione: si ricollega al nuovo. */
    fun sourceChanged() {
        synchronized(lock) {
            if (worker == null) {
                publish(State())
                return
            }
            runCatching { transport?.close() }
            lock.notifyAll()
        }
    }

    private val stopLater = Runnable {
        if (synchronized(users) { users.isNotEmpty() }) return@Runnable
        synchronized(lock) {
            generation++
            worker?.interrupt()
            worker = null
            runCatching { transport?.close() }
            lock.notifyAll()
        }
        Diag.log("OBD: nessuno guarda i dati, scollegato")
        publish(State())
    }

    private fun start() {
        val gen = ++generation
        worker = Thread({ runLoop(gen) }, "OBD").apply { isDaemon = true; start() }
    }

    private fun alive(gen: Int) = gen == generation

    /** Pausa interrompibile da [sourceChanged], [requestDtcs] e dall'arresto. */
    private fun nap(gen: Int, ms: Long) {
        if (ms <= 0 || !alive(gen)) return
        synchronized(lock) { runCatching { lock.wait(ms) } }
    }

    private fun runLoop(gen: Int) {
        val context = OpenBoxApp.instance
        var backoff = 2000L
        while (alive(gen)) {
            val source = ObdPrefs.source(context)
            sourceKey = source.key
            val name = if (source.kind == ObdSource.Kind.SIMULATOR) tr(R.string.obd_simulator) else ObdPrefs.sourceName(context)
            val t = source.transport(context)
            if (t == null) {
                publish(gen, State(Status.NOT_SET))
                nap(gen, 5000)
                continue
            }
            try {
                publish(gen, State(Status.CONNECTING, device = name))
                synchronized(lock) {
                    if (!alive(gen)) return
                    transport = t
                }
                t.open()
                val elm = Elm327(t)
                elm.init()
                publish(gen, State(Status.SEARCHING, device = name, adapter = elm.version))
                val supported = try { elm.supportedPids() } catch (e: Elm327.NoCarException) { emptySet() }
                if (supported.isEmpty()) {
                    publish(gen, State(Status.NO_CAR, device = name, adapter = elm.version))
                    t.close()
                    nap(gen, 10_000)
                    continue
                }
                Diag.log("OBD: collegato a $name (${elm.version}, protocollo ${elm.protocol}), PID: " +
                    supported.filter { ObdPid.of(it) != null }.joinToString(" ") { "%02X".format(it) })
                var s = State(Status.CONNECTED, device = name, adapter = elm.version, protocol = elm.protocol, supported = supported)
                publish(gen, s)
                backoff = 2000L
                if (wantsAll) dtcRequested = true
                while (alive(gen) && ObdPrefs.source(context).key == sourceKey) {
                    val t0 = SystemClock.elapsedRealtime()
                    if (dtcRequested) {
                        dtcRequested = false
                        s = readDtcs(elm, s)
                        publish(gen, s)
                    }
                    val wanted = if (wantsAll) ObdPid.entries else ObdPrefs.values(context)
                    val values = s.values.toMutableMap()
                    for (p in wanted) {
                        if (p.pid !in supported || !alive(gen)) continue
                        val v = elm.read(p)
                        if (v == null) values.remove(p.pid) else values[p.pid] = v
                    }
                    s = state.copy(values = values).takeIf { it.status == Status.CONNECTED } ?: s.copy(values = values)
                    publish(gen, s)
                    nap(gen, PERIOD_MS - (SystemClock.elapsedRealtime() - t0))
                }
            } catch (e: InterruptedException) {
                return
            } catch (e: ObdPermissionException) {
                publish(gen, State(Status.NO_PERMISSION, device = name))
                nap(gen, 5000)
            } catch (e: ObdBluetoothOffException) {
                publish(gen, State(Status.BT_OFF, device = name))
                nap(gen, 5000)
            } catch (e: Elm327.NoCarException) {
                publish(gen, State(Status.NO_CAR, device = name))
                nap(gen, 10_000)
            } catch (e: Exception) {
                if (!alive(gen)) return
                // Cambio di adattatore: il canale chiuso apposta non e' un errore.
                if (ObdPrefs.source(context).key != sourceKey) continue
                Diag.log("OBD: ${e.javaClass.simpleName}: ${e.message}; riprovo fra ${backoff / 1000} s")
                publish(gen, State(Status.ERROR, device = name, error = e.message.orEmpty()))
                nap(gen, backoff)
                backoff = (backoff * 2).coerceAtMost(30_000L)
            } finally {
                runCatching { t.close() }
                synchronized(lock) { if (transport === t) transport = null }
            }
        }
    }

    /** Spia (PID 01, se c'e') e codici memorizzati (mode 03). Mai il mode 04: non si cancella nulla. */
    private fun readDtcs(elm: Elm327, s: State): State = try {
        val mil = if (s.supported?.contains(ObdPid.MONITOR_STATUS) == true) elm.monitorStatus()?.first else null
        val codes = elm.readDtcs()
        Diag.log("OBD: codici di errore ${if (codes.isEmpty()) "nessuno" else codes.joinToString(" ")}, spia ${mil ?: "?"}")
        state.copy(mil = mil, dtcs = codes, dtcReading = false, dtcFailed = false)
    } catch (e: Elm327.NoCarException) {
        throw e
    } catch (e: java.io.IOException) {
        Diag.log("OBD: lettura dei codici non riuscita: ${e.message}")
        state.copy(dtcReading = false, dtcFailed = true)
    }

    /** Dal thread [gen]: niente se nel frattempo e' stato fermato (o ne e' partito un altro). */
    private fun publish(gen: Int, s: State) {
        if (alive(gen)) publish(s)
    }

    private fun publish(s: State) {
        val old = state
        state = s
        if (old.status != s.status && s.status != Status.CONNECTED) Diag.log("OBD: stato ${s.status}${if (s.device.isNotEmpty()) " (${s.device})" else ""}")
        val copy = synchronized(listeners) { listeners.toList() }
        main.post { copy.forEach { runCatching { it() }.onFailure { e -> Diag.error("scheda OBD", e) } } }
    }
}
