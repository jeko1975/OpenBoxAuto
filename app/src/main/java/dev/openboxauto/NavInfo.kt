package dev.openboxauto

import android.app.Notification
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification

/**
 * Prossima manovra di Google Maps o di Waze, letta dalla loro notifica di navigazione (la
 * riceve [MediaListener], che ha gia' l'accesso alle notifiche). Serve alla scheda «Navigazione».
 *
 * Nessuno dei due ha un'interfaccia pubblica per la manovra: la notifica in corso e' l'unica
 * fonte. Di solito il titolo e' la distanza alla manovra ("300 m"), il testo la via o
 * l'istruzione, il sottotesto tempo/arrivo previsto e la large icon la freccia. I campi esatti
 * cambiano con la versione, quindi la distanza si prende dal campo che ne contiene una e il
 * resto si mostra senza interpretarlo.
 */
object NavInfo {

    const val MAPS = "com.google.android.apps.maps"
    const val WAZE = "com.waze"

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
        /** Pacchetto del navigatore che sta navigando (Maps o Waze). */
        val pkg: String = MAPS,
    )

    /** Navigazione in corso; null se Maps non sta navigando (o manca l'accesso alle notifiche). */
    @Volatile
    var current: State? = null
        private set

    /**
     * Waze e' aperto (ha la sua notifica fissa). Waze non mette la manovra nella notifica
     * (provato il 21/12/2026: solo "Running. Tap to open." anche mentre naviga), quindi la
     * scheda puo' solo dire che e' aperto e aprirlo al tocco.
     */
    @Volatile
    var wazeOpen = false
        private set

    private fun setWazeOpen(open: Boolean) {
        if (wazeOpen == open) return
        wazeOpen = open
        Diag.log("Waze ${if (open) "aperto" else "chiuso"}")
        notifyListeners()
    }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<() -> Unit>()

    /** Ascoltatore chiamato sul thread principale a ogni cambio della manovra. */
    fun addListener(l: () -> Unit) = synchronized(listeners) { listeners += l }

    fun removeListener(l: () -> Unit) = synchronized(listeners) { listeners -= l }

    /**
     * E' una notifica di navigazione di Maps o di Waze? Categoria apposita o, in mancanza,
     * notifica in corso del canale di navigazione (Maps) o con una distanza nel testo (Waze).
     */
    private fun isNavigation(sbn: StatusBarNotification): Boolean {
        if (sbn.packageName == WAZE) return isWazeNavigation(sbn)
        if (sbn.packageName != MAPS) return false
        val n = sbn.notification
        if (n.category == Notification.CATEGORY_NAVIGATION) return true
        // Versioni senza categoria: notifica fissa del canale di navigazione. Altre notifiche
        // fisse di Maps (condivisione della posizione...) hanno canali diversi e restano fuori.
        val ongoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0
        return ongoing && n.channelId?.contains("nav", ignoreCase = true) == true
    }

    /**
     * Waze tiene una notifica fissa anche quando non naviga ("Waze e' in esecuzione"): conta
     * solo con la categoria di navigazione o con una distanza nel titolo o nel testo.
     */
    private fun isWazeNavigation(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        val (title, text) = titleAndText(sbn)
        // Nel registro ogni notifica fissa di Waze nuova o cambiata di canale: il formato non e'
        // documentato e cambia con le versioni, cosi' alla prima guida si vede cosa manda.
        val seen = "${sbn.key}|${n.channelId}|${n.category}"
        if (seen != wazeSeen && n.flags and Notification.FLAG_ONGOING_EVENT != 0) {
            wazeSeen = seen
            Diag.log("Notifica Waze: «$title» «$text» (canale ${n.channelId}, categoria ${n.category})")
        }
        if (n.category == Notification.CATEGORY_NAVIGATION) return true
        val ongoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0
        return ongoing && (hasDistance(title) || hasDistance(text))
    }

    @Volatile
    private var wazeSeen = ""

    private fun hasDistance(s: String) = dev.openboxauto.car.NavArrowView.meters(s) != null

    private fun titleAndText(sbn: StatusBarNotification): Pair<String, String> {
        val ex = sbn.notification.extras
        fun text(key: String) = ex.getCharSequence(key)?.toString()?.trim().orEmpty()
        return text(Notification.EXTRA_TITLE).ifEmpty { text(Notification.EXTRA_TITLE_BIG) } to
            text(Notification.EXTRA_TEXT).ifEmpty { text(Notification.EXTRA_BIG_TEXT) }
    }

    fun onPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == WAZE && sbn.isOngoing) setWazeOpen(true)
        if (!isNavigation(sbn)) {
            // La stessa notifica fissa che smette di navigare (Waze all'arrivo resta "in esecuzione").
            if (current?.key == sbn.key) {
                Diag.log("Navigazione finita (notifica senza manovra)")
                current = null
                notifyListeners()
            }
            return
        }
        val ex = sbn.notification.extras
        fun text(key: String) = ex.getCharSequence(key)?.toString()?.trim().orEmpty()
        val (title, body) = titleAndText(sbn)
        // Di solito la distanza e' nel titolo; se c'e' solo nel testo (Waze, a volte) si scambiano.
        val swap = !hasDistance(title) && hasDistance(body)
        val state = State(
            distance = if (swap) body else title,
            street = if (swap) title else body,
            arrival = text(Notification.EXTRA_SUB_TEXT).ifEmpty { text(Notification.EXTRA_INFO_TEXT) },
            arrow = sbn.notification.getLargeIcon(),
            key = sbn.key,
            pkg = sbn.packageName,
        )
        val old = current
        val who = if (sbn.packageName == WAZE) "Waze" else "Maps"
        // Nel registro solo inizio e cambio di via: la distanza cambia ogni pochi secondi.
        if (old == null) Diag.log("Navigazione $who: «${state.distance}» «${state.street}» «${state.arrival}» (${sbn.notification.channelId})")
        else if (old.street != state.street) Diag.log("Navigazione $who: ${state.distance} · ${state.street}")
        current = state
        notifyListeners()
    }

    fun onRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName == WAZE && sbn.isOngoing) setWazeOpen(false)
        if (current?.key != sbn.key) return
        Diag.log("Navigazione finita")
        current = null
        notifyListeners()
    }

    /** All'aggancio del listener: la navigazione gia' in corso, se c'e'. */
    fun rescan(active: Array<StatusBarNotification>?) {
        setWazeOpen(active?.any { it.packageName == WAZE && it.isOngoing } == true)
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
        setWazeOpen(false)
        if (current == null) return
        current = null
        notifyListeners()
    }

    private fun notifyListeners() {
        val copy = synchronized(listeners) { listeners.toList() }
        main.post { copy.forEach { runCatching { it() }.onFailure { e -> Diag.error("scheda navigazione", e) } } }
    }
}
