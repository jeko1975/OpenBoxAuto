package dev.openboxauto.radio

import android.content.Context
import dev.openboxauto.Diag
import dev.openboxauto.LauncherPrefs

/** Quanto si tiene e quanto si e' indietro. Tempi in ms. Senza Android (test: RadioShiftTest). */
internal object ShiftRules {
    const val BACK_MS = 30_000L
    /** Tanto suono gia' sentito, e altrettanto in pausa. */
    const val SPAN_MS = 5 * 60_000L
    /** Memoria al massimo per ciascuna delle due meta', in byte: a 320 kbit/s cinque minuti ci stanno appena. */
    const val HALF_BYTES = 12_000_000L
    /** Una pausa piu' lunga e si riparte in diretta: quel pezzo e' vecchio, e la memoria serve ad altro. */
    const val FORGET_MS = 30 * 60_000L
    /** Sotto questa distanza e' diretta. */
    const val NEAR_MS = 3_000L

    /** Quanto suono tenere di una stazione da [kbit]; senza saperlo, i formati senza perdita pesano molto. [small]: telefono con poca memoria. */
    fun span(kbit: Int, codec: String, small: Boolean): Long {
        val real = if (kbit > 0) kbit else if (codec.uppercase().let { "FLAC" in it || "WAV" in it || "PCM" in it }) 1_400 else 128
        return (HALF_BYTES / (if (small) 2 else 1) / (real * 125L) * 1000).coerceIn(30_000, SPAN_MS)
    }

    /**
     * Dove si va con un «indietro» da [at]; null se non c'e' niente da riascoltare. Si puo' tornare fino a [first] (da dove si
     * ascolta) o a [span] prima del punto piu' avanti sentito ([peak]): oltre e' stato buttato.
     */
    fun back(at: Long, first: Long, peak: Long, span: Long): Long? =
        maxOf(at - BACK_MS, first, peak - span + 2_000).takeIf { at - it >= 1_000 }

    /** 80_000 → "1:20". */
    fun clock(ms: Long): String = (ms / 1000).let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }
}

/**
 * Di quanto si e' indietro rispetto alla diretta: il tempo passato meno il suono sentito, da quando si era in diretta.
 * I vuoti di rete non contano (si riparte da li'); una telefonata si', perche' intanto la radio andava avanti.
 */
internal class ShiftClock {
    private var time = 0L
    private var place = 0L
    var shifted = false
        private set

    /** In diretta, qui. */
    fun live(now: Long, at: Long) { time = now; place = at; shifted = false }

    fun lag(now: Long, at: Long): Long = if (shifted) maxOf(0, (now - time) - (at - place)) else 0

    /** Pausa o «indietro»: da adesso ci si puo' staccare dalla diretta. */
    fun hold(now: Long, at: Long) { if (!shifted) live(now, at); shifted = true }

    /** Ogni secondo mentre suona. [quiet]: ferma per una telefonata o un avviso, il telefono la fara' ripartire da qui. */
    fun tick(now: Long, at: Long, quiet: Boolean) {
        if (shifted || quiet) return
        if ((now - time) - (at - place) > CALL_MS) shifted = true else live(now, at)
    }

    private companion object { const val CALL_MS = 10_000L }
}

/** «Pausa e torna indietro»: l'interruttore. Chi tiene il suono e' [Radio], solo in memoria: niente file, niente registrazioni. */
object RadioShift {
    private const val KEY = "radio_shift"
    fun enabled(context: Context) = LauncherPrefs.prefs(context).getBoolean(KEY, false)
    fun enable(context: Context, on: Boolean) {
        LauncherPrefs.prefs(context).edit().putBoolean(KEY, on).apply()
        Diag.log("Radio: pausa e torna indietro ${if (on) "si'" else "no"}")
        Radio.shiftChanged()
    }
}
