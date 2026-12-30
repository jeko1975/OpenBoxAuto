package dev.openboxauto.obd

/** I conti su una registrazione: strada, tempi, consumo. Gli stessi di OpenCarScan, coi metodi di [FuelCalc]. */
object TripCalc {
    /** [energy] in kWh, null senza batteria di trazione; [litres] null se l'auto non da' di che calcolarlo; tempi in secondi. */
    class Trip(val km: Double, val moving: Double, val still: Double, val max: Double, val litres: Double?, val energy: Double? = null) {
        /** kWh per 100 km. */
        val energyPer100: Double? get() = if (energy != null && km >= 0.5) energy / km * 100 else null
        val average: Double get() = if (moving > 0) km / moving * 3600 else 0.0
        /** Litri per 100 km; null su tratti troppo corti per dire qualcosa. */
        val per100: Double? get() = if (litres != null && litres > 0 && km >= 0.5) litres / km * 100 else null
    }

    /** [car]: carburante e cilindrata per il consumo; null = auto elettrica, non se ne parla. */
    fun of(r: ObdRecFile.Recording, car: FuelCalc.Car?): Trip {
        fun broken(a: Long, b: Long) = b - a > ObdRecFile.STEP_MS || r.gapBetween(a, b - 1)
        var km = 0.0
        var moving = 0.0
        var still = 0.0
        val s = r.series[ObdPid.SPEED.pid]
        if (s != null) for (i in 1 until s.size) {
            if (broken(s.t[i - 1], s.t[i])) continue
            val dt = (s.t[i] - s.t[i - 1]) / 1000.0
            val mean = (s.v[i] + s.v[i - 1]) / 2
            km += mean * dt / 3600
            if (mean > 1) moving += dt else still += dt
        }
        // Elettriche e ibride: uscita dalla batteria meno rientrata. Il segno cambia da un'auto all'altra, il totale di un viaggio no.
        val p = r.series[ObdPid.EV_POWER.pid]
        var energy: Double? = null
        if (p != null && p.size > 1) {
            var sum = 0.0
            for (i in 1 until p.size) if (!broken(p.t[i - 1], p.t[i])) sum += (p.v[i] + p.v[i - 1]) / 2 * (p.t[i] - p.t[i - 1])
            energy = kotlin.math.abs(sum) / 3_600_000
        }
        return Trip(km, moving, still, s?.v?.maxOrNull() ?: 0.0, car?.let { litres(r, it, ::broken) }, energy)
    }

    private fun litres(r: ObdRecFile.Recording, car: FuelCalc.Car, broken: (Long, Long) -> Boolean): Double? {
        val method = FuelCalc.method(r.series.keys, car.cc)
        val source = when (method) {
            FuelCalc.Method.RATE -> ObdPid.FUEL_RATE
            FuelCalc.Method.MASS -> ObdPid.FUEL_MASS
            FuelCalc.Method.MAF -> ObdPid.MAF
            FuelCalc.Method.MAP -> ObdPid.MAP
            FuelCalc.Method.NONE -> return null
        }.pid
        val s = r.series.getValue(source)
        val others = listOf(ObdPid.RPM, ObdPid.LAMBDA, ObdPid.INTAKE).mapNotNull { r.series[it.pid] }
        var out: Double? = null
        var beforeT = -1L
        var before = 0.0
        for (i in 0 until s.size) {
            val t = s.t[i]
            val now = HashMap<Int, Double>()
            now[source] = s.v[i]
            for (o in others) o.upTo(t).let { if (it >= 0) now[o.pid] = o.v[it] }
            val rate = FuelCalc.litersPerHour(now, method, car)
            if (rate == null) { beforeT = -1; continue }
            out = out ?: 0.0
            if (beforeT >= 0 && !broken(beforeT, t)) out += (rate + before) / 2 * (t - beforeT) / 3_600_000
            beforeT = t
            before = rate
        }
        return out
    }
}
