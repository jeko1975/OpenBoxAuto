package dev.openboxauto.car

import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import dev.openboxauto.Diag
import dev.openboxauto.IOpenBoxService
import dev.openboxauto.KeyboardPrefs
import dev.openboxauto.OpenBoxApp
import dev.openboxauto.R
import dev.openboxauto.ServiceBridge
import dev.openboxauto.tr
import java.util.concurrent.Executors

/**
 * La tastiera dell'auto, dove quella del telefono sui riquadri non si vede (Android 11, o telefono bloccato).
 * Si sceglie ([KeyboardPrefs]) fra quella di Android Auto ([openAndroidAuto]), a tutto schermo, e questa, disegnata dal
 * compositore in basso sopra le app.
 *
 * Dopo ogni tocco chiede al servizio se l'app ha un campo attivo. Nella nostra ogni tasto arriva subito all'app; la
 * riga in alto ripete cio' che si e' scritto, perche' il campo puo' restare sotto. Con l'auto in movimento si chiude
 * e non si apre (per l'altra decide Android Auto). Il testo non va MAI nel registro. Dal thread principale.
 */
class CarKeyboard(
    private val context: Context,
    private val moving: () -> Boolean,
    private val notify: (Int) -> Unit,
    /** Disegno nuovo e dove va; null: tastiera chiusa. */
    private val onRender: (Bitmap?, Int, Int) -> Unit,
) {

    /** Apre la tastiera di Android Auto; alla funzione che riceve torna il testo confermato, null se chiusa senza. */
    var openAndroidAuto: (((String?) -> Unit) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val worker = Executors.newSingleThreadExecutor()
    private val trigger = KeyboardTrigger(24 * context.resources.displayMetrics.density)
    private var turn = 0

    // Il campo in cui si scrive; null: tastiera chiusa.
    private var field: TextField? = null
    private var displayId = -1
    private val typed = StringBuilder()
    private var symbols = false
    private var shift = 0
    private var keys = emptyList<KeyPad.Key>()
    private var pressed: KeyPad.Key? = null
    private var lost = false

    private var width = 0
    private var height = 0
    private var scale = 1f
    private var reserve = 0
    private var margin = 0
    private var area: Rect? = null

    val isOpen get() = field != null

    // ---- quando si apre ----

    /** [at]: quando si e' toccato (SystemClock.uptimeMillis), prima di mandare il tocco all'app. */
    fun onTap(displayId: Int, x: Float, y: Float, at: Long) {
        val mine = ++turn
        trigger.tap(x, y, at)
        if (isOpen && typed.isNotEmpty()) { // nell'app il cursore puo' essersi spostato
            typed.clear()
            render()
        }
        if (displayId >= 0) check(displayId, mine, 0) else close()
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
                    if (turn != mine) return@post
                    val open = trigger.seen(field)
                    // Toccato altrove, il campo non c'e' piu' (un risultato, un'altra pagina): si chiude.
                    if (isOpen && step > 0 && (field == null || displayId != this.displayId)) hide()
                    when {
                        open -> open(field!!, displayId)
                        // Bloccato, la tastiera puo' arrivare sul riquadro solo dopo: si continua a guardare.
                        (needed || locked) && step + 1 < WAITS.size -> check(displayId, mine, step + 1)
                    }
                }
            }
        }, WAITS[step])
    }

    private fun open(field: TextField, displayId: Int) {
        val own = KeyboardPrefs.own(context)
        if (field.password || own && moving()) {
            Diag.log("Tastiera dell'auto: " + if (field.password) "campo password, resta quella del telefono" else "auto in movimento")
            close()
            notify(if (field.password) R.string.car_keyboard_password else R.string.car_keyboard_moving)
            return
        }
        if (isOpen && displayId == this.displayId && field.fieldId == this.field?.fieldId) return
        Diag.log("Tastiera dell'auto per il display $displayId" + if (own) "" else " (Android Auto)")
        if (!own) {
            hide()
            openAndroidAuto?.invoke { text ->
                if (!text.isNullOrEmpty()) send { type(it, displayId, text) }
                if (!text.isNullOrEmpty() && field.enter) enter(displayId) else hideInApp(displayId)
            }
            return
        }
        this.field = field
        this.displayId = displayId
        typed.clear()
        symbols = false
        shift = 0
        lost = false
        layout()
    }

    /** Chiude e smette di guardare se l'app chiede la tastiera. */
    fun close() {
        turn++
        hide()
    }

    private fun hide() {
        if (!isOpen) return
        field = null
        typed.clear()
        pressed = null
        keys = emptyList()
        Diag.log("Tastiera dell'auto chiusa")
        onRender(null, 0, 0)
    }

    /** Indietro: la prima volta chiude la tastiera. True se era aperta. */
    fun onBack(): Boolean = isOpen.also {
        if (it) dismiss() else trigger.closed()
    }

    /** Chiusa da chi scrive. */
    private fun dismiss() {
        val id = displayId
        close()
        hideInApp(id)
    }

    /**
     * Per l'app la tastiera del telefono (che non si vede) e' ancora aperta, e si prenderebbe il prossimo Indietro:
     * glielo si manda subito, cosi' la chiude. Col telefono bloccato no: li' e' Android a nasconderla e Indietro
     * potrebbe arrivare all'app.
     */
    private fun hideInApp(displayId: Int) {
        if (keyguard?.isKeyguardLocked == true) return
        trigger.closed()
        send { if (it.textField(displayId) != null) it.injectKey(displayId, KeyEvent.KEYCODE_BACK) }
    }

    /** Auto partita o ferma. */
    fun onMotion() {
        if (!isOpen || !moving()) return
        close()
        notify(R.string.car_keyboard_moving)
    }

    fun release() {
        close()
        turn++
        worker.shutdown()
    }

    // ---- tasti ----

    /** True se il tocco e' sulla tastiera: non va all'app. */
    fun onClick(x: Float, y: Float): Boolean {
        val span = span()
        if (!isOpen || x < span.first || x >= span.last || y < top()) return false
        val key = KeyPad.at(keys, x - span.first, y - top()) ?: return true // la riga di cio' che si e' scritto
        press(key)
        return true
    }

    /**
     * Due tocchi ravvicinati: Android Auto li da' come uno zoom, con la posizione del solo primo. Si scrive quello e
     * si avvisa che l'altro si e' perso.
     */
    fun onQuickTaps(x: Float, y: Float): Boolean {
        if (!onClick(x, y)) return false
        lost = true
        if (isOpen) render()
        return true
    }

    private fun enter(displayId: Int) {
        trigger.closed()
        send {
            Thread.sleep(PASTE_MS) // l'app deve aver visto l'ultima lettera
            it.injectKey(displayId, KeyEvent.KEYCODE_ENTER)
        }
    }

    private fun press(key: KeyPad.Key) {
        lost = false
        val f = field ?: return
        val id = displayId
        when (key.id) {
            KeyPad.SHIFT -> shift = KeyPad.nextShift(shift)
            KeyPad.PAGE -> symbols = !symbols
            KeyPad.HIDE -> return dismiss()
            KeyPad.DELETE -> {
                if (typed.isNotEmpty()) typed.setLength(typed.length - 1)
                send { it.injectKey(id, KeyEvent.KEYCODE_DEL) }
            }
            KeyPad.DONE -> {
                if (!f.enter) return dismiss()
                enter(id)
                return close()
            }
            else -> {
                write(if (shift > 0) key.id.uppercase().takeIf { it.length == 1 } ?: key.id else key.id)
                if (shift == 1) shift = 0
            }
        }
        pressed = key
        layout()
        main.removeCallbacks(unpress)
        main.postDelayed(unpress, PRESS_MS)
    }

    /** Scrive nel campo attivo; a tastiera chiusa niente, o i tasti finirebbero sui pulsanti dell'app. */
    fun write(s: String) {
        if (!isOpen) return
        val id = displayId
        typed.append(s)
        send { type(it, id, s) }
    }

    private val unpress = Runnable {
        pressed = null
        if (isOpen) render()
    }

    private fun send(action: (IOpenBoxService) -> Unit) {
        if (worker.isShutdown) return
        worker.execute {
            val s = ServiceBridge.service ?: return@execute
            runCatching { action(s) }.onFailure { Diag.log("Tastiera dell'auto: tasto non inviato (${it.javaClass.simpleName})") }
        }
    }

    /** Lettere che i tasti virtuali non hanno (€): si incollano, ma col telefono bloccato Android nega gli appunti. */
    private fun type(s: IOpenBoxService, displayId: Int, text: String) {
        if (s.typeText(displayId, text)) return
        if (keyguard?.isDeviceLocked == true) {
            main.post {
                if (typed.endsWith(text)) typed.setLength(typed.length - text.length)
                if (isOpen) render()
                notify(R.string.car_keyboard_locked)
            }
            return
        }
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", text))
        Thread.sleep(PASTE_MS)
        s.injectKey(displayId, KeyEvent.KEYCODE_PASTE)
    }

    // ---- misure e disegno ----

    /** [reserve]: pixel a destra lasciati alla barra dei comandi. */
    fun setSurface(width: Int, height: Int, dpi: Int, reserve: Int) {
        close() // superficie nuova: il compositore di prima non c'e' piu'
        this.width = width
        this.height = height
        scale = dpi / 160f
        setReserve(reserve)
    }

    fun setReserve(px: Int) {
        // Senza la barra sempre visibile resta la linguetta, che si prende un po' piu' in largo di come e' disegnata.
        reserve = maxOf(px, (TAB_DP * scale).toInt())
        if (isOpen) layout()
    }

    fun setVisibleArea(area: Rect) {
        val m = (height - area.bottom).coerceIn(0, height / 10)
        val before = span()
        this.area = Rect(area)
        if (m == margin && span() == before) return
        margin = m
        if (isOpen) layout()
    }

    private fun span() = KeyPad.span(width, reserve, area?.left ?: 0, area?.right ?: width)

    private fun rowHeight() = minOf(MAX_ROW_DP * scale, height * SHARE / (KeyPad.ROWS + ECHO))
    private fun top() = height - margin - rowHeight() * (KeyPad.ROWS + ECHO)

    private fun layout() {
        val lang = OpenBoxApp.instance.resources.configuration.locales[0].language
        val row = rowHeight()
        keys = KeyPad.layout(KeyPad.rows(lang, symbols), span().let { it.last - it.first }.toFloat(), row * ECHO, row)
        render()
    }

    private val bg = Paint().apply { color = 0xFF161A21.toInt() }
    private val keyBg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun render() {
        val span = span()
        val w = span.last - span.first
        val h = height - top().toInt()
        if (w <= 0 || h <= 0 || !isOpen) return
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
        val row = rowHeight()
        drawTyped(c, w, row * ECHO)
        val gap = 2 * scale
        for (k in keys) {
            keyBg.color = when {
                k.left == pressed?.left && k.top == pressed?.top -> 0xFF5A6675.toInt()
                k.id == KeyPad.DONE -> 0xFF2F7DE1.toInt()
                k.id == KeyPad.SHIFT && shift > 0 -> 0xFF4A5666.toInt()
                k.command -> 0xFF20262F.toInt()
                else -> 0xFF2C333D.toInt()
            }
            val r = RectF(k.left + gap, k.top + gap, k.right - gap, k.bottom - gap)
            c.drawRoundRect(r, 6 * scale, 6 * scale, keyBg)
            drawKey(c, k, r, row)
        }
        val night = CarTheme.nightFilter(context)
        val out = if (night == null) bmp else Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawBitmap(bmp, 0f, 0f, Paint().apply { colorFilter = night })
        }
        onRender(out, span.first, height - h)
    }

    /** Cio' che si e' scritto: se e' lungo si vede la fine. */
    private fun drawTyped(c: Canvas, w: Int, h: Float) {
        val x = 16 * scale
        text.textAlign = Paint.Align.LEFT
        text.textSize = h * 0.55f
        text.color = if (typed.isEmpty()) 0xFF9AA4B0.toInt() else WHITE
        val s = if (typed.isEmpty()) tr(R.string.car_keyboard_hint) else {
            val n = text.breakText(typed, 0, typed.length, false, w - 3 * x, null)
            typed.substring(typed.length - n)
        }
        c.drawText(s, x, h * 0.7f, text)
        if (lost) {
            text.textAlign = Paint.Align.RIGHT
            text.color = 0xFFFFB547.toInt()
            c.drawText(tr(R.string.car_keyboard_slower), w - x, h * 0.7f, text)
        }
        if (typed.isEmpty()) return
        val end = x + text.measureText(s) + 2 * scale
        line.strokeWidth = 1.5f * scale
        c.drawLine(end, h * 0.22f, end, h * 0.8f, line)
    }

    private fun drawKey(c: Canvas, k: KeyPad.Key, r: RectF, row: Float) {
        val label = when (k.id) {
            KeyPad.PAGE -> if (symbols) "abc" else "?!à"
            KeyPad.SHIFT, KeyPad.DELETE, KeyPad.HIDE, KeyPad.DONE, " " -> null
            else -> if (shift > 0) k.id.uppercase().takeIf { it.length == 1 } ?: k.id else k.id
        }
        val x = r.centerX()
        val y = r.centerY()
        if (label != null) {
            text.textAlign = Paint.Align.CENTER
            text.color = WHITE
            text.textSize = row * if (k.command) 0.42f else 0.55f
            c.drawText(label, x, y - (text.ascent() + text.descent()) / 2, text)
            return
        }
        val a = row * 0.2f
        line.strokeWidth = 2 * scale
        val p = Path()
        when (k.id) {
            " " -> { p.moveTo(r.left + 2 * a, y + a); p.lineTo(r.right - 2 * a, y + a) }
            KeyPad.DONE -> { p.moveTo(x - a, y); p.lineTo(x - a / 4, y + a * 0.75f); p.lineTo(x + a * 1.1f, y - a * 0.75f) }
            KeyPad.HIDE -> { p.moveTo(x - a, y - a / 2); p.lineTo(x, y + a / 2); p.lineTo(x + a, y - a / 2) }
            KeyPad.SHIFT -> {
                p.moveTo(x - a, y); p.lineTo(x, y - a); p.lineTo(x + a, y)
                p.moveTo(x, y - a); p.lineTo(x, y + a * 0.7f)
                if (shift == 2) { p.moveTo(x - a, y + a * 1.3f); p.lineTo(x + a, y + a * 1.3f) } // bloccate
            }
            KeyPad.DELETE -> {
                p.moveTo(x - a * 1.6f, y); p.lineTo(x - a * 0.6f, y - a); p.lineTo(x + a * 1.5f, y - a)
                p.lineTo(x + a * 1.5f, y + a); p.lineTo(x - a * 0.6f, y + a); p.close()
                p.moveTo(x, y - a * 0.45f); p.lineTo(x + a * 0.9f, y + a * 0.45f)
                p.moveTo(x + a * 0.9f, y - a * 0.45f); p.lineTo(x, y + a * 0.45f)
            }
        }
        c.drawPath(p, line)
    }

    private companion object {
        /** Attese fra un controllo e il successivo: molte app aprono la ricerca con un'animazione. */
        val WAITS = longArrayOf(350, 500, 700, 1000)
        const val PASTE_MS = 250L
        const val PRESS_MS = 150L
        const val WHITE = 0xFFFFFFFF.toInt()
        /** Righe alte al massimo cosi', e tutta la tastiera al massimo [SHARE] dello schermo. */
        const val MAX_ROW_DP = 56f
        const val SHARE = 0.56f
        /** Altezza della riga di cio' che si e' scritto, rispetto a una di tasti. */
        const val ECHO = 0.8f
        const val TAB_DP = 40f
    }
}
