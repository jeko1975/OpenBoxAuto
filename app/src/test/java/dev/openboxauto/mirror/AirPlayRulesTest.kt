package dev.openboxauto.mirror

import dev.openboxauto.mirror.MirrorStage.Source
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AirPlayRulesTest {
    @Test fun `il volume dell'iPhone va da muto a pieno`() {
        assertEquals(0f, AirPlayRules.gain(-144f), 0f)
        assertEquals(1f, AirPlayRules.gain(0f), 0f)
        assertEquals(0.0316f, AirPlayRules.gain(-30f), 0.001f)
        assertTrue(AirPlayRules.gain(-10f) > AirPlayRules.gain(-20f))
        assertEquals(0f, AirPlayRules.gain(Float.NaN), 0f)
    }

    @Test fun `solo l'audio che Android decodifica`() {
        assertArrayEquals(byteArrayOf(0xF8.toByte(), 0xE8.toByte(), 0x50, 0), AirPlayRules.audioConfig(8, 480))
        assertArrayEquals(byteArrayOf(0x12, 0x10), AirPlayRules.audioConfig(4, 1024))
        assertNull(AirPlayRules.audioConfig(2, 352))
    }

    @Test fun `il nome sta in un'etichetta mDNS e non spezza i caratteri`() {
        assertEquals("Telefono di prova", AirPlayRules.name(" Telefono di prova\n"))
        assertEquals("OpenBoxAuto", AirPlayRules.name("  "))
        val n = AirPlayRules.name("🚗".repeat(40))
        assertTrue(n.toByteArray().size <= 48)
        assertEquals("🚗".repeat(12), n)
    }

    @Test fun `si comincia solo da un fotogramma con l'SPS`() {
        assertTrue(AirPlayRules.starts(byteArrayOf(0, 0, 0, 1, 0x67, 1, 2, 3)))
        assertTrue(AirPlayRules.starts(byteArrayOf(0, 0, 0, 1, 6, 9, 9, 0, 0, 0, 1, 0x27, 1, 2)))
        assertFalse(AirPlayRules.starts(byteArrayOf(0, 0, 0, 1, 0x41, 1, 2, 3, 4)))
        assertFalse(AirPlayRules.starts(byteArrayOf(0, 0, 0)))
    }

    @Test fun `gli iPhone abbinati restano finche' non si dimenticano`() {
        val f = File.createTempFile("airplay", ".txt")
        try {
            val c = AirPlayClients(f)
            assertFalse(c.known("abc="))
            c.add("abc="); c.add("abc="); c.add("def=\n")
            assertEquals(2, c.count())
            assertTrue(AirPlayClients(f).known("def="))
            assertFalse(c.known(""))
            c.clear()
            assertEquals(0, c.count())
            assertFalse(c.known("abc="))
        } finally {
            f.delete()
        }
    }

    @Test fun `si vede l'ultimo che trasmette, poi torna l'altro`() {
        val s = MirrorStage()
        assertNull(s.active)
        s.started(Source.PHONE); s.started(Source.AIRPLAY)
        assertEquals(Source.AIRPLAY, s.active)
        s.ended(Source.AIRPLAY)
        assertEquals(Source.PHONE, s.active)
        s.ended(Source.PHONE)
        assertNull(s.active)
    }
}
