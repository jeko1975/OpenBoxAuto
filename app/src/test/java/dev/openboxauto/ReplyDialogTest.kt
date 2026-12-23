package dev.openboxauto

import dev.openboxauto.ReplyDialog.Phase
import dev.openboxauto.ReplyDialog.Result
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** La risposta dettata parte solo dopo un si' o un tocco su Invia ([ReplyDialog]). Testi inventati. */
class ReplyDialogTest {

    private val said = mutableListOf<String>()
    private val sent = mutableListOf<String>()
    private var speaking: ((Boolean) -> Unit)? = null
    private var hearing: ((Heard) -> Unit)? = null
    private var sending: ((Sent) -> Unit)? = null
    private val timers = mutableListOf<() -> Unit>()
    private var there = true
    private var result: Result? = null
    private var spoken: String? = null

    private val dialog by lazy {
        ReplyDialog("Mario", object : ReplyDialog.Io {
            override fun say(text: String, done: (Boolean) -> Unit) { said += text; speaking = done }
            override fun listen(done: (Heard) -> Unit) { assertNull("ascolta mentre parla", speaking); hearing = done }
            override fun quiet() { speaking = null; hearing = null }
            override fun reachable() = there
            override fun send(text: String, done: (Sent) -> Unit) { sent += text; sending = done }
            override fun later(ms: Long, run: () -> Unit) { timers += run }
            override fun changed() {}
            override fun closed(result: Result, spoken: String?) {
                assertNull("chiuso due volte", this@ReplyDialogTest.result)
                this@ReplyDialogTest.result = result
                this@ReplyDialogTest.spoken = spoken
            }
        })
    }

    @Before fun strings() = TestStrings("strings_msg_voice.xml").install()
    @After fun clean() { trForTests = null }

    private fun spoke(ok: Boolean = true) = speaking!!.also { speaking = null }(ok)
    private fun hear(h: Heard) = hearing!!.also { hearing = null }(h)
    private fun hear(vararg words: String) = hear(Heard.Words(words.toList()))
    private fun timeout() = timers.toList().also { timers.clear() }.forEach { it() }

    /** Fino alla domanda «Invio?», gia' detta. */
    private fun dictated(text: String = "arrivo tra dieci minuti") {
        dialog.start()
        spoke()
        hear(text)
        spoke()
    }

    @Test fun `dettata, riletta, confermata`() {
        dictated()
        assertEquals("Rispondo a Mario: Arrivo tra dieci minuti. Invio?", said.last())
        assertTrue(sent.isEmpty())
        hear("sì")
        assertEquals(listOf("Arrivo tra dieci minuti"), sent)
        sending!!(Sent.SHOWN)
        assertEquals(Result.SHOWN, result)
        assertEquals("Risposta inviata", spoken)
    }

    @Test fun `silenzio dopo la domanda, non si invia`() {
        dictated()
        hear(Heard.Silence)
        spoke()
        hear(Heard.Silence)
        assertEquals(Phase.HELD, dialog.phase)
        timeout()
        assertEquals(Result.NOT_SENT, result)
        assertTrue(sent.isEmpty())
    }

    @Test fun `non capito due volte, non si invia, ma il tocco su Invia vale ancora`() {
        dictated()
        hear("domani piove")
        assertEquals(Phase.CONFIRM, dialog.phase)
        spoke()
        hear("boh")
        assertEquals(Phase.HELD, dialog.phase)
        assertTrue(sent.isEmpty())
        dialog.touchSend()
        assertEquals(1, sent.size)
        dialog.touchSend() // due tocchi, un invio solo
        assertEquals(1, sent.size)
    }

    @Test fun `errore del riconoscimento, non si invia`() {
        dictated()
        hear(Heard.Error)
        timeout()
        assertEquals(Result.NOT_SENT, result)
        assertTrue(sent.isEmpty())
    }

    @Test fun `no e annulla`() {
        dictated()
        hear("no grazie")
        assertEquals(Result.CANCELLED, result)
        assertTrue(sent.isEmpty())
    }

    @Test fun `annulla mentre si detta non e' una risposta`() {
        dialog.start(); spoke(); hear("Annulla")
        assertEquals(Result.CANCELLED, result)
    }

    @Test fun `silenzio mentre si detta, si richiede una volta sola`() {
        dialog.start(); spoke(); hear(Heard.Silence)
        assertTrue(said.last().startsWith("Non ho sentito"))
        spoke(); hear(Heard.Silence)
        assertEquals(Result.NOT_SENT, result)
        assertTrue(sent.isEmpty())
    }

    @Test fun `cambia, si detta da capo`() {
        dictated()
        hear("no, cambia")
        assertEquals(Phase.DICTATE, dialog.phase)
        assertNull(dialog.draft)
        spoke(); hear("arrivo domani"); spoke(); hear("invia")
        assertEquals(listOf("Arrivo domani"), sent)
    }

    @Test fun `notifica sparita prima dell'invio`() {
        dictated()
        there = false
        hear("sì")
        assertEquals(Result.GONE, result)
        assertTrue(sent.isEmpty())
        assertTrue(spoken!!.startsWith("Non inviata"))
    }

    @Test fun `notifica sparita mentre si parla, e gia' prima di cominciare`() {
        dictated()
        dialog.gone()
        assertEquals(Result.GONE, result)
        dialog.touchSend()
        assertTrue(sent.isEmpty())
    }

    @Test fun `notifica gia' sparita, non si chiede nemmeno`() {
        there = false
        dialog.start()
        assertEquals(Result.GONE, result)
        assertTrue(said.isEmpty())
    }

    @Test fun `telefonata o avviso grave, chiusa zitta e non inviata`() {
        dictated()
        val late = hearing!!
        dialog.abort()
        late(Heard.Words(listOf("sì"))) // il sì in ritardo non vale piu'
        assertEquals(Result.INTERRUPTED, result)
        assertNull(spoken)
        assertTrue(sent.isEmpty())
    }

    @Test fun `interrotta a invio gia' partito, si aspetta com'e' andata`() {
        dictated()
        hear("sì")
        dialog.abort()
        dialog.gone()
        assertNull(result)
        sending!!(Sent.HANDED)
        assertEquals(Result.HANDED, result)
        assertNull(spoken)
    }

    @Test fun `risposta pronta, si rilegge e si conferma lo stesso`() {
        dialog.start()
        dialog.touchQuick("Sto arrivando")
        assertTrue(sent.isEmpty())
        assertEquals("Rispondo a Mario: Sto arrivando. Invio?", said.last())
        spoke()
        hear("ok")
        assertEquals(listOf("Sto arrivando"), sent)
    }

    @Test fun `senza microfono si va avanti coi tocchi`() {
        dialog.start(); spoke(); hear(Heard.Unavailable)
        assertTrue(dialog.touchOnly)
        dialog.touchQuick("Va bene")
        spoke()
        hear(Heard.Unavailable)
        assertEquals(Phase.HELD, dialog.phase)
        assertTrue(sent.isEmpty())
        dialog.touchSend()
        assertEquals(listOf("Va bene"), sent)
    }

    @Test fun `se non riesce a rileggerla non la manda`() {
        dialog.start(); spoke(); hear("arrivo"); spoke(false)
        assertEquals(Result.NOT_SENT, result)
        assertTrue(sent.isEmpty())
    }

    @Test fun `il si' detto durante la dettatura non conta come conferma`() {
        dialog.start(); spoke(); hear("sì")
        assertEquals("Rispondo a Mario: Sì. Invio?", said.last())
        assertTrue(sent.isEmpty())
    }

    @Test fun `esito, detto per quello che si sa`() {
        for ((s, r) in listOf(Sent.HANDED to "Risposta passata", Sent.FAILED to "Non inviata", Sent.GONE to "Non inviata"))
            assertTrue(ReplyDialog.message(Result.valueOf(s.name)).startsWith(r))
    }

    // ---- si', no, cambia ----

    private fun answer(vararg h: String) = ReplyWords.answer(h.toList())

    @Test fun `si' in tutte le lingue`() {
        for (y in listOf("sì", "Sì, invia", "ok grazie", "va bene", "yes", "Yes please", "send it", "yes send", "oui", "oui envoie", "d'accord",
            "ja", "ja bitte", "ja senden", "sí", "vale", "sí, envíalo")) assertEquals(y, ReplyWords.Answer.YES, answer(y))
    }

    @Test fun `tutto il resto non e' un si'`() {
        for (n in listOf("no", "non inviare", "annulla", "don't send it", "nein", "nicht senden", "ne pas envoyer", "no envíes", "aspetta"))
            assertEquals(n, ReplyWords.Answer.NO, answer(n))
        for (u in listOf("", "sì ma più tardi forse", "invio domani", "si chiama Mario", "ok ma digli che arrivo"))
            assertEquals(u, ReplyWords.Answer.UNCLEAR, answer(u))
        // Il riconoscimento e' incerto fra si' e no.
        assertEquals(ReplyWords.Answer.UNCLEAR, answer("sì", "no"))
        assertEquals(ReplyWords.Answer.UNCLEAR, answer())
    }

    @Test fun `la voce dell'app sentita dal microfono non e' un si', in nessuna lingua`() {
        for (lang in listOf("en", "it", "fr", "de", "es")) {
            val s = TestStrings("strings_msg_voice.xml", lang)
            for (id in listOf(R.string.msgv_confirm, R.string.msgv_yes_or_no)) {
                val words = ReplyWords.normalize(s.get(id, arrayOf("Mario", "arrivo"))).split(' ')
                for (n in 1..words.size) {
                    val tail = words.takeLast(n).joinToString(" ")
                    assertTrue("$lang: $tail", ReplyWords.answer(listOf(tail)) != ReplyWords.Answer.YES)
                }
            }
        }
    }
}
