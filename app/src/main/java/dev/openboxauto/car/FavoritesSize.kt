package dev.openboxauto.car

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.tr

/**
 * Misura della scheda «Preferiti», scelta nelle impostazioni sul telefono o da Configura sul
 * cruscotto (vale per l'auto e per la dashboard del telefono):
 * - "1x", "2x", "3x": una, due o tre celle affiancate della griglia, con 4 app per cella;
 * - "2xv", "3xv": due o tre celle una sopra l'altra, con una riga di 4 app per cella;
 * - "left", "right": barra verticale alta quanto il cruscotto, sul bordo sinistro o destro,
 *   con le app in colonna; la griglia delle altre schede si stringe accanto;
 * - "top", "bottom": barra orizzontale larga quanto il cruscotto, in alto o in basso, con le
 *   app in riga; la griglia si abbassa sotto o si ferma sopra.
 * Nelle barre le app sono quante ne stanno ([FavoritesStrip]).
 */
object FavoritesSize {
    const val KEY = "favorites_size"

    /** [id] e' il valore salvato nelle preferenze; nome e descrizione sono tradotti. */
    class Size(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Size("1x", R.string.fav_size_1x, R.string.fav_size_1x_hint),
        Size("2x", R.string.fav_size_2x, R.string.fav_size_2x_hint),
        Size("3x", R.string.fav_size_3x, R.string.fav_size_3x_hint),
        Size("2xv", R.string.fav_size_2xv, R.string.fav_size_2xv_hint),
        Size("3xv", R.string.fav_size_3xv, R.string.fav_size_3xv_hint),
        Size("left", R.string.fav_size_left, R.string.fav_size_left_hint),
        Size("right", R.string.fav_size_right, R.string.fav_size_right_hint),
        Size("top", R.string.fav_size_top, R.string.fav_size_top_hint),
        Size("bottom", R.string.fav_size_bottom, R.string.fav_size_bottom_hint),
    )

    /** Misura salvata; un valore sconosciuto torna a una cella (la misura di sempre). */
    fun get(context: Context): String {
        val id = LauncherPrefs.prefs(context).getString(KEY, null)
        return if (all.any { it.id == id }) id!! else "1x"
    }

    fun set(context: Context, id: String) {
        LauncherPrefs.prefs(context).edit().putString(KEY, id).apply()
    }

    fun label(context: Context): String = all.first { it.id == get(context) }.label

    /** Celle affiancate nella griglia (1 per le barre, che stanno fuori dalla griglia). */
    fun span(id: String): Int = when (id) { "2x" -> 2; "3x" -> 3; else -> 1 }

    /** Celle una sopra l'altra nella griglia. */
    fun rowSpan(id: String): Int = when (id) { "2xv" -> 2; "3xv" -> 3; else -> 1 }

    fun isBar(id: String) = id == "left" || id == "right" || id == "top" || id == "bottom"

    fun isVertical(id: String) = id == "left" || id == "right"
}

/**
 * App della scheda Preferiti in riga (o in colonna, [vertical]), tutte della stessa misura;
 * con [lines] > 1 su piu' righe (le schede alte 2x e 3x: una riga per cella).
 * Con [fixedSlots] > 0 i posti sono quelli (come la scheda di sempre: 4 per cella); con 0 sono
 * quanti ne stanno, almeno [minCell] l'uno (le barre: dipende dallo schermo, dallo schermo
 * diviso e dai riquadri grandi). Le app si aggiungono con [add]: prima i preferiti, poi le
 * recenti (riempiono i posti avanzati), poi il «＋» che compare solo se i preferiti non bastano.
 * Chi non ci sta non si misura e non si vede.
 */
class FavoritesStrip(
    context: Context,
    private val vertical: Boolean,
    private val fixedSlots: Int,
    private val minCell: Int,
    private val lines: Int = 1,
) : ViewGroup(context) {

    private val favs = mutableListOf<View>()
    private val recents = mutableListOf<View>()
    private var plus: View? = null
    private var shown: List<View> = emptyList()

    /** Posti che si vedono dopo l'ultima misura (per il diario). */
    var slots = 0
        private set

    enum class Kind { FAVORITE, RECENT, PLUS }

    fun add(view: View, kind: Kind) {
        when (kind) {
            Kind.FAVORITE -> favs.add(view)
            Kind.RECENT -> recents.add(view)
            Kind.PLUS -> plus = view
        }
        addView(view)
    }

    /** Quali viste si vedono con [cap] posti: come la scheda di sempre con 4. */
    private fun choose(cap: Int): List<View> {
        if (favs.size >= cap) return favs.take(cap)
        val out = favs.toMutableList()
        val p = plus
        out += recents.take((cap - favs.size - if (p != null) 1 else 0).coerceAtLeast(0))
        if (p != null) out += p
        return out
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val main = (if (vertical) h - paddingTop - paddingBottom else w - paddingLeft - paddingRight).coerceAtLeast(0)
        val cross = (if (vertical) w - paddingLeft - paddingRight else h - paddingTop - paddingBottom).coerceAtLeast(0)
        val cap = if (fixedSlots > 0) fixedSlots else (main / minCell.coerceAtLeast(1)).coerceAtLeast(1)
        slots = cap
        shown = choose(cap)
        val n = shown.size.coerceAtLeast(1)
        // Piu' righe: tante colonne quante app per riga, righe alte una frazione della scheda.
        val perLine = if (lines > 1 && !vertical) minOf(n, (cap + lines - 1) / lines) else n
        val cell = main / perLine
        val lineH = if (lines > 1 && !vertical) cross / lines else cross
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c in shown) c.measure(
                MeasureSpec.makeMeasureSpec(if (vertical) cross else cell, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(if (vertical) cell else lineH, MeasureSpec.EXACTLY))
            else c.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (lines > 1 && !vertical) { layoutLines(); return }
        var pos = if (vertical) paddingTop else paddingLeft
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c !in shown) { c.layout(0, 0, 0, 0); continue }
            if (vertical) {
                c.layout(paddingLeft, pos, paddingLeft + c.measuredWidth, pos + c.measuredHeight)
                pos += c.measuredHeight
            } else {
                c.layout(pos, paddingTop, pos + c.measuredWidth, paddingTop + c.measuredHeight)
                pos += c.measuredWidth
            }
        }
    }

    /** Piu' righe: si riempiono dall'alto, e il blocco delle righe usate sta al centro. */
    private fun layoutLines() {
        val n = shown.size.coerceAtLeast(1)
        val cellW = shown.firstOrNull()?.measuredWidth ?: 0
        val cellH = shown.firstOrNull()?.measuredHeight ?: 0
        val perLine = if (cellW > 0) ((width - paddingLeft - paddingRight) / cellW).coerceAtLeast(1) else n
        val used = (n + perLine - 1) / perLine
        val top = paddingTop + (height - paddingTop - paddingBottom - used * cellH) / 2
        for (i in 0 until childCount) getChildAt(i).let { if (it !in shown) it.layout(0, 0, 0, 0) }
        shown.forEachIndexed { k, c ->
            val x = paddingLeft + (k % perLine) * cellW
            val y = top + (k / perLine) * cellH
            c.layout(x, y, x + cellW, y + cellH)
        }
    }
}
