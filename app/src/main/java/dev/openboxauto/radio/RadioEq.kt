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
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** L'equalizzatore: sette bande da -12 a +12 dB, piu' le impostazioni di chi ascolta ([mine]) e il resto del suono ([Sound]). Lo stesso di OpenRadioTuner. */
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
        Preset("rap", R.string.radio_g_rap, 7, 6, 1, 2, -1, 1, 2),
        Preset("acoustic", R.string.radio_eq_acoustic, 3, 3, 1, 1, 2, 2, 1),
        Preset("loud", R.string.radio_eq_loud, 6, 4, 0, -1, 0, 3, 5),
        Preset("car", R.string.radio_eq_car, 5, 2, -2, 0, 3, 4, 3),
        Preset("small", R.string.radio_eq_small, -8, 4, 2, 0, 1, 3, 2),
        Preset("phones", R.string.radio_eq_phones, 3, 1, -1, 0, -1, 2, 3),
    )

    private const val KEY = "eq"
    @Volatile private var read: IntArray? = null

    fun gains(context: Context): IntArray = (read ?: parse(LauncherPrefs.prefs(context).getString(KEY, null)).also { read = it }).copyOf()

    fun set(context: Context, gains: IntArray) {
        read = IntArray(BANDS.size) { gains[it].coerceIn(-MAX, MAX) }
        LauncherPrefs.prefs(context).edit().putString(KEY, read!!.joinToString(",")).apply()
    }

    fun on(context: Context) = gains(context).any { it != 0 } || !sound(context).plain

    /** [level]: tutte le stazioni allo stesso volume. [balance]: da -10, solo a sinistra, a 10, solo a destra.
     *  [space]: il suono spaziale, uno di [SPACES], vuoto se spento; [strength]: quanto, da 1 a 10. */
    data class Sound(val level: Boolean = false, val mono: Boolean = false, val balance: Int = 0, val space: String = "", val strength: Int = 6) {
        val plain get() = !level && !mono && balance == 0 && space.isEmpty()
    }

    val SPACES = linkedMapOf("" to R.string.radio_eq_space_off, "ears" to R.string.radio_eq_phones, "wide" to R.string.radio_eq_space_wide,
        "room" to R.string.radio_eq_space_room, "hall" to R.string.radio_eq_space_hall, "concert" to R.string.radio_eq_space_concert)

    @Volatile private var heard: Sound? = null
    fun sound(context: Context): Sound = heard ?: LauncherPrefs.prefs(context).run { Sound(getBoolean("eq_level", false), getBoolean("eq_mono", false), getInt("eq_balance", 0).coerceIn(-10, 10),
        getString("eq_space", "").orEmpty().takeIf { it in SPACES }.orEmpty(), getInt("eq_strength", 6).coerceIn(1, 10)) }.also { heard = it }
    fun set(context: Context, s: Sound) {
        heard = s
        LauncherPrefs.prefs(context).edit().putBoolean("eq_level", s.level).putBoolean("eq_mono", s.mono).putInt("eq_balance", s.balance).putString("eq_space", s.space).putInt("eq_strength", s.strength).apply()
    }

    /** Le impostazioni salvate, nome e guadagni; lo stesso nome si sostituisce. */
    const val MINE = 12
    fun mine(context: Context): List<Pair<String, IntArray>> = runCatching {
        val a = org.json.JSONArray(LauncherPrefs.prefs(context).getString("eq_mine", "[]"))
        List(a.length()) { i -> a.getJSONObject(i).let { it.getString("name") to parse(it.getString("gains")) } }
    }.getOrDefault(emptyList())
    fun keep(context: Context, name: String, gains: IntArray) = store(context, (mine(context).filter { it.first != name } + (name to gains)).takeLast(MINE))
    fun forget(context: Context, name: String) = store(context, mine(context).filter { it.first != name })
    private fun store(context: Context, all: List<Pair<String, IntArray>>) {
        val a = org.json.JSONArray()
        for ((name, gains) in all) a.put(org.json.JSONObject().put("name", name).put("gains", gains.joinToString(",")))
        LauncherPrefs.prefs(context).edit().putString("eq_mine", a.toString()).apply()
    }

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

/** Quanto alzare o abbassare una stazione perche' suoni forte come le altre. Gli stessi conti di Leveler in windows/web/stili.js. */
internal class Leveler {
    private var power = 0.0
    private var peak = 0.0
    private var time = 0.0

    fun reset() { power = 0.0; peak = 0.0; time = 0.0 }

    /** [rms] e [top] del pezzo appena sentito, lungo [dt] secondi: per quanto moltiplicare. */
    fun step(rms: Double, top: Double, dt: Double): Double {
        if (rms > 0.003) { // nel silenzio si aspetta
            time += dt
            power += (rms * rms - power) * minOf(1.0, dt / minOf(4.0, maxOf(0.2, time)))
        }
        peak = maxOf(top, peak * kotlin.math.exp(-dt / 8))
        if (power == 0.0) return 1.0
        return minOf((0.12 / sqrt(power)).coerceIn(0.3, 2.5), 0.97 / maxOf(peak, 0.01))
    }
}

/**
 * Il suono spaziale. Gli stessi conti di windows/web/spazio.js (le prove confrontano i due).
 * ears: in cuffia, come da due casse davanti: ogni orecchio sente anche l'altro lato, un attimo dopo e piu' cupo.
 * wide: allarga lo stereo, bassi esclusi. room, hall, concert: il riverbero di quattro eco che si mescolano.
 */
internal class Space(private val rate: Int) {
    private val size = kotlin.math.ceil(rate * 0.1).toInt()
    private val b = Array(4) { FloatArray(size) }
    private val z = FloatArray(6)
    private var at = 0
    private var kind = ""
    private var now = 0f
    private val step = 1 / (0.05f * rate)
    private val delays = IntArray(4)
    private val keep = FloatArray(4)
    private val enter = FloatArray(4)
    private var wet = 0f
    private val near = (0.0003 * rate).roundToInt()
    private val far = (0.011 * rate).roundToInt()
    private val back = (0.017 * rate).roundToInt()
    private val k180 = low(180)
    private val k700 = low(700)
    private val k3000 = low(3000)
    private val k4500 = low(4500)
    var l = 0f; private set
    var r = 0f; private set
    /** Spento, e finito di spegnersi. */
    val quiet get() = kind.isEmpty()

    private fun low(hz: Int) = (1 - kotlin.math.exp(-2 * PI * hz / rate)).toFloat()
    private fun old(d: Int) = (at - d).let { if (it < 0) it + size else it }

    private fun start(k: String) {
        kind = k
        for (x in b) x.fill(0f)
        z.fill(0f)
        at = 0
        val (big, tail, force) = ROOMS[k] ?: Triple(1.0, 1.0, 0.0)
        for (i in 0..3) {
            delays[i] = (ECHOES[i] * big * rate).roundToInt()
            val g = 10.0.pow(-3.0 * delays[i] / rate / tail)
            keep[i] = g.toFloat()
            enter[i] = (0.7 * sqrt(1 - g * g)).toFloat()
        }
        wet = force.toFloat()
    }

    /** Un campione per lato, risultato in [l] e [r]. Cambiando effetto si passa dal suono com'e': niente schiocchi. */
    fun run(l: Float, r: Float, want: String, strength: Int) {
        val to = if (want == kind) strength / 10f else 0f
        now = if (now < to) minOf(to, now + step) else maxOf(to, now - step)
        if (want != kind && now == 0f) start(want)
        this.l = l
        this.r = r
        val a = now
        when (kind) {
            "" -> return
            "ears" -> {
                b[0][at] = l; b[1][at] = r
                val c = 0.45f * a
                val e = 0.12f * a
                z[0] += k700 * (b[1][old(near)] - z[0]); z[1] += k700 * (b[0][old(near)] - z[1])
                z[2] += k700 * (l - z[2]); z[3] += k700 * (r - z[3])
                z[4] += k3000 * (b[1][old(far)] + 0.7f * b[0][old(back)] - z[4]); z[5] += k3000 * (b[0][old(far)] + 0.7f * b[1][old(back)] - z[5])
                val s = 1 / (1 + c + 1.7f * e)
                this.l = s * (l + c * (l - z[2] + z[0]) + e * z[4]); this.r = s * (r + c * (r - z[3] + z[1]) + e * z[5])
            }
            "wide" -> {
                val side = (l - r) / 2
                val k = 1.2f * a
                val s = 1 / (1 + 0.4f * k)
                z[0] += k180 * (side - z[0])
                this.l = s * (l + k * (side - z[0])); this.r = s * (r - k * (side - z[0]))
            }
            else -> {
                val x = (l + r) / 2
                for (i in 0..3) z[i] += k4500 * (b[i][old(delays[i])] - z[i])
                val p = z[0] + z[1]
                val q = z[0] - z[1]
                val t = z[2] + z[3]
                val v = z[2] - z[3]
                b[0][at] = enter[0] * x + keep[0] * (p + t) / 2; b[1][at] = enter[1] * x + keep[1] * (q + v) / 2
                b[2][at] = enter[2] * x + keep[2] * (p - t) / 2; b[3][at] = enter[3] * x + keep[3] * (q - v) / 2
                val w = wet * a
                val s = 1 / (1 + 0.5f * w)
                this.l = s * (l + w * (z[0] + z[2])); this.r = s * (r + w * (z[1] - z[3]))
            }
        }
        if (++at == size) at = 0
    }

    private companion object {
        val ECHOES = doubleArrayOf(0.0297, 0.0371, 0.0411, 0.0437)
        /** Grandezza, secondi di coda, forza. */
        val ROOMS = mapOf("room" to Triple(0.6, 0.45, 0.5), "hall" to Triple(1.2, 1.3, 0.55), "concert" to Triple(1.7, 2.3, 0.6))
    }
}

/** L'equalizzatore nella catena del lettore, dopo l'ascolto degli stili animati: bande, suono spaziale, volume uniforme, mono e bilanciamento. */
@OptIn(UnstableApi::class)
internal class EqProcessor(private val sound: () -> RadioEq.Sound = { RadioEq.Sound() }, private val gains: () -> IntArray) : BaseAudioProcessor() {
    private var filter: EqFilter? = null
    private var space: Space? = null
    private val leveler = Leveler()
    /** Per quanto si moltiplica adesso: va verso quello voluto senza scalini. */
    private var much = 1f
    private var part = FloatArray(0)

    override fun onConfigure(f: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (f.encoding == C.ENCODING_PCM_16BIT) f else AudioProcessor.AudioFormat.NOT_SET

    override fun onFlush() { filter = EqFilter(inputAudioFormat.sampleRate, inputAudioFormat.channelCount); space = Space(inputAudioFormat.sampleRate); leveler.reset(); much = 1f }
    override fun onReset() { filter = null; space = null }

    override fun queueInput(input: ByteBuffer) {
        if (!input.hasRemaining()) return // un pezzo vuoto e' lo stesso oggetto dell'uscita vuota: copiarlo su di se' fallisce
        val out = replaceOutputBuffer(input.remaining())
        val f = filter
        val g = gains()
        val s = sound()
        if (f == null || g.all { it == 0 } && s.plain && space?.quiet != false) out.put(input) else {
            f.set(g)
            val channels = inputAudioFormat.channelCount
            val frames = input.remaining() / (2 * channels)
            val n = frames * channels
            if (part.size < n) part = FloatArray(n)
            for (i in 0 until n) part[i] = f.run(input.short.toFloat(), i % channels)
            val around = space
            if (around != null && channels <= 2 && (s.space.isNotEmpty() || !around.quiet)) for (q in 0 until frames) {
                val at = q * channels
                around.run(part[at], part[at + channels - 1], s.space, s.strength)
                if (channels == 2) { part[at] = around.l; part[at + 1] = around.r } else part[at] = (around.l + around.r) / 2
            }
            val from = much
            if (s.level && n > 0) {
                var sum = 0.0
                var top = 0f
                for (i in 0 until n) { sum += part[i] * part[i]; top = maxOf(top, kotlin.math.abs(part[i])) }
                val dt = frames.toDouble() / inputAudioFormat.sampleRate
                val to = leveler.step(sqrt(sum / n) / 32768, top / 32768.0, dt).toFloat()
                // Giu' subito, se no si sente rotto; su piano.
                much = if (to < much) to else much + (to - much) * minOf(1.0, dt / 0.3).toFloat()
            } else much = 1f
            val left = minOf(1f, 1 - s.balance / 10f)
            val right = minOf(1f, 1 + s.balance / 10f)
            for (q in 0 until frames) {
                val k = from + (much - from) * (q + 1) / frames
                val at = q * channels
                if (channels == 2) {
                    var l = part[at]
                    var r = part[at + 1]
                    if (s.mono) { l = (l + r) / 2; r = l }
                    part[at] = l * left
                    part[at + 1] = r * right
                }
                for (c in 0 until channels) out.putShort((part[at + c] * k).toInt().coerceIn(-32768, 32767).toShort())
            }
        }
        out.flip()
    }
}
