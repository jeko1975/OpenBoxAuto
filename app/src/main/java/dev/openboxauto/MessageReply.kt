package dev.openboxauto

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat

/**
 * Le chat a cui si puo' rispondere adesso: l'azione di risposta della notifica, finche' la notifica
 * c'e'. Se la stessa notifica passa a un'altra chat la vecchia non vale piu', se no la risposta andrebbe
 * alla persona sbagliata. Solo in memoria.
 */
class LiveReplies<A : Any> {
    private class Live<A>(val chat: String, val action: A?)
    private val live = LinkedHashMap<String, Live<A>>()

    /** Notifica [key] arrivata o aggiornata: mostra la chat [chat] e si risponde con [action] (null = non si puo'). */
    fun put(key: String, chat: String, action: A?) {
        live.remove(key)
        live[key] = Live(chat, action)
        while (live.size > MAX) live.remove(live.keys.first())
    }

    fun remove(key: String) { live.remove(key) }

    fun clear() = live.clear()

    /** La notifica c'e' e mostra ancora quella chat, anche se non si puo' rispondere. */
    fun has(key: String?, chat: String): Boolean = key != null && live[key]?.chat == chat

    fun current(key: String?, chat: String): A? = if (key == null || chat.isEmpty()) null else live[key]?.takeIf { it.chat == chat }?.action

    private companion object { const val MAX = 64 }
}

/**
 * Risposta a un messaggio con l'azione della sua notifica ([RemoteInput]), come fanno Android Auto e gli
 * orologi: la manda l'app dei messaggi, OpenBoxAuto le passa solo il testo.
 *
 * Tutto sul thread principale (dove arrivano le notifiche di [MediaListener]).
 */
object MessageReply {

    /** Azione di risposta di una notifica. */
    class Action(val intent: PendingIntent, val inputs: Array<RemoteInput>, val input: RemoteInput, val needsUnlock: Boolean)

    private val replies = LiveReplies<Action>()
    private val main = Handler(Looper.getMainLooper())
    /** Avvisato quando una notifica sparisce o cambia chat. */
    var onChange: (() -> Unit)? = null

    /** Risposta mandata, in attesa di vederla comparire nella chat. */
    private class Pending(val key: String, val text: String, val done: (Sent) -> Unit)
    private var pending: Pending? = null

    fun onPosted(sbn: StatusBarNotification, chat: String, style: NotificationCompat.MessagingStyle?) {
        replies.put(sbn.key, chat, find(sbn.notification))
        // L'app riscrive la notifica con la nostra risposta in fondo: l'ha presa e la mostra.
        val p = pending
        val last = style?.messages?.lastOrNull()
        if (p != null && p.key == sbn.key && last != null && last.text?.toString()?.trim() == p.text &&
            (last.person == null || last.person?.name?.toString() == style.user.name?.toString())) {
            pending = null
            p.done(Sent.SHOWN)
        }
        onChange?.invoke()
    }

    fun onRemoved(key: String) {
        replies.remove(key)
        onChange?.invoke()
    }

    fun clear() {
        replies.clear()
        onChange?.invoke()
    }

    /** La notifica del messaggio c'e' ancora (non l'ha letto o tolto sul telefono). */
    fun present(msg: MessageAlerts.Message): Boolean = msg.key == null || replies.has(msg.key, msg.chat)

    fun canReply(context: Context, msg: MessageAlerts.Message): Boolean = usable(context, msg) != null

    private fun usable(context: Context, msg: MessageAlerts.Message): Action? {
        val a = replies.current(msg.key, msg.chat) ?: return null
        // L'app chiede il telefono sbloccato per rispondere: si rispetta.
        if (a.needsUnlock && context.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceLocked == true) return null
        return a
    }

    /** Passa [text] all'app dei messaggi. [done] arriva una volta sola, con quello che si sa. */
    fun send(context: Context, msg: MessageAlerts.Message, text: String, done: (Sent) -> Unit) {
        val a = usable(context, msg) ?: return done(Sent.GONE)
        val fill = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        RemoteInput.addResultsToIntent(a.inputs, fill, Bundle().apply { putCharSequence(a.input.resultKey, text) })
        RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT)
        val p = Pending(msg.key.orEmpty(), text.trim(), done)
        pending = p
        val ok = runCatching { a.intent.send(context, 0, fill) }
        if (ok.isFailure) {
            pending = null
            Diag.log("Risposta a ${msg.pkg}: non presa (${ok.exceptionOrNull()?.javaClass?.simpleName})")
            return done(Sent.FAILED)
        }
        Diag.log("Risposta passata a ${msg.pkg}")
        main.postDelayed({ if (pending === p) { pending = null; done(Sent.HANDED) } }, SHOWN_WAIT_MS)
    }

    /** L'azione con cui si risponde a parole: quella dichiarata come risposta, se no la prima col testo libero. */
    private fun find(n: Notification): Action? {
        val all = n.actions.orEmpty().toList() + Notification.WearableExtender(n).actions
        val usable = all.mapNotNull { a ->
            val intent = a.actionIntent ?: return@mapNotNull null
            // Un'azione che apre una schermata non e' una risposta: finirebbe sul telefono.
            if (Build.VERSION.SDK_INT >= 31 && intent.isActivity) return@mapNotNull null
            val inputs = a.remoteInputs ?: return@mapNotNull null
            val input = inputs.firstOrNull { it.allowFreeFormInput } ?: return@mapNotNull null
            a.semanticAction to Action(intent, inputs, input, Build.VERSION.SDK_INT >= 31 && a.isAuthenticationRequired)
        }
        return (usable.firstOrNull { it.first == Notification.Action.SEMANTIC_ACTION_REPLY } ?: usable.firstOrNull())?.second
    }

    /** Quanto si aspetta che la risposta compaia nella chat prima di dire solo «consegnata». */
    private const val SHOWN_WAIT_MS = 5_000L
}
