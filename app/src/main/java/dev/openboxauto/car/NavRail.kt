package dev.openboxauto.car

import dev.openboxauto.tr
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
 * Home, App/Widget, Indietro, Dividi/Intero e Voce (e il rapporto con lo schermo diviso).
 * Si richiude toccando fuori, dopo un comando o da sola dopo qualche secondo.
 *
 * In modalita' dock ([setDock], scelta sul telefono) e' invece una colonna stretta sempre
 * visibile con gli stessi pulsanti, in stile Ottocast: non copre le app, perche' il compositore
 * le stringe per lasciarle il posto ([dockWidth]). I suoi pulsanti sono sempre gli stessi, allo stesso
 * posto: quelli che non servono sono spenti, non tolti ([commands]).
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
        /** Modifica del cruscotto (accende/spegne). */
        fun edit()
        /** null: niente voce Modifica (il riquadro non mostra i widget); true: in modifica. */
        val editState: Boolean?
        /** Rapporto fisso successivo dello schermo diviso (5:5 → 7:3 → 3:7). */
        fun nextRatio()
        val isSplit: Boolean
        /** Etichetta del pulsante [other]: "App" sopra i widget, "Widget" sopra la griglia. */
        val otherIsApps: Boolean
        /** Quota del riquadro di sinistra (0.5 = 5:5), per l'etichetta del pulsante. */
        val ratio: Float
    }

    /** [on] falso: al suo posto ma spento (dock), non fa niente. */
    internal data class Item(val id: String, val icon: Int, val label: String, val on: Boolean = true)

    /** Tutto quello che si vede: se non cambia non si ridisegna. */
    private data class Look(val items: List<Item>, val ratio: Float, val dock: Boolean, val open: Boolean, val night: Boolean)
    private var shown: Look? = null

    private val handler = Handler(Looper.getMainLooper())
    private val autoClose = Runnable { setOpen(false) }

    /** Giorno/notte cambiato: si ridisegna coi colori nuovi (riferimento forte: le preferenze lo tengono debole). */
    private val nightListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (CarTheme.isBackgroundKey(key)) handler.post { render() }
    }
    init { dev.openboxauto.LauncherPrefs.prefs(context).registerOnSharedPreferenceChangeListener(nightListener) }

    private var width = 0
    private var height = 0
    /** Pixel coperti a destra da un'altra app di Android Auto, e il bordo che pero' si intravede ancora. */
    private var hidden = 0
    private var bleed = 0
    private val right get() = width - hidden
    private var dpi = 160
    private var scale = 1f
    private var top = 0
    private var open = false
    private var dock = false
    private var items: List<Item> = emptyList()
    private var itemRects: List<RectF> = emptyList()

    private fun px(dp: Float) = dp * scale

    private val railW get() = px(72f).toInt()
    private val tabW get() = px(24f).toInt()
    private val tabH get() = px(72f).toInt()
    private val dockW get() = dockWidth(dpi) // la stessa che il compositore lascia libera

    /** Nuova superficie o nuova area libera (sotto i pulsanti di Android Auto). */
    fun setSurface(width: Int, height: Int, dpi: Int, top: Int = this.top) {
        this.width = width
        this.height = height
        this.dpi = dpi
        this.scale = dpi / 160f
        this.top = top.coerceIn(0, height / 3)
        shown = null // misure o compositore nuovi: si ridisegna comunque
        render()
    }

    fun setTop(top: Int) {
        if (width == 0) { this.top = top; return }
        setSurface(width, height, dpi, top)
    }

    /** Android Auto affianca un'altra app e copre [px] pixel a destra: i comandi si spostano nella parte che si vede. */
    fun setHidden(px: Int) {
        if (hidden == px) return
        hidden = px
        bleed = minOf(px, px(EDGE_DP).toInt())
        shown = null
        render()
    }

    /** Dock sempre visibile (true) o linguetta (false). */
    fun setDock(on: Boolean) {
        if (dock == on) return
        dock = on
        handler.removeCallbacks(autoClose)
        open = false
        Diag.log(if (on) "Comandi: dock sempre visibile" else "Comandi: linguetta")
        render()
    }

    /** Ridisegna se qualcosa e' cambiato (per esempio le etichette Dividi/Intero o il rapporto). */
    fun refresh() = render()

    /**
     * Tocco sullo schermo dell'auto. Restituisce true se e' della linguetta o del dock
     * (non va alle app).
     */
    fun onClick(x: Float, y: Float): Boolean {
        if (width == 0) return false
        if (dock) {
            if (x < right - dockW) return false
            val i = itemRects.indexOfFirst { y >= it.top && y < it.bottom }
            if (i >= 0 && items[i].on) {
                Diag.log("Dock: ${items[i].id}")
                perform(items[i].id)
            }
            return true // anche fra un pulsante e l'altro: il dock non passa tocchi alle app
        }
        if (!open) {
            val cy = tabCenterY()
            // Area di presa piu' larga della maniglia disegnata: in auto si tocca al volo.
            val hit = x >= right - tabW - px(16f) && y in (cy - tabH / 2 - px(12f))..(cy + tabH / 2 + px(12f))
            if (hit) setOpen(true)
            return hit
        }
        val local = x - (right - railW)
        val i = itemRects.indexOfFirst { local >= 0 && y >= it.top && y < it.bottom }
        if (i < 0) {
            // Fuori dalla barra: la chiude e basta.
            setOpen(false)
            return true
        }
        Diag.log("Linguetta: ${items[i].id}")
        perform(items[i].id)
        return true
    }

    /** Esegue il comando; nella linguetta decide anche se richiuderla. */
    private fun perform(id: String) {
        val close = !dock
        when (id) {
            "close" -> setOpen(false)
            "home" -> { actions.home(); if (close) setOpen(false) }
            "other" -> { actions.other(); if (close) setOpen(false) }
            "back" -> { actions.back(); if (close) restartTimer() } // si puo' premere piu' volte di fila
            "split" -> { actions.toggleSplit(); if (close) setOpen(false) }
            "ratio" -> { actions.nextRatio(); if (close) restartTimer() } // anche questo, per fare il giro
            "voice" -> { actions.voice(); if (close) setOpen(false) }
            "edit" -> { actions.edit(); if (close) setOpen(false) }
            // Linguetta <-> dock: la preferenza la applica SurfaceRenderer (dockListener),
            // che stringe o riallarga i riquadri e chiama setDock.
            "pin" -> dev.openboxauto.DockPrefs.set(context, !dock)
        }
    }

    fun setOpen(on: Boolean) {
        handler.removeCallbacks(autoClose)
        if (dock) return // il dock e' sempre aperto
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
    private val dockBg = Paint().apply { color = 0xFF161A21.toInt() }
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
    private val ratioFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val ratioDim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88FFFFFF.toInt() }

    private fun render() {
        if (width == 0 || height == 0) return
        val look = Look(commands(actions, dock), actions.ratio, dock, open, CarTheme.dimmed(context))
        if (look == shown) return
        shown = look
        val w = if (dock) dockW else railW
        val bmp = Bitmap.createBitmap(w + bleed, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        when {
            dock -> drawDock(c, w, look.items)
            open -> drawRail(c, w, look.items)
            else -> drawTab(c, w)
        }
        // Tema notte del cruscotto: stessi colori attenuati delle schermate.
        val out = CarTheme.nightFilter(context)?.let { f ->
            Bitmap.createBitmap(w + bleed, height, Bitmap.Config.ARGB_8888).also { Canvas(it).drawBitmap(bmp, 0f, 0f, Paint().apply { colorFilter = f }) }
        } ?: bmp
        onRender(out, right - w)
    }

    private fun drawTab(c: Canvas, w: Int) {
        val cy = tabCenterY()
        val r = px(12f)
        val rect = RectF((w - tabW).toFloat(), cy - tabH / 2, w + bleed + r, cy + tabH / 2)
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

    private fun drawRail(c: Canvas, w: Int, commands: List<Item>) {
        items = listOf(Item("close", 0, "")) + commands
        val y0 = top + px(4f)
        val y1 = height - px(4f)
        val r = px(16f)
        c.drawRoundRect(RectF(0f, y0, w + bleed + r, y1), r, r, bg)

        val closeH = px(26f)
        val each = ((y1 - y0 - closeH) / commands.size).coerceAtMost(px(68f))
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
        rects += drawItems(c, commands, w, y, each, px(26f))
        itemRects = rects
    }

    /** Dock: colonna piena alta quanto lo schermo, pulsanti sotto l'angolo di Android Auto. */
    private fun drawDock(c: Canvas, w: Int, commands: List<Item>) {
        items = commands
        c.drawRect(0f, 0f, (w + bleed).toFloat(), height.toFloat(), dockBg)
        c.drawRect(0f, 0f, 1f, height.toFloat(), sep) // filo che separa il dock dalle app
        val y0 = top + px(4f)
        val y1 = height - px(4f)
        val each = ((y1 - y0) / commands.size).coerceAtMost(px(64f))
        // Pulsanti centrati nello spazio libero, se avanza.
        val start = y0 + ((y1 - y0) - each * commands.size) / 2
        text.textSize = px(10f)
        itemRects = drawItems(c, commands, w, start, each, px(24f))
    }

    /** Disegna i pulsanti in colonna da [y0], ognuno alto [each]; restituisce le aree. */
    private fun drawItems(c: Canvas, list: List<Item>, w: Int, y0: Float, each: Float, maxIcon: Float): List<RectF> {
        val rects = mutableListOf<RectF>()
        val labelH = text.textSize + px(4f)
        // Con poco spazio in altezza (molti pulsanti) l'icona si rimpicciolisce, il testo no.
        val icon = maxIcon.coerceAtMost(each - labelH - px(6f)).coerceAtLeast(px(12f)).toInt()
        var y = y0
        for (item in list) {
            val rect = RectF(0f, y, w.toFloat(), y + each)
            rects.add(rect)
            c.drawRect(px(10f), y, w - px(10f), y + 1, sep)
            // Spento: tutto il pulsante attenuato, al suo posto.
            val layer = if (item.on) -1 else c.saveLayerAlpha(rect, OFF_ALPHA)
            val iy = (y + (each - icon - labelH) / 2).toInt()
            if (item.id == "ratio") {
                drawRatioIcon(c, w / 2f, iy + icon / 2f, icon.toFloat())
            } else {
                context.getDrawable(item.icon)?.mutate()?.let { d ->
                    d.setBounds(((w - icon) / 2), iy, ((w + icon) / 2), iy + icon)
                    d.setTint(0xFFFFFFFF.toInt())
                    d.draw(c)
                }
            }
            // Nelle altre lingue l'etichetta puo' essere piu' lunga della colonna: si rimpicciolisce.
            val size = text.textSize
            val room = w - px(6f)
            val textW = text.measureText(item.label)
            if (textW > room) text.textSize = size * room / textW
            c.drawText(item.label, w / 2f, iy + icon + px(3f) + size, text)
            text.textSize = size
            if (layer >= 0) c.restoreToCount(layer)
            y += each
        }
        return rects
    }

    /** Due rettangoli affiancati nelle proporzioni attuali dei riquadri. */
    private fun drawRatioIcon(c: Canvas, cx: Float, cy: Float, size: Float) {
        val h = size * 0.62f
        val gap = px(2f)
        val left = cx - size / 2
        val top = cy - h / 2
        val split = (size - gap) * actions.ratio.coerceIn(0.2f, 0.8f)
        val r = px(2f)
        c.drawRoundRect(RectF(left, top, left + split, top + h), r, r, ratioFill)
        c.drawRoundRect(RectF(left + split + gap, top, left + size, top + h), r, r, ratioDim)
    }

    fun release() {
        handler.removeCallbacks(autoClose)
        dev.openboxauto.LauncherPrefs.prefs(context).unregisterOnSharedPreferenceChangeListener(nightListener)
    }

    companion object {
        // In auto si guarda la strada fra un tocco e l'altro: 6 s erano pochi.
        private const val AUTO_CLOSE_MS = 12_000L
        private const val DOCK_DP = 56f
        /** Pulsante spento del dock: si riconosce ma non attira l'occhio. */
        private const val OFF_ALPHA = 70

        /**
         * Pulsanti dei comandi. Nel dock sono sempre otto, nello stesso ordine: aprendo la griglia o un'app
         * cambiano solo icona ed etichetta, la colonna non si sposta sotto il dito. La linguetta, che si apre
         * e si chiude, mostra solo quelli che servono.
         */
        internal fun commands(actions: Actions, dock: Boolean): List<Item> = buildList {
            add(Item("home", R.drawable.ic_home, tr(R.string.car_rail_home)))
            add(
                if (actions.otherIsApps) Item("other", R.drawable.ic_apps, tr(R.string.car_rail_apps))
                else Item("other", R.drawable.ic_widgets, tr(R.string.car_rail_widgets))
            )
            add(Item("back", R.drawable.ic_back, tr(R.string.car_rail_back)))
            val split = actions.isSplit
            add(
                if (split) Item("split", R.drawable.ic_fullscreen, tr(R.string.car_rail_full))
                else Item("split", R.drawable.ic_split, tr(R.string.car_rail_split))
            )
            // Il rapporto ha senso solo con due riquadri; l'icona si disegna (mostra le proporzioni).
            if (split || dock) add(Item("ratio", 0, Compositor.ratioLabel(actions.ratio), on = split))
            add(Item("voice", R.drawable.ic_mic, tr(R.string.car_rail_voice)))
            // Modifica solo sopra i widget: le schede si configurano, spostano o tolgono.
            val edit = actions.editState
            if (edit != null || dock) add(Item("edit", R.drawable.ic_edit,
                tr(if (edit == true) R.string.car_rail_done else R.string.car_rail_edit), on = edit != null))
            // Scelta a scomparsa / sempre visibile anche dall'auto (sul telefono c'e' la casella).
            add(
                if (dock) Item("pin", R.drawable.ic_unpin, tr(R.string.car_rail_hide))
                else Item("pin", R.drawable.ic_pin, tr(R.string.car_rail_pin))
            )
        }

        /** Larghezza del dock in pixel per uno schermo dell'auto a [dpi] (densita' vera). */
        /** Oltre l'area visibile Android Auto lascia vedere un bordo di pochi pixel: lo sfondo arriva fin li'. */
        const val EDGE_DP = 24f

        fun dockWidth(dpi: Int): Int = (DOCK_DP * dpi / 160f).toInt()
    }
}
