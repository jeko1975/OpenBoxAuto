package dev.openboxauto.mirror

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Surface
import dev.openboxauto.Diag
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * L'auto: aspetta un telefono, lo abbina e ne mostra lo schermo. Ascolta solo mentre la schermata e' aperta, e
 * solo chi sta sulla stessa rete. Le chiamate di [ui] arrivano sul thread principale.
 */
class MirrorReceiver(private val context: Context, private val ui: Ui) {

    interface Ui {
        fun waiting(port: Int)
        /** [code] da mostrare in grande: [name] vuole trasmettere per la prima volta. */
        fun code(code: String, name: String)
        fun wrongCode()
        fun showing(name: String)
        fun size(width: Int, height: Int)
    }

    private val main = Handler(Looper.getMainLooper())
    private val peers = MirrorPeers.get(context)
    @Volatile private var server: ServerSocket? = null
    @Volatile private var closed = false
    private val handshaking = AtomicBoolean()

    private val lock = Object()
    private var socket: Socket? = null
    private var link: MirrorLink? = null
    private var announce: MirrorNet.Announce? = null
    private var surface: Surface? = null
    private var config: ByteArray? = null
    private var decoder: Decoder? = null
    private var sound: Sound? = null

    fun start() {
        thread(name = "mirror-accept") {
            val s = runCatching { ServerSocket(MirrorNet.PORT) }.recoverCatching { ServerSocket(0) }
                .onFailure { Diag.log("Altro schermo: porta non aperta (${it.javaClass.simpleName})") }.getOrNull() ?: return@thread
            server = s
            if (closed) { s.close(); return@thread }
            Diag.log("Altro schermo: in attesa sulla porta ${s.localPort}")
            synchronized(lock) { if (!closed) announce = MirrorNet.Announce(context, peers.me.name, s.localPort) }
            main.post { if (!closed) ui.waiting(s.localPort) }
            while (!closed) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                // Un abbinamento per volta: gli altri riprovano.
                if (!MirrorSize.local(c.inetAddress) || !handshaking.compareAndSet(false, true)) { c.close(); continue }
                thread(name = "mirror-link") { serve(c) }
            }
        }
    }

    private fun serve(c: Socket) {
        var paired = false
        val l = try {
            c.soTimeout = 5_000
            c.tcpNoDelay = true
            MirrorLink.accept(c.getInputStream(), c.getOutputStream(), peers.me, peers) { name ->
                if (synchronized(lock) { link != null }) return@accept null // uno schermo c'e' gia'
                paired = true
                c.soTimeout = CODE_MS
                MirrorLink.newCode().also { code -> main.post { if (!closed) ui.code(code, name) } }
            }
        } catch (e: Exception) {
            runCatching { c.close() }
            if (paired) {
                Diag.log("Altro schermo: abbinamento non riuscito (${e.javaClass.simpleName})")
                main.post { if (!closed) if (e is MirrorLink.WrongCode) ui.wrongCode() else server?.let { ui.waiting(it.localPort) } }
            }
            return
        } finally {
            handshaking.set(false)
        }
        c.soTimeout = SILENCE_MS
        synchronized(lock) {
            if (closed) { c.close(); return }
            socket?.let { runCatching { it.close() } } // lo stesso telefono che si ricollega, o un altro gia' abbinato
            socket = c
            link = l
            config = null
        }
        Diag.log("Altro schermo: collegato")
        main.post { if (!closed) ui.showing(l.peer.name) }
        val ping = thread(name = "mirror-ping") {
            runCatching { while (true) { Thread.sleep(PING_MS); l.send(MirrorLink.PING) } }
        }
        try {
            while (true) {
                val f = l.read()
                when (f.type) {
                    MirrorLink.VIDEO_CONFIG -> onConfig(f.data)
                    MirrorLink.VIDEO, MirrorLink.VIDEO_KEY -> onVideo(l, f)
                    MirrorLink.AUDIO -> synchronized(lock) { if (link === l) (sound ?: Sound(context).also { sound = it }) else null }?.play(f.data)
                    MirrorLink.BYE -> break
                }
            }
        } catch (e: Exception) {
            if (!closed) Diag.log("Altro schermo: collegamento perso (${e.javaClass.simpleName})")
        } finally {
            ping.interrupt()
            runCatching { c.close() }
            val last = synchronized(lock) {
                (link === l).also {
                    if (it) { link = null; socket = null; config = null; dropDecoder(); sound?.close(); sound = null }
                }
            }
            if (last) {
                Diag.log("Altro schermo: finito")
                main.post { if (!closed) server?.let { ui.waiting(it.localPort) } }
            }
        }
    }

    private fun onConfig(data: ByteArray) {
        if (data.size < 5) return
        val b = ByteBuffer.wrap(data)
        val w = b.short.toInt() and 0xffff
        val h = b.short.toInt() and 0xffff
        synchronized(lock) {
            config = data
            dropDecoder()
        }
        main.post { if (!closed) ui.size(w, h) }
    }

    private fun onVideo(l: MirrorLink, f: MirrorLink.Frame) {
        val d = synchronized(lock) {
            if (link !== l) return
            decoder ?: run {
                val c = config ?: return
                val s = surface?.takeIf { it.isValid } ?: return
                // Si parte solo da un fotogramma intero.
                if (f.type != MirrorLink.VIDEO_KEY) { null } else runCatching { Decoder(c, s) }
                    .onFailure { Diag.error("decodifica dell'altro schermo", it) }.getOrNull()?.also { decoder = it }
            }
        }
        if (d == null) wantKey(l) else if (!d.feed(f.data)) {
            synchronized(lock) { if (decoder === d) dropDecoder() }
            wantKey(l)
        }
    }

    private var askedAt = 0L
    private fun wantKey(l: MirrorLink) {
        val now = System.nanoTime()
        if (now - askedAt < 500_000_000L) return
        askedAt = now
        runCatching { l.send(MirrorLink.WANT_KEY) }
    }

    /** La superficie su cui disegnare; null mentre non c'e'. */
    fun setSurface(s: Surface?) {
        val l = synchronized(lock) {
            if (surface === s) return
            surface = s
            dropDecoder()
            link
        }
        if (s != null && l != null) thread { askedAt = 0; wantKey(l) }
    }

    private fun dropDecoder() {
        decoder?.close()
        decoder = null
    }

    fun close() {
        closed = true
        runCatching { server?.close() }
        val l = synchronized(lock) {
            announce?.close()
            announce = null
            dropDecoder()
            sound?.close()
            sound = null
            surface = null
            link.also { link = null } to socket
        }
        if (l.second != null) thread {
            runCatching { l.second?.close() }
        }
    }

    /** Dai fotogrammi alla superficie, senza attese: ogni immagine si mostra appena pronta. */
    private class Decoder(config: ByteArray, surface: Surface) {
        private val codec: MediaCodec
        @Volatile private var open = true
        private val out: Thread

        init {
            val b = ByteBuffer.wrap(config)
            val w = b.short.toInt() and 0xffff
            val h = b.short.toInt() and 0xffff
            val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setByteBuffer("csd-0", ByteBuffer.wrap(config.copyOfRange(4, config.size)))
                setInteger(MediaFormat.KEY_PRIORITY, 0)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 20)
                if (Build.VERSION.SDK_INT >= 30) setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
            }
            codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            try {
                codec.configure(f, surface, null, 0)
                codec.start()
            } catch (e: Exception) {
                codec.release()
                throw e
            }
            out = thread(name = "mirror-decode") {
                val info = MediaCodec.BufferInfo()
                try {
                    while (open) {
                        val i = codec.dequeueOutputBuffer(info, 20_000)
                        if (i >= 0) codec.releaseOutputBuffer(i, true)
                    }
                } catch (_: IllegalStateException) { // chiuso o in errore: se ne accorge feed
                }
            }
        }

        /** False se si e' rotto o non sta dietro: si riparte da un fotogramma intero. */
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

        fun close() {
            open = false
            runCatching { out.join(200) }
            runCatching { codec.stop() }
            codec.release()
        }
    }

    /** L'audio dell'altro telefono, come musica: Android Auto lo porta alle casse. */
    private class Sound(context: Context) {
        private val am = context.getSystemService(AudioManager::class.java)
        private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
        @Volatile private var gain = 1f
        /** In auto e' partita un'altra musica. */
        @Volatile private var lost = false
        private var last = 0L
        private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { change ->
                lost = change == AudioManager.AUDIOFOCUS_LOSS
                gain = when (change) {
                    AudioManager.AUDIOFOCUS_GAIN -> 1f
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> 0.2f
                    else -> 0f
                }
                runCatching { track.setVolume(gain) }
            }.build()
        private val track = AudioTrack.Builder().setAudioAttributes(attributes)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(MirrorCapture.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(maxOf(MirrorCapture.RATE * 4 / 5, // 200 ms: oltre, il suono resterebbe indietro
                AudioTrack.getMinBufferSize(MirrorCapture.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)))
            .build()

        init {
            am.requestAudioFocus(focus)
            track.play()
        }

        /** Senza aspettare: quello che non ci sta si butta, cosi' l'audio non accumula ritardo. */
        fun play(pcm: ByteArray) {
            // Tolto da un'altra musica, si riprende quando l'altro telefono ricomincia dopo un silenzio.
            val now = System.nanoTime()
            if (lost && now - last > 1_000_000_000L && am.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                lost = false
                gain = 1f
                runCatching { track.setVolume(gain) }
            }
            last = now
            runCatching { track.write(pcm, 0, pcm.size and 3.inv(), AudioTrack.WRITE_NON_BLOCKING) }
        }

        fun close() {
            runCatching { am.abandonAudioFocusRequest(focus) }
            runCatching { track.pause(); track.flush() }
            track.release()
        }
    }

    companion object {
        /** Tempo per leggere e scrivere il codice. */
        const val CODE_MS = 120_000
        const val PING_MS = 2_000L
        const val SILENCE_MS = 8_000
    }
}
