package dev.openboxauto.mirror

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack

/** L'audio dell'altro telefono, come musica: Android Auto lo porta alle casse. */
internal class MirrorSound(context: Context, rate: Int) {
    private val am = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
    @Volatile private var gain = 1f
    /** Volume scelto su chi trasmette. */
    @Volatile private var volume = 1f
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
            runCatching { track.setVolume(gain * volume) }
        }.build()
    private val track = AudioTrack.Builder().setAudioAttributes(attributes)
        .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
        .setBufferSizeInBytes(maxOf(rate * 4 / 5, // 200 ms: oltre, il suono resterebbe indietro
            AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)))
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
            runCatching { track.setVolume(gain * volume) }
        }
        last = now
        runCatching { track.write(pcm, 0, pcm.size and 3.inv(), AudioTrack.WRITE_NON_BLOCKING) }
    }

    fun volume(v: Float) {
        volume = v
        runCatching { track.setVolume(gain * v) }
    }

    fun close() {
        runCatching { am.abandonAudioFocusRequest(focus) }
        runCatching { track.pause(); track.flush() }
        track.release()
    }
}
