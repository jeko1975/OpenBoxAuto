package dev.openboxauto.radio

import java.net.URI

/**
 * Il linguaggio delle casse Sonos e dei lettori DLNA (UPnP): piccoli XML su http. Le stesse regole di windows/dlna.py.
 * Un dispositivo puo' indicare solo indirizzi suoi: gli altri non si aprono. Senza Android (test: DlnaWireTest).
 */
internal object DlnaWire {
    const val GROUP = "239.255.255.250"
    const val PORT = 1900
    private const val RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:1"
    const val QUESTION = "M-SEARCH * HTTP/1.1\r\nHOST: $GROUP:$PORT\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $RENDERER\r\n\r\n"

    data class Service(val type: String, val url: String, val about: String?)
    data class Found(val id: String, val name: String, val model: String, val host: String, val sonos: Boolean, val move: Service, val sound: Service?, val zones: Service?)

    /** L'indirizzo della descrizione; null se non e' di chi ha risposto. */
    fun location(answer: String, who: String): String? =
        if (!answer.startsWith("HTTP/1.1 200")) null else Regex("(?im)^location:\\s*(\\S+)").find(answer)?.groupValues?.get(1)?.let { within(it, it, who) }

    /** L'indirizzo completo, solo se e' http e dello stesso dispositivo. */
    fun within(base: String, path: String, host: String): String? = runCatching { URI(base).resolve(path) }.getOrNull()?.takeIf { it.scheme == "http" && it.host == host }?.toString()

    private val entity = Regex("&(#x?[0-9a-fA-F]+|amp|lt|gt|quot|apos);")
    private fun plain(s: String) = entity.replace(s) {
        when (val k = it.groupValues[1]) {
            "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"
            else -> runCatching { String(Character.toChars(if (k[1] == 'x') k.drop(2).toInt(16) else k.drop(1).toInt())) }.getOrDefault("")
        }
    }
    fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** Il testo del primo <name>, anche con un prefisso; "" se manca. */
    fun tag(xml: String, name: String): String = Regex("<(?:\\w+:)?$name(?:\\s[^>]*)?>([\\s\\S]*?)</(?:\\w+:)?$name>").find(xml)?.groupValues?.get(1)?.let { plain(it).trim() }.orEmpty()

    /** Il dispositivo di una descrizione; null se non sa suonare. */
    fun describe(xml: String, where: String): Found? {
        val host = runCatching { URI(where).host }.getOrNull() ?: return null
        val base = tag(xml, "URLBase").ifEmpty { where }
        val all = Regex("<service>([\\s\\S]*?)</service>").findAll(xml).map { it.groupValues[1] }.toList()
        fun service(name: String) = all.filter { ":service:$name:" in tag(it, "serviceType") }.firstNotNullOfOrNull { s ->
            within(base, tag(s, "controlURL"), host)?.let { Service(tag(s, "serviceType"), it, within(base, tag(s, "SCPDURL"), host)) }
        }
        val model = tag(xml, "modelName")
        val sonos = tag(xml, "manufacturer").contains("sonos", true)
        return Found(tag(xml, "UDN").removePrefix("uuid:").ifEmpty { where }, tag(xml, "roomName").ifEmpty { tag(xml, "friendlyName") }.ifEmpty { host },
            if (sonos) model else if (model.isEmpty()) "DLNA" else "$model · DLNA", host, sonos, service("AVTransport") ?: return null, service("RenderingControl"), service("ZoneGroupTopology"))
    }

    /** Le casse Sonos come le mostra la loro app: un gruppo e' una voce sola, e la seconda cassa di una coppia non si vede. */
    fun rooms(all: List<Found>, state: String): List<Found> {
        val known = HashSet<String>()
        val out = ArrayList<Found>()
        for (g in Regex("<ZoneGroup\\b[^>]*?\\bCoordinator=\"([^\"]+)\"[^>]*>([\\s\\S]*?)</ZoneGroup>").findAll(state)) {
            val names = ArrayList<String>()
            for (m in Regex("<ZoneGroupMember\\b[^>]*>").findAll(g.groupValues[2])) {
                val a = Regex("(\\w+)=\"([^\"]*)\"").findAll(m.value).associate { it.groupValues[1] to plain(it.groupValues[2]) }
                a["UUID"]?.let(known::add)
                if (a["Invisible"] != "1") names.add(if (a["UUID"] == g.groupValues[1]) 0 else names.size, a["ZoneName"].orEmpty())
            }
            all.firstOrNull { it.id == g.groupValues[1] }?.let { if (names.isNotEmpty()) out += it.copy(name = names.joinToString(" + ")) }
        }
        return out + all.filter { it.id !in known }
    }

    /** Gli indirizzi da provare, in ordine. Sonos vuole un nome suo per le dirette; molti lettori non sanno l'https. */
    fun addresses(s: Station, sonos: Boolean): List<String> {
        val secure = s.url.startsWith("https://", true)
        val bare = s.url.substringAfter("://")
        if (!sonos) return listOf(s.url) + if (secure) listOf("http://$bare") else emptyList()
        if (s.hls) return listOf("hls-radio://${s.url}", s.url)
        return (if (s.codec.uppercase().startsWith("AAC")) listOf("aac://${s.url}") else emptyList()) + "x-rincon-mp3radio://${if (secure) s.url else bare}" +
            (if (secure) listOf("x-rincon-mp3radio://$bare") else emptyList()) + s.url
    }

    /** La scheda della stazione (DIDL-Lite), da mostrare di la'. */
    fun about(s: Station, url: String): String {
        val art = if (RadioRules.playable(s.logo)) "<upnp:albumArtURI>${escape(s.logo)}</upnp:albumArtURI>" else ""
        val kind = if (s.hls) "application/vnd.apple.mpegurl" else CastWire.kind(s)
        return "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
            "<item id=\"0\" parentID=\"-1\" restricted=\"1\"><dc:title>${escape(s.name)}</dc:title><upnp:class>object.item.audioItem.audioBroadcast</upnp:class>$art" +
            "<res protocolInfo=\"http-get:*:$kind:*\">${escape(url)}</res></item></DIDL-Lite>"
    }

    fun envelope(service: String, action: String, args: List<Pair<String, String>>): String =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
            "<s:Body><u:$action xmlns:u=\"$service\">${args.joinToString("") { (k, v) -> "<$k>${escape(v)}</$k>" }}</u:$action></s:Body></s:Envelope>"

    /** Il volume piu' alto che sa: quasi sempre 100. */
    fun top(xml: String): Int = Regex("<stateVariable\\b[\\s\\S]*?</stateVariable>").findAll(xml).map { it.value }.firstOrNull { tag(it, "name") == "Volume" }
        ?.let { tag(it, "maximum").toIntOrNull() }?.takeIf { it > 0 } ?: 100
}
