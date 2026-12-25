package dev.openboxauto.radio

import dev.openboxauto.radio.RadioVoice.None
import dev.openboxauto.radio.RadioVoice.One
import dev.openboxauto.radio.RadioVoice.Several
import dev.openboxauto.radio.RadioVoice.Tier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioVoiceTest {
    private fun s(name: String, country: String = "IT") = Station("$name-$country", name, "https://x", country = country)
    private val list = listOf("Radio Deejay", "RTL 102.5", "Radio Italia - Solo Musica Italiana", "Radio 105", "Radio 101", "Rai Radio 1", "Rai Radio 2", "Rai Radio 3",
        "Virgin Radio Italy", "Virgin Radio Rock 80", "Radio Capital", "Radio Zeta", "Zeta FM", "Radio Maria", "Radio Marta", "Kiss Kiss Napoli", "Radio Kiss Kiss HQ").map { s(it) }

    private fun one(name: String, from: List<Station> = list) = RadioVoice.pick(name, from).let { (it as? One)?.station?.name ?: it.toString() }

    @Test fun `il nome uguale vince`() {
        assertEquals("Radio Deejay", one("radio deejay"))
        assertEquals("Radio Deejay", one("Radio Dee Jay"))
        assertEquals("Radio Deejay", one("deejay"))
        assertEquals("Radio Deejay", one("radio dj"))
        assertEquals("RTL 102.5", one("RTL 102.5"))
        assertEquals("RTL 102.5", one("radio rtl 102 5"))
        assertEquals("Radio Zeta", one("radio zeta")) // «Zeta FM» e' un'altra
        assertEquals("Radio Kiss Kiss HQ", one("radio kiss kiss"))
    }

    @Test fun `numeri a parole o in cifre, mai scambiati`() {
        assertEquals("Rai Radio 1", one("Rai Radio Uno"))
        assertEquals("Rai Radio 2", one("rai radio due"))
        assertEquals("Radio 105", one("radio 105"))
        assertEquals("Radio 101", one("101"))
        assertEquals(None, RadioVoice.pick("radio 103", list)) // somiglia, ma e' un'altra
        assertEquals(None, RadioVoice.pick("rai radio 5", list))
    }

    @Test fun `la frequenza si puo' non dire`() = assertEquals("RTL 102.5", one("rtl"))

    @Test fun `il resto del nome si puo' non dire`() = assertEquals("Radio Italia - Solo Musica Italiana", one("radio italia"))

    @Test fun `detta male`() {
        assertEquals("Radio Capital", one("radio capitol"))
        assertEquals("Kiss Kiss Napoli", one("kis kiss napoli"))
        assertEquals(None, RadioVoice.pick("radio inventata", list))
        assertEquals(None, RadioVoice.pick("", list))
        assertEquals(None, RadioVoice.pick("radio x", emptyList()))
    }

    @Test fun `ugualmente probabili - non si indovina`() {
        fun several(name: String) = (RadioVoice.pick(name, list) as Several).stations.map { it.name }
        assertEquals(listOf("Virgin Radio Italy", "Virgin Radio Rock 80"), several("virgin radio"))
        assertEquals(listOf("Rai Radio 1", "Rai Radio 2", "Rai Radio 3"), several("rai radio"))
        assertEquals(setOf("Radio Maria", "Radio Marta"), several("radio marca").toSet())
    }

    @Test fun `a nomi uguali in due nazioni vale la prima`() {
        val two = listOf(s("Radio Nova", "FR"), s("Radio Nova", "IT"))
        assertEquals(One(two[0], Tier.SAME), RadioVoice.pick("radio nova", two))
    }

    @Test fun `fra le proprie e l'elenco vince il nome piu' uguale`() {
        val mine = listOf(s("Radio Italia Anni 60"), s("Radio Capital Funky"))
        val all = list + s("Radio Italia")
        assertEquals("Radio Italia", (RadioVoice.choose(listOf("radio italia"), mine, all, true) as One).station.name)
        // Elenco non raggiungibile: quella che si ha.
        assertEquals("Radio Italia Anni 60", (RadioVoice.choose(listOf("radio italia"), mine, null, true) as One).station.name)
        // Alla pari, la propria.
        assertEquals("mia", (RadioVoice.choose(listOf("radio deejay"), listOf(s("Radio Deejay").copy(id = "mia")), all, true) as One).station.id)
    }

    @Test fun `senza la parola radio dall'elenco solo un nome uguale`() {
        assertEquals("Radio Deejay", (RadioVoice.choose(listOf("deejay"), emptyList(), list, false) as One).station.name)
        for (n in listOf("virgin", "capitol", "napoli", "albachiara", "rtl")) assertEquals(n, None, RadioVoice.choose(listOf(n), emptyList(), list, false))
    }

    @Test fun `la seconda ipotesi serve se la prima non c'e' o somiglia soltanto`() {
        assertEquals("Radio Zeta", (RadioVoice.choose(listOf("radio zetta", "radio zeta"), emptyList(), list, true) as One).station.name)
        assertEquals("Radio Deejay", (RadioVoice.choose(listOf("radio deejay", "radio 105"), emptyList(), list, true) as One).station.name)
        assertTrue(RadioVoice.choose(listOf("radio boh", "radio mah"), emptyList(), list, true) == None)
    }
}
