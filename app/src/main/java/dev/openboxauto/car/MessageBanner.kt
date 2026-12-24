package dev.openboxauto.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import dev.openboxauto.Diag
import dev.openboxauto.MessageAlerts
import dev.openboxauto.NavInfo
import dev.openboxauto.R
import dev.openboxauto.cams.CamAhead
import dev.openboxauto.cams.SpeedCams
import dev.openboxauto.obd.ObdAlert
import dev.openboxauto.obd.ObdAlerts
import dev.openboxauto.smarthome.SmartHomeUi
import dev.openboxauto.tr

/**
 * Striscia degli avvisi (messaggi e OBD), in alto al centro dello schermo dell'auto, disegnata
 * dal compositore sopra i riquadri come la linguetta ([NavRail]): icona dell'app, mittente e
 * prime parole. Sparisce da sola dopo [SHOW_MS]; un tocco apre l'app nel riquadro attivo.
 *
 * Gli avvisi OBD ([ObdAlert]) usano la stessa striscia, un po' piu' alta e col valore in grande, nel
 * colore della gravita'; un tocco apre il cruscotto OBD. Uno alla volta: un messaggio non copre mai
 * un avviso dell'auto, aspetta che finisca; un avviso dell'auto passa davanti al messaggio.
 *
 * Gli autovelox ([CamAhead]) stanno in mezzo: davanti ai messaggi, dietro agli avvisi dell'auto, che
 * li interrompono subito. Gli avvisi di viaggio ([dev.openboxauto.drive.DriveAlerts]: ghiaccio...)
 * stanno dopo gli autovelox e prima dei messaggi, e mentre si naviga vanno in basso: in alto c'e' la
 * prossima manovra. La distanza si aggiorna ([move]); passata la postazione la striscia va via.
 *
 * Un messaggio puo' avere dei pulsanti ([buttonsFor]: Leggi, Rispondi) e al suo posto puo' starci il
 * pannello della risposta ([panel], [MessageVoice]), che resta finche' non lo si toglie: i messaggi nuovi
 * aspettano, avvisi e autovelox gli passano davanti e poi torna. Il pulsante vicino a casa ([home], [HomeStrip]) usa lo
 * stesso pannello: viene dopo la risposta che si sta dando e prima dei messaggi nuovi.
 *
 * In movimento ([moving]) niente testo: solo app e mittente. Prende solo i tocchi dentro la
 * striscia; tutto il resto va ai riquadri. Lavora in pixel della superficie dell'auto.
 */
class MessageBanner(
    private val context: Context,
    private val moving: () -> Boolean,
    /** Tocco sulla striscia: apre l'app del messaggio. */
    private val onOpen: (String) -> Unit,
    /** Tocco su un avviso OBD. */
    private val onOpenObd: (ObdAlert) -> Unit,
    /** Disegno nuovo: (bitmap, x, y) o null per toglierla. */
    private val onRender: (Bitmap?, Int, Int) -> Unit,
) {

    private val handler = Handler(Looper.getMainLooper())
    private val autoHide = Runnable { next() }

    private var width = 0
    private var height = 0
    private var scale = 1f
    private var reserveRight = 0
    private var visible: android.graphics.Rect? = null
    private var message: MessageAlerts.Message? = null
    private var alert: ObdAlert? = null
    /** Avvisi OBD in attesa, e l'ultimo messaggio arrivato mentre c'era un avviso OBD. */
    private val alerts = ArrayDeque<ObdAlert>()
    private var laterMessage: MessageAlerts.Message? = null
    /** Autovelox mostrato, e quello interrotto da un avviso OBD (torna se e' ancora davanti). */
    private var cam: CamAhead? = null
    private var laterCam: CamAhead? = null
    private val spot = BannerSpot()
    /** Seconda riga dell'avviso del carburante: il distributore a cui porta il tocco, null = nessuno. */
    var fuelDetail: String? = null
        set(v) { field = v; refresh() }

    /** Pulsante di un messaggio o del pannello, disegnato e toccato da [BannerButtons]. */
    class Button(val id: String, val label: String, val icon: Int = 0, val primary: Boolean = false)

    /** Pannello della risposta: a chi, cosa fare adesso e i pulsanti. [icon]: al posto di quella dell'app [pkg]. */
    class Panel(val pkg: String, val title: String, val detail: () -> String, val buttons: List<Button>, val icon: Int = 0)

    /** Pulsanti del messaggio mostrato (nessuno = la striscia di sempre). */
    var buttonsFor: (MessageAlerts.Message) -> List<Button> = { emptyList() }
    /** Pulsante toccato: l'id e il messaggio, null se era del pannello. */
    var onButton: (String, MessageAlerts.Message?) -> Unit = { _, _ -> }

    var panel: Panel? = null
        set(v) {
            if (field == null && v == null) return
            field = v
            when {
                alert != null || cam != null -> Unit // si vede quando finiscono
                v != null -> { handler.removeCallbacks(autoHide); message = null; render() }
                else -> later()
            }
        }

    /** Pulsante della domotica vicino a casa. Un messaggio che si sta leggendo ad alta voce finisce prima. */
    var home: Panel? = null
        set(v) {
            if (field == null && v == null) return
            field = v
            when {
                alert != null || cam != null || panel != null || (hold && message != null) -> Unit
                v != null -> {
                    handler.removeCallbacks(autoHide)
                    message?.let { laterMessage = it }
                    message = null
                    render()
                }
                else -> later()
            }
        }
    /** Tocco sulla striscia di [home]: l'id del pulsante, null se accanto. */
    var onHome: (String?) -> Unit = {}
    /** [home] disegnata adesso, e da quando i tocchi sono per lei: uno partito verso l'app sotto o un altro avviso no. */
    private var homeDrawn: Panel? = null
    private var homeFrom = 0L

    /** Il messaggio mostrato resta fermo (si sta leggendo) finche' [hold] e' vero, poi ancora un po'. */
    var hold = false
        set(v) {
            if (field == v) return
            field = v
            if (message == null) return
            handler.removeCallbacks(autoHide)
            if (!v) handler.postDelayed(autoHide, SHOW_BUTTONS_MS)
            render()
        }

    private val drawer = BannerButtons(context)

    private fun px(dp: Float) = dp * scale

    /** Nuova superficie dell'auto; [reserve]: pixel a destra occupati dal dock. */
    fun setSurface(width: Int, height: Int, dpi: Int, reserve: Int) {
        this.width = width
        this.height = height
        this.scale = dpi / 160f
        this.reserveRight = reserve
        render()
    }

    /**
     * Parte della superficie che Android Auto mostra davvero (con la sua scheda della musica a
     * fianco e' solo la colonna di sinistra): la striscia ci sta dentro.
     */
    fun setVisibleArea(area: android.graphics.Rect) {
        if (area == visible) return
        visible = android.graphics.Rect(area)
        render()
    }

    /** Dock acceso o spento: la striscia si centra di nuovo sulle app. */
    fun setReserve(reserve: Int) {
        if (reserve == reserveRight) return
        reserveRight = reserve
        render()
    }

    /** Cosa si vede adesso (per i test). */
    internal val shown: Any? get() = alert ?: cam ?: panel ?: message ?: home

    fun show(msg: MessageAlerts.Message) {
        if (alert != null || cam != null || panel != null || home != null || (hold && message != null)) {
            laterMessage = msg
            return
        }
        message = msg
        display(if (buttonsFor(msg).isEmpty()) SHOW_MS else SHOW_BUTTONS_MS)
    }

    /**
     * Avviso OBD: subito, o dopo quello che si sta leggendo. Uno grave non aspetta: passa davanti
     * a uno che non lo e', che torna dopo.
     */
    fun show(a: ObdAlert) {
        val shown = alert
        if (shown == null && cam != null && !a.kind.car) return enqueue(a) // l'autovelox si avvicina: prima lui
        if (shown != null) {
            if (!a.kind.car || a.kind.rank <= shown.kind.rank) return enqueue(a)
            alerts.addFirst(shown)
        }
        message?.let { laterMessage = it }
        message = null
        cam?.let { laterCam = it }
        cam = null
        alert = a
        display(if (a.kind.severe) SHOW_SEVERE_MS else SHOW_ALERT_MS)
    }

    private fun enqueue(a: ObdAlert) {
        alerts.removeAll { it.kind == a.kind }
        alerts.add(alerts.indexOfFirst { it.kind.rank < a.kind.rank }.takeIf { it >= 0 } ?: alerts.size, a)
    }

    /** Autovelox vicino: aspetta un avviso dell'auto, passa davanti a un avviso di viaggio e a un messaggio. */
    fun show(a: CamAhead) {
        val shown = alert
        if (shown != null) {
            if (shown.kind.car) {
                laterCam = a
                return
            }
            alerts.addFirst(shown)
            alert = null
        }
        message?.let { laterMessage = it }
        message = null
        cam = a
        display(SHOW_CAM_MS)
    }

    /** Distanza nuova dell'autovelox; null = passato, o non si sa piu' dov'e'. */
    fun move(a: CamAhead?) {
        if (laterCam != null) laterCam = a
        if (cam == null) return
        if (a == null) return next()
        cam = a
        render()
    }

    private fun display(ms: Long) {
        handler.removeCallbacks(autoHide)
        handler.postDelayed(autoHide, ms)
        spot.forget()
        render()
    }

    /** Finito questo avviso: il prossimo in attesa, o via la striscia. */
    internal fun next() {
        handler.removeCallbacks(autoHide)
        if (message == null && alert == null && cam == null) return
        if (alert == null && cam == null && hold) return // si sta ancora leggendo
        message = null
        alert = null
        cam = null
        if (alerts.firstOrNull()?.kind?.car == true) return show(alerts.removeFirst())
        laterCam?.let { laterCam = null; return show(it) }
        alerts.removeFirstOrNull()?.let { return show(it) }
        later()
    }

    /** Dopo avvisi e autovelox: il pannello della risposta o di [home], se no il messaggio in attesa, se no niente. */
    private fun later() {
        homeDrawn = null
        if (panel != null || home != null) return render()
        laterMessage?.let { laterMessage = null; return show(it) }
        spot.forget()
        onRender(null, 0, 0)
    }

    /** Auto partita o fermata, o lingua cambiata: si ridisegna se c'e' un avviso. */
    fun refresh() {
        if (message != null || alert != null || cam != null || panel != null || home != null) render()
    }

    /** Tocco sullo schermo dell'auto: true se era sulla striscia (non va alle app). */
    fun onClick(x: Float, y: Float): Boolean {
        val msg = message
        val obd = alert
        if (msg == null && obd == null && cam == null && panel == null && home == null) return false
        // Un po' di margine: in auto si tocca al volo.
        val (bx, by) = spot.local(x, y, px(6f), android.os.SystemClock.uptimeMillis()) ?: return false
        if (cam != null) { // niente da aprire: si toglie e basta
            next()
            return true
        }
        if (obd == null && msg == null && panel == null) {
            if (homeDrawn != null && android.os.SystemClock.uptimeMillis() >= homeFrom) onHome(drawer.hit(bx, by))
            return true
        }
        if (obd == null) {
            val id = drawer.hit(bx, by)
            if (id != null) {
                Diag.log("Striscia del messaggio: $id")
                onButton(id, msg)
                return true
            }
            if (msg == null) return true // il resto del pannello non fa niente
        }
        if (msg != null) Diag.log("Avviso del messaggio toccato: apro ${msg.pkg}")
        else {
            Diag.log("Avviso OBD toccato (${obd?.kind})")
            if (obd?.kind?.car == true) alerts.removeAll { it.kind.car } // il cruscotto li mostra tutti
        }
        hold = false
        next()
        if (msg != null) onOpen(msg.pkg) else if (obd != null) onOpenObd(obd)
        return true
    }

    fun release() {
        handler.removeCallbacks(autoHide)
        message = null
        alert = null
        alerts.clear()
        laterMessage = null
        cam = null
        laterCam = null
        panel = null
        home = null
        hold = false
    }

    // ---- disegno ----

    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF21A1F27.toInt() }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x33FFFFFF
        style = Paint.Style.STROKE
    }
    private val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3D8BFF.toInt() }
    private val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        typeface = Typeface.DEFAULT_BOLD
    }
    private val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFC8D0DA.toInt() }
    private val big = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }
    private val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8A94A2.toInt() }

    private fun render() {
        val msg = message
        val obd = alert
        val cam = cam
        val panel = (panel ?: home.takeIf { msg == null }).takeIf { obd == null && cam == null }
        if (msg == null && obd == null && cam == null && panel == null) return
        if (width == 0 || height == 0) return
        val v = visible
        val isHome = panel != null && panel === home
        if (isHome && panel !== homeDrawn) {
            homeFrom = android.os.SystemClock.uptimeMillis() + if (homeDrawn == null) BannerSpot.KEEP_MS else HOME_NEXT_MS
            if (homeDrawn == null) spot.forget()
        }
        homeDrawn = panel.takeIf { isHome }
        val left = (v?.left ?: 0).coerceIn(0, width - 1)
        val right = minOf(v?.right ?: width, width - reserveRight).coerceAtLeast(left + 1)
        val top = (v?.top ?: 0).coerceIn(0, height - 1)
        val area = right - left
        // Larga quanto basta, centrata sulle app: lascia liberi gli angoli (pulsante di Android
        // Auto in alto a destra, linguetta sul bordo).
        val buttons = panel?.buttons ?: if (msg != null && obd == null && cam == null) buttonsFor(msg) else emptyList()
        val w = minOf(px(if (buttons.isEmpty()) 440f else 560f), area - px(32f)).toInt().coerceAtLeast(1)
        // Pulsanti accanto al testo se ci sta un nome, se no in una fila sotto; quelli del pannello sempre sotto.
        val beside = (panel == null || isHome) && buttons.isNotEmpty() && w - px(58f) - buttons.size * px(BESIDE_DP) >= px(130f)
        val line = px(if (msg == null && panel == null) 70f else if (buttons.isEmpty()) 58f else 64f).toInt()
        val h = line + if (buttons.isEmpty() || beside) 0 else px(56f).toInt()
        val x = left + (area - w) / 2
        // Navigando la manovra sta in alto: un avviso di viaggio e il pulsante di casa non la coprono, vanno in basso.
        val low = (isHome || (obd != null && !obd.kind.car)) && (NavInfo.current != null || NavInfo.wazeOpen)
        val y = if (low) ((v?.bottom ?: height).coerceIn(top + 1, height) - h - px(8f)).toInt().coerceAtLeast(top) else top + px(8f).toInt()
        spot.place(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), android.os.SystemClock.uptimeMillis())

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        drawer.clear()
        if (panel != null || buttons.isNotEmpty()) {
            box(c, w, h)
            val textW = if (beside) w - (buttons.size * px(BESIDE_DP)).toInt() else w
            if (panel != null) drawText(c, panel.pkg, panel.title, panel.detail(), null, textW, line, panel.icon)
            else if (msg != null) drawMessage(c, msg, textW, line)
            val area = if (beside) RectF(textW.toFloat(), 0f, w - px(6f), h.toFloat())
                else RectF(px(8f), line.toFloat() - px(2f), w - px(8f), h - px(6f))
            drawer.draw(c, area, buttons, scale, beside)
        } else if (obd != null) drawObd(c, obd, w.toFloat(), h.toFloat())
        else if (cam != null) drawCam(c, cam, w.toFloat(), h.toFloat()) else if (msg != null) { box(c, w, h); drawMessage(c, msg, w, h) }
        onRender(bmp, x, y)
    }

    /**
     * Avviso OBD: bordo e icona nel colore della gravita', cosa e' successo a sinistra, il valore
     * in grande a destra. Uguale da fermi e in movimento: poche parole e un numero.
     */
    private fun drawObd(c: Canvas, a: ObdAlert, w: Float, h: Float) {
        drawAlert(c, w, h, if (a.kind.severe) SEVERE else NOTICE, ObdAlerts.icon(a), null,
            ObdAlerts.title(a), fuelDetail?.takeIf { a.kind == dev.openboxauto.obd.ObdAlertKind.FUEL } ?: ObdAlerts.detail(a), ObdAlerts.value(a))
    }

    /** Autovelox: il cartello del limite al posto dell'icona, se OpenStreetMap lo dice, e la distanza. */
    private fun drawCam(c: Canvas, a: CamAhead, w: Float, h: Float) =
        drawAlert(c, w, h, NOTICE, R.drawable.ic_speedcam, a.cam.limit?.value?.toString(),
            SpeedCams.title(a), SpeedCams.detail(a), SpeedCams.distance(a.meters))

    private fun drawAlert(c: Canvas, w: Float, h: Float, color: Int, icon: Int, sign: String?, name: String, detail: String, value: String) {
        val r = px(16f)
        c.drawRoundRect(RectF(0f, 0f, w, h), r, r, bg)
        accent.color = (color and 0x00FFFFFF) or 0x2E000000
        c.drawRoundRect(RectF(0f, 0f, w, h), r, r, accent)
        val stroke = px(2f)
        border.strokeWidth = stroke
        border.color = color
        c.drawRoundRect(RectF(stroke / 2, stroke / 2, w - stroke / 2, h - stroke / 2), r, r, border)
        // Icona scura su un cerchio pieno: si riconosce il colore anche con la coda dell'occhio.
        val pad = px(14f)
        val d = px(42f)
        if (sign != null) drawSign(c, pad + d / 2, h / 2, d / 2, sign) else {
            accent.color = color
            c.drawCircle(pad + d / 2, h / 2, d / 2, accent)
            context.getDrawable(icon)?.mutate()?.apply {
                setTint(0xFF14181E.toInt())
                val s = d * 0.31f
                setBounds((pad + d / 2 - s).toInt(), (h / 2 - s).toInt(), (pad + d / 2 + s).toInt(), (h / 2 + s).toInt())
                draw(c)
            }
        }
        val tx = pad + d + px(13f)
        big.textSize = px(26f)
        val valueW = big.measureText(value)
        if (value.isNotEmpty()) c.drawText(value, w - pad - valueW, h / 2 - (big.ascent() + big.descent()) / 2, big)
        val room = w - tx - pad - if (value.isEmpty()) 0f else valueW + px(12f)
        // Le lingue lunghe e lo schermo diviso: prima si rimpicciolisce, poi si taglia.
        title.textSize = px(19f)
        val tw = title.measureText(name)
        if (tw > room) title.textSize = (title.textSize * room / tw * 0.97f).coerceAtLeast(px(14f))
        c.drawText(ellipsize(name, title, room), tx, h / 2 - px(3f), title)
        body.textSize = px(13f)
        c.drawText(ellipsize(detail, body, room), tx, h / 2 + px(17f), body)
    }

    /** Cartello del limite: bianco, bordo rosso, numero nero. */
    private fun drawSign(c: Canvas, x: Float, y: Float, r: Float, number: String) {
        accent.color = 0xFFD8232A.toInt()
        c.drawCircle(x, y, r, accent)
        accent.color = 0xFFFFFFFF.toInt()
        c.drawCircle(x, y, r * 0.78f, accent)
        big.color = 0xFF14181E.toInt()
        big.textSize = r * if (number.length > 2) 0.82f else 1.05f
        c.drawText(number, x - big.measureText(number) / 2, y - (big.ascent() + big.descent()) / 2, big)
        big.color = 0xFFFFFFFF.toInt()
    }

    /** Fondo della striscia dei messaggi, col filo azzurro in basso: e' un avviso, non una parte dell'app. */
    private fun box(c: Canvas, w: Int, h: Int) {
        accent.color = 0xFF3D8BFF.toInt()
        border.color = 0x33FFFFFF
        val r = px(14f)
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, bg)
        border.strokeWidth = px(1f)
        c.drawRoundRect(RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f), r, r, border)
        c.drawRoundRect(RectF(w * 0.35f, h - px(3f), w * 0.65f, h - px(1f)), px(1f), px(1f), accent)
    }

    private fun drawMessage(c: Canvas, msg: MessageAlerts.Message, w: Int, h: Int) {
        val pm = context.packageManager
        val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(msg.pkg, 0)).toString() }
            .getOrDefault(msg.pkg)
        // In movimento: solo app e mittente, nessuna parola del messaggio.
        if (moving()) drawText(c, msg.pkg, msg.sender, tr(R.string.msg_banner_driving, label), null, w, h)
        else drawText(c, msg.pkg, msg.sender, msg.text.ifEmpty { tr(R.string.msg_banner_new) }, label, w, h)
    }

    /** Icona dell'app [pkg], una riga in grassetto, una sotto; [label] piccolo a destra della prima. */
    private fun drawText(c: Canvas, pkg: String, name: String, detail: String, label: String?, w: Int, h: Int, iconRes: Int = 0) {
        val pm = context.packageManager
        // Icona dell'app a sinistra.
        val icon = px(34f).toInt()
        val pad = px(12f)
        // App non installata (o icona illeggibile): la nuvoletta dei messaggi.
        val appIcon = (if (iconRes != 0) context.getDrawable(iconRes)?.mutate()?.apply { setTint(SmartHomeUi.ACCENT) }
            else runCatching { pm.getApplicationIcon(pkg) }.getOrNull())
            ?: context.getDrawable(R.drawable.ic_message)?.mutate()?.apply { setTint(0xFF3D8BFF.toInt()) }
        appIcon?.let { d ->
            val iy = (h - icon) / 2
            d.setBounds(pad.toInt(), iy, pad.toInt() + icon, iy + icon)
            d.draw(c)
        }
        val tx = pad + icon + px(12f)
        val room = w - tx - pad

        // Riga 1: mittente; a destra, piccolo, il nome dell'app (fermi) o niente.
        title.textSize = px(15f)
        body.textSize = px(13f)
        small.textSize = px(11f)
        val line1Y = h / 2f - px(4f)
        val line2Y = h / 2f + px(15f)
        if (label == null) c.drawText(ellipsize(name, title, room), tx, line1Y, title) else {
            val appW = small.measureText(label).coerceAtMost(room * 0.35f)
            val appLabel = ellipsize(label, small, appW)
            c.drawText(ellipsize(name, title, room - small.measureText(appLabel) - px(10f)), tx, line1Y, title)
            c.drawText(appLabel, w - pad - small.measureText(appLabel), line1Y, small)
        }
        c.drawText(ellipsize(detail, body, room), tx, line2Y, body)
    }

    private fun ellipsize(s: String, paint: TextPaint, room: Float): String =
        TextUtils.ellipsize(s, paint, room.coerceAtLeast(1f), TextUtils.TruncateAt.END).toString()

    companion object {
        /** Quanto resta l'avviso: abbastanza per leggerlo con un'occhiata, poi sparisce. */
        const val SHOW_MS = 7_000L
        /** Con Leggi e Rispondi serve il tempo di decidere. */
        const val SHOW_BUTTONS_MS = 12_000L
        /** Larghezza di un pulsante accanto al testo. */
        private const val BESIDE_DP = 76f
        /** Da un passo all'altro di [home] (conferma): il secondo di due tocchi veloci non conta. */
        private const val HOME_NEXT_MS = 500L
        const val SHOW_ALERT_MS = 9_000L
        const val SHOW_CAM_MS = 12_000L
        const val SHOW_SEVERE_MS = 14_000L
        private const val SEVERE = 0xFFFF5A4E.toInt()
        private const val NOTICE = 0xFFFFB547.toInt()
    }
}
