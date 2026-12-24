package dev.openboxauto.car

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.R
import dev.openboxauto.smarthome.SmartAction
import dev.openboxauto.smarthome.SmartHome
import dev.openboxauto.smarthome.SmartHomeUi
import dev.openboxauto.smarthome.SmartStore

/**
 * Scheda «Domotica» del cruscotto: i pulsanti scelti sul telefono ([dev.openboxauto.SmartHomeActivity]). Se ce ne sono piu' di
 * quanti ne stanno, l'ultimo posto e' «Altri» e gira le pagine. Per qualche secondo il pulsante mostra com'e' andata.
 */
class SmartHomeCard(private val activity: Activity, val view: LinearLayout, private val phone: Boolean, private val onSetup: () -> Unit) {

    private val density = activity.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private class Tile(val action: SmartAction, val box: View, val icon: ImageView, val text: TextView)

    private val grid = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val tiles = mutableListOf<Tile>()
    private var built: List<SmartAction>? = null
    /** Larghezza e altezza per cui sono disegnati: a parita' di posti cambia comunque dove sta il nome. */
    private var builtFor = 0 to 0
    private var page = 0
    /** Pulsanti stretti: icona sopra il nome; [textRoom] e' la larghezza che resta al nome. */
    private var stacked = false
    private var textRoom = 0
    private var active = false
    private val changed: () -> Unit = { update() }

    init {
        view.addView(grid, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(4) })
        // La misura cambia con colonne, righe e schermo diviso: i posti si ricontano (dopo il layout, non durante).
        grid.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> if (v.width to v.height != builtFor) v.post { update() } }
        // Sonda invisibile: sa se la scheda e' davvero sullo schermo (come RadioCard).
        view.addView(object : View(activity) {
            override fun onVisibilityAggregated(isVisible: Boolean) {
                super.onVisibilityAggregated(isVisible)
                watch(isVisible)
            }
            override fun onDetachedFromWindow() {
                super.onDetachedFromWindow()
                watch(false)
            }
        }, LinearLayout.LayoutParams(0, 0))
    }

    private fun watch(on: Boolean) {
        if (on == active) return
        active = on
        if (on) { SmartHome.addListener(changed); update() } else SmartHome.removeListener(changed)
    }

    /** Colonne e righe che ci stanno; una colonna sola nella scheda stretta dello schermo diviso, o i nomi non si leggono. */
    private fun space(): Pair<Int, Int> {
        if (grid.width <= 0 || grid.height <= 0) return 0 to 0
        val cols = if (grid.width < dp(TWO_COLS)) 1 else (grid.width / dp(TILE_W)).coerceIn(2, 4)
        // Con un posto solo «Altri» non avrebbe dove stare.
        return cols to (grid.height / dp(TILE_H)).coerceIn(if (cols == 1) 2 else 1, 4)
    }

    private fun update() {
        if (!active) return
        val actions = SmartHome.actions(activity)
        val room = space()
        if (room.first == 0) return
        val size = grid.width to grid.height
        if (actions !== built || size != builtFor) {
            built = actions
            builtFor = size
            build(actions, room.first, room.second)
        }
        tiles.forEach(::paint)
    }

    private fun build(actions: List<SmartAction>, maxCols: Int, maxRows: Int) {
        grid.removeAllViews()
        tiles.clear()
        view.isClickable = false
        if (actions.isEmpty()) {
            grid.addView(TextView(activity).apply {
                text = activity.getString(when {
                    SmartStore.unreadable -> R.string.smart_unreadable
                    phone -> R.string.smart_empty_phone
                    else -> R.string.smart_empty_car
                })
                setTextColor(RadioUi.MUTED)
                textSize = 14f
                maxLines = 4
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
            if (phone) view.setOnClickListener { onSetup() }
            return
        }
        val p = SmartPages.of(actions.size, maxCols, maxRows, page)
        page = p.page
        val rows = (p.to - p.from + (if (p.more) 1 else 0) + p.cols - 1) / p.cols
        val w = (grid.width - dp(GAP) * (p.cols - 1)) / p.cols
        stacked = w < dp(STACK_W) && (grid.height - dp(GAP) * (rows - 1)) / rows >= dp(STACK_H)
        textRoom = w - dp(if (stacked) 12 else 48)
        val cells = actions.subList(p.from, p.to).map { tile(it) } + listOfNotNull(if (p.more) more() else null)
        cells.chunked(p.cols).forEachIndexed { r, line ->
            val row = LinearLayout(activity)
            for (c in 0 until p.cols) row.addView(line.getOrNull(c) ?: View(activity),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { if (c > 0) marginStart = dp(GAP) })
            grid.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { if (r > 0) topMargin = dp(GAP) })
        }
    }

    private fun tile(a: SmartAction): View {
        val icon = ImageView(activity).apply { setImageResource(a.icon.res) }
        val text = label()
        val box = box(icon, text) { SmartHomeUi.press(activity, a) }
        tiles += Tile(a, box, icon, text)
        return box
    }

    private fun more(): View {
        val icon = ImageView(activity).apply { setImageResource(R.drawable.ic_chevron); setColorFilter(RadioUi.MUTED) }
        val text = label().apply { setTextColor(RadioUi.MUTED); write(this, activity.getString(R.string.smart_more)) }
        return box(icon, text) { page++; built = null; update() }.also { it.background = shape(IDLE) }
    }

    private fun label() = TextView(activity).apply {
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        if (stacked) gravity = Gravity.CENTER_HORIZONTAL else setPadding(dp(8), 0, 0, 0)
    }

    /** Il testo piu' piccolo quanto basta perche' la parola piu' lunga stia intera: «Cancel-lo» a capo si legge male. */
    private fun write(t: TextView, s: String) {
        if (t.text.toString() == s) return
        t.text = s
        t.textSize = 14f
        val longest = s.split(' ').maxOf { t.paint.measureText(it) }
        // Un po' meno del calcolo: le lettere piccole sono in proporzione piu' larghe.
        if (longest > textRoom) t.textSize = (13.3f * textRoom / longest).coerceAtLeast(9f)
    }

    private fun box(icon: ImageView, text: TextView, onClick: () -> Unit) = LinearLayout(activity).apply {
        val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
        if (stacked) {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(6), 0, dp(6), 0)
            addView(icon, LinearLayout.LayoutParams(dp(20), dp(20)).apply { bottomMargin = dp(2) })
            addView(text, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, wrap))
        } else {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(8), 0)
            addView(icon, LinearLayout.LayoutParams(dp(22), dp(22)))
            addView(text, LinearLayout.LayoutParams(0, wrap, 1f))
        }
        setOnClickListener { onClick() }
    }

    private fun shape(color: Int) = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF),
        GradientDrawable().apply { setColor(color); cornerRadius = 12 * density }, null)

    private fun paint(t: Tile) {
        val s = SmartHome.shown(t.action.id)
        write(t.text, if (s == null) t.action.name else activity.getString(s.label))
        t.box.contentDescription = if (s == null) t.action.name else activity.getString(R.string.smart_outcome, t.action.name, activity.getString(s.label))
        t.box.background = shape(when (s) {
            null, SmartHome.Shown.SENDING -> IDLE
            SmartHome.Shown.SENT -> 0xFF1F6B47.toInt()
            SmartHome.Shown.UNKNOWN -> 0xFF75551A.toInt()
            SmartHome.Shown.REFUSED, SmartHome.Shown.NOT_SENT -> 0xFF7A2E2E.toInt()
        })
        t.text.setTextColor(if (s == SmartHome.Shown.SENDING) RadioUi.MUTED else Color.WHITE)
        t.icon.setColorFilter(if (s == null) SmartHomeUi.ACCENT else Color.WHITE)
    }

    private companion object {
        const val TILE_W = 112
        const val TILE_H = 46
        const val TWO_COLS = 170
        const val GAP = 6
        const val STACK_W = 150
        const val STACK_H = 60
        const val IDLE = 0xFF2A313C.toInt()
    }
}

/** Quali pulsanti stanno nella pagina: [from] compreso, [to] escluso, con «Altri» in fondo se [more]. */
internal class SmartPages(val page: Int, val from: Int, val to: Int, val cols: Int, val more: Boolean) {
    companion object {
        fun of(count: Int, maxCols: Int, maxRows: Int, wanted: Int): SmartPages {
            if (count <= maxCols * maxRows) {
                // Meno colonne se bastano le righe: pulsanti piu' larghi e nomi interi.
                val cols = (1..maxCols).first { it * maxRows >= count }
                return SmartPages(0, 0, count, cols, false)
            }
            val each = maxCols * maxRows - 1
            val pages = (count + each - 1) / each
            val page = Math.floorMod(wanted, pages)
            return SmartPages(page, page * each, minOf(count, (page + 1) * each), maxCols, true)
        }
    }
}
