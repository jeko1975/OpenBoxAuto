package dev.openboxauto

import android.app.Notification
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification

/**
 * Prossima manovra di Google Maps, letta dalla sua notifica di navigazione (la riceve
 * [MediaListener], che ha gia' l'accesso alle notifiche). Serve alla scheda «Navigazione».
 *
 * Maps non ha un'interfaccia pubblica per la manovra: la notifica in corso e' l'unica fonte.
 * Di solito il titolo e' la distanza alla manovra ("300 m"), il testo la via o l'istruzione,
 * il sottotesto tempo/arrivo previsto e la large icon la freccia. I campi esatti cambiano
 * con la versione di Maps, quindi la scheda mostra quello che c'e' senza interpretarlo.
 */
object NavInfo {

    const val MAPS = "com.google.android.apps.maps"

    class State(
        /** Titolo della notifica: di solito la distanza alla manovra. */
        val distance: String,
        /** Testo: la via o l'istruzione. */
        val street: String,
        /** Sottotesto (o info): tempo e ora di arrivo, quando Maps li mette. */
        val arrival: String,
        /** Freccia della manovra (large icon); da caricare con loadDrawable nel contesto di chi la mostra. */
        val arrow: Icon?,
        val key: String,
    )

    /** Navigazione in corso; null se Maps non sta navigando (o manca l'accesso alle notifiche). */
    @Volatile
    var current: State? = null
        private set

    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<() -> Unit>()

    /** Ascoltatore chiamato sul thread principale a ogni cambio della manovra. */
    fun addListener(l: () -> Unit) = synchronized(listeners) { listeners += l }

    fun removeListener(l: () -> Unit) = synchronized(listeners) { listeners -= l }

    /** E' una notifica della navigazione di Maps? Categoria apposita o, in mancanza, notifica in corso. */
    private fun isNavigation(sbn: StatusBarNotification): Boolean {
        if (sbn.packageName != MAPS) return false
        val n = sbn.notification
        if (n.category == Notification.CATEGORY_NAVIGATION) return true
        // Versioni senza categoria: notifica fissa del canale di navigazione. Altre notifiche
        // fisse di Maps (condivisione della posizione...) hanno canali diversi e restano fuori.
        val ongoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0
        return ongoing && n.channelId?.contains("nav", ignoreCase = true) == true
    }

    fun onPosted(sbn: StatusBarNotification) {
        if (!isNavigation(sbn)) return
        val ex = sbn.notification.extras
        fun text(key: String) = ex.getCharSequence(key)?.toString()?.trim().orEmpty()
        val state = State(
            distance = text(Notification.EXTRA_TITLE).ifEmpty { text(Notification.EXTRA_TITLE_BIG) },
            street = text(Notification.EXTRA_TEXT).ifEmpty { text(Notification.EXTRA_BIG_TEXT) },
            arrival = text(Notification.EXTRA_SUB_TEXT).ifEmpty { text(Notification.EXTRA_INFO_TEXT) },
            arrow = sbn.notification.getLargeIcon(),
            key = sbn.key,
        )
        val old = current
        // Nel registro solo inizio e cambio di via: la distanza cambia ogni pochi secondi.
        if (old == null) Diag.log("Navigazione Maps: «${state.distance}» «${state.street}» «${state.arrival}» (${sbn.notification.channelId})")
        else if (old.street != state.street) Diag.log("Navigazione Maps: ${state.distance} · ${state.street}")
        current = state
        notifyListeners()
    }

    fun onRemoved(sbn: StatusBarNotification) {
        if (current?.key != sbn.key) return
        Diag.log("Navigazione Maps finita")
        current = null
        notifyListeners()
    }

    /** All'aggancio del listener: la navigazione gia' in corso, se c'e'. */
    fun rescan(active: Array<StatusBarNotification>?) {
        val nav = active?.firstOrNull { isNavigation(it) }
        if (nav != null) onPosted(nav)
        else if (current != null) clear()
    }

    /**
     * Solo per le prove (DebugNavActivity): finge una manovra (o la toglie con null), per vedere
     * la scheda senza guidare. La prossima notifica vera di Maps la sostituisce.
     */
    fun setForTest(state: State?) {
        current = state
        notifyListeners()
    }

    /** Listener staccato: senza notifiche non si sa piu' nulla. */
    fun clear() {
        if (current == null) return
        current = null
        notifyListeners()
    }

    private fun notifyListeners() {
        val copy = synchronized(listeners) { listeners.toList() }
        main.post { copy.forEach { runCatching { it() }.onFailure { e -> Diag.error("scheda navigazione", e) } } }
    }
}
