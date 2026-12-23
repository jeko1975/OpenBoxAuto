package dev.openboxauto

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Bundle
import dev.openboxauto.car.Dictation

/**
 * Solo build di debug: finge un messaggio per l'avviso sullo schermo dell'auto, senza farsi
 * scrivere da nessuno. Passa dagli stessi controlli di un messaggio vero (avvisi accesi, app
 * non esclusa, auto collegata).
 *
 * adb shell am start -n dev.openboxauto/.DebugMessageActivity --es sender "'Mario Rossi'" --es text "'Arrivo tra dieci minuti'"
 * --es pkg com.whatsapp      app del messaggio (di base WhatsApp)
 * --ez enabled true|false    accende o spegne gli avvisi
 * --ez clear_seen true       dimentica le app non note viste mandare messaggi (dopo le prove)
 *
 * Con --ez notify true e' una notifica vera di OpenBoxAuto (serve l'accesso alle notifiche), con la sua azione di
 * risposta: chi risponde e' [DebugReplyReceiver], che scrive nel registro cosa avrebbe ricevuto l'app dei messaggi.
 * --es group "'Calcetto'"    gruppo; ogni --es text con le righe divise da | e' una raffica, "Anna: ciao" cambia persona
 * --ez noreply true          senza azione di risposta
 * --ez shows true            dopo la risposta la chat la mostra, come fa WhatsApp
 * --ez remove true           toglie la notifica finta (letta sul telefono)
 * --es heard "'arrivo|si'"   cosa sente il microfono, una frase per ascolto: - silenzio, ! errore, ? microfono assente;
 *                            "off" torna al microfono vero
 */
class DebugMessageActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.hasExtra("enabled")) MessageAlerts.setEnabled(this, intent.getBooleanExtra("enabled", true))
        if (intent.getBooleanExtra("clear_seen", false)) {
            LauncherPrefs.prefs(this).edit().remove("msg_alert_seen").apply()
            Diag.log("Avvisi dei messaggi: app viste dimenticate")
        }
        intent.getStringExtra("heard")?.let { h ->
            Dictation.fake = if (h == "off") null else ArrayDeque(h.split('|').map {
                when (it) { "-" -> Heard.Silence; "!" -> Heard.Error; "?" -> Heard.Unavailable; else -> Heard.Words(listOf(it)) }
            })
            Diag.log("Dettatura di prova: ${if (h == "off") "spenta" else "${h.split('|').size} frasi"}")
        }
        val nm = getSystemService(NotificationManager::class.java)
        if (intent.getBooleanExtra("remove", false)) {
            nm.cancel(DebugMessages.ID)
            nm.deleteNotificationChannel(MessageAlerts.TEST_CHANNEL)
        }
        val sender = intent.getStringExtra("sender")
        val text = intent.getStringExtra("text").orEmpty()
        if (sender != null && intent.getBooleanExtra("notify", false)) {
            Diag.log("Notifica di prova")
            DebugMessages.lines.clear()
            text.split('|').forEach { l ->
                val who = l.substringBefore(": ", "").ifEmpty { sender }
                DebugMessages.lines += Triple(who, l.substringAfter(": "), System.currentTimeMillis())
            }
            DebugMessages.group = intent.getStringExtra("group")
            DebugMessages.reply = !intent.getBooleanExtra("noreply", false)
            DebugMessages.shows = intent.getBooleanExtra("shows", false)
            DebugMessages.post(this)
        } else if (sender != null) {
            val msg = MessageAlerts.Message(
                pkg = intent.getStringExtra("pkg") ?: "com.whatsapp",
                sender = sender,
                text = text,
            )
            Diag.log("Messaggio di prova")
            MessageAlerts.postForTest(this, msg)
        }
        finish()
    }
}

/** La chat finta di [DebugMessageActivity]. */
object DebugMessages {
    const val ID = 7001
    const val KEY = "risposta"
    /** Chi, cosa, quando; chi vuoto = l'utente. */
    val lines = mutableListOf<Triple<String, String, Long>>()
    var group: String? = null
    var reply = true
    var shows = false

    fun post(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(MessageAlerts.TEST_CHANNEL, "Messaggi di prova", NotificationManager.IMPORTANCE_LOW))
        val style = Notification.MessagingStyle(Person.Builder().setName("Io").build())
        group?.let { style.setConversationTitle(it).setGroupConversation(true) }
        lines.forEach { (who, text, at) ->
            style.addMessage(text, at, if (who.isEmpty()) null else Person.Builder().setName(who).setKey(who).build())
        }
        val b = Notification.Builder(c, MessageAlerts.TEST_CHANNEL)
            .setSmallIcon(R.drawable.ic_message).setStyle(style).setCategory(Notification.CATEGORY_MESSAGE)
        if (reply) {
            val pi = PendingIntent.getBroadcast(c, 0, Intent(c, DebugReplyReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            b.addAction(Notification.Action.Builder(Icon.createWithResource(c, R.drawable.ic_reply), "Rispondi", pi)
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
                .addRemoteInput(RemoteInput.Builder(KEY).setLabel("Rispondi").build()).build())
        }
        nm.notify(ID, b.build())
    }
}

/** L'app dei messaggi finta: riceve la risposta e la scrive nel registro (testi inventati). */
class DebugReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(DebugMessages.KEY)?.toString()
        Diag.log("PROVA: l'app dei messaggi avrebbe ricevuto «$text»")
        if (!DebugMessages.shows || text == null) return
        DebugMessages.lines += Triple("", text, System.currentTimeMillis())
        DebugMessages.post(context)
    }
}
