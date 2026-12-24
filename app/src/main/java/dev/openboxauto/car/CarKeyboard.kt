package dev.openboxauto.car

import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import dev.openboxauto.Diag
import dev.openboxauto.IOpenBoxService
import dev.openboxauto.R
import dev.openboxauto.ServiceBridge
import java.util.concurrent.Executors

/**
 * La tastiera di Android Auto al posto di quella del telefono, dove quella vera sui riquadri non si vede
 * (Android 11, o telefono bloccato). Dopo ogni tocco chiede al servizio se l'app ha un campo attivo; [open] mostra la tastiera e il testo
 * torna con [type]. Il testo non va MAI nel registro. Dal thread principale.
 */
class CarKeyboard(private val context: Context, private val notify: (Int) -> Unit) {

    var open: ((TextField, Int) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val worker = Executors.newSingleThreadExecutor()
    private val trigger = KeyboardTrigger(24 * context.resources.displayMetrics.density)
    private var turn = 0

    /** [at]: quando si e' toccato (SystemClock.uptimeMillis), prima di mandare il tocco all'app. */
    fun onTap(displayId: Int, x: Float, y: Float, at: Long) {
        val mine = ++turn
        trigger.tap(x, y, at)
        if (displayId >= 0) check(displayId, mine, 0)
    }

    private fun check(displayId: Int, mine: Int, step: Int) {
        main.postDelayed({
            if (turn != mine || worker.isShutdown) return@postDelayed
            worker.execute {
                val s = ServiceBridge.service
                val locked = keyguard?.isKeyguardLocked == true
                val needed = runCatching { s?.needsCarKeyboard(displayId, locked) == true }.getOrDefault(false)
                val field = (if (needed) runCatching { TextField.unpack(s?.textField(displayId)) }.getOrNull() else null)
                    // Il cruscotto si dichiara visibile sopra il blocco: li' la tastiera del telefono si vede.
                    ?.takeUnless { locked && it.fieldId.startsWith(context.packageName + "/") }
                main.post {
                    // Bloccato, la tastiera puo' arrivare sul riquadro solo dopo: si continua a guardare.
                    if (turn != mine || !needed && !locked) return@post
                    if (!trigger.seen(field)) {
                        if (step + 1 < WAITS.size) check(displayId, mine, step + 1)
                    } else if (field!!.password) {
                        Diag.log("Tastiera dell'auto: campo password, resta quella del telefono")
                        notify(R.string.car_keyboard_password)
                    } else {
                        Diag.log("Tastiera dell'auto per il display $displayId")
                        open?.invoke(field, displayId)
                    }
                }
            }
        }, WAITS[step])
    }

    fun type(displayId: Int, field: TextField, text: String) {
        if (text.isEmpty() || worker.isShutdown) return
        if (field.enter) trigger.closed()
        worker.execute {
            val s = ServiceBridge.service ?: return@execute
            runCatching {
                // Lettere che i tasti virtuali non hanno (cirillico, emoji): si incollano. Col telefono bloccato
                // Android nega gli appunti alle app: meglio dirlo che perdere il testo.
                if (!s.typeText(displayId, text)) {
                    if (keyguard?.isDeviceLocked == true) {
                        main.post { notify(R.string.car_keyboard_locked) }
                        return@execute
                    }
                    paste(s, displayId, text)
                }
                if (field.enter) {
                    Thread.sleep(ENTER_MS)
                    s.injectKey(displayId, KeyEvent.KEYCODE_ENTER)
                }
            }.onFailure { Diag.log("Tastiera dell'auto: testo non inviato (${it.javaClass.simpleName})") }
        }
    }

    private fun paste(s: IOpenBoxService, displayId: Int, text: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", text))
        Thread.sleep(ENTER_MS)
        s.injectKey(displayId, KeyEvent.KEYCODE_PASTE)
    }

    /** Indietro nel riquadro: chiude il campo attivo. */
    fun onBack() = trigger.closed()

    fun release() {
        turn++
        open = null
        worker.shutdown()
    }

    private companion object {
        /** Attese fra un controllo e il successivo: molte app aprono la ricerca con un'animazione. */
        val WAITS = longArrayOf(350, 500, 700, 1000)
        const val ENTER_MS = 250L
    }
}
