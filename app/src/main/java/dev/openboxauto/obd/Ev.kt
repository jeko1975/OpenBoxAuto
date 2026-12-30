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

    class Car(val names: List<Pair<String, String>>, val reads: List<Read>)

    val CARS: List<Car> = buildList {
        var names = emptyList<Pair<String, String>>()
        var reads = mutableListOf<Read>()
        Ev::class.java.getResourceAsStream("ev.txt")!!.bufferedReader().useLines { all ->
            for (l in all) {
                val p = l.split('|')
                if (p[0] == "car") {
                    names = p[1].split(';').map { it.substringBefore(':') to it.substringAfter(':') }
                    reads = mutableListOf()
                    add(Car(names, reads))
                } else if (p[0] == "read") reads += Read(CanAddress(p[2], p[3], p[4]), p[5], p[6].split(';').map { f ->
                    val v = f.split(',')
                    Field(when (v[0]) { "SPEED" -> ObdPid.SPEED; "ODOMETER" -> null; else -> ObdPid.valueOf("EV_${v[0]}") },
                        v[1].toInt(), v[2].toInt(), v[3].toDouble(), v[4].toDouble(), v[5] == "1", v[6] == "1")
                })
            }
        }
    }

    val REQUESTS: Set<String> = CARS.flatMap { c -> c.reads.map { it.cmd } }.toSet()
    val ADDRESSES: Set<CanAddress> = CARS.flatMap { c -> c.reads.map { it.address } }.toSet()

    /** La tabella dell'auto; null se non c'e'. Molti nomi (Kona, 500, Corsa) sono anche di auto a benzina: li' nessuno risponde. */
    fun of(make: String, model: String): Car? {
        val a = make.trim().lowercase()
        val b = model.trim().lowercase()
        if (a.isEmpty() || b.isEmpty()) return null
        return CARS.firstOrNull { c -> c.names.any { (m, n) -> m == a && matches(b, n) && (!HYBRID.containsMatchIn(b) || HYBRID.containsMatchIn(n)) } }
    }

    /** Un'ibrida non ha la batteria dell'elettrica con lo stesso nome: le vale solo una tabella da ibrida. */
    private val HYBRID = Regex("[iy]brid|\\bm?hev\\b|phev|plug|\\bgte\\b|\\bt[4-8]\\b|\\bem[- ]?i\\b|starship")

    /** Nomi che sono anche di auto a benzina: la tabella si prova, ma non basta il nome per dire che e' elettrica. */
    private val SHARED = Regex("(ioniq|kona|niro|golf|up!?|500|208|corsa|zs|xc40)( .*)?")
    fun surely(model: String): Boolean = model.trim().lowercase().let { m -> !SHARED.matches(m) || Regex("elet?[ckt]|(^|[^\\p{L}])e([^\\p{L}]|$)|\\bb?ev\\b|recharge|phev|plug|500e|ioniq [569]").containsMatchIn(m) }

    private fun matches(model: String, name: String): Boolean = when (name[0]) {
        '=' -> model == name.drop(1)
        '^' -> model.startsWith(name.drop(1))
        // A inizio parola: "up" non e' dentro "group".
        else -> Regex("(^|[^\\p{L}\\p{N}])" + Regex.escape(name)).containsMatchIn(model)
    }

    /** Il carburante dichiarato (PID 51) esclude la batteria di trazione? Benzina, gasolio, gas... Ma un'ibrida puo' dire benzina: li' vale il nome. */
    fun excluded(fuelType: Int?, model: String): Boolean = fuelType != null && fuelType in 1..7 && !surely(model)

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
