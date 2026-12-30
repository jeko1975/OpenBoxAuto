package dev.openboxauto.obd

/**
 * Batteria delle auto elettriche: carica, salute, tensione, corrente, temperature e celle. I dati non sono standard: ogni
 * marca ha i suoi, in ev.txt (progetto OBDb, CC BY-SA 4.0; lo scrive tools/ev.py). Solo letture (servizi 21 e 22).
 */
object Ev {
    /** [ObdPid.did] dei valori di qui: non e' un DID, dice solo che non si leggono col mode 01 ne' con [Psa]. */
    const val DID = 0x10000
    val PIDS: List<ObdPid> = ObdPid.entries.filter { it.did == DID }

    /** Un valore dentro la risposta: da che bit (contato dopo servizio e DID), quanti, scala e aggiunta. */
    class Field(val pid: ObdPid?, val bit: Int, val length: Int, val scale: Double, val add: Double, val signed: Boolean, val little: Boolean) {
        /** Null se mancano byte o il numero non e' credibile. */
        fun decode(data: List<Int>): Double? {
            if (data.size * 8 < bit + length) return null
            var n = 0L
            if (little) for (i in length / 8 - 1 downTo 0) n = (n shl 8) or data[bit / 8 + i].toLong()
            else for (i in bit until bit + length) n = (n shl 1) or (data[i / 8] shr (7 - i % 8) and 1).toLong()
            // Tutti uno = non disponibile; su un byte solo puo' essere un numero vero.
            if (length > 8 && !signed && n == (1L shl length) - 1) return null
            if (signed && n shr (length - 1) == 1L) n -= 1L shl length
            val v = n * scale + add
            return v.takeIf { it in range }
        }

        private val range get() = when (pid) { null -> 1.0..2_000_000.0; ObdPid.SPEED -> 0.0..300.0; else -> pid.plausible!! }
    }

    /** Una richiesta coi suoi valori; [Field.pid] null = chilometri totali. */
    class Read(val address: CanAddress, val cmd: String, val fields: List<Field>)

    /** [flags]: h = vale anche per le ibride, m = nome che hanno anche auto a benzina. */
    class Car(val names: List<Pair<String, String>>, val reads: List<Read>, val flags: String = "") {
        /** Tabella di un modello, e non di una marca intera, senza la tensione: se l'auto non dice che carburante usa si prova lo stesso. */
        val unproved: Boolean get() = names.none { it.second == "*" } && reads.none { r -> r.fields.any { it.pid == ObdPid.EV_VOLTAGE } }
    }

    /** Celle di una risposta, una dopo l'altra: la prima e' la numero [first]. */
    class Cells(val makes: List<String>, val address: CanAddress, val cmd: String, val first: Int, val bit: Int, val step: Int, val count: Int, val length: Int, val scale: Double, val add: Double) {
        fun decode(data: List<Int>): Map<Int, Double> = (0 until count).mapNotNull { i ->
            Field(ObdPid.EV_CELL_MAX, bit + i * step, length, scale, add, false, false).decode(data)?.let { first + i to it }
        }.toMap()
    }

    /** Batteria: vale una tabella sola. */
    val CARS: List<Car> = tables("ev.txt")
    /** Cambio, gomme ed energia (valori.txt, lo scrive tools/valori.py): [Car.flags] e' il gruppo, e di ogni gruppo vale una tabella. */
    val EXTRA: List<Car> = tables("valori.txt")
    val CELLS: List<Cells> = lines("valori.txt").filter { it.startsWith("cell|") }.map { l ->
        val p = l.split('|')
        val n = p.subList(7, 12).map { it.toInt() }
        Cells(p[1].split(';'), CanAddress(p[3], p[4], p[5]), p[6], n[0], n[1], n[2], n[3], n[4], p[12].toDouble(), p[13].toDouble())
    }

    private fun lines(file: String): List<String> = Ev::class.java.getResourceAsStream(file)!!.bufferedReader().readLines()

    private fun tables(file: String): List<Car> = buildList {
        var names = emptyList<Pair<String, String>>()
        var reads = mutableListOf<Read>()
        run {
            for (l in lines(file)) {
                val p = l.split('|')
                if (p[0] == "car") {
                    names = p[1].split(';').map { it.substringBefore(':') to it.substringAfter(':') }
                    reads = mutableListOf()
                    add(Car(names, reads, p.getOrElse(2) { "" }))
                } else if (p[0] == "read") reads += Read(CanAddress(p[2], p[3], p[4]), p[5], p[6].split(';').map { f ->
                    val v = f.split(',')
                    Field(when (v[0]) { "SPEED" -> ObdPid.SPEED; "ODOMETER" -> null; else -> ObdPid.valueOf(if (v[0].startsWith("GEAR_") || v[0].startsWith("TYRE_")) v[0] else "EV_${v[0]}") },
                        v[1].toInt(), v[2].toInt(), v[3].toDouble(), v[4].toDouble(), v[5] == "1", v[6] == "1")
                })
            }
        }
    }

    val REQUESTS: Set<String> = ((CARS + EXTRA).flatMap { c -> c.reads.map { it.cmd } } + CELLS.map { it.cmd }).toSet()
    val ADDRESSES: Set<CanAddress> = ((CARS + EXTRA).flatMap { c -> c.reads.map { it.address } } + CELLS.map { it.address }).toSet()

    /** Quella di tutte le auto, l'ultima: il PID standard 9A. */
    val ANY: Car get() = CARS.last()

    /** La tabella dell'auto: del suo modello, se no della sua marca, se no [ANY]. */
    fun of(make: String, model: String): Car {
        val a = plain(make)
        val b = plain(model)
        val hybrid = HYBRID.containsMatchIn(b)
        return CARS.first { c -> c === ANY || c.names.any { (m, n) ->
            plain(m) == a && (n == "*" || b.isNotEmpty() && matches(b, plain(n))) && (!hybrid || 'h' in c.flags || HYBRID.containsMatchIn(n))
        } }
    }

    /** Letture di cambio, gomme ed energia: di ogni gruppo la tabella del modello, se no quella della marca. */
    fun others(make: String, model: String): List<Read> {
        val a = plain(make)
        val b = plain(model)
        val out = linkedMapOf<String, List<Read>>()
        for (c in EXTRA) if (c.flags !in out && c.names.any { (m, n) -> plain(m) == a && (n == "*" || b.isNotEmpty() && matches(b, plain(n))) }) out[c.flags] = c.reads
        return out.values.flatten()
    }

    /** Celle che le auto della marca possono dare, per centralina. */
    fun cellsOf(make: String): List<List<Cells>> =
        CELLS.filter { c -> c.makes.any { plain(it) == plain(make) } }.groupBy { it.address to it.cmd.take(2) }.values.toList()

    /** Minuscolo e senza trattini: «CR-V» e «CR V» sono la stessa auto. */
    private fun plain(name: String) = name.trim().lowercase().replace(SPACES, " ")
    private val SPACES = Regex("[\\s-]+")

    /** Un'ibrida non ha la batteria dell'elettrica con lo stesso nome: le vale solo una tabella da ibrida. */
    private val HYBRID = Regex("[iy]brid|\\bm?hev\\b|phev|plug|\\bgte\\b|\\bt[4-8]\\b|\\bem[- ]?i\\b|starship")

    private val ELECTRIC = Regex("elet?[ckt]|\\bb?ev\\b|recharge|phev|plug|500e|(?<!mild )(?<!mild-)\\be?h?[iy]brid|\\bhev\\b|energi\\b|\\bgte\\b|\\bt8\\b|4xe|tfsi ?e\\b|[0-9]{2} ?d?x?e\\b|[0-9]{3}h\\b")
    private val LONE_E = Regex("(^|[^\\p{L}])e([^\\p{L}]|$)")

    /**
     * Marca e modello bastano a dire che e' elettrica o ibrida? La «E» da sola vuol dire elettrica (e-208, Corsa-e), ma non
     * sulla Classe E ne' sulla E-Pace.
     */
    fun surely(make: String, model: String): Boolean {
        val m = model.trim().lowercase()
        val a = make.trim().lowercase()
        return 'm' !in of(make, model).flags || ELECTRIC.containsMatchIn(m) || !a.startsWith("mercedes") && !a.startsWith("jaguar") && LONE_E.containsMatchIn(m)
    }

    /** Ibrida che si ricarica dalla presa e va a benzina: lo dice il nome. Restano fuori quelle che esistono anche a gasolio (Mercedes, Volvo D6). */
    fun petrolPlugIn(make: String, model: String): Boolean =
        !plain(make).startsWith("mercedes") && PLUG.containsMatchIn(plain(model)) && !DIESEL.containsMatchIn(plain(model))
    /** Si ricarica dalla presa, per quanto dice il nome: plug-in di ogni carburante ed elettriche che si chiamano cosi'. */
    fun plugIn(make: String, model: String): Boolean = plain(model).let { PLUG.containsMatchIn(it) || BEV.containsMatchIn(it) } || plain(make) == "tesla"
    private val BEV = Regex("\\bb?ev\\b|elet?[ckt]tr|500e|recharge|\\be[ -](?!pace|class)[a-z0-9]")
    private val PLUG = Regex("phev|plug|\\bgte\\b|\\bt[68]\\b|\\bem ?i\\b|starship")
    private val DIESEL = Regex("diesel|\\bd[0-9]?\\b|[tc]r?di\\b|hdi\\b")

    /** V: sotto e' la batteria di un'ibrida leggera, o un numero che non c'entra. */
    const val TRACTION = 100.0
    /** Tensione e corrente della batteria di trazione. */
    const val HYBRID_PID = 0x9A

    private fun matches(model: String, name: String): Boolean = when (name[0]) {
        '=' -> model == name.drop(1)
        '^' -> model.startsWith(name.drop(1))
        // A inizio parola: "up" non e' dentro "group".
        else -> Regex("(^|[^\\p{L}\\p{N}])" + Regex.escape(name)).containsMatchIn(model)
    }

    /** Il carburante dichiarato (PID 51) dice che una batteria di trazione c'e': elettrica o ibrida. Un'ibrida pero' puo' dire benzina. */
    fun electrified(fuelType: Int?): Boolean = fuelType == 8 || fuelType in 15..21

    /** Quello che si ricava dagli altri: potenza e differenza fra le celle. */
    fun derive(values: MutableMap<Int, Double>, readAt: MutableMap<Int, Long>, now: Long) {
        fun put(p: ObdPid, a: ObdPid, b: ObdPid, f: (Double, Double) -> Double) {
            val x = values[a.pid]
            val y = values[b.pid]
            if (x == null || y == null) values.remove(p.pid) else {
                values[p.pid] = f(x, y)
                readAt[p.pid] = now
            }
        }
        put(ObdPid.EV_POWER, ObdPid.EV_VOLTAGE, ObdPid.EV_CURRENT) { v, i -> v * i / 1000 }
        put(ObdPid.EV_CELL_DELTA, ObdPid.EV_CELL_MAX, ObdPid.EV_CELL_MIN) { a, b -> (a - b).coerceAtLeast(0.0) * 1000 }
    }
}
