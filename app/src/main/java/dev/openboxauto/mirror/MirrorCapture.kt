package dev.openboxauto.mirror

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.view.Display
import android.view.Surface
import dev.openboxauto.Diag
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Lo schermo di questo telefono in H.264, e l'audio delle app se permesso. Le finestre protette (Netflix, banche) Android le
 * da' nere, e le app possono negare il loro audio.
 *
 * Con la rete lenta si buttano i fotogrammi in coda e si riparte da uno intero: meglio uno scatto che un'immagine in ritardo.
 */
class MirrorCapture(private val context: Context, private val projection: MediaProjection, private val onStop: () -> Unit) {

    private val worker = HandlerThread("mirror-capture").apply { start() }
    private val handler = Handler(worker.looper)
    private val displays = context.getSystemService(DisplayManager::class.java)
    private var display: VirtualDisplay? = null
    private var codec: MediaCodec? = null
    private var input: Surface? = null
    private var size = 0 to 0
    /** Misura della sola app trasmessa (Android 14); null: tutto lo schermo. */
    private var single: Pair<Int, Int>? = null

    private class Item(val type: Int, val data: ByteArray)
    private val queue = LinkedBlockingQueue<Item>()
    @Volatile private var link: MirrorLink? = null
    @Volatile private var config: ByteArray? = null
    @Volatile private var skipping = true
    @Volatile private var closed = false
    private var recorder: AudioRecord? = null

    private val callback = object : MediaProjection.Callback() {
        override fun onStop() = this@MirrorCapture.onStop.invoke()
        override fun onCapturedContentResize(width: Int, height: Int) {
            single = width to height
            refit()
        }
    }

    private val rotation = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = Unit
        override fun onDisplayRemoved(id: Int) = Unit
        override fun onDisplayChanged(id: Int) {
            if (id == Display.DEFAULT_DISPLAY) refit()
        }
    }

    fun start(audio: Boolean) {
        projection.registerCallback(callback, handler)
        handler.post {
            runCatching {
                val s = encoder(wanted())
                display = projection.createVirtualDisplay("OpenBoxAuto", size.first, size.second, metrics().densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, s, null, handler)
                displays.registerDisplayListener(rotation, handler)
            }.onFailure { Diag.error("trasmissione dello schermo", it); onStop() }
        }
        thread(name = "mirror-send") { sendLoop() }
        if (audio) startAudio()
    }

    /** Il collegamento con l'auto; null mentre manca. */
    fun attach(l: MirrorLink?) {
        queue.clear()
        skipping = true
        link = l
        if (l != null) {
            config?.let { queue.put(Item(MirrorLink.VIDEO_CONFIG, it)) }
            requestKey()
        }
    }

    fun requestKey() {
        handler.post { runCatching { codec?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) } }
    }

    @Suppress("DEPRECATION")
    private fun metrics() = DisplayMetrics().also { displays.getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(it) }

    private fun wanted(): Pair<Int, Int> = single?.let { MirrorSize.fit(it.first, it.second) }
        ?: metrics().let { MirrorSize.fit(it.widthPixels, it.heightPixels) }

    /** Telefono girato: codificatore nuovo alla misura nuova, stesso display. */
    private fun refit() {
        val d = display ?: return
        if (closed || wanted() == size) return
        val old = codec
        val oldInput = input
        runCatching {
            val s = encoder(wanted())
            d.surface = null
            d.resize(size.first, size.second, metrics().densityDpi)
            d.surface = s
        }.onFailure { Diag.error("schermo girato", it) }
        runCatching { old?.stop() }
        old?.release()
        oldInput?.release()
    }

    private fun encoder(wh: Pair<Int, Int>): Surface {
        size = wh
        val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, wh.first, wh.second).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, FPS.toFloat())
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 10)
            setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            // Schermo fermo: si ripete l'ultima immagine, se no l'auto non vedrebbe l'ultimo cambiamento.
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 200_000)
        }
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        c.setCallback(object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(codec: MediaCodec, index: Int) = Unit
            override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) = Unit
            override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) = Diag.log("Trasmissione: codificatore in errore (${e.errorCode})")
            override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                runCatching {
                    val b = codec.getOutputBuffer(index)
                    if (b != null && info.size > 0 && codec === this@MirrorCapture.codec) {
                        b.position(info.offset).limit(info.offset + info.size)
                        val data = ByteArray(info.size).also { b.get(it) }
                        encoded(data, info.flags, wh)
                    }
                    codec.releaseOutputBuffer(index, false)
                }
            }
        }, handler)
        c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val s = c.createInputSurface()
        c.start()
        codec = c
        input = s
        return s
    }

    private fun encoded(data: ByteArray, flags: Int, wh: Pair<Int, Int>) {
        if (flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
            val c = ByteBuffer.allocate(4 + data.size).putShort(wh.first.toShort()).putShort(wh.second.toShort()).put(data).array()
            config = c
            skipping = true
            if (link != null) queue.put(Item(MirrorLink.VIDEO_CONFIG, c))
            return
        }
        if (link == null) return
        val key = flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
        if (queue.count { it.type == MirrorLink.VIDEO || it.type == MirrorLink.VIDEO_KEY } > MAX_QUEUE) {
            queue.removeIf { it.type == MirrorLink.VIDEO || it.type == MirrorLink.VIDEO_KEY }
            if (!key) { skipping = true; requestKey() }
        }
        if (skipping && !key) return
        skipping = false
        queue.put(Item(if (key) MirrorLink.VIDEO_KEY else MirrorLink.VIDEO, data))
    }

    private fun sendLoop() {
        while (!closed) {
            val i = queue.poll(500, TimeUnit.MILLISECONDS) ?: continue
            val l = link ?: continue
            // Errore di rete: se ne accorge chi legge dal collegamento, che lo sostituisce con attach.
            runCatching { l.send(i.type, i.data) }.onFailure { if (link === l) link = null }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startAudio() {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        val r = runCatching {
            AudioRecord.Builder()
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build())
                .setAudioPlaybackCaptureConfig(AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    // Mai il nostro: l'auto e il telefono possono essere lo stesso, nelle prove.
                    .excludeUid(android.os.Process.myUid()).build())
                .build()
        }.onFailure { Diag.log("Trasmissione: niente audio (${it.javaClass.simpleName})") }.getOrNull() ?: return
        recorder = r
        thread(name = "mirror-audio") {
            runCatching {
                r.startRecording()
                val buf = ByteArray(RATE * 4 / 50) // 20 ms
                var silent = 0
                while (!closed) {
                    val n = r.read(buf, 0, buf.size)
                    if (n <= 0) break
                    // Silenzio: dopo un secondo non si manda piu' niente.
                    silent = if (buf.all { it.toInt() == 0 }) silent + 1 else 0
                    if (silent < 50 && link != null && queue.size < 100) queue.put(Item(MirrorLink.AUDIO, buf.copyOf(n)))
                }
            }
            runCatching { r.stop() }
            r.release()
        }
    }

    fun close() {
        if (closed) return
        closed = true
        link = null
        displays.unregisterDisplayListener(rotation)
        runCatching { projection.unregisterCallback(callback) }
        handler.post {
            display?.release()
            runCatching { codec?.stop() }
            codec?.release()
            input?.release()
            runCatching { projection.stop() }
            worker.quitSafely()
        }
    }

    companion object {
        const val RATE = 48_000
        private const val FPS = 30
        private const val BIT_RATE = 5_000_000
        private const val MAX_QUEUE = 15
    }
}
