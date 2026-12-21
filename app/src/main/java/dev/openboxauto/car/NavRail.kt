package dev.openboxauto.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import dev.openboxauto.Diag
import dev.openboxauto.R

/**
 * Linguetta dei comandi sul bordo destro dello schermo dell'auto, disegnata dal compositore
 * sopra i riquadri. Chiusa e' una piccola maniglia; toccandola si apre una barra verticale con
 * Home, App/Widget, Indietro, Dividi/Intero e Voce. Si richiude toccando fuori, dopo un comando
 * o da sola dopo qualche secondo.
 *
 * Sostituisce i pulsanti grandi di Android Auto, che coprivano la parte alta delle app.
 * Lavora in pixel della superficie dell'auto; le misure seguono i dpi dello schermo.
 */
class NavRail(
    private val context: Context,
    private val actions: Actions,
    /** Disegno nuovo pronto: (bitmap della striscia destra, x sullo schermo). */
    private val onRender: (Bitmap, Int) -> Unit,
) {

    interface Actions {
        fun home()
        fun other()          // la schermata "altra" rispetto alla Home: App o Widget
        fun back()
        fun toggleSplit()
        fun voice()
        val isSplit: Boolean
        /** Etichetta del pulsante [other]: "App" se la Home sono i widget, altrimenti "Widget". */
        val otherIsApps: Boolean
    }

    private class Item(val id: String, val icon: Int, val label: String)

    private val handler = Handler(Looper.getMainLooper())
    private val autoClose = Runnable { setOpen(false) }

    private var width = 0
    private var height = 0
    private var scale = 1f
    private var top = 0
    private var open = false
    private var items: List<Item> = emptyList()
    private var itemRects: List<RectF> = emptyList()

    private fun px(dp: Float) = dp * scale

    private val railW get() = px(72f).toInt()
    private val tabW get() = px(24f).toInt()
    private val tabH get() = px(72f).toInt()

    /** Nuova superficie o nuova area libera (sotto i pulsanti di Android Auto). */
    fun setSurface(width: Int, height: Int, dpi: Int, top: Int = this.top) {
        this.width = width
        this.height = height
        this.scale = dpi / 160f
        this.top = top.coerceIn(0, height / 3)
        render()
    }

    fun setTop(top: Int) {
        if (width == 0) { this.top = top; return }
        setSurface(width, height, (scale * 160).toInt(), top)
    }

    /** Ridisegna (per esempio cambiate le etichette Dividi/Intero). */
    fun refresh() = render()

    /**
     * Tocco sullo schermo dell'auto. Restituisce true se e' della linguetta (non va alle app).
     */
    fun onClick(x: Float, y: Float): Boolean {
        if (width == 0) return false
        if (!open) {
            val cy = tabCenterY()
            // Area di presa piu' larga della maniglia disegnata: in auto si tocca al volo.
            val hit = x >= width - tabW - px(16f) && y in (cy - tabH / 2 - px(12f))..(cy + tabH / 2 + px(12f))
            if (hit) setOpen(true)
            return hit
        }
        val local = x - (width - railW)
        val i = itemRects.indexOfFirst { local >= 0 && y >= it.top && y < it.bottom }
        if (i < 0) {
            // Fuori dalla barra: la chiude e basta.
            setOpen(false)
            return true
        }
        Diag.log("Linguetta: ${items[i].id}")
        when (items[i].id) {
            "close" -> setOpen(false)
            "home" -> { actions.home(); setOpen(false) }
            "other" -> { actions.other(); setOpen(false) }
            "back" -> { actions.back(); restartTimer() } // si puo' premere piu' volte di fila
            "split" -> { actions.toggleSplit(); setOpen(false) }
            "voice" -> { actions.voice(); setOpen(false) }
        }
        return true
    }

    fun setOpen(on: Boolean) {
        handler.removeCallbacks(autoClose)
        if (open == on) { if (on) restartTimer(); return }
        open = on
        Diag.log(if (on) "Linguetta aperta" else "Linguetta chiusa")
        if (on) restartTimer()
        render()
    }

    private fun restartTimer() {
        handler.removeCallbacks(autoClose)
        handler.postDelayed(autoClose, AUTO_CLOSE_MS)
    }

    private fun tabCenterY() = (top + height) / 2f

    // ---- disegno ----

    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6161A21.toInt() }
    private val tabBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC2A2F36.toInt() }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFC8D0DA.toInt()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT
    }
    private val sep = Paint().apply { color = 0x22FFFFFF }

    private fun render() {
        if (width == 0 || height == 0) return
        val w = railW
        val bmp = Bitmap.createBitmap(w, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        if (open) drawRail(c, w) else drawTab(c, w)
        onRender(bmp, width - w)
    }

    private fun drawTab(c: Canvas, w: Int) {
        val cy = tabCenterY()
        val r = px(12f)
        val rect = RectF((w - tabW).toFloat(), cy - tabH / 2, w + r, cy + tabH / 2)
        c.drawRoundRect(rect, r, r, tabBg)
        // Freccia "<": apre verso sinistra
        stroke.strokeWidth = px(3f)
        val cx = w - tabW / 2f
        val a = px(6f)
        val p = Path().apply {
            moveTo(cx + a / 2, cy - a)
            lineTo(cx - a / 2, cy)
            lineTo(cx + a / 2, cy + a)
        }
        c.drawPath(p, stroke)
        itemRects = emptyList()
    }

    private fun drawRail(c: Canvas, w: Int) {
        items = listOf(
            Item("close", 0, ""),
            Item("home", R.drawable.ic_home, "Home"),
            if (actions.otherIsApps) Item("other", R.drawable.ic_apps, "App")
            else Item("other", R.drawable.ic_widgets, "Widget"),
            Item("back", R.drawable.ic_back, "Indietro"),
            if (actions.isSplit) Item("split", R.drawable.ic_fullscreen, "Intero")
            else Item("split", R.drawable.ic_split, "Dividi"),
            Item("voice", R.drawable.ic_mic, "Voce"),
        )
        val y0 = top + px(4f)
        val y1 = height - px(4f)
        val r = px(16f)
        c.drawRoundRect(RectF(0f, y0, w + r, y1), r, r, bg)

        val closeH = px(26f)
        val each = ((y1 - y0 - closeH) / (items.size - 1)).coerceAtMost(px(68f))
        val rects = mutableListOf<RectF>()
        var y = y0
        rects.add(RectF(0f, y, w.toFloat(), y + closeH))
        // Freccia ">" in alto: chiude
        stroke.strokeWidth = px(2.5f)
        val a = px(5f)
        val cx = w / 2f
        val cy = y + closeH / 2
        c.drawPath(Path().apply {
            moveTo(cx - a / 2, cy - a); lineTo(cx + a / 2, cy); lineTo(cx - a / 2, cy + a)
        }, stroke)
        y += closeH

        text.textSize = px(11f)
        val icon = px(26f).toInt()
        for (item in items.drop(1)) {
            val rect = RectF(0f, y, w.toFloat(), y + each)
            rects.add(rect)
            c.drawRect(px(12f), y, w - px(12f), y + 1, sep)
            val labelH = text.textSize + px(4f)
            val iy = (y + (each - icon - labelH) / 2).toInt()
            context.getDrawable(item.icon)?.mutate()?.let { d ->
                d.setBounds(((w - icon) / 2), iy, ((w + icon) / 2), iy + icon)
                d.setTint(0xFFFFFFFF.toInt())
                d.draw(c)
            }
            c.drawText(item.label, w / 2f, iy + icon + px(3f) + text.textSize, text)
            y += each
        }
        itemRects = rects
    }

    fun release() {
        handler.removeCallbacks(autoClose)
    }

    companion object {
        private const val AUTO_CLOSE_MS = 6000L
    }
}
