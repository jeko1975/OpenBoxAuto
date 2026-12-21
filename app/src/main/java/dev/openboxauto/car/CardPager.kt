package dev.openboxauto.car

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import kotlin.math.abs

/**
 * Pagine del cruscotto dell'auto nella modalita' «A pagine»: ogni figlio e' una pagina (una
 * [CardGrid] con le sue schede), affiancate; uno scorrimento a sinistra/destra porta alla pagina
 * dopo/prima e al rilascio la pagina si allinea. Sotto, se le pagine sono piu' d'una, una
 * striscia bassa con i puntini della pagina.
 *
 * Gli scorrimenti di Android Auto arrivano come trascinamenti iniettati ([TouchBridge.scroll]):
 * il rilascio (UP) arriva 250 ms dopo l'ultimo movimento, a dito fermo, quindi la velocita' li'
 * e' quasi zero. Per questo la pagina cambia gia' con uno spostamento breve ([switchPx]), non
 * solo con un lancio veloce.
 *
 * Il tocco si segue con le coordinate assolute (rawX/rawY): cosi' [handle] funziona uguale
 * quando lo chiama il cruscotto in modifica, dove i tocchi sulle schede non arrivano alle viste.
 */
class CardPager(context: Context, private val stripH: Int) : ViewGroup(context) {

    /** Altezza da occupare (quella visibile del riquadro); 0 = quella data dal genitore. */
    var availableHeight: () -> Int = { 0 }

    /** Pagina mostrata cambiata da uno scorrimento. */
    var onPageChanged: ((Int) -> Unit)? = null

    var page = 0
        private set

    val pageCount: Int get() = childCount

    /** Altezza di una pagina (senza la striscia dei puntini): la usano le griglie per le righe. */
    var pageHeight = 0
        private set

    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val scroller = OverScroller(context, DecelerateInterpolator(1.6f))
    private var velocity: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var startScroll = 0
    private var tracking = false
    private var dragging = false

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
    private val pill = RectF()

    init {
        setWillNotDraw(false)
    }

    /** Spostamento che basta per cambiare pagina: un quinto della larghezza, al massimo 64 dp. */
    private val switchPx: Float get() = minOf(width * 0.2f, 64 * density)

    private fun strip() = if (childCount > 1) stripH else 0

    /** Va alla pagina [p] (limitata a quelle che ci sono), con o senza animazione. */
    fun setPage(p: Int, animate: Boolean = true) {
        val target = p.coerceIn(0, (childCount - 1).coerceAtLeast(0))
        page = target
        if (!animate || width == 0) {
            scroller.forceFinished(true)
            scrollTo(target * width, 0)
            invalidate()
            return
        }
        scroller.forceFinished(true)
        val dx = target * width - scrollX
        scroller.startScroll(scrollX, 0, dx, 0, (220 + abs(dx) * 120 / width.coerceAtLeast(1)).coerceAtMost(380))
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.currX, 0)
            postInvalidateOnAnimation()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val given = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) 0
        else MeasureSpec.getSize(heightMeasureSpec)
        val height = availableHeight().takeIf { it > 0 } ?: given
        pageHeight = (height - strip()).coerceAtLeast(0)
        for (i in 0 until childCount) {
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(pageHeight, MeasureSpec.EXACTLY),
            )
        }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            child.layout(i * w, 0, i * w + w, child.measuredHeight)
        }
        // Larghezza cambiata (schermo diviso, zoom) o pagine ricostruite: si resta sulla pagina.
        if (!dragging && scroller.isFinished) {
            page = page.coerceIn(0, (childCount - 1).coerceAtLeast(0))
            scrollTo(page * w, 0)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val n = childCount
        if (n < 2) return
        // Puntini fermi in basso al centro (il contenuto scorre: si compensa scrollX).
        val r = 3 * density
        val step = 12 * density
        val cy = height - stripH / 2f
        val total = (n - 1) * step
        val x0 = scrollX + width / 2f - total / 2f
        pill.set(x0 - 3 * r, cy - 2.4f * r, x0 + total + 3 * r, cy + 2.4f * r)
        canvas.drawRoundRect(pill, 2.4f * r, 2.4f * r, pillPaint)
        // Durante lo scorrimento si accende gia' la pagina che si sta raggiungendo.
        val shown = if (width > 0) ((scrollX + width / 2) / width).coerceIn(0, n - 1) else page
        for (i in 0 until n) {
            dotPaint.color = if (i == shown) 0xE6FFFFFF.toInt() else 0x59FFFFFF
            canvas.drawCircle(x0 + i * step, cy, if (i == shown) r * 1.15f else r, dotPaint)
        }
    }

    // ---- tocco ----

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        handle(ev)
        return dragging
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        // Tocco nel vuoto fra le schede: lo si prende, per poter seguire lo scorrimento.
        handle(ev)
        return true
    }

    /**
     * Segue un tocco: oltre la soglia e soprattutto orizzontale diventa uno scorrimento di
     * pagina; al rilascio si va alla pagina vicina o si torna a quella di prima.
     * Restituisce true se e' (diventato) uno scorrimento.
     */
    fun handle(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX; downY = ev.rawY
                tracking = true
                dragging = false
                velocity?.recycle()
                velocity = VelocityTracker.obtain().also { it.addMovement(ev) }
                // Pagina ancora in movimento: la si ferma li' e si riparte da dove e' (il DOWN
                // arriva due volte, a onInterceptTouchEvent e a onTouchEvent: conta la posizione).
                scroller.forceFinished(true)
                if (scrollX != page * width) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                startScroll = scrollX
            }
            MotionEvent.ACTION_MOVE -> {
                if (!tracking) return false
                velocity?.addMovement(ev)
                val dx = ev.rawX - downX
                val dy = ev.rawY - downY
                if (!dragging && abs(dx) > slop && abs(dx) > abs(dy)) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) scrollTo(rubber(startScroll - dx), 0)
            }
            MotionEvent.ACTION_POINTER_DOWN -> Unit
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!tracking) return false
                val wasDragging = dragging
                velocity?.addMovement(ev)
                velocity?.computeCurrentVelocity(1000)
                val vx = velocity?.xVelocity ?: 0f
                velocity?.recycle(); velocity = null
                tracking = false
                dragging = false
                if (wasDragging) settle(if (ev.actionMasked == MotionEvent.ACTION_UP) ev.rawX - downX else 0f, vx)
                return wasDragging
            }
        }
        return dragging
    }

    /** Oltre la prima e l'ultima pagina lo scorrimento si fa duro (un terzo), poi torna indietro. */
    private fun rubber(x: Float): Int {
        val max = ((childCount - 1).coerceAtLeast(0) * width).toFloat()
        return when {
            x < 0 -> (x / 3).toInt()
            x > max -> (max + (x - max) / 3).toInt()
            else -> x.toInt()
        }
    }

    private fun settle(dx: Float, vx: Float) {
        val fast = abs(vx) > minFling * 6 && (dx == 0f || (vx < 0) == (dx < 0))
        val target = when {
            dx <= -switchPx || (fast && vx < 0) -> page + 1
            dx >= switchPx || (fast && vx > 0) -> page - 1
            else -> page
        }.coerceIn(0, (childCount - 1).coerceAtLeast(0))
        val changed = target != page
        setPage(target, animate = true)
        if (changed) onPageChanged?.invoke(target)
    }

    override fun checkLayoutParams(p: LayoutParams?) = p != null
    override fun generateDefaultLayoutParams(): LayoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
}
