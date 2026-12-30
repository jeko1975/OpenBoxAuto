package dev.openboxauto.obd

import android.os.SystemClock
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Adattatore ELM327 finto, per provare scheda e configurazione senza auto: risponde a byte
 * come uno vero (eco finche' non arriva ATE0, "SEARCHING..." alla prima richiesta, prompt '>',
 * risposte CAN senza spazi dopo ATS0), cosi' passa dallo stesso [Elm327] dell'adattatore vero.
 *
 * Valori: 15 secondi fermi al minimo e un giro di guida di 90 (velocita' e giri che salgono e
 * scendono), motore e olio che si scaldano in due minuti, carburante che cala piano; flusso
 * d'aria (MAF) e tipo di carburante (benzina) per la scheda Consumi, il consumo dichiarato (5E)
 * solo se lo si chiede con --es pids. Due codici
 * memorizzati, spia accesa; il mode 04 li cancella fino al prossimo collegamento.
 * Con [forced], [codes] e [milOn] si provano gli avvisi alla guida ([ObdAlerts]). Con [supported],
 * [startup] comincia a motore spento e poi lo avvia, per lo storico della batteria. Con [withDtcs] e [scenario] (DebugObdActivity) si provano auto che danno meno dati o rispondono in
 * un altro modo; le risposte su codici, spia e controlli stanno in [SimulatedDiag].
 */
class SimulatorTransport : ObdTransport {

    private val pending = ArrayDeque<Byte>()
    private val line = StringBuilder()
    private var echo = true
    private var spaces = true
    private var headers = false
    private var searched = false
    /** Dopo ATSH6A8 le richieste vanno solo alla centralina motore PSA. */
    private var psaAddress = false
    /** Dopo ATSH verso una centralina sola: il suo indirizzo. */
    private var target = ""
    /** Dopo ATFCSM1 le risposte PSA lunghe arrivano intere; se no solo il primo frame, come dal vero. */
    private var flow = false
    private var open = false
    /** Codici cancellati col mode 04: tornano al prossimo collegamento, come un guasto vero. */
    private var cleared = false
    private val diag get() = SimulatedDiag(if (scenario == SimScenario.FAULTS && !withDtcs) SimScenario.CLEAN else scenario,
        cleared, headers, codes, milOn)
    private val start = SystemClock.elapsedRealtime()

    override fun open() {
        if (!hurry) Thread.sleep(400) // come il collegamento Bluetooth, un po' di attesa
        open = true
    }

    override fun close() {
        open = false
    }

    override val input: InputStream = object : InputStream() {
        override fun available(): Int = synchronized(pending) { pending.size }
        override fun read(): Int = synchronized(pending) { pending.removeFirstOrNull()?.toInt()?.and(0xFF) ?: -1 }
        override fun read(b: ByteArray, off: Int, len: Int): Int = synchronized(pending) {
            if (!open) throw IOException("simulatore chiuso")
            var n = 0
            while (n < len && pending.isNotEmpty()) b[off + n++] = pending.removeFirst()
            n
        }
    }

    override val output: OutputStream = object : OutputStream() {
        override fun write(b: Int) {
            if (!open) throw IOException("simulatore chiuso")
            val c = b.toChar()
            if (c == '\r') {
                val cmd = line.toString().trim()
                line.clear()
                answer(cmd)
            } else line.append(c)
        }
    }

    private fun reply(text: String, delayMs: Long = 30) {
        if (!hurry) Thread.sleep(delayMs)
        val bytes = "$text\r\r>".toByteArray(Charsets.US_ASCII)
        synchronized(pending) { bytes.forEach { pending.addLast(it) } }
    }

    private fun answer(raw: String) {
        val cmd = raw.replace(" ", "").uppercase()
        val prefix = if (echo) "$raw\r" else ""
        when {
            cmd == "ATZ" -> { echo = true; spaces = true; headers = false; searched = false; psaAddress = false; target = ""; flow = false; reply("$prefix\rELM327 v1.5", 300) }
            cmd == "ATE0" -> { echo = false; reply("${prefix}OK") }
            cmd == "ATS0" -> { spaces = false; reply("${prefix}OK") }
            cmd == "ATDPN" -> reply(prefix + diag.protocol)
            cmd == "ATH1" && diag.refusesHeaders -> reply("$prefix?")
            cmd == "ATH1" || cmd == "ATH0" -> { headers = cmd == "ATH1"; reply("${prefix}OK") }
            cmd == "ATRV" -> reply("$prefix%.1fV".format(java.util.Locale.ROOT, volts(rpmNow()) - 0.1))
            cmd.startsWith("ATSH") -> {
                target = cmd.drop(4).takeIf { it !in listOf("7DF", "DB33F1", "C233F1", "686AF1") }.orEmpty()
                psaAddress = psa && target == "6A8"
                reply("${prefix}OK")
            }
            cmd == "ATFCSM1" || cmd == "ATFCSM0" -> { flow = cmd == "ATFCSM1"; reply("${prefix}OK") }
            cmd.startsWith("AT") -> reply("${prefix}OK")
            target.isNotEmpty() && !psaAddress -> reply(prefix + ecuAnswer(cmd).joinToString("\r") { if (it.contains(' ')) it else fmt(it) }, 25)
            psa && psaAddress && cmd == Psa.FAULTS -> reply(prefix + psaFaultsAnswer().joinToString("\r") { fmt(it) }, 60)
            psaAddress || cmd.startsWith("22") -> reply(prefix + if (psa && psaAddress && cmd.length == 6 && cmd.startsWith("22")) fmt(psaAnswer(cmd.substring(2))) else "NO DATA")
            cmd in listOf("03", "07", "0A") || cmd.startsWith("02") || cmd.startsWith("06") ->
                reply(prefix + diag.answer(cmd).joinToString("\r") { if (it.contains(' ')) it else fmt(it) }, 60)
            cmd == "04" -> { cleared = true; reply(prefix + fmt("44"), 300) }
            cmd == "0902" -> reply(prefix + vinAnswer())
            cmd == "0101" || cmd == "0141" && 0x41 in supported ->
                reply(prefix + diag.answer(cmd).joinToString("\r") { fmt(it) }, 40)
            cmd.length == 4 && cmd.startsWith("01") -> {
                val pid = cmd.substring(2).toIntOrNull(16)
                val first = !searched
                searched = true
                val data = pid?.let { mode01(it) }
                val body = if (data == null) "NO DATA" else diag.render(listOf(SimulatedDiag.Msg(0, "41%02X".format(pid) + data))).joinToString("\r") { if (it.contains(' ')) it else fmt(it) }
                // Prima richiesta: ricerca del protocollo, come l'ELM327 con ATSP0.
                reply(prefix + (if (first) "SEARCHING...\r" else "") + body, if (first) 1500 else 40)
            }
            cmd.length in 6..14 && cmd.startsWith("01") && diag.protocol.last() in '6'..'9' -> { // piu' valori insieme
                val some = cmd.drop(2).chunked(2).joinToString("") { x -> x.toIntOrNull(16)?.let { mode01(it) }?.let { x + it }.orEmpty() }
                reply(prefix + if (some.isEmpty()) "NO DATA" else diag.render(listOf(SimulatedDiag.Msg(0, "41$some"))).joinToString("\r") { if (it.contains(' ')) it else fmt(it) }, 40)
            }
            else -> reply("$prefix?")
        }
    }

    /** Le centraline finte: motore, cambio, ABS, quadro e un climatizzatore che non dice i guasti; piu' la batteria di [evCar]. */
    private fun ecuAnswer(cmd: String): List<String> {
        if (scenario == SimScenario.KLINE || scenario == SimScenario.ISO) return listOf(oldAnswer(cmd) ?: "NO DATA")
        val bytes = evAnswer(cmd)
        val hex = bytes ?: when (cmd) {
            Ecus.FAULTS -> when (target) {
                "7E0" -> "5902FF" + if (cleared) "" else codes.joinToString("") { SimulatedDiag.hex(it) + "002F" }
                "7E1" -> "5902FF"
                "760" -> "5902FF" + if (cleared) "" else "40351309" + "C1008708"
                "720" -> "5902FF" + if (cleared) "" else "D1401604"
                "733" -> "7F1911"
                "D01635" -> if (evCar?.reads?.any { it.address.tx.endsWith(target) } == true) "5902FF" else null
                else -> null
            }
            "22F187", "22F189" -> ECU_NAMES[target]?.let { n -> "62" + cmd.drop(2) + (if (cmd == "22F187") n else "V0${n.last()}.10").toByteArray().joinToString("") { "%02X".format(it) } }
            else -> if (target in ECU_NAMES) "7F2231" else null
        } ?: return listOf("NO DATA")
        return SimulatedDiag(SimScenario.CLEAN, false).render(listOf(SimulatedDiag.Msg(0, hex)))
    }

    /** Senza CAN: un motore che vuole la richiesta 1800, un ABS, un airbag che si legge solo come le Renault, un quadro che non dice i guasti. */
    private fun oldAnswer(cmd: String): String? {
        val name = mapOf("8110F1" to "SIM-ENGINE-01", "8128F1" to "SIM-ABS-03", "8158F1" to "SIM-AIRBAG-06", "8160F1" to "SIM-CLUSTER-04")[target] ?: return null
        val faults = when (target to cmd) {
            "8110F1" to "1800FF00" -> "5802013360042020"
            "8128F1" to "1802FF00" -> "58014035E0"
            "8158F1" to "17FF00" -> "5700"
            else -> null
        }
        return when {
            faults != null -> if (cleared) faults.take(2) + "00" else faults
            cmd == "1A87" -> "5A87" + name.toByteArray().joinToString("") { "%02X".format(it) }
            else -> "7F${cmd.take(2)}12"
        }
    }

    private fun positive(cmd: String, bits: BooleanArray) =
        "%02X".format(cmd.take(2).toInt(16) + 0x40) + cmd.drop(2) + bits.toList().chunked(8).joinToString("") { b -> "%02X".format(b.fold(0) { a, x -> a * 2 + if (x) 1 else 0 }) }

    /** La batteria di [evCar]: i valori messi nei bit che dice la tabella. */
    private fun evAnswer(cmd: String): String? {
        val fields = (more + evCar?.reads.orEmpty()).filter { it.cmd == cmd && it.address.tx.endsWith(target) }.flatMap { it.fields }
        val cells = if (evCar == null) emptyList() else Ev.CELLS.filter { it.cmd == cmd && it.address.tx.endsWith(target) }
        if (fields.isEmpty() && cells.isEmpty()) return null
        val t = (SystemClock.elapsedRealtime() - start) / 1000.0
        val speed = mode01(0x0D)?.toInt(16) ?: 0
        val bits = BooleanArray(((fields.map { it.bit + it.length } + cells.map { it.bit + it.step * (it.count - 1) + it.length }).max() + 7) / 8 * 8)
        for (c in cells) for (i in 0 until c.count) { // vicine fra loro, tranne la 37
            val cell = c.first + i
            val n = Math.round(((if (cell == 37) 3.71 else 3.82 + cell % 7 * 0.002) - c.add) / c.scale)
            for (k in 0 until c.length) bits[c.bit + i * c.step + k] = n shr (c.length - 1 - k) and 1L == 1L
        }
        for (f in fields.distinctBy { it.pid }) { // di piu' formati dello stesso valore, il primo
            val v = when (f.pid) {
                null -> 23_456.0
                ObdPid.SPEED -> speed.toDouble()
                ObdPid.EV_SOC -> 68.0 - t / 120
                ObdPid.EV_SOH -> 96.0
                ObdPid.EV_VOLTAGE -> 372 - speed * 0.1
                ObdPid.EV_CURRENT -> 1.5 + speed * 0.7 + 18 * sin(t / 4) * (if (speed > 0) 1 else 0)
                ObdPid.EV_RANGE -> 291 - t / 60
                ObdPid.EV_TEMP -> 25.0
                ObdPid.EV_TEMP_MAX -> 27.0
                ObdPid.EV_TEMP_MIN -> 24.0
                ObdPid.EV_CELL_MAX -> 3.84
                ObdPid.EV_CELL_MIN -> 3.82
                ObdPid.GEAR_OIL -> min(84.0, 25 + t * 0.4)
                ObdPid.TYRE_FL, ObdPid.TYRE_FR -> 2.4
                ObdPid.TYRE_RL -> 2.3
                ObdPid.TYRE_RR -> 1.9
                ObdPid.EV_ENERGY_IN -> 5120.0
                ObdPid.EV_ENERGY_OUT -> 4890.0
                else -> 0.0
            }
            val n = Math.round((v - f.add) / f.scale)
            for (i in 0 until f.length) {
                val at = if (f.little) f.length - 8 - i / 8 * 8 + i % 8 else i
                bits[f.bit + at] = n shr (f.length - 1 - i) and 1L == 1L
            }
        }
        return positive(cmd, bits)
    }

    /** Servizio 22 della centralina motore PSA: una diesel con filtro e AdBlue; quello che non ha lo rifiuta (31). */
    private fun psaAnswer(did: String): String {
        fun word(v: Double) = "%04X".format(v.toInt() and 0xFFFF)
        val t = (SystemClock.elapsedRealtime() - start) / 1000.0
        val data = when (did) {
            "D40A" -> mode01(0x05)?.let { word(it.toInt(16) - 40.0) }
            "D400" -> mode01(0x0C)?.let { word(it.toInt(16) / 4.0) }
            "D467" -> word(87 * 16.0)
            "D497" -> "%08X".format(((6.5 + 3 * sin(t / 9)) * 1024).toInt())
            "D496" -> word(18 * 2.0)
            "D49C" -> "%08X".format(98_765 + (t / 60).toInt())
            "D43F" -> word(7_400.0)
            "D536" -> word(12_600.0)
            "D52F" -> word((41 + t / 60) * 10.24)
            "D519" -> word((312 + t / 60) * 16)
            "D525" -> word(486 * 16.0)
            "D530" -> word(112_000 / 16.0)
            "D513" -> "%02X".format(4_300 / 50)
            else -> null
        }
        return if (data == null) "7F2231" else "62$did$data"
    }

    /** Servizio 19: i codici [psaCodes], che al mode 03 l'auto finta non da'. Il mode 04 cancella anche questi. */
    private fun psaFaultsAnswer(): List<String> {
        val hex = "5902FF" + if (cleared) "" else psaCodes.joinToString("") { SimulatedDiag.hex(it) + "132F" }
        val lines = SimulatedDiag(SimScenario.CLEAN, false).render(listOf(SimulatedDiag.Msg(0, hex)))
        return if (flow) lines else lines.take(2)
    }

    /** Telaio finto (WMI di Geely, anno 2025 = "S"), in tre frame CAN come un adattatore vero. */
    private fun vinAnswer(): String {
        val hex = VIN.toByteArray(Charsets.US_ASCII).joinToString("") { "%02X".format(it) }
        return listOf("014", "0:490201" + hex.substring(0, 6), "1:" + hex.substring(6, 20), "2:" + hex.substring(20))
            .joinToString("\r") { fmt(it) }
    }

    /** Con gli spazi accesi (prima di ATS0) i byte escono separati, come sull'adattatore vero. */
    private fun fmt(hex: String): String = if (spaces) hex.chunked(2).joinToString(" ") else hex

    private fun mode01(pid: Int): String? {
        if (pid % 0x20 == 0 && pid <= 0xA0) return bitmap(pid)
        if (pid !in supported) return null
        forced[pid]?.let { return encode(pid, it) }
        val all = (SystemClock.elapsedRealtime() - start) / 1000.0
        if (startup && all < STARTUP_S) return beforeStart(pid, all)
        val t = if (startup) all - STARTUP_S else all
        // Giro di 105 s: 15 s fermi al minimo (per provare la cancellazione dei codici),
        // poi 0 -> 110 km/h -> 0 in 90 s.
        val tc = t % 105
        val phase = ((tc - 15) / 90).coerceAtLeast(0.0)
        val speed = if (tc < 15 || parked) 0.0 else max(0.0, 110 * sin(phase * PI) * 1.15 - 8)
        val gear = when { speed < 20 -> 1; speed < 40 -> 2; speed < 60 -> 3; speed < 85 -> 4; else -> 5 }
        val rpm = if (speed < 1) 780.0 else min(5200.0, 900 + speed * 3000 / (gear * 22.0))
        val coolant = min(90.0, 22 + t * 0.6)
        val load = if (speed < 1) 18.0 else 25 + 35 * sin(phase * PI * 4).coerceAtLeast(0.0)
        // Circa 2 l/h su un serbatoio da 50 l: cala come con i consumi qui sotto.
        val fuel = max(5.0, 62 - t / 900)
        // Aria aspirata (g/s): minimo ~2,3, cresce con velocita' e carico. A 110 km/h con carico
        // medio ~20 g/s, cioe' ~6 l/100 km di benzina; il consumo dichiarato (5E) ne deriva.
        val maf = if (rpm <= 0) 0.0 else 2.3 + speed * 0.10 + (if (speed < 1) 0.0 else load * 0.18)
        val rate = maf / 14.7 / 745 * 3600
        val volts = volts(rpm)
        return when (pid) {
            0x0D -> "%02X".format(speed.toInt())
            0x0C -> (rpm * 4).toInt().let { "%02X%02X".format(it / 256, it % 256) }
            0x05 -> "%02X".format((coolant + 40).toInt())
            0x04 -> "%02X".format((load * 255 / 100).toInt())
            0x2F -> "%02X".format((fuel * 255 / 100).toInt())
            0x42 -> (volts * 1000).toInt().let { "%02X%02X".format(it / 256, it % 256) }
            0x0F -> "%02X".format(24 + 40)
            0x11 -> "%02X".format(((if (speed < 1) 0.0 else load * 0.8) * 255 / 100).toInt())
            0x0B -> "%02X".format((30 + load * 1.9).toInt()) // oltre i 100 kPa sotto carico: il turbo spinge
            0x33 -> "%02X".format(100)
            0x3C -> ((min(620.0, 60 + t * 6) + load * 2 + 40) * 10).toInt().let { "%02X%02X".format(it / 256, it % 256) }
            0x5C -> "%02X".format((min(98.0, 20 + t * 0.45) + 40).toInt())
            0x46 -> "%02X".format(12 + 40)
            0x10 -> (maf * 100).toInt().let { "%02X%02X".format(it / 256, it % 256) }
            0x5E -> (rate * 20).toInt().let { "%02X%02X".format(it / 256, it % 256) }
            0x44 -> 32768.let { "%02X%02X".format(it / 256, it % 256) } // lambda 1: benzina
            0x06 -> "%02X".format((128 + 4 * sin(t / 3)).toInt())
            0x07 -> "84"
            0x0E -> "%02X".format(((if (speed < 1) 8.0 else 30 - load * 0.3) * 2 + 128).toInt())
            0x15 -> "%02XFF".format((130 + 12 * sin(t / 5)).toInt())
            0x1F -> "%04X".format(t.toInt())
            0x21, 0x4D -> "0000"
            0x23 -> "%04X".format(((40 + load * 1.6) * 10).toInt())
            0x2E -> "%02X".format((if (speed < 1) 0.0 else load * 0.9).toInt())
            0x30 -> "0E"
            0x31 -> "%04X".format(412 + (t / 60).toInt())
            0x34 -> "%04X8000".format((32768 * (1 + 0.03 * sin(t))).toInt())
            0x43 -> "%04X".format((load * 0.9 * 255 / 100).toInt())
            0x45, 0x47, 0x4C -> "%02X".format(((if (speed < 1) 0.0 else load * 0.8) * 255 / 100).toInt())
            0x49 -> "%02X".format(((if (speed < 1) 0.0 else load * 0.7) * 255 / 100 + 38).toInt())
            0x4E -> "%04X".format(1_310 + (t / 60).toInt())
            0x61, 0x62 -> "%02X".format((125 + load * 0.9).toInt())
            0x63 -> "%04X".format(230)
            0x70 -> (32 * (100 + load * 1.2)).toInt().let { "03%04X%04X0000000000".format(it, it - 40) }
            0xA6 -> "%08X".format(((54_321 + t / 60) * 10).toInt()) // chilometri totali (solo con --es pids)
            0x51 -> if (evCar != null) "08" else if (scenario == SimScenario.DIESEL) "04" else "01" // elettrica, gasolio o benzina
            else -> null
        }
    }

    /** Con [startup]: quadro acceso a motore fermo, un secondo e mezzo di motorino, poi il motore parte. */
    private fun rpmNow(): Double {
        val all = (SystemClock.elapsedRealtime() - start) / 1000.0
        return if (!startup || all >= STARTUP_S) 780.0 else if (all < STARTUP_S - 1.5) 0.0 else 210.0
    }

    private fun volts(rpm: Double): Double {
        val t = (SystemClock.elapsedRealtime() - start) / 1000.0
        return if (rpm >= 400) 14.1 + 0.15 * sin(t / 7) else if (rpm > 0) restVolts - 2.6 else restVolts
    }

    private fun beforeStart(pid: Int, all: Double): String? = when (pid) {
        0x0D, 0x04, 0x11, 0x10, 0x5E -> if (pid == 0x10 || pid == 0x5E) "0000" else "00"
        0x0C -> (rpmNow() * 4).toInt().let { "%02X%02X".format(it / 256, it % 256) }
        0x42 -> (volts(rpmNow()) * 1000).toInt().let { "%02X%02X".format(it / 256, it % 256) }
        0x05, 0x5C, 0x0F, 0x46 -> "%02X".format(12 + 40)
        0x2F -> "%02X".format(62 * 255 / 100)
        0x0B, 0x33 -> "64"
        0x51 -> if (scenario == SimScenario.DIESEL) "04" else "01"
        else -> null
    }

    /** Bitmap dei PID supportati da [base]+1 a [base]+32; l'ultimo bit = esiste la pagina dopo. */
    private fun bitmap(base: Int): String? {
        if (base != 0 && supported.none { it > base }) return null
        var bits = 0L
        for (pid in supported) if (pid in base + 1..base + 32) bits = bits or (1L shl (32 - (pid - base)))
        if (supported.any { it > base + 32 }) bits = bits or 1L
        return "%08X".format(bits)
    }

    /** Un valore forzato nei byte della risposta (il contrario di [ObdPid.decode]). */
    private fun encode(pid: Int, v: Double): String? = when (pid) {
        0x05, 0x46 -> "%02X".format((v + 40).toInt().coerceIn(0, 255))
        0x2F -> "%02X".format(Math.round(v * 255 / 100).toInt().coerceIn(0, 255))
        0x42 -> Math.round(v * 1000).toInt().coerceIn(0, 65535).let { "%02X%02X".format(it / 256, it % 256) }
        0x0C -> (v * 4).toInt().coerceIn(0, 65535).let { "%02X%02X".format(it / 256, it % 256) }
        else -> null
    }

    companion object {
        /** Letture di cambio, gomme ed energia a cui l'auto finta risponde. */
        @Volatile var more: List<Ev.Read> = emptyList()

        /** Telaio dell'auto finta: costruttore Geely (L6T), anno del modello 2025 (S), il resto a zero. */
        const val VIN = "L6T000000S0000001"

        /** PID che l'auto finta dice di avere (DebugObdActivity --es pids). */
        @Volatile
        var supported: Set<Int> = setOf(0x01, 0x04, 0x05, 0x06, 0x07, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x15, 0x1F, 0x21, 0x23, 0x2E, 0x2F, 0x30, 0x31, 0x33, 0x34,
            0x3C, 0x41, 0x42, 0x43, 0x44, 0x45, 0x46, 0x47, 0x49, 0x4C, 0x4D, 0x4E, 0x51, 0x5C, 0x61, 0x62, 0x63, 0x70)

        @Volatile
        var withDtcs = true

        /** Codici memorizzati (con la diagnosi FAULTS): P0133 (sonda lambda lenta) e P0420 (catalizzatore). */
        @Volatile
        var codes: List<String> = listOf("P0133", "P0420")

        /** Spia motore; null = accesa se ci sono codici. */
        @Volatile
        var milOn: Boolean? = null

        /** Valori fissi per PID: liquido 05, tensione 42, carburante 2F, giri 0C (--es force). */
        @Volatile
        var forced: Map<Int, Double> = emptyMap()
        /** Come risponde l'auto finta alla diagnosi (DebugObdActivity --es diag). */
        @Volatile
        var scenario = SimScenario.FAULTS

        /** Il collegamento comincia a motore spento e l'auto finta si avvia dopo [STARTUP_S] secondi (--ez start true). */
        @Volatile
        var startup = false
        /** Tensione a riposo dell'auto finta. */
        @Volatile
        var restVolts = 12.4
        private const val STARTUP_S = 25.0

        /** Senza le attese di un adattatore vero: per i test. */
        @Volatile
        internal var hurry = false
        /** L'auto elettrica di cui l'auto finta fa anche la batteria di trazione; null = a benzina. */
        @Volatile
        var evCar: Ev.Car? = null
        /** Per le prove: vale al posto dell'auto del garage. */
        @Volatile
        var evTest: Ev.Car? = null
        private val ECU_NAMES = mapOf("7E0" to "SIM-ENGINE-01", "7E1" to "SIM-GEARBOX-02", "760" to "SIM-ABS-03", "720" to "SIM-CLUSTER-04", "733" to "SIM-CLIMATE-05")

        /** L'auto finta e' una PSA diesel e da' anche i dati di [Psa] (--ez psa true). */
        @Volatile
        var psa = false

        /** Codici che l'auto finta PSA da' solo alla richiesta diretta (--es psacodes). */
        @Volatile
        var psaCodes: List<String> = listOf("P1435", "P1434")

        /** Auto ferma al minimo (DebugObdActivity --ez parked true): per provare la cancellazione. */
        @Volatile
        var parked = false
    }
}
