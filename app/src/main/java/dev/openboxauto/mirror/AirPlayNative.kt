package dev.openboxauto.mirror

/** libairplay.so (src/main/cpp). Un ricevitore per processo; [stop] aspetta i suoi thread. */
internal object AirPlayNative {
    init { System.loadLibrary("airplay") }

    /** Chiamati dai thread della libreria; airplay_jni.c li cerca per nome. */
    interface Events {
        fun onVideo(data: ByteArray)
        fun onAudioFormat(ct: Int, samplesPerFrame: Int)
        fun onAudio(data: ByteArray)
        fun onSize(width: Int, height: Int)
        fun onRunning(on: Boolean)
        fun onPin(pin: String)
        fun onVolume(db: Float)
        fun isKnown(publicKey: String): Boolean
        fun onRegister(publicKey: String)
        /** Nome dell'iPhone in UTF-8. */
        fun onClient(name: ByteArray)
        fun onFeedback()
        fun onReset()
    }

    external fun start(events: Events, hw: ByteArray, name: String, keyFile: String, pin: Int, width: Int, height: Int, fps: Int, port: Int): Long
    external fun port(handle: Long): Int
    external fun raopName(handle: Long): String
    external fun txt(handle: Long, raop: Boolean): Array<String>
    external fun stop(handle: Long)
}
