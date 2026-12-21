package dev.openboxauto.car

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.min

/**
 * Indicatore ad arco per le schede (velocita' a 240°, batteria ad anello pieno): traccia
 * tenue, arco colorato che si sposta con un'animazione breve, valore e unita' al centro.
 * Si disegna nel quadrato piu' grande che entra nella vista.
 */
class ArcGauge(context: Context, private val sweep: Float = 240f) : View(context) {

    private val density = resources.displayMetrics.density
    private val stroke = 7f * density

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = stroke; color = 0x26FFFFFF
    }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = stroke
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF8C96A3.toInt(); textAlign = Paint.Align.CENTER
    }
    private val oval = RectF()

    private var shown = 0f
    private var animator: ValueAnimator? = null

    var valueText = "--"
        set(v) { if (field != v) { field = v; invalidate() } }
    var unitText = ""
        set(v) { if (field != v) { field = v; invalidate() } }
    var color = 0xFF4FA3FF.toInt()
        set(v) { if (field != v) { field = v; invalidate() } }

    /** Riempimento 0..1: l'arco ci arriva in 400 ms. */
    fun setFraction(f: Float) {
        val target = f.coerceIn(0f, 1f)
        if (animator?.isRunning != true && target == shown) return
        animator?.cancel()
        animator = ValueAnimator.ofFloat(shown, target).apply {
            duration = 400
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val side = min(width - paddingLeft - paddingRight, height - paddingTop - paddingBottom).toFloat()
        if (side <= stroke * 2) return
        val cx = paddingLeft + (width - paddingLeft - paddingRight) / 2f
        // Arco aperto in basso: il centro scende un po' perche' il disegno stia nel quadrato.
        val cy = paddingTop + (height - paddingTop - paddingBottom) / 2f + if (sweep < 360f) side * 0.06f else 0f
        val r = side / 2f - stroke
        oval.set(cx - r, cy - r, cx + r, cy + r)
        val start = 90f + (360f - sweep) / 2f
        canvas.drawArc(oval, start, sweep, false, track)
        if (shown > 0.005f) {
            arc.color = color
            canvas.drawArc(oval, start, sweep * shown, false, arc)
        }
        valuePaint.textSize = r * 0.62f
        unitPaint.textSize = r * 0.24f
        canvas.drawText(valueText, cx, cy + valuePaint.textSize * 0.32f, valuePaint)
        if (unitText.isNotEmpty()) canvas.drawText(unitText, cx, cy + valuePaint.textSize * 0.32f + unitPaint.textSize * 1.3f, unitPaint)
    }
}
