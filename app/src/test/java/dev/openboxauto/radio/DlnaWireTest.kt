package dev.openboxauto.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Le stesse prove di windows/test/test_dlna.py. */
class DlnaWireTest {
    private fun station(name: String, url: String, codec: String = "MP3") = Station(name, name, url, codec = codec)

    @Test fun onlyItsOwnAddresses() {
        val answer = "HTTP/1.1 200 OK\r\nLocation: http://10.0.0.5:1400/d.xml\r\n\r\n"
        assertEquals("http://10.0.0.5:1400/d.xml", DlnaWire.location(answer, "10.0.0.5"))
        assertNull(DlnaWire.location(answer, "10.0.0.6"))
        assertNull(DlnaWire.within("http://10.0.0.5/d.xml", "http://altrove.it/x", "10.0.0.5"))
        assertNull(DlnaWire.within("http://10.0.0.5/d.xml", "file:///c:/x", "10.0.0.5"))
        assertEquals("http://10.0.0.5:80/a/b", DlnaWire.within("http://10.0.0.5:80/d.xml", "/a/b", "10.0.0.5"))
    }

    @Test fun addresses() {
        val mp3 = station("A", "https://a.it/x?a=1&b=2")
        val aac = station("B", "http://b.it/y", "AAC+")
        assertEquals(listOf("https://a.it/x?a=1&b=2", "http://a.it/x?a=1&b=2"), DlnaWire.addresses(mp3, false))
        assertEquals(listOf("http://b.it/y"), DlnaWire.addresses(aac, false))
        assertEquals(listOf("x-rincon-mp3radio://https://a.it/x?a=1&b=2", "x-rincon-mp3radio://a.it/x?a=1&b=2", "https://a.it/x?a=1&b=2"), DlnaWire.addresses(mp3, true))
        assertEquals(listOf("aac://http://b.it/y", "x-rincon-mp3radio://b.it/y", "http://b.it/y"), DlnaWire.addresses(aac, true))
    }

    @Test fun whatItWritesItReads() {
        val s = station("Caffè & <latte>", "http://a.it/x?a=1&b=2")
        val told = DlnaWire.tag(DlnaWire.envelope("urn:x", "Set", listOf("CurrentURIMetaData" to DlnaWire.about(s, s.url))), "CurrentURIMetaData")
        assertEquals(s.name to s.url, DlnaWire.tag(told, "title") to DlnaWire.tag(told, "res"))
    }

    @Test fun describesAndGroups() {
        fun xml(id: String, room: String) = "<root><device><friendlyName>10.0.0.5 - $room</friendlyName><manufacturer>Sonos, Inc.</manufacturer><modelName>Sonos One</modelName><UDN>uuid:$id</UDN><roomName>$room</roomName>" +
            "<serviceList><service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>/c</controlURL><SCPDURL>/s.xml</SCPDURL></service></serviceList></device></root>"
        val all = listOf("R1" to "Sala", "R2" to "Cucina", "R3" to "Sala", "R9" to "Nuova").map { (i, n) -> DlnaWire.describe(xml(i, n), "http://10.0.0.5:1400/d.xml")!! }
        assertEquals("http://10.0.0.5:1400/c", all[0].move.url)
        val state = "<ZoneGroups><ZoneGroup Coordinator=\"R1\" ID=\"x\"><ZoneGroupMember UUID=\"R2\" ZoneName=\"Cucina\"/><ZoneGroupMember UUID=\"R1\" ZoneName=\"Sala\"/>" +
            "<ZoneGroupMember UUID=\"R3\" ZoneName=\"Sala\" Invisible=\"1\"/></ZoneGroup></ZoneGroups>"
        assertEquals(listOf("R1" to "Sala + Cucina", "R9" to "Nuova"), DlnaWire.rooms(all, state).map { it.id to it.name })
        assertNull(DlnaWire.describe("<root/>", "http://10.0.0.5/d.xml"))
        assertEquals(50, DlnaWire.top("<stateVariable sendEvents=\"no\"><name>Volume</name><maximum>50</maximum></stateVariable>"))
    }
}
