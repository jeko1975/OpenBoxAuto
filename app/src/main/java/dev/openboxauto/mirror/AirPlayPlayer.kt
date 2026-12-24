package dev.openboxauto.mirror

import android.content.Context
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import java.nio.ByteBuffer
import kotlin.concurrent.thread

/**
 * Immagini e suono dell'iPhone, dai dati compressi allo schermo e alle casse. Un fotogramma intero non si puo' chiedere:
 * l'iPhone lo manda all'inizio e quando lo schermo gira. Percio' il decodificatore, una volta partito, resta vivo anche
 * senza superficie, e finche' non ce n'e' una i fotogrammi si tengono da parte.
 */
internal class AirPlayPlayer(private val context: Context, private val log: (String) -> Unit) {
    private val lock = Any()
    private var surface: Surface? = null
    private var width = 0
    private var height = 0
    private var video: Video? = null
    private val pending = ArrayList<ByteArray>()
    private var pendingSize = 0
    private var broken = 0

    private val soundLock = Any()
    private var decoder: AacDecoder? = null
    private var sound: MirrorSound? = null
    private var format = 0 to 0
    private var volume = 1f

    fun size(w: Int, h: Int) = synchronized(lock) {
        width = w
        height = h
        drop() // dopo le misure arriva sempre un fotogramma intero
    }

    fun video(data: ByteArray) {
        val v = synchronized(lock) {
            if (width == 0) return
            video ?: run {
                if (AirPlayRules.starts(data)) forget() else if (pending.isEmpty()) return
                pending += data
                pendingSize += data.size
                if (pendingSize > MAX_PENDING) { forget(); log("immagini scartate: nessuna superficie"); return }
                open()
                return
            }
        }
        if (!v.feed(data)) synchronized(lock) {
            if (video !== v) return
            drop()
            if (broken++ < 5) log("decodificatore video fermo: aspetto un fotogramma intero")
        }
    }

    /** Con [lock]. */
    private fun open() {
        val s = surface?.takeIf { it.isValid } ?: return
        if (pending.isEmpty()) return
        val v = runCatching { Video(width, height, s) }.onFailure { log("decodificatore video: ${it.javaClass.simpleName}: ${it.message}") }
            .getOrNull() ?: return forget()
        video = v
        val first = pending.toList()
        forget()
        if (!first.all { v.feed(it) }) drop()
    }

    private fun forget() { pending.clear(); pendingSize = 0 }

    private fun drop() {
        video?.close()
        video = null
        forget()
    }

    /** Al ritorno la superficie di prima non e' piu' in uso. */
    fun setSurface(s: Surface?) = synchronized(lock) {
        surface = s
        val v = video
        if (v == null) open() else if (!v.moveTo(s)) { drop(); log("superficie cambiata: aspetto un fotogramma intero") }
    }

    fun audioFormat(ct: Int, samplesPerFrame: Int) = synchronized(soundLock) {
        if (format == ct to samplesPerFrame && decoder != null) return
        format = ct to samplesPerFrame
        decoder?.close()
        val config = AirPlayRules.audioConfig(ct, samplesPerFrame)
        if (config == null) log("audio di tipo $ct non previsto")
        decoder = config?.let { c ->
            runCatching { AacDecoder(c, AirPlayRules.audioProfile(ct)) { play(it) } }
                .onFailure { log("decodificatore audio: ${it.javaClass.simpleName}: ${it.message}") }.getOrNull()
        }
    }

    private fun play(pcm: ByteArray) {
        val out = sound ?: MirrorSound(context, AirPlayRules.RATE).also { it.volume(volume); sound = it }
        out.play(pcm)
    }

    fun audio(data: ByteArray) = synchronized(soundLock) {
        val d = decoder ?: return
        if (!d.feed(data)) {
            d.close()
            decoder = null
            log("decodificatore audio fermo")
            audioFormat(format.first, format.second)
        }
    }

    fun volume(v: Float) = synchronized(soundLock) {
        volume = v
        sound?.volume(v) ?: Unit
    }

    /** L'iPhone ha smesso. */
    fun reset() {
        synchronized(lock) { drop(); width = 0; height = 0 }
        synchronized(soundLock) {
            decoder?.close()
            decoder = null
            sound?.close()
            sound = null
        }
    }

    fun close() = reset()

    /** H.264 Annex-B con SPS e PPS dentro il primo fotogramma. */
    private class Video(w: Int, h: Int, surface: Surface) {
        private val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        @Volatile private var open = true
        @Volatile private var visible = true
        private val spare = android.graphics.SurfaceTexture(false)
        private val nowhere = Surface(spare)
        private val out: Thread

        init {
            try {
                codec.configure(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                    setInteger(MediaFormat.KEY_PRIORITY, 0)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 2 shl 20)
                    if (Build.VERSION.SDK_INT >= 30) setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                }, surface, null, 0)
                codec.start()
            } catch (e: Exception) {
                codec.release()
                nowhere.release()
                spare.release()
                throw e
            }
            out = thread(name = "airplay-video") {
                val info = MediaCodec.BufferInfo()
                while (open) {
                    try {
                        val i = codec.dequeueOutputBuffer(info, 20_000)
                        if (i >= 0) codec.releaseOutputBuffer(i, visible)
                    } catch (_: IllegalStateException) { // chiuso o in errore: se ne accorge feed
                        break
                    }
                }
            }
        }

        fun feed(data: ByteArray): Boolean = try {
            val i = codec.dequeueInputBuffer(500_000)
            val buf = if (i >= 0) codec.getInputBuffer(i) else null
            if (buf == null || buf.capacity() < data.size) false else {
                buf.clear()
                buf.put(data)
                codec.queueInputBuffer(i, 0, data.size, System.nanoTime() / 1000, 0)
                true
            }
        } catch (_: IllegalStateException) {
            false
        }

        fun moveTo(s: Surface?): Boolean = try {
            if (s == null || !s.isValid) { visible = false; codec.setOutputSurface(nowhere) } else { codec.setOutputSurface(s); visible = true }
            true
        } catch (_: RuntimeException) { // IllegalState o IllegalArgument, secondo il telefono
            false
        }

        fun close() {
            open = false
            runCatching { out.join(200) }
            runCatching { codec.stop() }
            codec.release()
            nowhere.release()
            spare.release()
        }
    }

    /** AAC grezzo, un pacchetto per volta, in PCM a 16 bit. */
    private class AacDecoder(config: ByteArray, profile: Int, private val out: (ByteArray) -> Unit) {
        private val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        private val info = MediaCodec.BufferInfo()

        init {
            try {
                codec.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, AirPlayRules.RATE, 2).apply {
                    setByteBuffer("csd-0", ByteBuffer.wrap(config))
                    setInteger(MediaFormat.KEY_AAC_PROFILE, profile)
                    setInteger(MediaFormat.KEY_IS_ADTS, 0)
                }, null, null, 0)
                codec.start()
            } catch (e: Exception) {
                codec.release()
                throw e
            }
        }

        fun feed(data: ByteArray): Boolean = try {
            val i = codec.dequeueInputBuffer(20_000)
            if (i >= 0) {
                val b = codec.getInputBuffer(i)!!
                b.clear()
                val n = minOf(b.capacity(), data.size)
                b.put(data, 0, n)
                codec.queueInputBuffer(i, 0, n, System.nanoTime() / 1000, 0)
            }
            while (true) {
                val o = codec.dequeueOutputBuffer(info, 0)
                if (o == MediaCodec.INFO_TRY_AGAIN_LATER) break
                if (o < 0) continue // formato cambiato
                val pcm = ByteArray(info.size)
                codec.getOutputBuffer(o)!!.apply { position(info.offset); limit(info.offset + info.size); get(pcm) }
                codec.releaseOutputBuffer(o, false)
                if (pcm.isNotEmpty()) out(pcm)
            }
            true
        } catch (_: IllegalStateException) {
            false
        }

        fun close() {
            runCatching { codec.stop() }
            codec.release()
        }
    }

    companion object {
        private const val MAX_PENDING = 16 shl 20
    }
}
