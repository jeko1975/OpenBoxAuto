package dev.openboxauto

import android.content.ComponentName
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import android.service.notification.NotificationListenerService

/**
 * Accesso alle notifiche: serve solo per leggere la musica in riproduzione (MediaSession)
 * e comandarla dal widget. Lo attiva l'utente in Impostazioni → Accesso alle notifiche.
 */
class MediaListener : NotificationListenerService() {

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
