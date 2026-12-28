package dev.openboxauto.radio

import android.content.Context
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** L'equalizzatore: sette bande da -12 a +12 dB. Lo stesso di OpenRadioTuner. */
object RadioEq {
    class Preset(val id: String, @StringRes val label: Int, vararg val gains: Int)

    const val MAX = 12
    val BANDS = intArrayOf(60, 170, 500, 1200, 3000, 7000, 14000)
    val PRESETS = listOf(
        Preset("flat", R.string.radio_eq_flat, 0, 0, 0, 0, 0, 0, 0),
        Preset("bass", R.string.radio_eq_bass, 7, 5, 1, 0, 0, 0, 0),
        Preset("treble", R.string.radio_eq_treble, 0, 0, 0, 0, 2, 5, 7),
        Preset("voice", R.string.radio_eq_voice, -6, -3, 1, 4, 5, 2, -2),
        Preset("pop", R.string.radio_g_pop, -1, 1, 3, 4, 3, 1, 0),
        Preset("rock", R.string.radio_g_rock, 5, 3, -1, -1, 2, 4, 5),
        Preset("dance", R.string.radio_g_dance, 7, 5, 0, -1, 2, 4, 3),
        Preset("jazz", R.string.radio_g_jazz, 3, 2, 0, 1, 1, 3, 4),
        Preset("classical", R.string.radio_g_classical, 3, 2, 0, 0, 0, 2, 4),
    )

    private const val KEY = "eq"
    @Volatile private var read: IntArray? = null

    fun gains(context: Context): IntArray = (read ?: parse(LauncherPrefs.prefs(context).getString(KEY, null)).also { read = it }).copyOf()

    fun set(context: Context, gains: IntArray) {
        read = IntArray(BANDS.size) { gains[it].coerceIn(-MAX, MAX) }
        LauncherPrefs.prefs(context).edit().putString(KEY, read!!.joinToString(",")).apply()
    }

    fun on(context: Context) = gains(context).any { it != 0 }

    fun parse(s: String?): IntArray = s?.split(',')?.mapNotNull { it.toIntOrNull()?.coerceIn(-MAX, MAX) }?.takeIf { it.size == BANDS.size }?.toIntArray() ?: IntArray(BANDS.size)
}

/** I filtri di [RadioEq] su un suono: ripiani agli estremi, campane in mezzo. Senza Android (test: RadioEqTest). */
internal class EqFilter(private val rate: Int, private val channels: Int) {
    private var gains = IntArray(RadioEq.BANDS.size)
    private var steps: Array<FloatArray> = emptyArray()
    private var state: Array<FloatArray> = emptyArray()
    private var pre = 1f

    /** Alzando una banda si abbassa tutto altrettanto: un suono gia' pieno non si rovina. */
    fun set(g: IntArray) {
        if (g.contentEquals(gains)) return
        val same = g.indices.filter { g[it] != 0 && RadioEq.BANDS[it] < rate * 0.45 }
        val before = gains.indices.filter { gains[it] != 0 && RadioEq.BANDS[it] < rate * 0.45 }
        gains = g.copyOf()
        pre = 10.0.pow(-maxOf(0, g.max()) / 20.0).toFloat()
        steps = same.map { design(it, g[it]) }.toTypedArray()
        // Spostando un cursore gli stessi filtri vanno avanti da dov'erano: niente schiocchi.
        if (same != before) state = Array(steps.size) { FloatArray(channels * 2) }
    }

    private fun design(i: Int, db: Int): FloatArray {
        val a = 10.0.pow(db / 40.0)
        // Un ripiano al suo punto vale meta': spostato verso il centro, la banda scritta prende l'effetto quasi pieno.
        val w = 2 * PI * (if (i == 0) 100 else if (i == RadioEq.BANDS.size - 1) 10_000 else RadioEq.BANDS[i]) / rate
        val c = cos(w)
        val b: DoubleArray
        if (i == 0 || i == RadioEq.BANDS.size - 1) {
            val s = if (i == 0) 1.0 else -1.0 // bassi, o la stessa cosa allo specchio per gli acuti
            val k = 2 * sqrt(a) * sin(w) / 2 * sqrt(2.0)
            b = doubleArrayOf(a * ((a + 1) - s * (a - 1) * c + k), s * 2 * a * ((a - 1) - s * (a + 1) * c), a * ((a + 1) - s * (a - 1) * c - k),
                (a + 1) + s * (a - 1) * c + k, -s * 2 * ((a - 1) + s * (a + 1) * c), (a + 1) + s * (a - 1) * c - k)
        } else {
            val k = sin(w) / 2 // Q = 1
            b = doubleArrayOf(1 + k * a, -2 * c, 1 - k * a, 1 + k / a, -2 * c, 1 - k / a)
        }
        return FloatArray(5) { (b[if (it < 3) it else it + 1] / b[3]).toFloat() }
    }

    fun run(x: Float, channel: Int): Float {
        if (steps.isEmpty()) return x * pre
        var v = x * pre
        for (n in steps.indices) {
            val k = steps[n]
            val z = state[n]
            val y = k[0] * v + z[channel * 2]
            z[channel * 2] = k[1] * v - k[3] * y + z[channel * 2 + 1]
            z[channel * 2 + 1] = k[2] * v - k[4] * y
            v = y
        }
        return v
    }
}

/** L'equalizzatore nella catena del lettore, dopo l'ascolto degli stili animati. */
@OptIn(UnstableApi::class)
internal class EqProcessor(private val gains: () -> IntArray) : BaseAudioProcessor() {
    private var filter: EqFilter? = null

    override fun onConfigure(f: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (f.encoding == C.ENCODING_PCM_16BIT) f else AudioProcessor.AudioFormat.NOT_SET

    override fun onFlush() { filter = EqFilter(inputAudioFormat.sampleRate, inputAudioFormat.channelCount) }
    override fun onReset() { filter = null }

    override fun queueInput(input: ByteBuffer) {
        if (!input.hasRemaining()) return // un pezzo vuoto e' lo stesso oggetto dell'uscita vuota: copiarlo su di se' fallisce
        val out = replaceOutputBuffer(input.remaining())
        val f = filter
        val g = gains()
        if (f == null || g.all { it == 0 }) out.put(input) else {
            f.set(g)
            val channels = inputAudioFormat.channelCount
            while (input.remaining() >= 2 * channels) for (c in 0 until channels)
                out.putShort((f.run(input.short.toFloat(), c)).toInt().coerceIn(-32768, 32767).toShort())
        }
        out.flip()
    }
}
