package dev.openboxauto.mirror

import java.io.File
import kotlin.math.pow

/** Misure e regole di AirPlay senza Android, per i test. */
object AirPlayRules {
    /** Lo schermo che annunciamo: l'iPhone ci rimpicciolisce il suo, in piedi o sdraiato. */
    const val WIDTH = 1920
    const val HEIGHT = 1080
    const val FPS = 30
    const val PORT = 7000
    const val RATE = 44_100

    /** Fino a -30 dB e' la scala del volume dell'iPhone, -144 e' muto. */
    fun gain(db: Float): Float = when {
        db.isNaN() || db <= -100f -> 0f
        db >= 0f -> 1f
        else -> 10f.pow(maxOf(db, -30f) / 20f)
    }

    /** AudioSpecificConfig di quello che l'iPhone manda: ELD (8) con lo schermo, LC (4) con la musica; null se non si decodifica. */
    fun audioConfig(ct: Int, samplesPerFrame: Int): ByteArray? = when (ct) {
        8 -> byteArrayOf(0xF8.toByte(), 0xE8.toByte(), if (samplesPerFrame == 512) 0x40 else 0x50, 0)
        4 -> byteArrayOf(0x12, if (samplesPerFrame == 960) 0x14 else 0x10)
        else -> null
    }

    /** Profilo per MediaFormat.KEY_AAC_PROFILE. */
    fun audioProfile(ct: Int): Int = if (ct == 8) 39 else 2

    /** Il nome nell'elenco dell'iPhone: un'etichetta mDNS sta in 63 byte e davanti RAOP ci mette 13 caratteri. */
    fun name(s: String): String {
        val clean = s.filter { it >= ' ' }.trim()
        var n = clean
        while (n.toByteArray().size > 48) n = n.substring(0, n.offsetByCodePoints(n.length, -1))
        return n.trim().ifEmpty { "OpenBoxAuto" }
    }

    /** Un fotogramma H.264 Annex-B da cui si puo' cominciare: ha l'SPS. */
    fun starts(data: ByteArray): Boolean {
        var i = 0
        while (i + 4 < data.size && i < 512) {
            if (data[i].toInt() == 0 && data[i + 1].toInt() == 0) {
                val k = if (data[i + 2].toInt() == 1) 3 else if (data[i + 2].toInt() == 0 && data[i + 3].toInt() == 1) 4 else 0
                if (k > 0 && i + k < data.size) {
                    if (data[i + k].toInt() and 0x1f == 7) return true
                    i += k
                    continue
                }
            }
            i++
        }
        return false
    }
}

/**
 * Gli iPhone gia' abbinati: la loro chiave pubblica, una per riga. Lo scrive il processo di AirPlay e lo svuota l'app
 * («Dimentica i telefoni abbinati»), percio' si rilegge ogni volta. Fuori dai backup come [MirrorPeers].
 */
class AirPlayClients(private val file: File) {
    private fun all() = runCatching { file.readLines().filter { it.isNotBlank() } }.getOrDefault(emptyList())

    fun known(publicKey: String): Boolean = publicKey.isNotBlank() && publicKey in all()

    fun add(publicKey: String) {
        val key = publicKey.trim()
        if (key.isEmpty() || known(key)) return
        file.writeText((all() + key).takeLast(MAX).joinToString("\n", postfix = "\n"))
    }

    fun count(): Int = all().size

    fun clear() { file.delete() }

    companion object {
        private const val MAX = 20
        fun of(noBackupDir: File) = AirPlayClients(File(noBackupDir, "airplay_clients.txt"))
    }
}

/** Chi si vede quando trasmettono in due, un Android, un iPhone o YouTube: l'ultimo arrivato, e quando smette l'altro. */
class MirrorStage {
    enum class Source { PHONE, AIRPLAY, TUBE }

    private val live = ArrayList<Source>()
    val active: Source? get() = live.lastOrNull()

    fun started(s: Source) { live.remove(s); live.add(s) }
    fun ended(s: Source) { live.remove(s) }
    fun clear() = live.clear()
}
