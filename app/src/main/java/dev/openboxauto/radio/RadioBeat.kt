package dev.openboxauto.radio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/** Com'e' il suono in un istante, da 0 a 1; [wave] da -1 a 1. */
internal class Levels {
    val bands = FloatArray(BANDS)
    val wave = FloatArray(WAVE)
    var left = 0f
    var right = 0f

    fun copy(o: Levels) { o.bands.copyInto(bands); o.wave.copyInto(wave); left = o.left; right = o.right }
    fun clear() { bands.fill(0f); wave.fill(0f); left = 0f; right = 0f }

    companion object {
        const val BANDS = 16
        const val WAVE = 96
    }
}

/** Da dove arrivano i movimenti degli stili della radio: il suono vero ([RadioBeat]) o uno finto ([FakeBeat]). */
internal fun interface Beat { fun read(o: Levels, t: Float) }

/** Un suono qualunque, per le anteprime: somme di onde che non si ripetono. */
internal object FakeBeat : Beat {
    private fun band(i: Int, t: Float) = abs(sin(t * 2.3f + i * 1.7f) * 0.5f + sin(t * 5.1f + i * 0.9f) * 0.3f + sin(t * 9f + i * 2.6f) * 0.2f)

    override fun read(o: Levels, t: Float) {
        for (i in o.bands.indices) o.bands[i] = band(i, t)
        o.left = band(0, t)
        o.right = band(3, t)
        for (i in o.wave.indices) { val u = i / 95f; o.wave[i] = sin(u * 28 + t * 7) * 0.55f + sin(u * 61 - t * 11) * 0.3f * band(3, t) + sin(u * 9 + t * 3) * 0.25f }
    }
}

/**
 * Ascolta il suono della radio mentre va alle casse, per gli effetti degli stili: e' quello che il lettore ha gia' decodificato,
 * non il microfono, e non si conserva. Lavora solo se qualcuno guarda ([watch]). Il suono passa di qui prima di uscire: si
 * mostra quello di [LAG_MS] fa. Il ritardo in piu' dell'auto non si conosce.
 */
@OptIn(UnstableApi::class)
internal object RadioBeat : TeeAudioProcessor.AudioBufferSink, Beat {
    private const val N = 1024
    private const val SLOTS = 128
    private const val LAG_MS = 400

    private val watchers = AtomicInteger()
    fun watch(on: Boolean) { if (on) watchers.incrementAndGet() else watchers.decrementAndGet() }

    private var rate = 44_100
    private var channels = 2
    private var pcm16 = true
    private val win = FloatArray(N)
    private var have = 0
    private var peakL = 0f
    private var peakR = 0f
    private var analyzer = Analyzer(rate)
    private val ring = Array(SLOTS) { Levels() }
    /** Quanti pezzi scritti; si legge solo indietro, dove non si scrive piu'. */
    @Volatile private var written = 0L

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        rate = sampleRateHz
        channels = channelCount.coerceAtLeast(1)
        pcm16 = encoding == C.ENCODING_PCM_16BIT
        have = 0
        written = 0
        analyzer = Analyzer(rate)
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        if (watchers.get() <= 0 || !pcm16) return
        val s = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
        while (s.remaining() >= channels) {
            val l = s.get() / 32768f
            val r = if (channels > 1) s.get() / 32768f else l
            repeat(channels - 2) { s.get() }
            win[have++] = (l + r) / 2
            peakL = max(peakL, abs(l))
            peakR = max(peakR, abs(r))
            if (have < N) continue
            have = 0
            val o = ring[(written % SLOTS).toInt()]
            analyzer.run(win, o)
            o.left = peakL
            o.right = peakR
            peakL = 0f
            peakR = 0f
            written++
        }
    }

    override fun read(o: Levels, t: Float) {
        val n = written
        // Appena aperta la pagina, o formato che non si legge: intanto qualcosa si muove.
        if (n == 0L) return FakeBeat.read(o, t)
        o.copy(ring[(max(0, n - 1 - LAG_MS * rate / 1000 / N) % SLOTS).toInt()])
    }
}

/** Da un pezzo di suono alle bande, su una scala come la sente l'orecchio. Senza Android (test: RadioRulesTest). */
internal class Analyzer(rate: Int) {
    private val n = 1024
    private val re = FloatArray(n)
    private val im = FloatArray(n)
    private val hann = FloatArray(n) { (0.5 - 0.5 * cos(2 * PI * it / (n - 1))).toFloat() }
    /** Da 60 Hz a 10 kHz, ogni banda larga uguale all'orecchio. */
    private val edges = IntArray(Levels.BANDS + 1) { (60.0 * (10_000.0 / 60).pow(it / Levels.BANDS.toDouble()) * n / rate).toInt().coerceIn(1, n / 2 - 1) }
    /** Il piu' forte di poco fa: una radio bassa si muove quanto una alta. */
    private var top = 0.5f

    fun run(x: FloatArray, o: Levels) {
        for (i in 0 until n) { re[i] = x[i] * hann[i]; im[i] = 0f }
        fft()
        var most = 0f
        for (b in 0 until Levels.BANDS) {
            var m = 0f
            for (k in edges[b]..max(edges[b], edges[b + 1] - 1)) m = max(m, hypot(re[k], im[k]))
            // Gli acuti sono sempre piu' deboli: 1,2 dB in piu' a banda.
            val db = 20 * log10(m / (n / 4) + 1e-6f) + b * 1.2f
            o.bands[b] = ((db + 55) / 50).coerceIn(0f, 1f)
            most = max(most, o.bands[b])
        }
        top = max(max(top * 0.995f, most), 0.35f)
        for (b in o.bands.indices) o.bands[b] /= top
        var loud = 0.05f
        for (v in x) loud = max(loud, abs(v))
        for (i in o.wave.indices) o.wave[i] = x[i * n / o.wave.size] / loud * 0.9f
    }

    private fun fft() {
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j or bit
            if (i < j) { val a = re[i]; re[i] = re[j]; re[j] = a; val b = im[i]; im[i] = im[j]; im[j] = b }
        }
        var len = 2
        while (len <= n) {
            val half = len / 2
            val ang = -2 * PI / len
            for (k in 0 until half) {
                val wr = cos(ang * k).toFloat()
                val wi = sin(ang * k).toFloat()
                var i = k
                while (i < n) {
                    val m = i + half
                    val xr = re[m] * wr - im[m] * wi
                    val xi = re[m] * wi + im[m] * wr
                    re[m] = re[i] - xr; im[m] = im[i] - xi
                    re[i] += xr; im[i] += xi
                    i += len
                }
            }
            len = len shl 1
        }
    }
}
