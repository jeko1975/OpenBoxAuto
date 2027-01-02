package dev.openboxauto.radio

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.cert.CertificateException
import java.security.cert.X509Certificate

/**
 * Il linguaggio dei Chromecast (CASTv2), scritto qui perche' la libreria di Google non e' libera: messaggi in un piccolo
 * protobuf, col JSON dentro, lunghezza davanti. Le stesse regole di windows/trasmetti.py. Senza Android (test: CastWireTest).
 */
internal object CastWire {
    const val CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
    const val HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
    const val RECEIVER = "urn:x-cast:com.google.cast.receiver"
    const val MEDIA = "urn:x-cast:com.google.cast.media"
    /** Il lettore di Google che c'e' in ogni Chromecast: non serve registrare niente. */
    const val PLAYER = "CC1AD845"
    const val ME = "sender-0"
    const val IT = "receiver-0"
    /** Un messaggio piu' lungo non e' di un Chromecast. */
    const val MOST = 1_000_000

    data class Message(val from: String, val to: String, val space: String, val text: String)

    /** Coi quattro byte della lunghezza davanti. */
    fun write(m: Message): ByteArray {
        val o = ByteArrayOutputStream()
        fun number(n: Int) { var v = n; while (v > 127) { o.write(v and 127 or 128); v = v ushr 7 }; o.write(v) }
        fun text(field: Int, s: String) { val b = s.toByteArray(); number(field shl 3 or 2); number(b.size); o.write(b) }
        number(1 shl 3); number(0) // versione 2.1.0
        text(2, m.from); text(3, m.to); text(4, m.space)
        number(5 shl 3); number(0) // testo, non byte
        text(6, m.text)
        val n = o.size()
        return byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte()) + o.toByteArray()
    }

    /** Senza la lunghezza; null se e' rotto. */
    fun read(b: ByteArray): Message? = runCatching {
        var i = 0
        fun number(): Int { var v = 0; var by = 0; while (true) { val x = b[i++].toInt(); v = v or (x and 127 shl by); if (x >= 0) return v; by += 7; require(by < 64) } }
        val t = HashMap<Int, String>()
        while (i < b.size) {
            val tag = number()
            when (tag and 7) {
                0 -> number()
                2 -> { val n = number(); require(n >= 0 && i + n <= b.size); t[tag ushr 3] = String(b, i, n); i += n }
                else -> error("campo sconosciuto")
            }
        }
        Message(t[2].orEmpty(), t[3].orEmpty(), t[4].orEmpty(), t[6].orEmpty())
    }.getOrNull()

    /** Il tipo del suono, che il Chromecast vuole sapere prima. */
    fun kind(s: Station) = if (s.hls) "application/x-mpegurl" else when (s.codec.uppercase().take(3)) { "AAC" -> "audio/aac"; "OGG", "OPU" -> "audio/ogg"; "FLA", "FLC" -> "audio/flac"; else -> "audio/mpeg" }

    fun load(s: Station, request: Int, session: String): String = JSONObject().put("type", "LOAD").put("requestId", request).put("sessionId", session).put("autoplay", true)
        .put("media", JSONObject().put("contentId", s.url).put("streamType", "LIVE").put("contentType", kind(s))
            .put("metadata", JSONObject().put("metadataType", 0).put("title", s.name).put("subtitle", s.place)
                .put("images", JSONArray().apply { if (RadioRules.playable(s.logo)) put(JSONObject().put("url", s.logo)) }))).toString()

    enum class Now { PLAYING, WAITING, PAUSED, ENDED, FAILED }

    /** Da un MEDIA_STATUS; null se non dice niente di nuovo (un'altra radio ha preso il posto). */
    fun now(status: JSONObject): Now? = when (status.optString("playerState")) {
        "PLAYING" -> Now.PLAYING
        "BUFFERING", "LOADING" -> Now.WAITING
        "PAUSED" -> Now.PAUSED
        "IDLE" -> when (status.optString("idleReason")) { "ERROR" -> Now.FAILED; "FINISHED" -> Now.ENDED; "CANCELLED" -> Now.PAUSED; else -> null }
        else -> null
    }

    /**
     * Ogni Chromecast si fa da solo il certificato, e nessuna autorita' lo firma: si puo' solo guardare che sia suo e che valga
     * adesso. Ci passano l'indirizzo della radio e il volume, niente di riservato.
     */
    @Throws(CertificateException::class)
    fun trust(chain: Array<out X509Certificate>?) {
        val c = chain?.firstOrNull() ?: throw CertificateException("nessun certificato")
        c.checkValidity()
        try { c.verify(if (chain.size > 1) chain[1].publicKey else c.publicKey) } catch (e: java.security.GeneralSecurityException) { throw CertificateException("certificato rotto", e) }
    }
}
