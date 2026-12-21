package dev.openboxauto

import android.app.Notification
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat

/**
 * Avvisi dei messaggi sullo schermo dell'auto: riconosce fra le notifiche del telefono (le
 * riceve [MediaListener]) quelle di un messaggio nuovo e le passa alla striscia dell'auto
 * ([dev.openboxauto.car.MessageBanner]).
 *
 * E' un messaggio: categoria `msg`, stile MessagingStyle, o una notifica normale di un'app di
 * messaggi nota. Restano fuori le notifiche fisse (servizi, backup, "in esecuzione"), i
 * riepiloghi dei gruppi, le chiamate e le ripubblicazioni della stessa notifica senza un
 * messaggio nuovo.
 *
 * Privacy: nel registro solo il pacchetto dell'app, mai mittente o testo.
 */
object MessageAlerts {

    /** Messaggio da mostrare: [sender] gia' con il nome del gruppo, [text] le prime parole. */
    class Message(val pkg: String, val sender: String, val text: String)

    const val KEY_ENABLED = "msg_alerts"
    private const val KEY_MUTED = "msg_alert_muted"
    private const val KEY_SEEN = "msg_alert_seen"

    /** Messaggi piu' vecchi di cosi' (notifiche ripubblicate di chat vecchie) non si mostrano. */
    private const val MAX_AGE_MS = 2 * 60_000L

    /** App di messaggi note: valgono anche se la notifica non dichiara la categoria. */
    val KNOWN = listOf(
        "com.whatsapp", "com.whatsapp.w4b",
        "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram",
        "com.google.android.apps.messaging", "com.android.mms", "com.samsung.android.messaging",
        "org.thoughtcrime.securesms", // Signal
        "com.facebook.orca", "com.facebook.mlite", "com.instagram.android",
        "com.viber.voip", "jp.naver.line.android", "com.tencent.mm", "com.kakao.talk",
        "com.discord", "com.Slack", "com.microsoft.teams", "com.skype.raider",
        "com.google.android.apps.dynamite", // Google Chat
        "im.vector.app", "ch.threema.app", "com.wire", "eu.siacs.conversations",
    )

    fun enabled(context: Context): Boolean = LauncherPrefs.prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, on: Boolean) {
        LauncherPrefs.prefs(context).edit().putBoolean(KEY_ENABLED, on).apply()
        Diag.log(if (on) "Avvisi dei messaggi accesi" else "Avvisi dei messaggi spenti")
    }

    /** App escluse dagli avvisi (di base nessuna). */
    fun muted(context: Context): Set<String> =
        LauncherPrefs.prefs(context).getStringSet(KEY_MUTED, emptySet()).orEmpty().toSet()

    fun setMuted(context: Context, pkgs: Set<String>) {
        LauncherPrefs.prefs(context).edit().putStringSet(KEY_MUTED, pkgs).apply()
        Diag.log("Avvisi dei messaggi: ${pkgs.size} app escluse")
    }

    /**
     * App da proporre nella scelta: quelle note installate e quelle che hanno gia' mandato un
     * messaggio, ordinate per nome.
     */
    fun candidates(context: Context): List<Pair<String, String>> {
        val pm = context.packageManager
        val seen = LauncherPrefs.prefs(context).getStringSet(KEY_SEEN, emptySet()).orEmpty()
        return (KNOWN + seen + muted(context)).distinct().mapNotNull { pkg ->
            runCatching { pkg to pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull()
        }.sortedBy { it.second.lowercase() }
    }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<(Message) -> Unit>()

    /** Ascoltatore chiamato sul thread principale a ogni messaggio nuovo da mostrare. */
    fun addListener(l: (Message) -> Unit) = synchronized(listeners) { listeners += l }

    fun removeListener(l: (Message) -> Unit) = synchronized(listeners) { listeners -= l }

    /** Ultimo messaggio mostrato per notifica (chiave → firma), per scartare le ripubblicazioni. */
    private val lastSignature = LinkedHashMap<String, String>()

    fun onPosted(context: Context, sbn: StatusBarNotification) {
        val msg = runCatching { parse(context, sbn) }
            .onFailure { Diag.error("lettura di un messaggio (${sbn.packageName})", it) }
            .getOrNull() ?: return
        val prefs = LauncherPrefs.prefs(context)
        // Le app che mandano messaggi entrano nella scelta del telefono anche se non sono note.
        val seen = prefs.getStringSet(KEY_SEEN, emptySet()).orEmpty()
        if (msg.pkg !in seen && msg.pkg !in KNOWN) prefs.edit().putStringSet(KEY_SEEN, seen + msg.pkg).apply()
        deliver(context, msg)
    }

    fun onRemoved(sbn: StatusBarNotification) {
        synchronized(lastSignature) { lastSignature.remove(sbn.key) }
    }

    /** Solo per le prove (DebugMessageActivity): un messaggio finto, con gli stessi controlli. */
    fun postForTest(context: Context, msg: Message) = deliver(context, msg)

    private fun deliver(context: Context, msg: Message) {
        val copy = synchronized(listeners) { listeners.toList() }
        if (copy.isEmpty()) return // auto non collegata: niente da fare, niente registro
        if (!enabled(context)) return
        if (msg.pkg in muted(context)) {
            Diag.log("Messaggio da ${msg.pkg}: app esclusa dagli avvisi")
            return
        }
        Diag.log("Messaggio da ${msg.pkg}: avviso sull'auto")
        main.post { copy.forEach { runCatching { it(msg) }.onFailure { e -> Diag.error("avviso del messaggio", e) } } }
    }

    /** Il messaggio nuovo della notifica, o null se non e' un messaggio da mostrare. */
    private fun parse(context: Context, sbn: StatusBarNotification): Message? {
        if (sbn.packageName == context.packageName) return null
        val n = sbn.notification
        val fixed = Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE or
            Notification.FLAG_GROUP_SUMMARY
        if (n.flags and fixed != 0) return null
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        val category = n.category
        val isMessage = category == Notification.CATEGORY_MESSAGE || style != null ||
            (sbn.packageName in KNOWN && (category == null || category == Notification.CATEGORY_SOCIAL))
        if (!isMessage) return null

        val ex = n.extras
        fun extra(key: String) = ex.getCharSequence(key)?.toString()?.trim().orEmpty()
        val sender: String
        val text: String
        val signature: String
        val last = style?.messages?.lastOrNull()
        if (style != null && last != null) {
            // Ultimo messaggio dell'utente stesso (risposta mandata): nessun avviso.
            val person = last.person ?: return null
            val name = person.name?.toString()?.trim().orEmpty()
            if (name.isEmpty() || name == style.user.name?.toString()) return null
            if (last.timestamp > 0 && System.currentTimeMillis() - last.timestamp > MAX_AGE_MS) return null
            val group = style.conversationTitle?.toString()?.trim().orEmpty()
            sender = if (group.isNotEmpty() && group != name) "$name · $group" else name
            text = last.text?.toString()?.trim().orEmpty()
            signature = "${last.timestamp}|${text.hashCode()}"
        } else {
            sender = extra(Notification.EXTRA_TITLE).ifEmpty { extra(Notification.EXTRA_TITLE_BIG) }
            text = extra(Notification.EXTRA_TEXT).ifEmpty { extra(Notification.EXTRA_BIG_TEXT) }
            if (sender.isEmpty()) return null
            if (System.currentTimeMillis() - sbn.postTime > MAX_AGE_MS) return null
            signature = "${sender.hashCode()}|${text.hashCode()}"
        }
        synchronized(lastSignature) {
            if (lastSignature[sbn.key] == signature) return null
            lastSignature[sbn.key] = signature
            while (lastSignature.size > 64) lastSignature.remove(lastSignature.keys.first())
        }
        return Message(sbn.packageName, sender, text.replace('\n', ' ').take(160))
    }
}
