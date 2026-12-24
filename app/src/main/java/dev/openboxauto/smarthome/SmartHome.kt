package dev.openboxauto.smarthome

import android.app.KeyguardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.openboxauto.Diag
import dev.openboxauto.R

/**
 * Invio dei comandi della domotica: uno alla volta per pulsante, con l'esito da mostrare per qualche secondo.
 * Le regole di sicurezza stanno qui, cosi' valgono per la scheda, la voce e la prova dal telefono. Solo thread principale.
 */
object SmartHome {

    /** Perche' un comando e' partito o no. */
    enum class Start { STARTED, NEEDS_CONFIRM, LOCKED, BUSY, MISSING }

    /** Cosa mostra un pulsante: null in [SmartHome.shown] = a riposo. */
    enum class Shown(val label: Int) {
        SENDING(R.string.smart_sending), SENT(R.string.smart_sent), REFUSED(R.string.smart_refused),
        NOT_SENT(R.string.smart_not_sent), UNKNOWN(R.string.smart_unknown)
    }

    private const val SHOW_MS = 5_000L
    /** Dopo un esito lo stesso pulsante aspetta: un doppio tocco non manda due comandi. */
    private const val PAUSE_MS = 1_500L

    private val main = Handler(Looper.getMainLooper())
    private val shown = HashMap<String, Shown>()
    private val endedAt = HashMap<String, Long>()
    private val listeners = LinkedHashSet<() -> Unit>()

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    private fun changed() = listeners.toList().forEach { it() }

    fun shown(id: String): Shown? = shown[id]

    fun actions(context: Context): List<SmartAction> = SmartStore.list(context)

    fun save(context: Context, actions: List<SmartAction>): Boolean = SmartStore.save(context, actions).also { if (it) changed() }

    /** [confirmed] = l'utente ha detto si' sullo schermo. [onDone] riceve l'esito, solo se la risposta e' [Start.STARTED]. */
    fun run(context: Context, id: String, confirmed: Boolean = false, onDone: (Shown) -> Unit = {}): Start {
        val app = context.applicationContext
        val list = actions(app)
        val a = list.firstOrNull { it.id == id } ?: return Start.MISSING
        if (a.sensitive) {
            if (app.getSystemService(KeyguardManager::class.java)?.isDeviceLocked != false) return Start.LOCKED
            if (!confirmed) return Start.NEEDS_CONFIRM
        }
        if (shown[id] == Shown.SENDING || SystemClock.elapsedRealtime() - (endedAt[id] ?: -PAUSE_MS) < PAUSE_MS) return Start.BUSY
        shown[id] = Shown.SENDING
        changed()
        // Nel registro il numero, non il nome ne' l'indirizzo: le segnalazioni si condividono.
        val number = list.indexOf(a) + 1
        Thread({
            val r = SmartCall.send(a.url, a.post)
            main.post {
                val s = when (r.outcome) {
                    SmartOutcome.SENT -> Shown.SENT
                    SmartOutcome.REFUSED -> Shown.REFUSED
                    SmartOutcome.NOT_SENT -> Shown.NOT_SENT
                    SmartOutcome.UNKNOWN -> Shown.UNKNOWN
                }
                Diag.log("Domotica: pulsante $number, $s" + if (r.code > 0) " (HTTP ${r.code})" else "")
                shown[id] = s
                val at = SystemClock.elapsedRealtime()
                endedAt[id] = at
                changed()
                onDone(s)
                main.postDelayed({ if (endedAt[id] == at && shown[id] == s) { shown.remove(id); changed() } }, SHOW_MS)
            }
        }, "smart-home").start()
        return Start.STARTED
    }
}
