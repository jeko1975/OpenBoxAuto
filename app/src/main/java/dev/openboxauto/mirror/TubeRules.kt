package dev.openboxauto.mirror

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder

/**
 * «Trasmetti» di YouTube senza Android e senza rete, per i test. Il protocollo non e' documentato da Google: viene da
 * https://github.com/patrickkfkan/yt-cast-receiver (MIT) e da prove dirette, del 24/12/2026.
 */
object TubeRules {
    const val DIAL = "urn:dial-multiscreen-org:service:dial:1"
    private val searches = listOf(DIAL, "urn:dial-multiscreen-org:device:dial:1", "upnp:rootdevice", "ssdp:all")
    private val videoId = Regex("[A-Za-z0-9_-]{6,20}")

    /** Finisce dentro una pagina: solo caratteri da identificativo. */
    fun video(id: String?): String? = id?.takeIf { videoId.matches(it) }

    /** Quello che cerca una richiesta SSDP, se riguarda noi. */
    fun search(packet: String, uuid: String): String? {
        val lines = packet.split("\r\n", "\n")
        if (!lines.first().startsWith("M-SEARCH", ignoreCase = true)) return null
        val st = header(lines, "ST") ?: return null
        return st.takeIf { it in searches || it == "uuid:$uuid" }
    }

    fun searchReply(st: String, uuid: String, host: String, port: Int): String = listOf(
        "HTTP/1.1 200 OK", "CACHE-CONTROL: max-age=1800", "EXT:", "LOCATION: http://$host:$port/dd.xml",
        "SERVER: Android UPnP/1.1 OpenBoxAuto/1.0", "ST: $st",
        "USN: uuid:$uuid" + (if (st.startsWith("uuid:")) "" else "::$st"),
        "BOOTID.UPNP.ORG: 1", "CONFIGID.UPNP.ORG: 1", "", "",
    ).joinToString("\r\n")

    fun header(lines: List<String>, name: String): String? =
        lines.drop(1).firstOrNull { it.substringBefore(':').trim().equals(name, ignoreCase = true) }?.substringAfter(':')?.trim()

    fun device(name: String, uuid: String): String = """<?xml version="1.0"?>
<root xmlns="urn:schemas-upnp-org:device-1-0"><specVersion><major>1</major><minor>0</minor></specVersion><device>
<deviceType>urn:dial-multiscreen-org:device:dial:1</deviceType><friendlyName>${xml(name)}</friendlyName>
<manufacturer>OpenBoxAuto</manufacturer><modelName>OpenBoxAuto</modelName><UDN>uuid:$uuid</UDN>
<serviceList><service><serviceType>$DIAL</serviceType><serviceId>urn:dial-multiscreen-org:serviceId:dial</serviceId>
<SCPDURL>/none</SCPDURL><controlURL>/none</controlURL><eventSubURL>/none</eventSubURL></service></serviceList></device></root>
"""

    fun app(running: Boolean): String = """<?xml version="1.0" encoding="UTF-8"?>
<service xmlns="urn:dial-multiscreen-org:schemas:dial" dialVer="1.7"><name>YouTube</name><options allowStop="false"/>
<state>${if (running) "running" else "stopped"}</state>${if (running) "<link rel=\"run\" href=\"run\"/>" else ""}</service>
"""

    private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** Una pagina web aperta su un telefono della rete non deve poter comandare l'auto (DIAL 2.1, §6.6). */
    fun originAllowed(origin: String?): Boolean = origin == null || !Regex("(?i)(https?|file):.*|null").matches(origin)

    class Launch(val code: String, val music: Boolean)

    /** Il corpo dell'avvio, `pairingCode=...&theme=cl`: YouTube Music dal 12/2026 dice `theme=cl&topic=music`. */
    fun launch(body: String): Launch? {
        val f = body.trim().split('&').filter { '=' in it }
            .associate { it.substringBefore('=') to runCatching { URLDecoder.decode(it.substringAfter('='), "UTF-8") }.getOrDefault("") }
        val code = f["pairingCode"]?.takeIf { it.isNotBlank() && it.length <= 200 } ?: return null
        return Launch(code, f["theme"] == "m" || f["topic"] == "music")
    }

    /** Il codice TV a gruppi di tre. */
    fun code(s: String): String? = s.trim().takeIf { c -> c.length in 6..16 && c.all { it in '0'..'9' } }?.chunked(3)?.joinToString(" ")
}

/** Un messaggio della Lounge, il canale fra l'app YouTube e lo schermo. */
class TubeMessage(val id: Int, val name: String, val args: JSONArray) {
    val fields: JSONObject get() = args.optJSONObject(0) ?: JSONObject()
}

/** Le risposte sono blocchi: lunghezza in caratteri, a capo, JSON. Arrivano spezzati dove capita. */
class TubeChunks {
    private val buffer = StringBuilder()

    fun add(text: String): List<TubeMessage> {
        buffer.append(text)
        val out = ArrayList<TubeMessage>()
        while (true) {
            val nl = buffer.indexOf("\n")
            if (nl < 0) { require(buffer.length <= 12) { "blocco" }; return out }
            val size = buffer.substring(0, nl).trim().toIntOrNull()
            require(size != null && size in 0..MAX) { "blocco" }
            if (buffer.length < nl + 1 + size) return out
            val array = JSONArray(buffer.substring(nl + 1, nl + 1 + size))
            buffer.delete(0, nl + 1 + size)
            for (i in 0 until array.length()) {
                val m = array.optJSONArray(i) ?: continue
                val body = m.optJSONArray(1) ?: continue
                out += TubeMessage(m.optInt(0), body.optString(0), JSONArray().also { a -> for (k in 1 until body.length()) a.put(body.get(k)) })
            }
        }
    }

    private companion object { const val MAX = 4_000_000 }
}

/** La coda decisa dal telefono: qui si sa solo a che punto si e'. */
class TubeQueue {
    var list = ""; private set
    var videos: List<String> = emptyList(); private set
    var index = -1; private set
    val current: String? get() = videos.getOrNull(index)
    val hasPrevious get() = index > 0
    val hasNext get() = index in 0 until videos.size - 1

    /** Un'altra coda, o un altro video della stessa. */
    fun set(f: JSONObject) {
        val id = TubeRules.video(f.optString("videoId"))
        list = f.optString("listId")
        videos = ids(f).ifEmpty { listOfNotNull(id) }
        val at = f.optString("currentIndex").toIntOrNull() ?: -1
        index = when {
            id == null -> if (at in videos.indices) at else if (videos.isEmpty()) -1 else 0
            videos.getOrNull(at) == id -> at
            id in videos -> videos.indexOf(id)
            else -> { videos = listOf(id); 0 }
        }
    }

    /** Aggiunti, tolti o spostati dei video: si resta su quello di adesso. Falso se non c'e' piu'. */
    fun update(f: JSONObject): Boolean {
        val now = current
        f.optString("listId").takeIf { it.isNotEmpty() }?.let { list = it }
        videos = ids(f)
        // Lo stesso video puo' esserci due volte: si tiene il posto piu' vicino a dov'era.
        index = videos.indices.filter { videos[it] == now }.minByOrNull { kotlin.math.abs(it - index) } ?: -1
        return index >= 0
    }

    /** Un video scelto qui, fuori dalla coda del telefono. */
    fun alone(id: String) { list = ""; videos = listOf(id); index = 0 }

    fun next(): String? = if (hasNext) { index++; current } else null
    fun previous(): String? = if (hasPrevious) { index--; current } else null
    fun clear() { list = ""; videos = emptyList(); index = -1 }

    private fun ids(f: JSONObject) = f.optString("videoIds").split(',').mapNotNull { TubeRules.video(it.trim()) }
}

/** Cosa sta facendo il video, coi numeri della Lounge. */
class TubeState {
    var status = IDLE
    var position = 0.0
    var duration = 0.0
    var cpn = ""

    fun fields(queue: TubeQueue?): Map<String, String> {
        if (queue != null && queue.current == null) return emptyMap()
        val m = linkedMapOf("currentTime" to number(position), "duration" to number(duration), "state" to "$status",
            "loadedTime" to number(if (status == IDLE) 0.0 else duration), "seekableStartTime" to "0", "seekableEndTime" to number(duration), "cpn" to cpn)
        if (queue != null) {
            m["videoId"] = queue.current!!
            m["currentIndex"] = "${queue.index}"
            if (queue.list.isNotEmpty()) m["listId"] = queue.list
        }
        return m
    }

    private fun number(v: Double) = if (v.isFinite() && v > 0) "%.3f".format(java.util.Locale.ROOT, v) else "0"

    companion object {
        const val IDLE = -1
        const val PLAYING = 1
        const val PAUSED = 2
        const val LOADING = 3

        /** Dagli stati del lettore IFrame: 0 finito, 1 va, 2 pausa, 3 carica, -1 e 5 pronto a partire. */
        fun of(player: Int): Int = when (player) { 0, 2 -> PAUSED; 1 -> PLAYING; else -> LOADING }
    }
}
