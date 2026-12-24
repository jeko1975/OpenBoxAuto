package dev.openboxauto.car

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.openboxauto.R

/**
 * Scelta dello stile di una scheda con le anteprime: una griglia di schede in miniatura, ognuna
 * disegnata davvero nel suo stile ([StylePreviews], con dati finti) e col nome sotto; quella
 * scelta ha il bordo azzurro. Il tocco su un'anteprima sceglie lo stile e chiude.
 *
 * Le anteprime sono le viste delle schede vere (lancette, cielo, vinile, batteria...) e si
 * animano da sole finche' la finestra e' aperta; chiusa, le viste si staccano e i loro orologi
 * ([IconClock]) si fermano. Un solo battito al secondo ([Preview.tick]) per orologi, velocita'
 * e valori OBD che cambiano, fermo anche lui alla chiusura.
 *
 * Funziona sull'auto (anche nello schermo diviso e coi riquadri grandi: colonne secondo la
 * larghezza del riquadro) e sul telefono; la griglia scorre se gli stili non ci stanno.
 */
object StylePicker {

    /** Larghezza di riferimento di un'anteprima (dp): da qui il numero di colonne. */
    private const val TILE_DP = 168
    private const val MAX_COLS = 5
    private const val ACCENT = 0xFF4FA3FF.toInt()
    private const val WELL = 0xFF0B0E12.toInt()

    /**
     * [items]: nome e spiegazione di ogni stile; [current] l'indice di quello scelto;
     * [preview] costruisce l'anteprima dell'indice dato.
     */
    fun show(a: Activity, title: Int, items: List<Pair<String, String>>, current: Int,
             preview: (Context, Int) -> Preview, onChosen: (Int) -> Unit) {
        val dm = a.resources.displayMetrics
        fun dp(v: Int) = (v * dm.density).toInt()
        val conf = a.resources.configuration
        // Larghezza della finestra: quasi tutto il riquadro (o lo schermo del telefono), senza esagerare.
        val winDp = (conf.screenWidthDp * 0.94f).toInt().coerceAtMost(940)
        val innerDp = winDp - 24
        val cols = (innerDp / TILE_DP).coerceIn(2, MAX_COLS)

        val previews = items.indices.map { preview(a, it) }
        val grid = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(8))
        }
        var dialog: AlertDialog? = null
        previews.chunked(cols).forEachIndexed { r, row ->
            val line = LinearLayout(a)
            for (c in 0 until cols) {
                val i = r * cols + c
                val p = row.getOrNull(c)
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(dp(5), dp(5), dp(5), dp(5))
                }
                if (p == null) { line.addView(View(a), lp); continue }
                line.addView(tile(a, p, items[i].first, i == current) {
                    dialog?.dismiss()
                    onChosen(i)
                }.apply { contentDescription = "${items[i].first}. ${items[i].second}" }, lp)
            }
            grid.addView(line)
        }
        val scroll = ScrollView(a).apply {
            isFillViewport = true
            addView(grid)
        }
        tickWhileShown(scroll, previews)
        dialog = AlertDialog.Builder(a)
            .setTitle(title)
            .setView(scroll)
            .setNegativeButton(R.string.dash_cancel, null)
            .create()
        dialog.show()
        dialog.window?.setLayout(dp(winDp), ViewGroup.LayoutParams.WRAP_CONTENT)
        // Lo stile scelto in vista anche quando e' in fondo a una griglia che scorre.
        if (current >= cols) scroll.post {
            val row = grid.getChildAt(current / cols) ?: return@post
            scroll.scrollTo(0, (row.top - dp(8)).coerceAtLeast(0))
        }
    }

    /** Un battito al secondo per le anteprime che lo chiedono, solo finche' [view] e' in una finestra. */
    fun tickWhileShown(view: View, previews: List<Preview>) {
        val handler = Handler(Looper.getMainLooper())
        val beat = object : Runnable {
            override fun run() {
                previews.forEach { it.tick?.invoke() }
                handler.postDelayed(this, 1000L - System.currentTimeMillis() % 1000L)
            }
        }
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { handler.removeCallbacks(beat); handler.post(beat) }
            override fun onViewDetachedFromWindow(v: View) { handler.removeCallbacks(beat) }
        })
    }

    /** L'anteprima rimpicciolita nella larghezza che le si da'. */
    fun scaled(a: Context, p: Preview): View = a.resources.displayMetrics.density.let { ScaledFrame(a, p.view, (p.baseW * it).toInt(), (p.baseH * it).toInt()) }

    /** Anteprima in un pozzetto scuro (il fondo del cruscotto) e nome sotto. */
    private fun tile(a: Context, p: Preview, label: String, chosen: Boolean, onClick: () -> Unit): View {
        val d = a.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        return LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(4))
            background = GradientDrawable().apply {
                setColor(WELL)
                cornerRadius = dp(14).toFloat()
                if (chosen) setStroke(dp(3), ACCENT) else setStroke(dp(1), 0x26FFFFFF)
            }
            isClickable = true
            isFocusable = true
            foreground = a.getDrawable(android.R.drawable.list_selector_background)?.mutate()?.also { it.alpha = 90 }
            setOnClickListener { onClick() }
            addView(scaled(a, p))
            addView(TextView(a).apply {
                text = if (chosen) "✓ $label" else label
                setTextColor(if (chosen) ACCENT else Color.WHITE)
                textSize = 14f
                if (chosen) typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(4), 0, dp(2))
            })
        }
    }

    /**
     * La scheda alla sua misura vera ([baseW] x [baseH] px), rimpicciolita per stare nella
     * larghezza data: dentro tutto s'impagina e si disegna come sul cruscotto. I tocchi non
     * arrivano alla scheda (li prende il riquadro dell'anteprima).
     */
    private class ScaledFrame(context: Context, private val child: View, private val baseW: Int, private val baseH: Int) :
        FrameLayout(context) {

        init {
            addView(child, LayoutParams(baseW, baseH))
            clipChildren = true
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val scale = w.toFloat() / baseW
            child.measure(MeasureSpec.makeMeasureSpec(baseW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(baseH, MeasureSpec.EXACTLY))
            setMeasuredDimension(w, (baseH * scale).toInt())
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            child.layout(0, 0, baseW, baseH)
            val scale = (r - l).toFloat() / baseW
            child.pivotX = 0f
            child.pivotY = 0f
            child.scaleX = scale
            child.scaleY = scale
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true
    }
}

/** Una scheda in miniatura: la vista, la sua misura vera in dp e il battito al secondo (facoltativo). */
class Preview(val view: View, val baseW: Int = StylePreviews.CARD_W, val baseH: Int = StylePreviews.CARD_H,
              val tick: (() -> Unit)? = null)
