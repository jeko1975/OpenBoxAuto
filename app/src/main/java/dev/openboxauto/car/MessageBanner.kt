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
import dev.openboxauto.R
import dev.openboxauto.tr

/**
 * Striscia dell'avviso di un messaggio, in alto al centro dello schermo dell'auto, disegnata
 * dal compositore sopra i riquadri come la linguetta ([NavRail]): icona dell'app, mittente e
 * prime parole. Sparisce da sola dopo [SHOW_MS]; un tocco apre l'app nel riquadro attivo.
 *
 * In movimento ([moving]) niente testo: solo app e mittente. Prende solo i tocchi dentro la
 * striscia; tutto il resto va ai riquadri. Lavora in pixel della superficie dell'auto.
 */
class MessageBanner(
    private val context: Context,
    private val moving: () -> Boolean,
    /** Tocco sulla striscia: apre l'app del messaggio. */
    private val onOpen: (String) -> Unit,
    /** Disegno nuovo: (bitmap, x, y) o null per toglierla. */
    private val onRender: (Bitmap?, Int, Int) -> Unit,
) {

    private val handler = Handler(Looper.getMainLooper())
    private val autoHide = Runnable { hide() }

    private var width = 0
    private var height = 0
    private var scale = 1f
    private var reserveRight = 0
    private var visible: android.graphics.Rect? = null
    private var message: MessageAlerts.Message? = null
    private var rect = RectF()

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

    fun show(msg: MessageAlerts.Message) {
        message = msg
        handler.removeCallbacks(autoHide)
        handler.postDelayed(autoHide, SHOW_MS)
        render()
    }

    fun hide() {
        handler.removeCallbacks(autoHide)
        if (message == null) return
        message = null
        onRender(null, 0, 0)
    }

    /** Auto partita o fermata, o lingua cambiata: si ridisegna se c'e' un avviso. */
    fun refresh() {
        if (message != null) render()
    }

    /** Tocco sullo schermo dell'auto: true se era sulla striscia (non va alle app). */
    fun onClick(x: Float, y: Float): Boolean {
        val msg = message ?: return false
        // Un po' di margine: in auto si tocca al volo.
        val m = px(6f)
        if (x < rect.left - m || x > rect.right + m || y < rect.top - m || y > rect.bottom + m) return false
        Diag.log("Avviso del messaggio toccato: apro ${msg.pkg}")
        hide()
        onOpen(msg.pkg)
        return true
    }

    fun release() {
        handler.removeCallbacks(autoHide)
        message = null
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
    private val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8A94A2.toInt() }

    private fun render() {
        val msg = message ?: return
        if (width == 0 || height == 0) return
        val v = visible
        val left = (v?.left ?: 0).coerceIn(0, width - 1)
        val right = minOf(v?.right ?: width, width - reserveRight).coerceAtLeast(left + 1)
        val top = (v?.top ?: 0).coerceIn(0, height - 1)
        val area = right - left
        // Larga quanto basta, centrata sulle app: lascia liberi gli angoli (pulsante di Android
        // Auto in alto a destra, linguetta sul bordo).
        val w = minOf(px(440f), area - px(32f)).toInt().coerceAtLeast(1)
        val h = px(58f).toInt()
        val x = left + (area - w) / 2
        val y = top + px(8f).toInt()
        rect = RectF(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat())

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val r = px(14f)
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, bg)
        border.strokeWidth = px(1f)
        c.drawRoundRect(RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f), r, r, border)

        val pm = context.packageManager
        val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(msg.pkg, 0)).toString() }
            .getOrDefault(msg.pkg)
        // Icona dell'app a sinistra.
        val icon = px(34f).toInt()
        val pad = px(12f)
        // App non installata (o icona illeggibile): la nuvoletta dei messaggi.
        val appIcon = runCatching { pm.getApplicationIcon(msg.pkg) }.getOrNull()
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
        val driving = moving()
        val line1Y = h / 2f - px(4f)
        val line2Y = h / 2f + px(15f)
        if (driving) {
            // In movimento: solo app e mittente, nessuna parola del messaggio.
            c.drawText(ellipsize(msg.sender, title, room), tx, line1Y, title)
            c.drawText(ellipsize(tr(R.string.msg_banner_driving, label), body, room), tx, line2Y, body)
        } else {
            val appW = small.measureText(label).coerceAtMost(room * 0.35f)
            val appLabel = ellipsize(label, small, appW)
            c.drawText(ellipsize(msg.sender, title, room - small.measureText(appLabel) - px(10f)), tx, line1Y, title)
            c.drawText(appLabel, w - pad - small.measureText(appLabel), line1Y, small)
            val text = msg.text.ifEmpty { tr(R.string.msg_banner_new) }
            c.drawText(ellipsize(text, body, room), tx, line2Y, body)
        }
        // Filo azzurro in basso: si vede che e' un avviso e non una parte dell'app.
        c.drawRoundRect(RectF(w * 0.35f, h - px(3f), w * 0.65f, h - px(1f)), px(1f), px(1f), accent)
        onRender(bmp, x, y)
    }

    private fun ellipsize(s: String, paint: TextPaint, room: Float): String =
        TextUtils.ellipsize(s, paint, room.coerceAtLeast(1f), TextUtils.TruncateAt.END).toString()

    companion object {
        /** Quanto resta l'avviso: abbastanza per leggerlo con un'occhiata, poi sparisce. */
        const val SHOW_MS = 7_000L
    }
}
