package dev.openboxauto

import dev.openboxauto.MessageText.Line
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Cosa si dice ad alta voce di un messaggio ([MessageText]). Nomi e testi inventati. */
class MessageTextTest {

    @Before fun strings() = TestStrings("strings_msg_voice.xml").install()
    @After fun clean() { trForTests = null }

    private fun say(vararg lines: String, name: String = "Mario", group: String = "", onlyName: Boolean = false) =
        MessageText.spoken(name, group, lines.map { Line(name, it) }, onlyName)

    @Test fun `una persona, un messaggio`() = assertEquals("Mario scrive: Arrivo tra poco.", say("Arrivo tra poco"))

    @Test fun `una raffica e' un discorso solo`() =
        assertEquals("Mario scrive: Ciao. Ci sei? Sono sotto.", say("Ciao", "Ci sei?", "Sono sotto"))

    @Test fun `gruppo, ognuno col suo nome`() {
        val lines = listOf(Line("Mario", "Chi porta la palla?"), Line("Anna", "Io"), Line("Anna", "alle otto"))
        assertEquals("Mario, nel gruppo Calcetto, scrive: Chi porta la palla? Anna scrive: Io. alle otto.",
            MessageText.spoken("Anna", "Calcetto", lines, false))
    }

    @Test fun `solo il nome, mai il testo`() {
        assertEquals("Nuovo messaggio da Mario", say("segreto", onlyName = true))
        assertEquals("Nuovo messaggio da Mario nel gruppo Calcetto", say("segreto", group = "Calcetto", onlyName = true))
    }

    @Test fun `emoji via, solo emoji lo dice`() {
        assertEquals("Mario scrive: Bravo!", say("Bravo! \uD83D\uDC4F\uD83C\uDFFD\uD83D\uDE02❤️"))
        assertEquals("Mario scrive: solo emoji.", say("\uD83D\uDC4D"))
        assertEquals("Mario scrive: messaggio senza testo.", say(" "))
        assertEquals("Mario scrive: Foto.", say("\uD83D\uDCF7 Foto"))
        assertEquals("Anna scrive: ok.", say("ok", name = "Anna \uD83C\uDF38"))
    }

    @Test fun `collegamenti, solo il sito`() {
        assertEquals("Mario scrive: Guarda collegamento a esempio.it, bello.", say("Guarda https://www.esempio.it/a/b?c=1&d=2, bello"))
        assertEquals("Mario scrive: collegamento a esempio.it.", say("https://esempio.it/percorso-lungo_12345"))
    }

    @Test fun `formattazione, a capo e punteggiatura ripetuta`() {
        assertEquals("Mario scrive: Domani no! Capito?", say("*Domani* _no_!!!\nCapito???"))
        assertEquals("Mario scrive: Uno. Due.", say("Uno\n\nDue"))
        assertEquals("Mario scrive: Ciao.", say("Ciaoooooo"))
    }

    @Test fun `numeri e conti restano com'erano`() {
        assertEquals("Mario scrive: Fa 10000 euro, 3*4*5 e nome_file_1.", say("Fa 10000 euro, 3*4*5 e nome_file_1"))
    }

    @Test fun `messaggio lungo tagliato a una frase`() {
        val s = say("Questa e' una frase. ".repeat(60))
        assertTrue(s.length < MessageText.MAX_CHARS + 80)
        assertTrue(s, s.endsWith("frase. Il messaggio continua: il resto è sul telefono."))
        val one = say("parola ".repeat(200))
        assertTrue(one, one.contains("parola. Il messaggio continua"))
    }

    @Test fun `un numero di telefono non si legge cifra per cifra`() {
        for (n in listOf("+39 000 000 0000", "\u202A+39 000 0000000\u202C", "0000000000")) assertEquals("un numero fuori rubrica", MessageText.person(n))
        assertEquals("Luca", MessageText.person("~ Luca"))
        assertFalse(MessageText.person("Mario 2") == "un numero fuori rubrica")
    }

    @Test fun `titolo del gruppo senza contatore`() {
        assertEquals("Calcetto", MessageText.groupTitle("Calcetto (3 messaggi)"))
        assertEquals("Calcetto (serie B)", MessageText.groupTitle("Calcetto (serie B)"))
    }
}
