package dev.openboxauto.obd

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale

/**
 * Formato delle registrazioni OBD (.ocs, lo stesso di OpenCarScan su telefono e PC) e conti sui dati
 * registrati, senza Android (ObdRecFileTest).
 *
 * "OCSR", versione (1 byte), ora di inizio (ms, 8 byte), id dell'auto nel garage e carburante (1 byte di
 * lunghezza e testo); poi un pezzo per lettura: ms dalla lettura prima (varint), numero del valore
 * ([ObdPid.pid]), differenza dal valore prima in centesimi (varint zigzag). Circa 4 byte per valore: un'ora
 * di viaggio sta in poche centinaia di KB. Un numero oltre 0xFF sta dopo il byte EF, in due byte; da 0xF0 in su
 * gli eventi. I file .obr di prima ("OBXR") sono uguali ma senza carburante, e si leggono ancora. Se l'app viene chiusa a
 * meta' di una scrittura il file resta buono fino all'ultima lettura intera.
 * Nel file non ci sono telaio, targa ne' indirizzo dell'adattatore.
 */
object ObdRecFile {
    private val MAGIC = "OCSR".toByteArray(Charsets.US_ASCII)
    private val OLD_MAGIC = "OBXR".toByteArray(Charsets.US_ASCII)
    /** Il numero del valore sta nei due byte dopo. */
    private const val WIDE = 0xEF
    private const val VERSION = 1
    /** Codice guasto gia' presente alla prima lettura; 2 byte del codice. */
    private const val EV_CODE_OLD = 0xF0
    /** Codice guasto comparso durante la registrazione; 2 byte del codice. */
    private const val EV_CODE_NEW = 0xF1
    /** Collegamento caduto: fra prima e dopo non si sa niente. */
    private const val EV_GAP = 0xF2

    /** Due letture piu' lontane di cosi' non si uniscono. */
    const val STEP_MS = 15_000L

    class Header(val start: Long, val car: String, val fuel: String = "")

    /** Letture di un valore: ms dall'inizio e valore. */
    class Series(val pid: Int, val t: LongArray, val v: DoubleArray) {
        val size get() = t.size

        /** Posto dell'ultima lettura non dopo [time]; -1 se non ce n'e'. */
        fun upTo(time: Long): Int = t.binarySearch(time).let { if (it >= 0) it else -it - 2 }
    }

    data class Code(val t: Long, val code: String, val isNew: Boolean)

    class Recording(
        val header: Header,
        /** Per PID, nell'ordine di [ObdPid]. */
        val series: Map<Int, Series>,
        val codes: List<Code>,
        val gaps: List<Long>,
        val durationMs: Long,
    ) {
        /** C'e' un'interruzione fra due letture? Allora non si uniscono. */
        fun gapBetween(a: Long, b: Long): Boolean {
            val i = gaps.binarySearch(a)
            val next = if (i >= 0) i else -i - 1
            return next < gaps.size && gaps[next] <= b
        }

        /** I valori all'istante [t]; quelli troppo vecchi mancano. */
        fun at(t: Long): Map<Int, Double> = buildMap {
            for ((p, s) in series) s.upTo(t).let { if (it >= 0 && t - s.t[it] < STEP_MS) put(p, s.v[it]) }
        }
    }

    class BadFile(message: String) : Exception(message)

    /** Scrive in [out]; chi la usa ci mette un buffer e un thread suo. */
    class Writer(private val out: OutputStream, header: Header) {
        private var lastT = 0L
        private val lastV = HashMap<Int, Long>()
        var bytes = 0L
            private set

        init {
            val b = ByteArrayOutputStream()
            b.write(MAGIC)
            b.write(VERSION)
            for (i in 7 downTo 0) b.write((header.start ushr (i * 8)).toInt() and 0xFF)
            for (s in listOf(header.car, header.fuel)) s.toByteArray(Charsets.UTF_8).let { it.copyOf(minOf(255, it.size)) }.let { b.write(it.size); b.write(it) }
            emit(b)
        }

        private fun emit(b: ByteArrayOutputStream) {
            out.write(b.toByteArray())
            bytes += b.size()
        }

        private fun head(t: Long, code: Int) = ByteArrayOutputStream(8).also {
            // Mai indietro nel tempo: due letture quasi insieme possono arrivare scambiate.
            varint(it, (t - lastT).coerceAtLeast(0))
            lastT = maxOf(lastT, t)
            it.write(code)
        }

        fun value(t: Long, pid: Int, v: Double) {
            if (pid !in 1..0xFFFF || pid in WIDE..0xFF || !v.isFinite()) return
            val b = head(t, if (pid > 0xFF) WIDE else pid)
            if (pid > 0xFF) { b.write(pid shr 8); b.write(pid and 0xFF) }
            val raw = Math.round(v * 100)
            val d = raw - (lastV.put(pid, raw) ?: 0L)
            varint(b, (d shl 1) xor (d shr 63))
            emit(b)
        }

        fun code(t: Long, code: String, isNew: Boolean) {
            val raw = codeBytes(code) ?: return
            val b = head(t, if (isNew) EV_CODE_NEW else EV_CODE_OLD)
            b.write(raw shr 8)
            b.write(raw and 0xFF)
            emit(b)
        }

        fun gap(t: Long) = emit(head(t, EV_GAP))

        private fun varint(b: ByteArrayOutputStream, value: Long) {
            var x = value
            while (x and 0x7F.inv() != 0L) {
                b.write(((x and 0x7F) or 0x80).toInt())
                x = x ushr 7
            }
            b.write(x.toInt())
        }
    }

    /** "P0420" nei suoi due byte, il contrario di [Dtc.decode]. */
    internal fun codeBytes(code: String): Int? {
        if (!Regex("[PCBU][0-3][0-9A-F]{3}").matches(code)) return null
        return ("PCBU".indexOf(code[0]) shl 14) or (code[1].digitToInt() shl 12) or code.substring(2).toInt(16)
    }

    private fun readHeader(d: ByteArray): Pair<Header, Int> {
        val old = d.size >= 4 && d.copyOf(4).contentEquals(OLD_MAGIC)
        if (d.size < 14 || !old && !d.copyOf(4).contentEquals(MAGIC)) throw BadFile("non e' una registrazione")
        if (d[4].toInt() != VERSION) throw BadFile("versione ${d[4]}")
        var start = 0L
        for (i in 5..12) start = (start shl 8) or (d[i].toLong() and 0xFF)
        var i = 13
        fun text(): String {
            val n = if (i < d.size) d[i].toInt() and 0xFF else d.size
            if (d.size < i + 1 + n) throw BadFile("intestazione tagliata")
            return String(d, i + 1, n, Charsets.UTF_8).also { i += 1 + n }
        }
        return Header(start, text(), if (old) "" else text()) to i
    }

    /** Solo l'intestazione, per l'elenco. */
    fun header(input: InputStream): Header {
        val b = ByteArray(15 + 2 * 255)
        var n = 0
        while (n < b.size) { val r = input.read(b, n, b.size - n); if (r <= 0) break; n += r }
        return readHeader(b.copyOf(n)).first
    }

    /** Lo stesso viaggio come lo legge OpenCarScan: ai file di prima si cambia solo l'intestazione. */
    fun toOcs(d: ByteArray): ByteArray {
        val (h, from) = readHeader(d)
        if (d.copyOf(4).contentEquals(MAGIC)) return d
        return ByteArrayOutputStream(d.size + 1).also { Writer(it, h); it.write(d, from, d.size - from) }.toByteArray()
    }

    fun read(input: InputStream): Recording {
        val d = input.readBytes()
        val (header, from) = readHeader(d)
        var i = from
        var end = false
        fun byte(): Int = if (i < d.size) d[i++].toInt() and 0xFF else { end = true; 0 }
        fun varint(): Long {
            var x = 0L
            var shift = 0
            while (true) {
                val b = byte()
                x = x or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0 || end || shift > 56) return x
                shift += 7
            }
        }
        class Buf { var t = LongArray(256); var v = DoubleArray(256); var n = 0; var raw = 0L }
        val bufs = HashMap<Int, Buf>()
        val codes = ArrayList<Code>()
        val gaps = ArrayList<Long>()
        var t = 0L
        var lastT = 0L
        while (i < d.size) {
            t += varint()
            var code = byte()
            when {
                end -> break
                code == EV_GAP -> gaps += t
                code == EV_CODE_OLD || code == EV_CODE_NEW -> {
                    val a = byte()
                    val b = byte()
                    if (end) break
                    Dtc.decode(a, b)?.let { codes += Code(t, it, code == EV_CODE_NEW) }
                }
                code > WIDE || code == 0 -> break // file rovinato: vale fin qui
                else -> {
                    if (code == WIDE) code = (byte() shl 8) or byte()
                    val z = varint()
                    if (end) break
                    val b = bufs.getOrPut(code) { Buf() }
                    b.raw += (z ushr 1) xor -(z and 1)
                    if (b.n == b.t.size) { b.t = b.t.copyOf(b.n * 2); b.v = b.v.copyOf(b.n * 2) }
                    b.t[b.n] = t
                    b.v[b.n++] = b.raw / 100.0
                }
            }
            lastT = t
        }
        val series = LinkedHashMap<Int, Series>()
        for (pid in ObdPid.entries.map { it.pid } + (bufs.keys - ObdPid.entries.map { it.pid }.toSet()).sorted()) {
            val b = bufs[pid] ?: continue
            series[pid] = Series(pid, b.t.copyOf(b.n), b.v.copyOf(b.n))
        }
        return Recording(header, series, codes, gaps, lastT)
    }
}

/** Da fermo a 100 km/h: il tempo piu' probabile e di quanto puo' sbagliare, in secondi. */
data class ZeroTo100(val at: Long, val seconds: Double, val error: Double)

/**
 * Tempo 0-100 dai dati registrati, a cose fatte. La velocita' OBD e' un numero intero di km/h letto circa
 * una volta al secondo: la partenza sta fra l'ultimo zero e la prima lettura in moto, l'arrivo fra
 * l'ultima lettura sotto 100 e la prima da 100 in su. Il tempo e' la stima dentro quei limiti,
 * l'errore e' la distanza dal limite piu' lontano, piu' 1 km/h di arrotondamento a ogni capo.
 */
object ZeroTo100Calc {
    /** Letture piu' rade di cosi' durante la prova: non si misura. */
    private const val MAX_STEP_MS = 2_500L
    /** Un calo piu' grande (non un cambio marcia): non e' un'accelerazione sola. */
    private const val MAX_DIP = 4.0
    /** Oltre non e' un'accelerazione, e' traffico. */
    private const val MAX_S = 60.0
    const val TARGET = 100.0

    fun find(r: ObdRecFile.Recording): List<ZeroTo100> {
        val s = r.series[ObdPid.SPEED.pid] ?: return emptyList()
        return find(s.t, s.v) { a, b -> r.gapBetween(a, b) }
    }

    fun find(t: LongArray, v: DoubleArray, gap: (Long, Long) -> Boolean = { _, _ -> false }): List<ZeroTo100> {
        val out = ArrayList<ZeroTo100>()
        var stop = -1 // ultimo zero prima della partenza
        var top = 0.0
        for (i in t.indices) {
            if (v[i] <= 0.0) { stop = i; top = 0.0; continue }
            if (stop < 0) continue
            if (t[i] - t[i - 1] > MAX_STEP_MS || gap(t[i - 1], t[i]) || v[i] < top - MAX_DIP) { stop = -1; continue }
            top = maxOf(top, v[i])
            if (v[i] < TARGET) continue
            measure(t, v, stop, i)?.let { out += it }
            stop = -1
        }
        return out
    }

    private fun measure(t: LongArray, v: DoubleArray, stop: Int, end: Int): ZeroTo100? {
        if (end - stop < 3) return null // troppe poche letture per dire qualcosa
        // Partenza: dalle prime due letture in moto si torna indietro fino a zero.
        val a = stop + 1
        val startSlope = (v[a + 1] - v[a]) / (t[a + 1] - t[a])
        val start = (if (startSlope > 0) t[a] - v[a] / startSlope else (t[stop] + t[a]) / 2.0).coerceIn(t[stop].toDouble(), t[a].toDouble())
        val endSlope = (v[end] - v[end - 1]) / (t[end] - t[end - 1])
        val finish = t[end - 1] + (TARGET - v[end - 1]) / endSlope
        // 1 km/h di arrotondamento a ogni capo, alla velocita' con cui cresceva li'.
        val round = 1 / endSlope + 1 / (if (startSlope > 0) startSlope else endSlope)
        val est = finish - start
        val lo = t[end - 1] - t[a]
        val hi = t[end] - t[stop]
        val err = maxOf(est - lo, hi - est) + round
        val sec = est / 1000
        if (sec > MAX_S || err / 1000 > sec / 2) return null
        return ZeroTo100(t[stop], sec, err / 1000)
    }
}

/** Cosa cancellare per restare nel limite: le piu' vecchie non segnate «da tenere». */
object ObdRecRetention {
    data class Item(val name: String, val start: Long, val bytes: Long, val keep: Boolean, val open: Boolean = false)

    /** Quelle da tenere e quella in corso contano nello spazio ma non si cancellano mai. */
    fun toDelete(items: List<Item>, limit: Long): List<Item> {
        var total = items.sumOf { it.bytes }
        val out = ArrayList<Item>()
        for (i in items.filter { !it.keep && !it.open }.sortedBy { it.start }) {
            if (total <= limit) break
            out += i
            total -= i.bytes
        }
        return out
    }

    /** Le registrazioni da tenere riempiono da sole il limite: non c'e' posto per una nuova. */
    fun full(items: List<Item>, limit: Long): Boolean = items.filter { it.keep }.sumOf { it.bytes } >= limit
}

/**
 * CSV di una registrazione per il foglio di calcolo: una riga per giro di letture, vuoto dove il
 * valore in quel giro non si e' letto. Con la virgola decimale della lingua il separatore e' il punto
 * e virgola, come vuole Excel in italiano. Solo ora, valori e codici: niente auto, telaio o adattatore.
 */
object ObdRecCsv {
    fun write(
        r: ObdRecFile.Recording, out: Appendable, locale: Locale, zone: java.time.ZoneId,
        headers: List<String>, label: (Int) -> String, decimals: (Int) -> Int,
    ) {
        val comma = java.text.DecimalFormatSymbols.getInstance(locale).decimalSeparator == ','
        val sep = if (comma) ";" else ","
        fun num(v: Double, dec: Int) = "%.${dec}f".format(Locale.ROOT, v).let { if (comma) it.replace('.', ',') else it }
        fun text(s: String) = if (s.contains(sep) || s.contains('"') || s.contains('\n')) "\"" + s.replace("\"", "\"\"") + "\"" else s
        val pids = r.series.keys.toList()
        val col = pids.withIndex().associate { (i, p) -> p to i }
        out.append('\uFEFF') // cosi' Excel riconosce accenti e gradi
        out.append((headers.take(3) + pids.map(label) + headers.drop(3)).joinToString(sep) { text(it) }).append("\r\n")

        val date = java.time.format.DateTimeFormatter.ofPattern(if (comma) "dd/MM/yyyy" else "yyyy-MM-dd")
        val time = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")
        var row = arrayOfNulls<String>(pids.size)
        val codes = ArrayList<String>()
        var rowT = -1L
        fun flush() {
            if (rowT < 0) return
            val w = java.time.Instant.ofEpochMilli(r.header.start + rowT).atZone(zone)
            out.append(listOf(date.format(w), time.format(w), num(rowT / 1000.0, 2)).joinToString(sep)).append(sep)
            if (row.isNotEmpty()) out.append(row.joinToString(sep) { it.orEmpty() }).append(sep)
            out.append(codes.joinToString(" ")).append("\r\n")
            row = arrayOfNulls(pids.size)
            codes.clear()
            rowT = -1L
        }

        // Le serie si uniscono in ordine di tempo; un valore gia' nella riga ne comincia un'altra.
        val pos = IntArray(pids.size)
        val series = pids.map { r.series.getValue(it) }
        var c = 0
        while (true) {
            var best = -1
            for (i in series.indices) if (pos[i] < series[i].size &&
                (best < 0 || series[i].t[pos[i]] < series[best].t[pos[best]])) best = i
            val t = if (best >= 0) series[best].t[pos[best]] else Long.MAX_VALUE
            if (c < r.codes.size && r.codes[c].t <= t) {
                val e = r.codes[c++]
                if (rowT < 0) rowT = e.t
                codes += e.code
                continue
            }
            if (best < 0) break
            val i = col.getValue(pids[best])
            if (row[i] != null || (rowT >= 0 && t - rowT > ROW_MS)) flush()
            if (rowT < 0) rowT = t
            row[i] = num(series[best].v[pos[best]++], decimals(pids[best]))
        }
        flush()
    }

    /** Un giro dura al massimo circa cosi': oltre, e' una riga nuova. */
    private const val ROW_MS = 1_000L
}
