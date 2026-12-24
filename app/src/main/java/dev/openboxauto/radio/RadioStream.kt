package dev.openboxauto.radio

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import java.io.EOFException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Il testo dei titoli dentro un flusso MP3 o AAC (protocollo ICY). Senza Android (test: RadioNetTest). */
internal object Icy {
    /** "StreamTitle='…';" → il titolo; null se il blocco non ne ha uno. Certe radio non usano UTF-8. */
    fun title(b: ByteArray): String? {
        val text = runCatching {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString()
        }.getOrElse { String(b, Charsets.ISO_8859_1) }
        return Regex("StreamTitle='(.*?)';", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(text)?.groupValues?.get(1)
    }
}

/**
 * Un flusso continuo (MP3, AAC) che si puo' riprendere: se cade, il lettore riapre e continua in coda a quello che ha gia',
 * invece di buttarlo. Media3 da solo non lo fa coi flussi senza fine, e coi titoli dentro non lascia nemmeno tornare
 * indietro: percio' i titoli si tolgono qui ([onTitle], dal thread che scarica), e la fine del flusso vale come un guasto.
 */
@OptIn(UnstableApi::class)
internal class LiveSource(private val http: DefaultHttpDataSource, private val onTitle: (String) -> Unit) : DataSource {
    /** Dalla prima apertura: una diretta non dice quanto e' lunga. Un file vero resta com'e'. */
    private var endless: Boolean? = null
    private var every = 0
    private var left = 0

    override fun addTransferListener(l: TransferListener) = http.addTransferListener(l)

    override fun open(spec: DataSpec): Long {
        // Si riapre sempre da adesso: il punto dove si era non esiste piu'.
        val n = http.open(if (endless == true && spec.position != 0L) spec.buildUpon().setPosition(0).build() else spec)
        if (endless == null) endless = n == C.LENGTH_UNSET.toLong()
        every = http.responseHeaders.entries.firstOrNull { it.key.equals("icy-metaint", true) }?.value?.firstOrNull()?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        left = every
        return n
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (every > 0 && left == 0) { skipTitle(); left = every }
        val n = http.read(b, off, if (every > 0) minOf(len, left) else len)
        if (n == C.RESULT_END_OF_INPUT) { if (endless == true) throw EOFException("flusso finito") else return n }
        left -= n
        return n
    }

    private fun skipTitle() {
        val one = ByteArray(1)
        fill(one)
        val size = (one[0].toInt() and 0xFF) * 16
        if (size == 0) return
        Icy.title(ByteArray(size).also(::fill))?.let(onTitle)
    }

    private fun fill(b: ByteArray) {
        var at = 0
        while (at < b.size) { val n = http.read(b, at, b.size - at); if (n < 0) throw EOFException("flusso finito"); at += n }
    }

    override fun getUri(): Uri? = http.uri
    override fun getResponseHeaders(): Map<String, List<String>> = http.responseHeaders.filterKeys { !it.orEmpty().startsWith("icy-", true) }
    override fun close() = http.close()
}

/** Dice al lettore che la diretta e' lunga due giorni e ci si muove dentro: cosi' tiene la scorta quando il flusso cade. */
@OptIn(UnstableApi::class)
internal object LiveExtractors : ExtractorsFactory {
    private const val LONG_US = 48 * 3_600_000_000L
    private val base = DefaultExtractorsFactory()

    override fun createExtractors(): Array<Extractor> = base.createExtractors().map { Live(it) }.toTypedArray()
    override fun createExtractors(uri: Uri, headers: MutableMap<String, MutableList<String>>): Array<Extractor> =
        base.createExtractors(uri, headers).map { Live(it) }.toTypedArray()

    private class Live(private val e: Extractor) : Extractor {
        override fun sniff(input: ExtractorInput) = e.sniff(input)
        override fun getSniffFailureDetails() = e.sniffFailureDetails
        override fun getUnderlyingImplementation(): Extractor = e.underlyingImplementation
        override fun read(input: ExtractorInput, position: PositionHolder) = e.read(input, position)
        override fun seek(position: Long, timeUs: Long) = e.seek(position, timeUs)
        override fun release() = e.release()
        override fun init(output: ExtractorOutput) = e.init(object : ExtractorOutput {
            override fun track(id: Int, type: Int) = output.track(id, type)
            override fun endTracks() = output.endTracks()
            override fun seekMap(map: SeekMap) = output.seekMap(if (map.durationUs != C.TIME_UNSET) map else object : SeekMap {
                override fun isSeekable() = true
                override fun getDurationUs() = LONG_US
                override fun getSeekPoints(timeUs: Long) = SeekMap.SeekPoints(SeekPoint(timeUs, 0))
            })
        })
    }
}

/**
 * Quanta scorta. [stalls]: vuoti di recente, per ripartire con piu' margine. [span]: suono da tenere dietro, e davanti durante
 * una pausa (0 = niente «torna indietro»): in pausa si scarica fin li' e poi basta, e mai oltre la memoria prevista.
 */
@OptIn(UnstableApi::class)
internal class RadioLoad(val span: Long, private val memory: DefaultAllocator = DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE), private val stalls: () -> Int) :
    DefaultLoadControl(memory, AHEAD_MS, AHEAD_MS, START_MS, 3_000, C.LENGTH_UNSET, true, span.toInt(), false) {

    val bytes get() = memory.totalBytesAllocated

    override fun shouldContinueLoading(p: LoadControl.Parameters): Boolean = if (span == 0L) super.shouldContinueLoading(p)
        else p.bufferedDurationUs < maxOf(span, AHEAD_MS.toLong()) * 1000 && (p.playWhenReady || bytes < 2 * ShiftRules.HALF_BYTES)

    override fun shouldStartPlayback(p: LoadControl.Parameters): Boolean =
        if (p.rebuffering) p.bufferedDurationUs >= LightRules.restartMs(stalls()) * 1000 else super.shouldStartPlayback(p)

    companion object {
        const val START_MS = 1_500
        /** Quanto si tiene davanti, se la radio lo manda. */
        const val AHEAD_MS = 60_000
    }
}

/** Finche' suona, una connessione caduta si riprova sotto, senza fermare niente; se non e' mai partita decide [Radio]. */
@OptIn(UnstableApi::class)
internal class RadioRetry(private val hls: Boolean, private val played: () -> Boolean) : DefaultLoadErrorHandlingPolicy() {
    private fun patient(e: IOException) = played() && e !is ParserException && !(hls && e is HttpDataSource.InvalidResponseCodeException)

    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (patient(info.exception)) { Radio.dropped(info.exception, info.errorCount); RadioRules.retryMs(info.errorCount) } else super.getRetryDelayMsFor(info)

    override fun getMinimumLoadableRetryCount(dataType: Int): Int = if (played() && !hls) Int.MAX_VALUE else super.getMinimumLoadableRetryCount(dataType)
}
