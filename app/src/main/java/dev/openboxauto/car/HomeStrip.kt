package dev.openboxauto.car

import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.openboxauto.Diag
import dev.openboxauto.R
import dev.openboxauto.smarthome.HomeNear
import dev.openboxauto.smarthome.SmartAction
import dev.openboxauto.smarthome.SmartHome
import dev.openboxauto.smarthome.SmartHomeUi
import dev.openboxauto.tr

/**
 * Arrivando a casa ([HomeNear]) il pulsante scelto sulla striscia degli avvisi ([MessageBanner.home]), sopra qualsiasi app.
 *
 * Da sola non manda niente: serve un tocco, che passa da [SmartHome.run] come quello sulla scheda. Cancelli e portoni vogliono il
 * telefono sbloccato e la conferma, qui sulla striscia stessa; «Si'» sta dove prima c'era «Chiudi», cosi' un doppio tocco annulla.
 * Resta [SHOW_MS], finche' non la si chiude o non ci si allontana.
 */
class HomeStrip(private val context: Context, private val banner: MessageBanner) {

    private val handler = Handler(Looper.getMainLooper())
    private var action: SmartAction? = null
    /** Tempo finito mentre si confermava o si aspettava l'esito: si chiude dopo. */
    private var expired = false
    private var confirming = false
    /** In attesa dell'esito, o esito e avviso ancora da leggere. */
    private var busy = false

    private val expire = Runnable { if (confirming || busy) expired = true else close() }
    private val back = Runnable { offer() }

    private val listener: (SmartAction?) -> Unit = { a ->
        when {
            a != null -> begin(a)
            confirming || busy -> expired = true
            else -> close()
        }
    }

    init {
        banner.onHome = ::onTap
        HomeNear.addListener(listener)
    }

    fun release() {
        HomeNear.removeListener(listener)
        close()
    }

    private fun begin(a: SmartAction) {
        close()
        action = a
        handler.postDelayed(expire, SHOW_MS)
        offer()
    }

    private fun close() {
        handler.removeCallbacks(expire)
        handler.removeCallbacks(back)
        action = null
        expired = false
        confirming = false
        busy = false
        banner.home = null
    }

    private fun button(id: String, text: Int, icon: Int, primary: Boolean = false) = MessageBanner.Button(id, tr(text), icon, primary)

    private fun draw(detail: Int, vararg buttons: MessageBanner.Button) {
        val a = action ?: return
        banner.home = MessageBanner.Panel("", a.name, { tr(detail) }, buttons.toList(), a.icon.res)
    }

    /** Il pulsante, pronto da toccare. */
    private fun offer() {
        handler.removeCallbacks(back)
        confirming = false
        busy = false
        if (expired) return close()
        val a = action ?: return
        draw(R.string.smart_near_strip, button(PRESS, R.string.smart_near_press, a.icon.res, primary = true), button(CLOSE, R.string.smart_near_close, R.drawable.ic_close))
    }

    private fun confirm() {
        confirming = true
        draw(R.string.smart_confirm, button(CANCEL, R.string.dash_cancel, R.drawable.ic_close), button(YES, R.string.smart_confirm_yes, R.drawable.ic_send, primary = true))
        handler.removeCallbacks(back)
        handler.postDelayed(back, SmartHomeUi.CONFIRM_MS)
    }

    /** Scritta da leggere al posto della domanda; dopo [ms] torna il pulsante. */
    private fun note(text: Int, ms: Long?) {
        confirming = false
        busy = true
        draw(text, button(CLOSE, R.string.smart_near_close, R.drawable.ic_close))
        handler.removeCallbacks(back)
        if (ms != null) handler.postDelayed(back, ms)
    }

    /** [id] = pulsante toccato, null = il resto della striscia, che all'inizio vale come il pulsante. */
    private fun onTap(id: String?) {
        val a = action ?: return
        when {
            id == CLOSE -> close()
            id == CANCEL -> offer()
            id == YES && confirming -> send(a, confirmed = true)
            !confirming && !busy -> send(a, confirmed = false)
        }
    }

    private fun send(a: SmartAction, confirmed: Boolean) {
        val r = SmartHome.run(context, a.id, confirmed) { done(a, it) }
        Diag.log("Striscia vicino a casa: $r")
        when (r) {
            SmartHome.Start.STARTED -> note(R.string.smart_sending, null)
            SmartHome.Start.NEEDS_CONFIRM -> confirm()
            SmartHome.Start.LOCKED -> note(R.string.smart_locked, NOTE_MS)
            SmartHome.Start.BUSY -> note(R.string.smart_busy, NOTE_MS)
            SmartHome.Start.MISSING -> close()
        }
    }

    /** Inviato: si legge e la striscia va via. Se no torna il pulsante, e decide chi guida se riprovare. */
    private fun done(a: SmartAction, s: SmartHome.Shown) {
        if (action !== a) return // chiusa intanto, o un altro arrivo
        if (s == SmartHome.Shown.SENT) expired = true
        note(s.label, NOTE_MS)
    }

    private companion object {
        /** Il tempo degli ultimi 500 m in citta', col cancello davanti. */
        const val SHOW_MS = 90_000L
        const val NOTE_MS = 5_000L
        const val PRESS = "press"
        const val CLOSE = "close"
        const val CANCEL = "cancel"
        const val YES = "yes"
    }
}
