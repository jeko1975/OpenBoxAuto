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
 * comandarla dal widget, per la prossima manovra di Google Maps o Waze ([NavInfo]) e per gli
 * avvisi dei messaggi sullo schermo dell'auto ([MessageAlerts]).
 * Lo attiva l'utente in Impostazioni → Accesso alle notifiche.
 */
class MediaListener : NotificationListenerService() {

    // NavInfo tiene solo la navigazione di Maps o Waze, MessageAlerts solo i messaggi nuovi.
    override fun onListenerConnected() {
        runCatching { NavInfo.rescan(activeNotifications) }.onFailure { Diag.error("lettura notifiche", it) }
    }

    override fun onListenerDisconnected() {
        NavInfo.clear()
        MessageAlerts.forget() // senza notifiche non si sa piu' a chi si risponde
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        NavInfo.onPosted(sbn)
        MessageAlerts.onPosted(this, sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        NavInfo.onRemoved(sbn)
        MessageAlerts.onRemoved(sbn)
    }

    companion object {
        fun component(context: Context) = ComponentName(context, MediaListener::class.java)

        fun isEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                ?: return false
            return flat.split(":").any { ComponentName.unflattenFromString(it) == component(context) }
        }

        /**
         * Il lettore attivo: quello che sta suonando, altrimenti il primo. Con un'app musicale
         * predefinita ([MusicApp]) si preferisce la sua sessione: fra quelle che suonano e, se
         * non suona niente, fra quelle ferme (se ha un brano). Null senza permesso.
         * Senza [radio] la radio via internet non conta: ha una scheda sua, e da questa si riprende la musica.
         */
        fun activeController(context: Context, radio: Boolean = true): MediaController? {
            if (!isEnabled(context)) return null
            val msm = context.getSystemService(MediaSessionManager::class.java) ?: return null
            // Senza quella di MediaRelay: copia un'altra app, che e' quella da mostrare. La radio invece suona davvero.
            val sessions = runCatching { msm.getActiveSessions(component(context)) }.getOrNull()
                ?.filter { it.packageName != context.packageName || radio && dev.openboxauto.radio.Radio.owns(it.sessionToken) } ?: return null
            val pref = MusicApp.get(context)
            val playing = sessions.filter { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            return playing.firstOrNull { it.packageName == pref } ?: playing.firstOrNull()
                ?: sessions.firstOrNull { it.packageName == pref &&
                    !it.metadata?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank() }
                ?: sessions.firstOrNull()
        }
    }
}
