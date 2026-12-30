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
 * i dettagli, la configurazione sul telefono aperta, e per la velocita' ([speedKmh]) tutta la
 * sessione dell'auto con un adattatore scelto) e [release] quando non li mostra piu'.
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
        /** Adattatore Wi-Fi, e il telefono non e' sulla sua rete. */
        WIFI_OFF,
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
        /** Tipo di carburante dichiarato dall'auto (PID 51, codice SAE), null se non lo da'. */
        val fuelType: Int? = null,
        /** Codici memorizzati (mode 03), null se non letti o se l'auto non li da' (il motivo in [diag]). */
        val dtcs: List<String>? = null,
        val dtcReading: Boolean = false,
        val dtcFailed: Boolean = false,
        /** Cancellazione dei codici chiesta dal cruscotto a tutto schermo. */
        val clear: Clear = Clear.NONE,
        val error: String = "",
        /** Quando si e' letto ogni valore (elapsedRealtime): gli avvisi contano solo letture nuove. */
        val readAt: Map<Int, Long> = emptyMap(),
        /** Quanti codici dichiara la centralina (PID 01), null se non letto. */
        val dtcCount: Int? = null,
        /** Diagnosi completa ([requestDiagnosis]), null se non chiesta; si riempie una parte alla volta. */
        val diag: Diagnosis? = null,
        val diagReading: Boolean = false,
        /** In corso la lettura dei test interni (mode 06), la piu' lunga. */
        val testsReading: Boolean = false,
        /** Diagnosi di tutte le centraline ([requestScan]), null se non chiesta. */
        val scan: EcuScan? = null,
        /** Celle della batteria una per una ([requestCells]), null se non chieste. */
        val cells: CellScan? = null,
        /** Tensione misurata dall'adattatore (ATRV) e quando: a ogni collegamento, poi solo se manca il PID 42. */
        val adapterVolts: Double? = null,
        val adapterVoltsAt: Long = 0L,
        /** Sorgente ([ObdSource.key]) da cui vengono i valori: lo storico non deve mescolare auto e simulatore. */
        val source: String = "",
    )

    /**
     * Letture lente per gli avvisi alla guida ([ObdAlerts]): i gruppi di [steps] a turno, uno ogni
     * [WATCH_STEP_MS], cosi' un giro ha al massimo una o due richieste in piu' e la velocita' non
     * rallenta; con [faults] ogni tanto spia e numero di codici, e i codici solo se cambiano.
     */
    class Watch(val steps: List<Set<ObdPid>>, val faults: Boolean)

    /** Volt di ogni cella, per numero; vuoto se l'auto non li da'. */
    class CellScan(val running: Boolean, val volts: Map<Int, Double> = emptyMap(), val at: Long = 0)

    enum class Clear { NONE, RUNNING, DONE, REFUSED, FAILED }

    @Volatile
    var state = State()
        private set

    /** Adattatore che a piu' valori insieme non ha risposto: con lui uno per volta. */
    private var apart = ""
    private const val GRACE_MS = 30_000L
    private const val PERIOD_MS = 1000L
    /** Col cruscotto a tutto schermo: un giro dopo l'altro, con una pausa breve. */
    private const val LIVE_PERIOD_MS = 120L
    /** Col cruscotto: la tensione chiesta all'adattatore una volta ogni tanti giri. */
    private const val SLOW_EVERY = 6
    /** I valori lenti (temperature, sonde, contatori) a turno, pochi per giro: le auto recenti ne danno decine e le lancette aspetterebbero. */
    private const val SLOW_PER_ROUND = 3
    /** Senza lancette ce ne stanno di piu': fino a questo tempo dall'inizio del giro. */
    private const val SLOW_MS = 600L
    /** Giri oltre i quali il motore non e' al minimo: niente cancellazione dei codici. */
    private const val CLEAR_MAX_RPM = 1100.0
    private const val WATCH_STEP_MS = 2000L
    private const val ONE_BY_ONE_MS = 600_000L
    /** Oltre questo tempo dall'inizio del giro niente letture in piu': il giro resta di un secondo. */
    private const val SPARE_MS = 600L
    /** Spia e numero di codici per gli avvisi. */
    private const val FAULTS_MS = 30_000L
    /** Ogni tanto i codici si rileggono comunque: spia e numero possono non cambiare (un codice al
     *  posto di un altro, o di una centralina diversa da quella che risponde al PID 01). */
    private const val FAULTS_ALL_MS = 5 * 60_000L
    /** Durante la diagnosi: ogni quanto rileggere velocita' e giri. */
    private const val BREATHE_MS = 400L
    private const val SCAN_MAX_KMH = 5.0
    private const val SCAN_CHUNK = 8

    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<() -> Unit>()
    /** Chi guarda i dati -> vuole tutti i valori (dettagli) o solo quelli della scheda. */
    private val users = mutableMapOf<String, Boolean>()
    /** Valori che qualcuno vuole oltre a quelli della scheda (la velocita' per il movimento). */
    private val extras = mutableMapOf<String, Set<ObdPid>>()
    /** Chi mostra le lancette: vuole i valori veloci il piu' spesso possibile. */
    private val live = mutableSetOf<String>()
    private val watches = mutableMapOf<String, Watch>()
    /** Quando si e' letta l'ultima volta la velocita' (elapsedRealtime). */
    @Volatile private var speedAt = 0L
    /** Velocita' piu' vecchia di cosi': adattatore muto, non vale piu'. */
    private const val SPEED_FRESH_MS = 3000L
    private val lock = Object()
    @Volatile private var generation = 0
    @Volatile private var worker: Thread? = null
    @Volatile private var transport: ObdTransport? = null
    @Volatile private var dtcRequested = false
    @Volatile private var clearRequested = false
    @Volatile private var diagRequested = false
    @Volatile private var testsRequested = false
    @Volatile private var scanRequested = false
    @Volatile private var cellsRequested = false
    @Volatile private var sourceKey = ""
    /** Anelli di valori da leggere nel tempo che avanza ([readSpare]); vuoto = nessuna registrazione. */
    @Volatile var spare: List<List<ObdPid>> = emptyList()
    private var spareRound = 0
    /** Dati PSA: valori lenti, pochi alla volta, cosi' la velocita' non aspetta. */
    private const val PSA_STEP_MS = 2000L
    private const val PSA_PER_STEP = 3
    /** Ogni quanto rileggere i dati PSA che vanno solo nel registro ([Psa.TRIP_LOG]). */
    private const val PSA_LOG_MS = 5 * 60_000L
    /** Batteria delle elettriche: una centralina per volta. */
    private const val EV_STEP_MS = 1000L
    /** Cambio, gomme ed energia: cambiano piano. */
    private const val MORE_STEP_MS = 5000L
    /** Meno celle di cosi' non sono una batteria di trazione. */
    private const val MIN_CELLS = 8
    /** Adattatore che con le letture [Ev] o [Ecus] non torna a quelle standard: con lui non si riprova. */
    private var evRefusedBy = ""
    /** Adattatore ([ObdSource.key]) che dopo le letture PSA non torna a quelle standard: con lui non si riprova. */
    private var psaRefusedBy = ""
    /** Adattatore con cui neanche i protocolli uno per uno hanno trovato l'auto: non si riprova a ogni giro. */
    private var oneByOneFailed = ""
    private var oneByOneAt = 0L
    /** Da qui in su l'alternatore carica: il motore gira. */
    private const val CHARGING_VOLTS = 13.2
    /** Auto riconosciuta dal telaio in questo collegamento: cambiare auto nel garage non le da' i guasti di questa. */
    private var linkCar = ""

    fun addListener(l: () -> Unit) = synchronized(listeners) { listeners += l }
    fun removeListener(l: () -> Unit) = synchronized(listeners) { listeners -= l }

    /**
     * [tag] mostra i dati; [all] = tutti i valori supportati, non solo quelli della scheda;
     * [pids] = valori che servono a [tag] anche se la scheda non li mostra; [fast] = lancette:
     * i valori veloci ([ObdPid.FAST]) a ogni giro, senza la pausa di un secondo; [watch] = letture
     * lente degli avvisi.
     */
    fun acquire(tag: String, all: Boolean = false, pids: Set<ObdPid> = emptySet(), fast: Boolean = false, watch: Watch? = null) {
        main.removeCallbacks(stopLater)
        synchronized(users) {
            users[tag] = all; extras[tag] = pids; if (fast) live += tag else live -= tag
            if (watch != null) watches[tag] = watch else watches -= tag
        }
        synchronized(lock) {
            if (worker == null) start()
            lock.notifyAll() // dai dettagli: tutti i valori subito
        }
    }

    fun release(tag: String) {
        val empty = synchronized(users) { users.remove(tag); extras.remove(tag); live.remove(tag); watches.remove(tag); users.isEmpty() }
        if (empty) {
            main.removeCallbacks(stopLater)
            main.postDelayed(stopLater, GRACE_MS)
        }
    }

    private val wantsAll: Boolean get() = synchronized(users) { users.values.any { it } }

    private val wantsFast: Boolean get() = synchronized(users) { live.isNotEmpty() }

    private val watch: Watch? get() = synchronized(users) {
        // Le letture a turno sono solo degli avvisi; i codici li puo' volere anche la registrazione.
        if (watches.isEmpty()) null
        else Watch(watches.values.firstOrNull { it.steps.isNotEmpty() }?.steps.orEmpty(), watches.values.any { it.faults })
    }

    private val extraPids: Set<ObdPid> get() = synchronized(users) { extras.values.flatten().toSet() }

    /** C'e' un adattatore scelto (anche il simulatore delle prove). */
    fun configured(context: android.content.Context): Boolean =
        ObdPrefs.source(context).kind != ObdSource.Kind.NONE

    /**
     * Velocita' dell'auto in km/h letta dall'OBD, se l'adattatore e' collegato e l'ha letta da
     * poco; null altrimenti (allora vale il GPS). Precisa anche in galleria e a bassa velocita'.
     */
    fun speedKmh(): Double? {
        val s = state
        if (s.status != Status.CONNECTED) return null
        if (SystemClock.elapsedRealtime() - speedAt > SPEED_FRESH_MS) return null
        return s.values[ObdPid.SPEED.pid]
    }

    /** Rilegge spia e codici di errore (sola lettura, mode 03) al prossimo giro. */
    fun requestDtcs() {
        dtcRequested = true
        publish(state.copy(dtcReading = true, dtcFailed = false))
        synchronized(lock) { lock.notifyAll() }
    }

    /**
     * Legge la diagnosi al prossimo giro: codici in attesa e permanenti, dati salvati al momento
     * del guasto, controlli sulle emissioni; con [tests] solo i test interni (mode 06, molte
     * richieste). Tutto in sola lettura e solo a richiesta: sono letture lente, quindi fra una
     * richiesta e l'altra si continuano a leggere velocita' e giri.
     */
    fun requestDiagnosis(tests: Boolean = false) {
        if (state.status != Status.CONNECTED) return
        if (tests) testsRequested = true else diagRequested = true
        publish(if (tests) state.copy(testsReading = true) else state.copy(diagReading = true))
        synchronized(lock) { lock.notifyAll() }
    }

    /** Interroga tutte le centraline al prossimo giro, ad auto ferma; [stop] = basta cosi', si tiene quello che si e' trovato. */
    fun requestScan(stop: Boolean = false) {
        if (stop) { scanRequested = false; return }
        if (state.status != Status.CONNECTED || state.scan?.running == true) return
        scanRequested = true
        publish(state.copy(scan = EcuScan(0)))
        synchronized(lock) { lock.notifyAll() }
    }

    /** Legge le celle della batteria una per una al prossimo giro. */
    fun requestCells() {
        if (state.status != Status.CONNECTED || state.cells?.running == true) return
        cellsRequested = true
        publish(state.copy(cells = CellScan(true)))
        synchronized(lock) { lock.notifyAll() }
    }

    /**
     * Cancella codici e spia (mode 04) al prossimo giro: solo dal pulsante del cruscotto, dopo
     * la doppia conferma. Il worker rilegge velocita' e giri e rifiuta se l'auto si muove o il
     * motore e' su di giri; prima di cancellare scrive i codici nel registro.
     */
    fun requestClear() {
        if (state.status != Status.CONNECTED) {
            publish(state.copy(clear = Clear.FAILED))
            return
        }
        clearRequested = true
        publish(state.copy(clear = Clear.RUNNING))
        synchronized(lock) { lock.notifyAll() }
    }

    private class Raw(val cmd: String, val done: (List<String>?) -> Unit)
    @Volatile private var raw: Raw? = null

    /** Una richiesta scritta a mano ([Elm327.ReadOnly.typed]); [done] sul thread principale con le righe come arrivano, null se non risponde. */
    fun request(cmd: String, done: (List<String>?) -> Unit) {
        require(Elm327.ReadOnly.typed(cmd)) { cmd }
        if (state.status != Status.CONNECTED) return done(null)
        raw = Raw(cmd, done)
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

    /** Riprova adesso, senza aspettare la fine della pausa fra un tentativo e l'altro. */
    fun retry() = synchronized(lock) { lock.notifyAll() }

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
            val evNamed = evNamed(context, source)
            if (source.kind == ObdSource.Kind.SIMULATOR) SimulatorTransport.evCar = evNamed
            val t = source.transport(context)
            if (t == null) {
                publish(gen, State(Status.NOT_SET))
                nap(gen, 5000)
                continue
            }
            try {
                // Senza il Wi-Fi dell'adattatore si guarda ogni 5 s: lo stato resta quello, se no la
                // scritta lampeggia e il registro si riempie.
                if (state.status != Status.WIFI_OFF || state.device != name) publish(gen, State(Status.CONNECTING, device = name))
                synchronized(lock) {
                    if (!alive(gen)) return
                    transport = t
                }
                t.open()
                val elm = Elm327(t)
                elm.init()
                val restVolts = if (BatteryHistory.enabled(context)) elm.adapterVolts() else null
                val restAt = SystemClock.elapsedRealtime()
                publish(gen, State(Status.SEARCHING, device = name, adapter = elm.version))
                var silence: java.io.IOException? = null
                var supported = try { elm.supportedPids() } catch (e: Elm327.NoCarException) { emptySet() } catch (e: java.io.IOException) { silence = e; emptySet() }
                if (supported.isEmpty() && (restVolts ?: elm.adapterVolts() ?: CHARGING_VOLTS) >= CHARGING_VOLTS && (source.key != oneByOneFailed || SystemClock.elapsedRealtime() - oneByOneAt > ONE_BY_ONE_MS)) {
                    // Motore acceso e auto muta: la ricerca automatica di alcuni cloni sbaglia. E' lunga: ogni dieci minuti.
                    supported = elm.supportedPidsOneByOne()
                    Diag.log("OBD: protocolli provati uno per uno: ${if (supported.isEmpty()) "nessuno risponde" else elm.protocol}")
                    if (supported.isEmpty()) { oneByOneFailed = source.key; oneByOneAt = SystemClock.elapsedRealtime() }
                }
                // L'auto delle prove (evTest) non e' quella del garage: il suo nome lo dice la tabella.
                if (apart == source.key) elm.together = false
                val evSure = SimulatorTransport.evTest?.takeIf { it === evNamed }?.let { 'm' !in it.flags } ?: (Ev.surely(ObdVehicle.effectiveMake(context), ObdVehicle.model(context)) ||
                    dev.openboxauto.Garage.current(context)?.fuel == dev.openboxauto.Refuels.ELECTRIC)
                if (supported.isEmpty() && !evSure) silence?.let { throw it }
                val evCar = evNamed.takeIf { evRefusedBy != source.key }
                var ev = emptyMap<Int, Double>()
                var evKm: Double? = null
                var evReads = emptyList<List<Ev.Read>>()
                fun keep(p: EvFound) { ev = p.values; evKm = p.km; evReads = p.reads.groupBy { it.address }.values.toList() }
                if (supported.isEmpty() && evCar != null && evSure && elm.choose(if (evCar.reads[0].address.wide) '7' else '6')) {
                    // Molte elettriche non rispondono alle richieste standard: ci sono se risponde la batteria.
                    keep(probeEv(elm, source, evCar, speed = true, sure = true))
                }
                if (supported.isEmpty() && ev.isEmpty()) {
                    publish(gen, State(Status.NO_CAR, device = name, adapter = elm.version, adapterVolts = restVolts, adapterVoltsAt = restAt, source = source.key))
                    t.close()
                    nap(gen, 10_000)
                    continue
                }
                Diag.log("OBD: collegato a $name (${elm.version}, protocollo ${elm.protocol}), PID: " +
                    supported.sorted().joinToString(" ") { "%02X".format(it) })
                linkCar = ""
                FaultHistory.onLink()
                readVin(context, elm, source)
                val fuelType = if (ObdPid.FUEL_TYPE in supported) try { elm.readByte(ObdPid.FUEL_TYPE) } catch (e: java.io.IOException) { null } else null
                if (fuelType != null) Diag.log("OBD: tipo di carburante dell'auto $fuelType")
                val psa = probePsa(context, elm, source, supported)
                val evSpeed = ObdPid.SPEED.pid !in supported
                // La tabella dell'auto e, se non risponde nessuno, il PID 9A di quelle che lo dichiarano.
                if (supported.isNotEmpty() && evCar != null) for (c in listOfNotNull(evCar.takeIf { it !== Ev.ANY }, Ev.ANY.takeIf { Ev.HYBRID_PID in supported })) {
                    if (ev.isEmpty()) keep(probeEv(elm, source, c, evSpeed, evSure || Ev.electrified(fuelType) || fuelType == null && c.unproved))
                }
                if (evCar != null) Diag.log("OBD: batteria di trazione: " + ev.keys.mapNotNull { ObdPid.of(it)?.name }.joinToString(" ").ifEmpty { "nessun dato" })
                // Cambio, gomme ed energia si cercano a collegamento fatto, una centralina per giro: i valori soliti non aspettano.
                val others = if (evRefusedBy == source.key) emptyList() else Ev.others(ObdVehicle.effectiveMake(context), ObdVehicle.model(context))
                if (source.kind == ObdSource.Kind.SIMULATOR) SimulatorTransport.more = others
                val todo = others.groupBy { it.address }.values.toMutableList()
                val more = mutableListOf<List<Ev.Read>>()
                var moreRound = 0
                var moreAt = 0L
                var evRound = 0
                var evAt = 0L
                val psaAt0 = SystemClock.elapsedRealtime()
                val km = psa[ObdPid.PSA_ODOMETER.pid] ?: evKm ?: try { elm.odometer(supported) } catch (e: java.io.IOException) { null }
                dev.openboxauto.CarKm.onRead(context, source, km, psa[ObdPid.PSA_OIL_NEXT.pid])
                var s = State(Status.CONNECTED, device = name, adapter = elm.version, protocol = elm.protocol, supported = supported + psa.keys + ev.keys,
                    values = psa + ev, readAt = (psa + ev).mapValues { psaAt0 }, fuelType = fuelType, adapterVolts = restVolts, adapterVoltsAt = restAt, source = source.key)
                // Prima di dire «collegato»: da li' in poi una richiesta vale per questo collegamento.
                clearRequested = false
                diagRequested = false
                testsRequested = false
                scanRequested = false
                cellsRequested = false
                publish(gen, s)
                backoff = 2000L
                if (wantsAll) dtcRequested = true
                var round = 0
                var slowAt = 0
                var watchRound = 0
                var watchAt = 0L
                var psaAt = psaAt0 + PSA_STEP_MS
                var psaRound = 0
                // Dati PSA per il registro: uno per volta, insieme agli altri; la riga quando ci sono tutti.
                val psaLog = linkedMapOf<Int, IntArray>()
                var psaLogNext = 0
                var psaLogAt = psaAt0 + PSA_LOG_MS
                var faultsAt = SystemClock.elapsedRealtime() + WATCH_STEP_MS // prima i valori della scheda
                var allFaultsAt = 0L
                // Scelta un'altra auto nel garage, o riconosciuta dal telaio: si riparte, se no la sua batteria non si vede.
                while (alive(gen) && ObdPrefs.source(context).key == sourceKey && evNamed(context, source) === evNamed) {
                    val t0 = SystemClock.elapsedRealtime()
                    if (clearRequested) {
                        s = clearDtcs(elm, s)
                        publish(gen, s)
                    }
                    if (dtcRequested) {
                        dtcRequested = false
                        s = readDtcs(elm, s)
                        publish(gen, s)
                    }
                    if (diagRequested || testsRequested) {
                        s = readDiagnosis(gen, elm, s)
                        publish(gen, s)
                    }
                    if (scanRequested) {
                        s = scan(gen, elm, source)
                        publish(gen, s)
                    }
                    if (cellsRequested) {
                        s = readCells(gen, elm, source)
                        publish(gen, s)
                    }
                    raw?.let { r ->
                        raw = null
                        val lines = try { elm.send(r.cmd, 5000) } catch (e: java.io.IOException) { main.post { r.done(null) }; throw e }
                        main.post { r.done(lines) }
                    }
                    val watch = watch
                    if (watch?.faults == true && t0 >= faultsAt) {
                        faultsAt = t0 + FAULTS_MS
                        if (t0 >= allFaultsAt || faultsChanged(elm, state)) {
                            allFaultsAt = t0 + FAULTS_ALL_MS
                            s = readDtcs(elm, state)
                            publish(gen, s)
                        }
                    }
                    val fast = wantsFast
                    val slowRound = round++ % SLOW_EVERY == 0
                    var step = emptySet<ObdPid>()
                    if (watch != null && watch.steps.isNotEmpty() && t0 >= watchAt) {
                        watchAt = t0 + WATCH_STEP_MS
                        step = watch.steps[watchRound++ % watch.steps.size]
                    }
                    val wanted = if (wantsAll) ObdPid.entries else (ObdPrefs.values(context) + extraPids + step).distinct()
                    val values = s.values.toMutableMap()
                    val readAt = s.readAt.toMutableMap()
                    val mine = wanted.filter { it.did == 0 && it.pid in supported }
                    // Quello che serve al consumo si legge a ogni giro, come le lancette, e cosi' i valori con una
                    // soglia: un avviso non puo' aspettare il giro lento.
                    val burn = listOf(ObdPid.FUEL_RATE, ObdPid.FUEL_MASS, ObdPid.MAF).firstOrNull { it.pid in supported }
                    val guarded = ValueAlerts.limits(context).keys
                    val (first, slow) = mine.partition { !wantsAll || it in ObdPid.FAST || it == burn || it in guarded || it in extraPids || it in step }
                    fun put(p: ObdPid, v: Double?) {
                        if (v == null) values.remove(p.pid) else {
                            values[p.pid] = v
                            readAt[p.pid] = SystemClock.elapsedRealtime()
                        }
                        if (p == ObdPid.SPEED && v != null) speedAt = SystemClock.elapsedRealtime()
                    }
                    try {
                        var some = elm.some(first, slow, slowAt, SLOW_PER_ROUND)
                        elm.readAll(first + some, { alive(gen) }, ::put)
                        slowAt += some.size
                        var n = some.size
                        while (!fast && some.isNotEmpty() && n < slow.size && alive(gen) && SystemClock.elapsedRealtime() - t0 <= SLOW_MS) {
                            some = elm.some(emptyList(), slow, slowAt, 2).take(slow.size - n)
                            elm.readAll(some, { alive(gen) }, ::put)
                            slowAt += some.size
                            n += some.size
                        }
                    } catch (e: java.io.IOException) {
                        if (elm.togetherFailed) apart = source.key
                        throw e
                    }
                    if (psa.isNotEmpty() && t0 >= psaAt && alive(gen)) {
                        psaAt = t0 + PSA_STEP_MS
                        // La registrazione li vuole tutti, come gli altri valori lenti.
                        val list = Psa.PIDS.filter { it.pid in psa && (it in wanted || spare.isNotEmpty()) }
                        val some = List(minOf(PSA_PER_STEP, list.size)) { list[(psaRound + it) % list.size] }
                        psaRound += some.size
                        val raw = if (t0 >= psaLogAt) Psa.TRIP_LOG[psaLogNext++] else null
                        if (some.isNotEmpty() || raw != null) readPsa(elm, source, some, values, readAt, raw)?.let { psaLog[raw!!] = it }
                        if (psaLogNext == Psa.TRIP_LOG.size) {
                            Diag.log("OBD: dati PSA in viaggio: ${Psa.rawText(psaLog)}")
                            psaLog.clear()
                            psaLogNext = 0
                            psaLogAt = t0 + PSA_LOG_MS
                        }
                    }
                    if (evReads.isNotEmpty() && t0 >= evAt && alive(gen)) {
                        evAt = t0 + EV_STEP_MS
                        val wantedIds = wanted.map { it.pid }.toSet() + if (evSpeed) setOf(ObdPid.SPEED.pid) else emptySet()
                        // La potenza e la differenza fra le celle vengono da altri valori.
                        val derived = ObdPid.EV_POWER.pid in wantedIds || ObdPid.EV_CELL_DELTA.pid in wantedIds || spare.isNotEmpty() // la registrazione li vuole tutti
                        val some = evReads.filter { g -> derived || g.any { r -> r.fields.any { it.pid?.pid in wantedIds } } }
                        if (some.isNotEmpty()) {
                            val reads = some[evRound++ % some.size]
                            val got = readEv(elm, source, reads, evSpeed).first
                            for (p in reads.flatMap { r -> r.fields.mapNotNull { it.pid } }) if (p != ObdPid.SPEED || evSpeed) {
                                val v = got[p.pid]
                                if (v == null) values.remove(p.pid) else {
                                    values[p.pid] = v
                                    readAt[p.pid] = SystemClock.elapsedRealtime()
                                    if (p == ObdPid.SPEED) speedAt = SystemClock.elapsedRealtime()
                                }
                            }
                            Ev.derive(values, readAt, SystemClock.elapsedRealtime())
                        }
                    }
                    if (alive(gen) && todo.isNotEmpty()) {
                        val got = linkedMapOf<Int, Double>()
                        val seen = more.flatten().flatMap { r -> r.fields.map { it.pid } }.toSet() + ev.keys.map { ObdPid.of(it) }
                        val good = mutableListOf<Ev.Read>()
                        for (r in todo.removeAt(0)) {
                            val fields = r.fields.filter { it.pid !in seen && it.pid!!.pid !in got }
                            if (fields.isEmpty()) continue
                            val new = readEv(elm, source, listOf(Ev.Read(r.address, r.cmd, fields)), false).first
                            got += new
                            if (new.isNotEmpty()) good += Ev.Read(r.address, r.cmd, fields.filter { it.pid!!.pid in new })
                        }
                        if (good.isNotEmpty()) {
                            more += good
                            values += got
                            got.keys.forEach { readAt[it] = SystemClock.elapsedRealtime() }
                            Diag.log("OBD: altri valori: " + got.keys.mapNotNull { ObdPid.of(it)?.name }.joinToString(" "))
                            publish(gen, state.copy(supported = state.supported.orEmpty() + got.keys))
                        }
                    } else if (more.isNotEmpty() && t0 >= moreAt && alive(gen)) {
                        moreAt = t0 + MORE_STEP_MS
                        val reads = more[moreRound++ % more.size]
                        val got = readEv(elm, source, reads, false).first
                        for (p in reads.flatMap { r -> r.fields.mapNotNull { it.pid } }) {
                            val v = got[p.pid]
                            if (v == null) values.remove(p.pid) else {
                                values[p.pid] = v
                                readAt[p.pid] = SystemClock.elapsedRealtime()
                            }
                        }
                    }
                    // Tensione dall'adattatore se l'auto non la da', con lo stesso passo del PID 42.
                    val av = if (ObdPid.VOLTAGE in wanted && ObdPid.VOLTAGE.pid !in supported && (!fast || slowRound)) elm.adapterVolts() else null
                    if (!fast) readSpare(gen, elm, supported, t0, values, readAt)
                    s = (state.takeIf { it.status == Status.CONNECTED } ?: s).copy(values = values, readAt = readAt)
                    if (av != null) s = s.copy(adapterVolts = av, adapterVoltsAt = SystemClock.elapsedRealtime())
                    publish(gen, s)
                    nap(gen, if (fast) LIVE_PERIOD_MS else PERIOD_MS - (SystemClock.elapsedRealtime() - t0))
                }
            } catch (e: InterruptedException) {
                return
            } catch (e: ObdPermissionException) {
                publish(gen, State(Status.NO_PERMISSION, device = name))
                nap(gen, 5000)
            } catch (e: ObdBluetoothOffException) {
                publish(gen, State(Status.BT_OFF, device = name))
                nap(gen, 5000)
            } catch (e: ObdWifiOffException) {
                publish(gen, State(Status.WIFI_OFF, device = name))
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

    // ---- auto elettriche e tutte le centraline ----

    /** La batteria di trazione che spetta a marca e modello di adesso. Il simulatore la fa solo se il nome e' di un'elettrica. */
    private fun evNamed(context: android.content.Context, source: ObdSource): Ev.Car? {
        val sim = source.kind == ObdSource.Kind.SIMULATOR
        val model = ObdVehicle.model(context)
        return if (sim && SimulatorTransport.evTest != null) SimulatorTransport.evTest
        else if (sim && !Ev.surely(ObdVehicle.effectiveMake(context), model)) null else Ev.of(ObdVehicle.effectiveMake(context), model)
    }

    /** Valori di [reads] (con quelli ricavati) e chilometri totali; la velocita' solo con [speed]. */
    private fun readEv(elm: Elm327, source: ObdSource, reads: List<Ev.Read>, speed: Boolean): Pair<Map<Int, Double>, Double?> {
        val out = linkedMapOf<Int, Double>()
        var km: Double? = null
        for ((address, some) in reads.groupBy { it.address }) alone(source) {
            elm.at(address) {
                for (r in some) for ((p, v) in elm.ev(r)) if (p == null) km = v else if (p != ObdPid.SPEED || speed) out[p.pid] = v
            }
        }
        Ev.derive(out, mutableMapOf(), 0)
        return out to km
    }

    /** I valori della batteria trovati al collegamento e le letture che li danno. */
    private class EvFound(val values: Map<Int, Double>, val km: Double?, val reads: List<Ev.Read>)

    /**
     * Di ogni valore vale la prima lettura che risponde: la tabella ne ha piu' d'una perche' la stessa auto cambia centralina con gli
     * anni. La velocita' da sola non dice che c'e' una batteria di trazione. Se non si sa che e' elettrica o ibrida ([sure]) serve
     * prima una tensione vera: un'auto a benzina col suo stesso nome non ne ha.
     */
    private fun probeEv(elm: Elm327, source: ObdSource, car: Ev.Car, speed: Boolean, sure: Boolean): EvFound {
        val nothing = EvFound(emptyMap(), null, emptyList())
        if (!sure && car.reads.none { r ->
                val volts = r.fields.filter { it.pid == ObdPid.EV_VOLTAGE }
                volts.isNotEmpty() && (readEv(elm, source, listOf(Ev.Read(r.address, r.cmd, volts)), false).first[ObdPid.EV_VOLTAGE.pid] ?: 0.0) >= Ev.TRACTION
            }) return nothing
        val found = linkedMapOf<ObdPid?, Pair<Double, Ev.Read>>()
        for ((address, some) in car.reads.groupBy { it.address }) alone(source) {
            elm.at(address) {
                for (r in some) for ((p, v) in elm.ev(r)) {
                    // Uno zero puo' essere di una centralina che quel dato non lo tiene: se un'altra ne da' uno vero vale quello.
                    val old = found[p]
                    if (old == null || old.first == 0.0 && v != 0.0 && p != ObdPid.EV_CURRENT && p != ObdPid.SPEED) found[p] = v to r
                }
            }
        }
        val km = found.remove(null)?.first
        if (!speed) found.remove(ObdPid.SPEED)
        if (found.keys.none { it != ObdPid.SPEED }) return nothing
        val values = linkedMapOf<Int, Double>()
        for ((p, v) in found) values[p!!.pid] = v.first
        Ev.derive(values, mutableMapOf(), 0)
        return EvFound(values, km, car.reads.mapNotNull { r -> r.fields.filter { found[it.pid]?.second === r }.takeIf { it.isNotEmpty() }?.let { Ev.Read(r.address, r.cmd, it) } })
    }

    /** Una centralina che tace non ferma le altre; un adattatore che non torna indietro si', e con lui basta. */
    private fun alone(source: ObdSource, block: () -> Unit) = try {
        block()
    } catch (e: Elm327.AdapterStateException) {
        evRefusedBy = source.key
        throw e
    }

    /** Le celle una per una, dalla prima centralina che le da'. */
    private fun readCells(gen: Int, elm: Elm327, source: ObdSource): State {
        var found = emptyMap<Int, Double>()
        if (evRefusedBy != source.key) for (some in Ev.cellsOf(ObdVehicle.effectiveMake(OpenBoxApp.instance))) {
            alone(source) { found = elm.cells(some) { alive(gen) } }
            if (found.size >= MIN_CELLS) break
        }
        cellsRequested = false
        if (found.size < MIN_CELLS) found = emptyMap()
        Diag.log("OBD: celle: ${found.size}" + if (found.isEmpty()) "" else ", da %.3f a %.3f V".format(java.util.Locale.ROOT, found.values.min(), found.values.max()))
        if (found.isNotEmpty()) history { c, car, sim -> FaultHistory.onEv(c, car, sim, state.values, found) }
        return state.copy(cells = CellScan(false, found, System.currentTimeMillis()))
    }

    /** Diagnosi di tutte le centraline, una per volta: fra l'una e l'altra la velocita', e se l'auto si muove ci si ferma. */
    private fun scan(gen: Int, elm: Elm327, source: ObdSource): State {
        val slots = if (evRefusedBy == source.key) emptyList() else
            Ecus.slots(if (source.kind == ObdSource.Kind.SIMULATOR) "Ford" else ObdVehicle.effectiveMake(dev.openboxauto.OpenBoxApp.instance), elm.protocol)
        val t0 = SystemClock.elapsedRealtime()
        val found = mutableListOf<Ecu>()
        var speedLast = 0L
        var done = 0
        for (some in slots.chunked(SCAN_CHUNK)) {
            if (!alive(gen)) throw InterruptedException()
            if (!scanRequested) break
            if (SystemClock.elapsedRealtime() - speedLast > BREATHE_MS && ObdPid.SPEED.pid in state.supported.orEmpty()) {
                speedLast = SystemClock.elapsedRealtime()
                val v = elm.read(ObdPid.SPEED)
                if (v != null) {
                    speedAt = SystemClock.elapsedRealtime()
                    publish(gen, state.copy(values = state.values + (ObdPid.SPEED.pid to v), readAt = state.readAt + (ObdPid.SPEED.pid to speedAt)))
                    if (v >= SCAN_MAX_KMH) break
                }
            }
            // Prima chi c'e', un gruppo alla volta (svelto); poi le domande, che vogliono piu' comandi all'adattatore.
            alone(source) { for (slot in elm.present(some)) elm.ecu(slot)?.let { found += it } }
            done += some.size
            publish(gen, state.copy(scan = EcuScan(slots.size, done, found.toList())))
        }
        scanRequested = false
        Diag.log("OBD: centraline in ${(SystemClock.elapsedRealtime() - t0) / 1000} s su ${slots.size} indirizzi: " +
            found.joinToString("; ") { e -> "${e.address.short} ${e.kind} ${e.outcome} ${e.faults.joinToString(" ") { "%s-%02X/%02X".format(it.code, it.type, it.status) }}".trim() }.ifEmpty { "nessuna" })
        return state.copy(scan = (state.scan ?: EcuScan(0)).copy(total = slots.size, running = false))
    }

    /** Si puo' chiedere alla centralina motore PSA: marca del gruppo e adattatore che non ha gia' dato problemi. */
    private fun psaCar(context: android.content.Context, elm: Elm327, source: ObdSource): Boolean {
        val make = if (source.kind == ObdSource.Kind.SIMULATOR) (if (SimulatorTransport.psa) "Opel" else "") else ObdVehicle.effectiveMake(context)
        return Psa.applies(make, elm.protocol) && psaRefusedBy != source.key
    }

    /**
     * Guasti chiesti alla centralina motore PSA ([Psa.FAULTS], sola lettura): i codici del costruttore possono
     * non esserci fra quelli standard. Null se non e' una PSA.
     */
    private fun readPsaFaults(elm: Elm327): CodeList? {
        val context = OpenBoxApp.instance
        val source = ObdPrefs.source(context)
        if (source.key != sourceKey || !psaCar(context, elm, source)) return null
        var r = UdsCodes(CodeList(Outcome.FAILED), "l'adattatore non sa cambiare indirizzo")
        try {
            withPsa(elm, source) { r = elm.psaFaults() }
        } catch (e: Elm327.NoCarException) {
            throw e
        } catch (e: java.io.IOException) {
            r = UdsCodes(CodeList(Outcome.FAILED), e.message.orEmpty())
        }
        Diag.log("OBD: codici dalla centralina motore PSA: ${text(r.list)}${if (r.list.partial) " (incompleti)" else ""}" +
            if (r.detail.isEmpty()) "" else "; ${r.detail}")
        return r.list
    }

    /**
     * Dati propri delle auto PSA ([Psa]): chiesti una volta per collegamento, solo se la marca e' del
     * gruppo. Restituisce i valori letti; vuoto se la centralina non risponde o se i suoi numeri non
     * tornano con quelli standard. Nel registro i byte come arrivano, per le centraline mai viste.
     */
    private fun probePsa(context: android.content.Context, elm: Elm327, source: ObdSource, supported: Set<Int>): Map<Int, Double> {
        if (!psaCar(context, elm, source)) return emptyMap()
        val raw = linkedMapOf<Int, IntArray>()
        var verified = false
        val done = withPsa(elm, source) {
            fun ask(did: Int) { elm.psaRead(did)?.let { raw[did] = it } }
            ask(Psa.DID_COOLANT)
            ask(Psa.DID_RPM)
            if (raw.isNotEmpty()) (Psa.PIDS.map { it.did } + Psa.LOG_ONLY).forEach { ask(it) }
        }
        if (!done) {
            Diag.log("OBD: dati PSA: l'adattatore non sa cambiare indirizzo")
            return emptyMap()
        }
        if (raw.isNotEmpty()) verified = Psa.verified(
            if (ObdPid.COOLANT.pid in supported) elm.read(ObdPid.COOLANT) else null,
            if (ObdPid.RPM.pid in supported) elm.read(ObdPid.RPM) else null, raw[Psa.DID_COOLANT], raw[Psa.DID_RPM])
        Diag.log("OBD: dati PSA: " + (if (raw.isEmpty()) "la centralina motore non risponde al 6A8"
            else (if (verified) "confermati" else "non confermati dai valori standard, non mostrati") + "; " +
                Psa.rawText(raw)))
        if (!verified) return emptyMap()
        return Psa.PIDS.mapNotNull { p -> raw[p.did]?.let { Psa.decode(p, it) }?.let { p.pid to it } }.toMap()
    }

    /** Legge [pids] e, se c'e', il dato [raw]: di quello restituisce i byte (null se non risponde). */
    private fun readPsa(elm: Elm327, source: ObdSource, pids: List<ObdPid>, values: MutableMap<Int, Double>, readAt: MutableMap<Int, Long>, raw: Int?): IntArray? {
        var bytes: IntArray? = null
        withPsa(elm, source) {
            for (p in pids) {
                val v = elm.psaRead(p.did)?.let { Psa.decode(p, it) }
                if (v == null) values.remove(p.pid) else {
                    values[p.pid] = v
                    readAt[p.pid] = SystemClock.elapsedRealtime()
                    if (p == ObdPid.PSA_ODOMETER) dev.openboxauto.CarKm.onRead(OpenBoxApp.instance, source, v)
                }
            }
            if (raw != null) bytes = elm.psaRead(raw)
        }
        return bytes
    }

    /** Letture PSA; false se l'adattatore non le sa fare. Se poi non torna alle richieste standard, con lui basta. */
    private fun withPsa(elm: Elm327, source: ObdSource, block: () -> Unit): Boolean = try {
        elm.psa(block) != null
    } catch (e: Elm327.AdapterStateException) {
        psaRefusedBy = source.key
        throw e
    }

    /**
     * Valori in piu' per la registrazione ([ObdRecorder]): uno per anello di [spare], a turno, e solo
     * nel tempo che avanza prima del giro dopo. Se l'adattatore e' lento non si leggono: velocita' e
     * scheda vengono prima. Col cruscotto a tutto schermo non servono, si legge gia' tutto.
     */
    private fun readSpare(gen: Int, elm: Elm327, supported: Set<Int>, t0: Long, values: MutableMap<Int, Double>, readAt: MutableMap<Int, Long>) {
        val round = spareRound++
        for (ring in spare) {
            val pids = ring.filter { it.did == 0 && it.pid in supported }
            if (pids.isEmpty()) continue
            val p = pids[round % pids.size]
            if ((readAt[p.pid] ?: 0L) >= t0) continue // appena letto per la scheda
            if (!alive(gen) || SystemClock.elapsedRealtime() - t0 > SPARE_MS) return
            val v = elm.read(p)
            if (v == null) values.remove(p.pid) else {
                values[p.pid] = v
                readAt[p.pid] = SystemClock.elapsedRealtime()
            }
        }
    }

    /**
     * Numero di telaio (mode 09, sola lettura), una volta per collegamento: serve a riconoscere
     * marca e anno se non li si e' scelti. Nel registro solo costruttore e anno, non il telaio.
     */
    private fun readVin(context: android.content.Context, elm: Elm327, source: ObdSource) {
        val vin = try { elm.vin() } catch (e: Elm327.NoCarException) { null } catch (e: java.io.IOException) {
            Diag.log("OBD: telaio non letto: ${e.message}")
            null
        } ?: return
        if (vin != ObdVehicle.vin(context)) {
            val d = Vin.decode(vin)
            Diag.log("OBD: telaio letto: costruttore ${d?.make ?: vin.take(3)}, paese ${d?.country ?: "?"}, anno ${d?.year ?: "?"}")
        }
        dev.openboxauto.Garage.onVinRead(context, vin, source)
        if (source.kind != ObdSource.Kind.SIMULATOR) linkCar = dev.openboxauto.Garage.current(context)?.id.orEmpty()
    }

    /**
     * Cancellazione dei codici (mode 04), con i controlli rifatti qui sui valori appena letti:
     * velocita' 0 e motore spento o al minimo, se no niente. I codici di prima vanno nel registro.
     */
    private fun clearDtcs(elm: Elm327, s: State): State {
        clearRequested = false
        val speed = elm.read(ObdPid.SPEED)
        val rpm = if (s.supported?.contains(ObdPid.RPM.pid) == true) elm.read(ObdPid.RPM) else null
        if (speed == null || speed > 0.0 || (rpm != null && rpm > CLEAR_MAX_RPM)) {
            Diag.log("OBD: cancellazione dei codici rifiutata (velocita' ${speed?.toInt() ?: "?"}, giri ${rpm?.toInt() ?: "?"})")
            return state.copy(clear = Clear.REFUSED)
        }
        Diag.log("OBD: cancellazione dei codici; prima: ${s.dtcs?.joinToString(" ")?.ifEmpty { "nessuno" } ?: "non letti"}, spia ${s.mil ?: "?"}")
        val ok = try {
            elm.clearDtcs()
        } catch (e: Elm327.NoCarException) {
            throw e
        } catch (e: java.io.IOException) {
            Diag.log("OBD: cancellazione non riuscita: ${e.message}")
            false
        }
        Diag.log(if (ok) "OBD: codici cancellati" else "OBD: l'auto non ha accettato la cancellazione")
        if (ok) history { c, car, sim -> FaultHistory.onClear(c, car, sim) }
        // I controlli sulle emissioni sono ripartiti da zero: chi li mostrava li rivuole aggiornati.
        val again = state.diag?.sinceClear != null
        if (again) diagRequested = true
        publish(state.copy(diag = null, diagReading = again, scan = null))
        return readDtcs(elm, state).copy(clear = if (ok) Clear.DONE else Clear.FAILED)
    }

    /** Per gli avvisi: spia o numero di codici diversi dall'ultima lettura (false senza PID 01). */
    private fun faultsChanged(elm: Elm327, s: State): Boolean {
        if (s.supported?.contains(ObdPid.MONITOR_STATUS) != true) return false
        val (mil, count) = elm.monitorStatus() ?: return false
        return mil != s.mil || count != s.dtcCount
    }

    /** Spia (PID 01, se c'e') e codici memorizzati (mode 03); sulle PSA anche quelli della centralina motore. */
    private fun readDtcs(elm: Elm327, s: State): State = try {
        val status = if (s.supported?.contains(ObdPid.MONITOR_STATUS) == true) elm.monitorStatus() else null
        val mil = status?.first
        val stored = elm.diagnosis { elm.codes(Elm327.MODE_STORED) }
        val maker = readPsaFaults(elm)
        // Fuori dal CAN il silenzio puo' voler dire «nessun codice»: vale se lo dice anche il PID 01.
        val standard = when {
            // Una centralina dice «nessuno» e un'altra non si legge: non si puo' dire che non ce ne sono.
            stored.outcome == Outcome.OK && stored.partial && stored.codes.isEmpty() -> null
            stored.outcome == Outcome.OK -> stored.codes.map { it.code }.distinct()
            stored.outcome == Outcome.NO_ANSWER && status?.second == 0 -> emptyList()
            else -> null
        }
        // Lo storico vuole le letture come sono andate, non i codici tenuti da quella prima.
        val silent = stored.outcome == Outcome.NO_ANSWER && status?.second == 0
        history { c, car, sim ->
            FaultHistory.onRead(c, car, sim, listOfNotNull(FaultKind.STORED to if (silent) CodeList(Outcome.OK) else stored,
                maker?.let { FaultKind.MAKER to it }).toMap(), status?.second)
        }
        // Una lettura PSA andata male non fa sparire i codici di prima: tornerebbero come nuovi, con un altro avviso.
        val known = (if (maker?.outcome == Outcome.FAILED) state.diag?.maker else maker)?.codes.orEmpty().map { it.code }
        val shown = if (maker?.outcome == Outcome.FAILED && known.isNotEmpty()) state.diag?.maker?.copy(partial = true) else maker
        val codes = if (known.isEmpty()) standard else (standard.orEmpty() + known).distinct()
        Diag.log("OBD: codici di errore ${codes?.joinToString(" ")?.ifEmpty { "nessuno" } ?: "non letti (${stored.outcome})"}, spia ${mil ?: "?"}")
        state.copy(mil = mil, dtcCount = status?.second, dtcs = codes, dtcReading = false, dtcFailed = stored.outcome == Outcome.FAILED,
            diag = (state.diag ?: Diagnosis()).copy(stored = stored, maker = shown))
    } catch (e: Elm327.NoCarException) {
        throw e
    } catch (e: java.io.IOException) {
        Diag.log("OBD: lettura dei codici non riuscita: ${e.message}")
        state.copy(dtcReading = false, dtcFailed = true)
    }

    /**
     * Diagnosi chiesta con [requestDiagnosis], una parte alla volta: ognuna si pubblica appena
     * letta, e una che non riesce non ferma le altre. Fra una richiesta e l'altra, ogni
     * [BREATHE_MS], si leggono velocita' e giri: servono alle lancette e al movimento. Tutto su
     * questo thread, l'unico che parla con l'adattatore: con le intestazioni accese
     * ([Elm327.diagnosis]) non passa nessun'altra lettura, e quelle qui in mezzo le spengono prima.
     */
    private fun readDiagnosis(gen: Int, elm: Elm327, s: State): State {
        val supported = s.supported.orEmpty()
        val t0 = SystemClock.elapsedRealtime()
        var last = t0
        val breathe = {
            if (!alive(gen)) throw InterruptedException()
            if (SystemClock.elapsedRealtime() - last >= BREATHE_MS) {
                val values = state.values.toMutableMap()
                val readAt = state.readAt.toMutableMap()
                elm.plain {
                    for (p in listOf(ObdPid.SPEED, ObdPid.RPM)) {
                        if (p.pid !in supported) continue
                        val v = elm.read(p)
                        if (v == null) values.remove(p.pid) else {
                            values[p.pid] = v
                            readAt[p.pid] = SystemClock.elapsedRealtime()
                        }
                        if (p == ObdPid.SPEED && v != null) speedAt = SystemClock.elapsedRealtime()
                    }
                }
                publish(gen, state.copy(values = values, readAt = readAt))
                last = SystemClock.elapsedRealtime()
            }
        }
        fun <T> step(name: String, failed: T, read: () -> T, put: Diagnosis.(T) -> Diagnosis): T {
            breathe()
            val r = try { elm.diagnosis(read) } catch (e: Elm327.NoCarException) { throw e } catch (e: java.io.IOException) {
                Diag.log("OBD: diagnosi, $name: ${e.message}")
                failed
            }
            publish(gen, state.copy(diag = (state.diag ?: Diagnosis()).put(r)))
            return r
        }
        if (diagRequested) {
            diagRequested = false
            val none = CodeList(Outcome.FAILED)
            val pending = step("codici in attesa", none, { elm.codes(Elm327.MODE_PENDING) }) { copy(pending = it) }
            val permanent = step("codici permanenti", none, { elm.codes(Elm327.MODE_PERMANENT) }) { copy(permanent = it) }
            val freeze = step("dati del guasto", FreezeFrames(Outcome.FAILED), { elm.freezeFrames(FreezePid.PIDS, breathe) }) { copy(freeze = it) }
            fun readiness(pid: Int, diesel: Boolean?) =
                if (pid in supported) elm.readiness(pid, diesel) else ReadinessList(Outcome.UNSUPPORTED)
            val clear = step("controlli", ReadinessList(Outcome.FAILED), { readiness(ObdPid.MONITOR_STATUS, null) }) { copy(sinceClear = it) }
            val diesel = clear.ecus.firstOrNull { it.done.isNotEmpty() }?.diesel
            val trip = step("controlli del viaggio", ReadinessList(Outcome.FAILED), { readiness(ObdPid.MONITOR_TRIP, diesel) }) { copy(thisTrip = it) }
            Diag.log("OBD: diagnosi in ${SystemClock.elapsedRealtime() - t0} ms: in attesa ${text(pending)}, permanenti ${text(permanent)}, " +
                "dati del guasto ${freeze.outcome} ${freeze.frames.joinToString(" ") { "${it.code} (${it.values.size} valori)" }}, " +
                "controlli ${clear.outcome} ${clear.ecus.joinToString(" | ") { e -> "${if (e.diesel) "diesel" else "benzina"} ${e.done.count { it.value }}/${e.done.size}" }}, " +
                "nel viaggio ${trip.outcome}")
            history { c, car, sim ->
                FaultHistory.onRead(c, car, sim, mapOf(FaultKind.PENDING to pending, FaultKind.PERMANENT to permanent))
                FaultHistory.onDiagnosis(c, car, sim, freeze, clear, trip)
                FaultHistory.onEv(c, car, sim, state.values, emptyMap())
            }
            publish(gen, state.copy(diagReading = false))
        }
        if (testsRequested) {
            testsRequested = false
            val t1 = SystemClock.elapsedRealtime()
            val tests = step("test interni", SelfTests(Outcome.FAILED), { elm.selfTests(breathe) }) { copy(tests = it) }
            Diag.log("OBD: test interni in ${SystemClock.elapsedRealtime() - t1} ms: ${tests.outcome}, ${tests.tests.size} prove, " +
                "${tests.tests.count { it.result == SelfTest.Result.FAILED }} fuori limite" + if (tests.partial) ", incompleti" else "")
            publish(gen, state.copy(testsReading = false))
        }
        return state
    }

    /** Storico dei guasti dell'auto collegata; il simulatore ha il suo. */
    private fun history(block: (android.content.Context, String, Boolean) -> Unit) {
        val context = OpenBoxApp.instance
        val sim = sourceKey == ObdSource(ObdSource.Kind.SIMULATOR).key
        val car = linkCar.takeIf { !sim && it.isNotEmpty() && dev.openboxauto.Garage.get(context, it) != null } ?: ObdHistory.carKey(context, sim)
        block(context, car, sim)
    }

    private fun text(c: CodeList): String =
        if (c.outcome == Outcome.OK) c.codes.joinToString(" ") { it.code }.ifEmpty { "nessuno" } else c.outcome.name

    /** Dal thread [gen]: niente se nel frattempo e' stato fermato (o ne e' partito un altro). */
    private fun publish(gen: Int, s: State) {
        if (alive(gen)) publish(s)
    }

    private fun publish(s: State) {
        val old = state
        state = s
        ObdHistory.onState(s)
        if (old.status != s.status && s.status != Status.CONNECTED) Diag.log("OBD: stato ${s.status}${if (s.device.isNotEmpty()) " (${s.device})" else ""}")
        val copy = synchronized(listeners) { listeners.toList() }
        main.post { Recent.onState(s); copy.forEach { runCatching { it() }.onFailure { e -> Diag.error("scheda OBD", e) } } }
    }
}
