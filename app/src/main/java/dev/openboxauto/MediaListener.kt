package dev.openboxauto

import android.content.ComponentName
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Accesso alle notifiche: serve per leggere la musica in riproduzione (MediaSession) e
 * comandarla dal widget, e per la prossima manovra di Google Maps o Waze ([NavInfo]).
 * Lo attiva l'utente in Impostazioni → Accesso alle notifiche.
 */
class MediaListener : NotificationListenerService() {

    // Le notifiche servono solo a NavInfo, che scarta tutto cio' che non e' la navigazione di Maps o Waze.
    override fun onListenerConnected() {
        runCatching { NavInfo.rescan(activeNotifications) }.onFailure { Diag.error("lettura notifiche", it) }
    }

    override fun onListenerDisconnected() = NavInfo.clear()

    override fun onNotificationPosted(sbn: StatusBarNotification) = NavInfo.onPosted(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification) = NavInfo.onRemoved(sbn)

    companion object {
        fun component(context: Context) = ComponentName(context, MediaListener::class.java)

        fun isEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                ?: return false
            return flat.split(":").any { ComponentName.unflattenFromString(it) == component(context) }
        }

        /** Il lettore attivo: quello che sta suonando, altrimenti il primo. Null senza permesso. */
        fun activeController(context: Context): MediaController? {
            if (!isEnabled(context)) return null
            val msm = context.getSystemService(MediaSessionManager::class.java) ?: return null
            val sessions = runCatching { msm.getActiveSessions(component(context)) }.getOrNull()
                ?: return null
            return sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                ?: sessions.firstOrNull()
        }
    }
}
