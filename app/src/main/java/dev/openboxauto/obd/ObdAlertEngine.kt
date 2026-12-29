package dev.openboxauto.obd

/**
 * Regole degli avvisi OBD alla guida: soglie, attesa, isteresi, ripetizioni. Solo calcolo, senza
 * Android, cosi' si prova con i test unitari (ObdAlertEngineTest); lo usa [ObdAlerts].
 */

/**
 * Cosa e' successo. [severe]: rosso, da guardare subito; se no ambra, come i colori del cruscotto.
 * [car]: lo dice l'auto; gli altri sono gli avvisi di viaggio ([dev.openboxauto.drive.DriveAlerts]).
 */
enum class ObdAlertKind(val severe: Boolean, val car: Boolean = true) {
    COOLANT(true),
    /** Tensione bassa a motore spento (o giri non noti). */
    VOLT_LOW_OFF(true),
    /** Tensione bassa a motore acceso. */
    VOLT_LOW_ON(true),
    VOLT_HIGH(true),
    FUEL(false),
    /** Codice guasto mai visto su quest'auto. */
    DTC(false),
    /** Spia motore appena accesa, senza codici nuovi. */
    MIL(false),
    /** Limite scelto dall'utente su un altro valore ([ValueAlerts]). */
    VALUE(false),
    /** Possibile ghiaccio: temperatura esterna bassa. */
    ICE(false, car = false),
    /** Previsto lungo il percorso: pioggia forte, neve, rischio di ghiaccio (drive/RouteWeather). */
    ROUTE_RAIN(false, car = false),
    ROUTE_SNOW(false, car = false),
    ROUTE_ICE(false, car = false),
    /** Telefono che comincia a rallentare per il caldo, e se peggiora. */
    PHONE_HOT(false, car = false),
    PHONE_HOTTER(false, car = false),
    /** Promemoria della pausa. */
    BREAK(false, car = false);

    /** Chi passa davanti sulla striscia: guasti gravi, poi il resto dell'auto, poi gli avvisi di viaggio. */
    val rank: Int get() = if (severe) 4 else if (car) 3 else if (this == ICE) 2 else 1
}

/** Avviso da mostrare: [value] il valore letto, [codes] i codici nuovi, [mil] la spia. */
data class ObdAlert(
    val kind: ObdAlertKind,
    val value: Double? = null,
    val codes: List<String> = emptyList(),
    val mil: Boolean = false,
    /** Solo per [ObdAlertKind.ICE]: da dove viene la temperatura. */
    val source: dev.openboxauto.drive.TempSource? = null,
    /** Solo per il meteo lungo il percorso: la temperatura prevista li'; [value] sono i minuti. */
    val celsius: Double? = null,
    /** Solo per [ObdAlertKind.VALUE]: quale valore, il limite passato e se e' quello basso. */
    val pid: ObdPid? = null,
    val limit: Double = 0.0,
    val low: Boolean = false,
)

/**
 * Soglie scelte dall'utente. Gli stessi numeri danno i colori della scheda e del cruscotto
 * ([level]), cosi' rosso o ambra e avviso concordano sempre.
 */
data class ObdLimits(
    val coolant: Double = 110.0,
    val voltLowOff: Double = 11.8,
    val voltLowOn: Double = 12.0,
    val voltHigh: Double = 15.2,
    val fuel: Double = 10.0,
) {
    enum class Level { NORMAL, ATTENTION, ALARM }

    /**
     * Stato del valore [v] di [p]; [rpm] = giri del motore, per la soglia della tensione. ALARM
     * e' la soglia dell'avviso; ATTENTION il tratto prima (per il carburante e' gia' la soglia:
     * la riserva e' ambra, non rossa). NORMAL per i valori senza avviso.
     */
    fun level(p: ObdPid, v: Double, rpm: Double?): Level = when (p) {
        ObdPid.COOLANT -> when {
            v >= coolant -> Level.ALARM
            v >= coolant - COOLANT_NEAR -> Level.ATTENTION
            else -> Level.NORMAL
        }
        ObdPid.VOLTAGE -> {
            val low = if (engineOn(rpm)) voltLowOn else voltLowOff
            when {
                v <= low || v >= voltHigh -> Level.ALARM
                v <= low + VOLT_NEAR -> Level.ATTENTION
                else -> Level.NORMAL
            }
        }
        ObdPid.FUEL -> if (v <= fuel) Level.ATTENTION else Level.NORMAL
        else -> Level.NORMAL
    }

    companion object {
        /** Ambra da qui in su prima della soglia del liquido. */
        const val COOLANT_NEAR = 5.0
        const val VOLT_NEAR = 0.3
        /** Giri da cui il motore gira da solo: sotto, e' spento o lo sta girando il motorino. */
        const val ENGINE_ON_RPM = 400.0

        fun engineOn(rpm: Double?) = rpm != null && rpm >= ENGINE_ON_RPM
    }
}

/**
 * Un avviso solo: scatta quando il valore resta oltre soglia per [holdMs] e per almeno
 * [minSamples] letture; poi tace finche' il valore non e' rientrato davvero (oltre il margine, per
 * [holdMs]). Fra due avvisi passano comunque [quietMs]; con [repeatMs] > 0 lo ricorda ogni tanto
 * se il valore resta oltre. Il rientro puo' volere un'attesa diversa, [clearMs]. Un buco fra le letture piu' lungo di [GAP_MS] fa ripartire l'attesa.
 */
class ObdAlertGate(
    private val holdMs: Long,
    private val quietMs: Long,
    private val repeatMs: Long = 0,
    private val minSamples: Int = 3,
    private val clearMs: Long = holdMs,
) {
    private var armed = true
    private var since = -1L
    private var samples = 0
    private var last = -1L
    private var firedAt = -1L

    /** Lettura fatta a [at] ms: [over] oltre soglia, [clear] rientrata col margine. True = avvisa. */
    fun sample(at: Long, over: Boolean, clear: Boolean): Boolean {
        if (at <= last) return false // la stessa lettura, ripubblicata
        if (last >= 0 && at - last > GAP_MS) restart()
        last = at
        // Armato si aspetta che superi la soglia, scattato che rientri.
        if (if (armed) over else clear) {
            if (since < 0) since = at
            samples++
        } else restart()
        val held = since >= 0 && at - since >= (if (armed) holdMs else clearMs) && samples >= minSamples
        val quiet = firedAt < 0 || at - firedAt >= quietMs
        if (armed) {
            if (!held || !quiet) return false
            armed = false
        } else {
            if (held) {
                armed = true
                restart()
                return false
            }
            if (!over || repeatMs <= 0 || at - firedAt < repeatMs) return false
        }
        firedAt = at
        restart()
        return true
    }

    /** Fa ripartire l'attesa (motorino d'avviamento, collegamento caduto) senza riarmare. */
    fun restart() {
        since = -1L
        samples = 0
    }

    companion object {
        const val GAP_MS = 30_000L
    }
}

/** Gli avvisi sui valori: riceve le letture di [Obd] e dice quali avvisi mostrare. */
class ObdAlertEngine(val limits: ObdLimits = ObdLimits()) {

    private val coolant = ObdAlertGate(holdMs = 8_000, quietMs = 5 * MIN, repeatMs = 5 * MIN)
    private val voltOff = ObdAlertGate(holdMs = 30_000, quietMs = 15 * MIN)
    private val voltOn = ObdAlertGate(holdMs = 20_000, quietMs = 15 * MIN)
    private val voltHigh = ObdAlertGate(holdMs = 15_000, quietMs = 15 * MIN)
    // Il galleggiante oscilla in curva, in salita e in frenata: un minuto intero sotto soglia.
    private val fuel = ObdAlertGate(holdMs = 60_000, quietMs = 60 * MIN, minSamples = 5)

    private var engineOn = false
    private var ignoreVoltsUntil = Long.MIN_VALUE

    /**
     * [values] e [readAt] (ms) per PID, come in [Obd.State]. Una lettura gia' vista non conta due
     * volte, quindi si puo' chiamare a ogni pubblicazione.
     */
    fun onValues(values: Map<Int, Double>, readAt: Map<Int, Long>): List<ObdAlert> {
        val out = mutableListOf<ObdAlert>()
        fun read(p: ObdPid, sane: ClosedFloatingPointRange<Double>, use: (Double, Long) -> Unit) {
            val v = values[p.pid] ?: return
            val at = readAt[p.pid] ?: return
            if (v in sane) use(v, at) // fuori: sensore staccato o risposta rovinata, non si conta
        }

        read(ObdPid.COOLANT, SANE_COOLANT) { v, at ->
            if (coolant.sample(at, v >= limits.coolant, v <= limits.coolant - COOLANT_BACK)) out += ObdAlert(ObdAlertKind.COOLANT, v)
        }

        val rpm = values[ObdPid.RPM.pid]
        val rpmAt = readAt[ObdPid.RPM.pid]
        if (rpm != null && rpmAt != null) {
            val on = ObdLimits.engineOn(rpm)
            // Motorino d'avviamento (giri bassi ma non zero) o motore appena partito o spento: la
            // tensione crolla e risale, quella dei prossimi secondi non dice niente.
            if (on != engineOn || (rpm > 0 && !on)) {
                ignoreVoltsUntil = rpmAt + CRANK_MS
                voltOff.restart(); voltOn.restart(); voltHigh.restart()
            }
            engineOn = on
        } else engineOn = false

        read(ObdPid.VOLTAGE, SANE_VOLTS) { v, at ->
            if (at < ignoreVoltsUntil) return@read
            // Una soglia sola per volta: quella dell'altro stato riparte da capo.
            if (engineOn) {
                voltOff.restart()
                if (voltOn.sample(at, v <= limits.voltLowOn, v >= limits.voltLowOn + VOLT_BACK)) out += ObdAlert(ObdAlertKind.VOLT_LOW_ON, v)
            } else {
                voltOn.restart()
                if (voltOff.sample(at, v <= limits.voltLowOff, v >= limits.voltLowOff + VOLT_BACK)) out += ObdAlert(ObdAlertKind.VOLT_LOW_OFF, v)
            }
            if (voltHigh.sample(at, v >= limits.voltHigh, v <= limits.voltHigh - VOLT_BACK)) out += ObdAlert(ObdAlertKind.VOLT_HIGH, v)
        }

        read(ObdPid.FUEL, SANE_FUEL) { v, at ->
            if (fuel.sample(at, v <= limits.fuel, v >= limits.fuel + FUEL_BACK)) out += ObdAlert(ObdAlertKind.FUEL, v)
        }
        return out
    }

    companion object {
        private const val MIN = 60_000L

        // Margini per considerare rientrato il valore.
        const val COOLANT_BACK = 7.0
        const val VOLT_BACK = 0.4
        const val FUEL_BACK = 8.0

        /** Dopo l'avviamento la tensione non si guarda per questo tempo. */
        const val CRANK_MS = 15_000L

        // Valori possibili. Fuori stanno i sensori staccati (-40 °C, 215 °C), 0 V, lo zero secco
        // del galleggiante (molte auto lo danno a quadro appena acceso) e gli impianti a 24 V.
        private val SANE_COOLANT = -39.0..180.0
        private val SANE_VOLTS = 6.0..18.0
        private val SANE_FUEL = 0.1..100.0
    }
}

/** Codici gia' visti su un'auto e spia accesa all'ultima lettura: si ricorda fra un viaggio e l'altro. */
data class ObdFaultMemory(val seen: Set<String> = emptySet(), val mil: Boolean = false) {

    /**
     * Lettura nuova: [codes] memorizzati, [mil] la spia (null se l'auto non la da'), [count] quanti
     * codici dichiara il PID 01. Restituisce cosa ricordare e l'avviso, se c'e' qualcosa di nuovo.
     *
     * Un codice si dimentica solo quando la centralina dice di non averne ([count] 0, o elenco
     * vuoto dopo la cancellazione, [cleared]): una risposta a meta' non lo fa sembrare nuovo dopo.
     */
    fun onRead(codes: List<String>, mil: Boolean?, count: Int?, cleared: Boolean = false): Pair<ObdFaultMemory, ObdAlert?> {
        val fresh = codes.filter { it !in seen }
        val forget = codes.isEmpty() && (cleared || (count == 0 && mil != true))
        val next = ObdFaultMemory(if (forget) emptySet() else seen + codes, mil ?: this.mil)
        val alert = when {
            fresh.isNotEmpty() -> ObdAlert(ObdAlertKind.DTC, codes = fresh, mil = mil == true)
            mil == true && !this.mil -> ObdAlert(ObdAlertKind.MIL, mil = true)
            else -> null
        }
        return next to alert
    }
}
