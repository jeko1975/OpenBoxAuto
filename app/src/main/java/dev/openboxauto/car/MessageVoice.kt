package dev.openboxauto.car

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import dev.openboxauto.Diag
import dev.openboxauto.Heard
import dev.openboxauto.MessageAlerts
import dev.openboxauto.MessageReply
import dev.openboxauto.MessageText
import dev.openboxauto.MessageVoicePrefs
import dev.openboxauto.R
import dev.openboxauto.ReplyDialog
import dev.openboxauto.Sent
import dev.openboxauto.tr

/**
 * «Leggi» e «Rispondi» sulla striscia dei messaggi ([MessageBanner]): la lettura ad alta voce
 * ([MessageText], [CarVoice]), anche automatica, e la risposta dettata ([ReplyDialog], [Dictation]), che
 * parte dall'azione della notifica ([MessageReply]) solo dopo una conferma.
 *
 * Una per sessione dell'auto, tutto sul thread principale. Nomi e testi non vanno nel registro.
 */
class MessageVoice(private val context: CarContext, private val banner: MessageBanner, private val moving: () -> Boolean) {

    private val main = Handler(Looper.getMainLooper())
    private val dictation = Dictation(context)

    private class Reading(val msg: MessageAlerts.Message, val auto: Boolean) { var ticket: CarVoice.Ticket? = null }
    private var reading: Reading? = null

    private class Open(val msg: MessageAlerts.Message, val voice: VoiceQueue.Dialogue) { lateinit var dialog: ReplyDialog }
    private var open: Open? = null
    /** Risposte pronte mostrate nel pannello aperto. */
    private var quick = emptyList<String>()

    private val onNotifications: () -> Unit = ::notificationsChanged

    init {
        banner.buttonsFor = ::buttons
        banner.onButton = ::onButton
        MessageReply.onChange = onNotifications
    }

    private fun buttons(msg: MessageAlerts.Message): List<MessageBanner.Button> {
        if (!MessageVoicePrefs.on(context)) return emptyList()
        return listOfNotNull(
            if (reading?.msg === msg) MessageBanner.Button("stop", tr(R.string.msgv_stop), R.drawable.ic_stop)
            else MessageBanner.Button("read", tr(R.string.msgv_read), R.drawable.ic_volume, primary = true),
            MessageBanner.Button("reply", tr(R.string.msgv_reply), R.drawable.ic_reply).takeIf { MessageReply.canReply(context, msg) },
        )
    }

    private fun onButton(id: String, msg: MessageAlerts.Message?) {
        if (msg != null) when (id) {
            "read" -> read(msg, auto = false)
            "stop" -> stopReading()
            "reply" -> reply(msg)
        } else open?.dialog?.let { d ->
            when (id) {
                "send" -> d.touchSend()
                "again" -> d.touchAgain()
                "cancel" -> d.touchCancel()
                else -> id.removePrefix("quick").toIntOrNull()?.let { quick.getOrNull(it) }?.let { d.touchQuick(it) }
            }
        }
    }

    // ---- lettura ----

    /** Messaggi arrivati da poco, da leggere da soli: per ogni chat solo l'ultimo, che porta con se' gli altri. */
    private val arriving = LinkedHashMap<String, MessageAlerts.Message>()
    private val readArrived = Runnable { nextArrived() }

    /** Messaggio nuovo: con la lettura automatica si legge, dopo un attimo per chi scrive a raffica. */
    fun onMessage(msg: MessageAlerts.Message) {
        if (!MessageVoicePrefs.auto(context) || open != null) return
        val id = chatId(msg)
        // Gia' in lettura: di questa chat resta da dire solo l'ultima riga.
        val same = reading?.msg?.let { chatId(it) == id } == true
        arriving.remove(id)
        arriving[id] = if (same) onlyLast(msg) else msg
        main.removeCallbacks(readArrived)
        main.postDelayed(readArrived, BURST_MS)
    }

    private fun chatId(m: MessageAlerts.Message) = "${m.key ?: m.pkg}|${m.chat}"

    private fun onlyLast(m: MessageAlerts.Message) =
        MessageAlerts.Message(m.pkg, m.sender, m.text, m.name, m.group, m.lines.takeLast(1), m.key, m.chat, m.time)

    private fun nextArrived() {
        if (reading != null || open != null) return // tocca a loro quando finisce quello di adesso
        while (true) {
            val id = arriving.keys.firstOrNull() ?: return
            val msg = arriving.remove(id) ?: return
            if (MessageReply.present(msg)) return read(msg, auto = true) // letto sul telefono intanto: niente
        }
    }

    private fun read(msg: MessageAlerts.Message, auto: Boolean) {
        stopReading()
        arriving.remove(chatId(msg))
        val onlyName = MessageVoicePrefs.onlyName(context)
        val r = Reading(msg, auto)
        reading = r
        banner.hold = true
        banner.refresh()
        Diag.log("Messaggio da ${msg.pkg}: lettura${if (auto) " automatica" else ""}")
        r.ticket = CarVoice.say(context, MessageText.spoken(msg.name, msg.group, msg.lines, onlyName), VoiceLevel.MESSAGE,
            if (auto) AUTO_WAIT_MS else VoiceQueue.WAIT_MS) { end ->
            if (end == VoiceEnd.SPOKEN && !onlyName) MessageAlerts.markRead(msg)
            if (end != VoiceEnd.SPOKEN) Diag.log("Messaggio non letto: $end")
            if (reading === r) {
                reading = null
                banner.hold = false
                banner.refresh()
                if (!auto && end != VoiceEnd.SPOKEN && end != VoiceEnd.CANCELLED) toast(tr(R.string.msgv_cannot_read))
                if (arriving.isNotEmpty()) main.postDelayed(readArrived, 300)
            }
        }
    }

    private fun stopReading() {
        val r = reading ?: return
        reading = null
        r.ticket?.let { CarVoice.cancel(it) }
        banner.hold = false
        banner.refresh()
    }

    // ---- risposta ----

    private fun reply(msg: MessageAlerts.Message) {
        if (open != null) return
        stopReading()
        arriving.clear()
        lateinit var o: Open
        val voice = CarVoice.beginDialogue(context) { o.dialog.abort() } ?: return
        o = Open(msg, voice)
        o.dialog = ReplyDialog(addressee(msg), Line(o))
        open = o
        quick = MessageVoicePrefs.quick(context)
        main.removeCallbacks(closePanel)
        Diag.log("Risposta a ${msg.pkg}: aperta")
        main.postDelayed(callWatch, CALL_MS)
        o.dialog.start()
    }

    /** A chi va la risposta: in un gruppo la leggono tutti, e lo si dice. */
    private fun addressee(msg: MessageAlerts.Message): String =
        MessageText.clean(msg.group).let { if (it.isEmpty()) MessageText.person(msg.name) else tr(R.string.msgv_to_group, it) }

    /** Una telefonata chiude la risposta: non si detta e non si invia mentre si parla con qualcuno. */
    private val callWatch = object : Runnable {
        override fun run() {
            val o = open ?: return
            if (CarVoice.inCall(context)) o.dialog.abort() else main.postDelayed(this, CALL_MS)
        }
    }

    private inner class Line(private val o: Open) : ReplyDialog.Io {
        override fun say(text: String, done: (Boolean) -> Unit) = CarVoice.sayIn(o.voice, text) { end ->
            when (end) {
                VoiceEnd.SPOKEN -> main.postDelayed({ done(true) }, ECHO_MS) // il microfono non senta la coda
                VoiceEnd.FAILED -> done(false)
                VoiceEnd.CANCELLED -> Unit
                // Navigatore o telefonata non hanno mai lasciato il posto.
                VoiceEnd.SKIPPED, VoiceEnd.INTERRUPTED -> o.dialog.abort()
            }
        }
        override fun listen(done: (Heard) -> Unit) = dictation.listen(done)
        override fun quiet() {
            dictation.stop()
            CarVoice.hushIn(o.voice)
        }
        override fun reachable() = MessageReply.canReply(context, o.msg)
        override fun send(text: String, done: (Sent) -> Unit) = MessageReply.send(context, o.msg, text, done)
        override fun later(ms: Long, run: () -> Unit) { main.postDelayed({ run() }, ms) }
        override fun changed() { banner.panel = panel(o) }
        override fun closed(result: ReplyDialog.Result, spoken: String?) {
            Diag.log("Risposta a ${o.msg.pkg}: $result")
            if (open === o) open = null
            CarVoice.endDialogue(o.voice)
            if (spoken != null) CarVoice.say(context, spoken, VoiceLevel.MESSAGE, RESULT_WAIT_MS)
            banner.panel = MessageBanner.Panel(o.msg.pkg, tr(R.string.msgv_panel_to, addressee(o.msg)),
                { ReplyDialog.message(result) }, emptyList())
            main.postDelayed(closePanel, RESULT_MS)
        }
    }

    private val closePanel = Runnable { if (open == null) banner.panel = null }

    private fun panel(o: Open): MessageBanner.Panel {
        val d = o.dialog
        val cancel = MessageBanner.Button("cancel", tr(R.string.msgv_cancel), R.drawable.ic_close)
        val buttons = when (d.phase) {
            ReplyDialog.Phase.DICTATE -> quick.mapIndexed { i, t -> MessageBanner.Button("quick$i", t) } + cancel
            ReplyDialog.Phase.CONFIRM, ReplyDialog.Phase.HELD -> listOf(
                MessageBanner.Button("send", tr(R.string.msgv_send), R.drawable.ic_send, primary = true),
                MessageBanner.Button("again", tr(R.string.msgv_again), R.drawable.ic_mic), cancel)
            else -> emptyList()
        }
        return MessageBanner.Panel(o.msg.pkg, tr(R.string.msgv_panel_to, addressee(o.msg)), { detail(d) }, buttons)
    }

    /** Da fermi si vede anche la risposta; in marcia solo cosa fare. */
    private fun detail(d: ReplyDialog): String = when (d.phase) {
        ReplyDialog.Phase.DICTATE -> tr(when {
            d.listening -> R.string.msgv_panel_speak
            d.touchOnly -> R.string.msgv_panel_touch
            else -> R.string.msgv_panel_wait
        })
        ReplyDialog.Phase.CONFIRM, ReplyDialog.Phase.HELD -> {
            val what = tr(if (d.phase == ReplyDialog.Phase.HELD) R.string.msgv_panel_held else R.string.msgv_panel_confirm)
            if (moving()) what else "$what · ${d.draft.orEmpty()}"
        }
        else -> tr(R.string.msgv_panel_sending)
    }

    /** Notifiche cambiate: se quella a cui si risponde non c'e' piu' si chiude; «Rispondi» compare o sparisce. */
    private fun notificationsChanged() {
        val o = open
        if (o != null && !MessageReply.canReply(context, o.msg)) o.dialog.gone()
        if (banner.shown is MessageAlerts.Message) banner.refresh()
    }

    private fun toast(text: String) = runCatching { CarToast.makeText(context, text, CarToast.LENGTH_SHORT).show() }

    /** Serve il microfono ad altri (comandi vocali): zitti, e una risposta a meta' non parte. */
    fun quiet() {
        arriving.clear()
        stopReading()
        open?.dialog?.abort()
    }

    fun release() {
        quiet()
        dictation.stop()
        main.removeCallbacksAndMessages(null)
        if (MessageReply.onChange === onNotifications) MessageReply.onChange = null
    }

    private companion object {
        /** Chi scrive tre righe di fila si legge una volta sola. */
        const val BURST_MS = 1_500L
        const val AUTO_WAIT_MS = 45_000L
        const val ECHO_MS = 300L
        const val CALL_MS = 1_000L
        const val RESULT_MS = 6_000L
        const val RESULT_WAIT_MS = 5_000L
    }
}
