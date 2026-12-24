package dev.openboxauto.car

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Pezzi della scheda «Navigazione» quando non c'e' un viaggio: puntatore, svolte e segnaposto
 * disegnati a mano, e i ritmi (funzioni del solo tempo, provate in NavIdleTest). Ogni stile di
 * [NavStyleView] li mette nella stessa scena che ha durante la navigazione.
 */
object NavIdle {
    /** Questa scena resta sullo schermo anche per ore: 20 fotogrammi al secondo, non 30. */
    const val FRAME_MS = 50L

    /** Gradi del puntatore che cerca la strada: due onde lente, mai oltre 40. */
    fun heading(t: Float): Float = (26 * sin(t * 2 * PI / 6.5) + 14 * sin(t * 2 * PI / 3.7)).toFloat()

    /** Curva della strada, da -1 (sinistra) a 1 (destra). */
    fun bend(t: Float): Float = (0.7 * sin(t * 2 * PI / 11) + 0.3 * sin(t * 2 * PI / 4.6)).toFloat()

    /** Quale svolta mostra l'insegna e quanto si vede (0..1): entra, resta, esce. */
    fun turn(t: Float, count: Int): Pair<Int, Float> {
        val x = t / TURN_S
        val p = x - x.toInt()
        return x.toInt() % count to minOf(1f, p / 0.2f, (1 - p) / 0.2f).coerceIn(0f, 1f)
    }

    /** Luce che va e torna su [n] tacche: quanto e' accesa la tacca [i], 0..1. */
    fun scan(t: Float, i: Int, n: Int): Float {
        val p = (t / SCAN_S) % 1f
        val at = (if (p < 0.5f) p * 2 else 2 - p * 2) * (n - 1)
        return (1 - abs(i - at) / 3f).coerceIn(0f, 1f)
    }

    /** Puntatore di navigazione, verso l'alto, in un quadrato di lato [s] centrato in [cx],[cy]. */
    fun pointer(out: Path, cx: Float, cy: Float, s: Float) {
        val h = s / 2
        out.reset()
        out.moveTo(cx, cy - h)
        out.lineTo(cx + h * 0.76f, cy + h * 0.86f)
        out.lineTo(cx, cy + h * 0.46f)
        out.lineTo(cx - h * 0.76f, cy + h * 0.86f)
        out.close()
    }

    /** Svolte dell'insegna: dritto, destra, sinistra, leggermente a destra. */
    const val TURNS = 4

    fun drawTurn(c: Canvas, kind: Int, cx: Float, cy: Float, s: Float, path: Path, stroke: Paint) {
        val h = s / 2
        stroke.strokeWidth = s * 0.13f
        c.save()
        c.translate(cx, cy)
        if (kind == 2) c.scale(-1f, 1f)
        path.reset()
        when (kind) {
            0 -> {
                path.moveTo(0f, h * 0.85f); path.lineTo(0f, -h * 0.75f)
                path.moveTo(-h * 0.5f, -h * 0.25f); path.lineTo(0f, -h * 0.78f); path.lineTo(h * 0.5f, -h * 0.25f)
            }
            3 -> {
                path.moveTo(-h * 0.3f, h * 0.85f); path.lineTo(-h * 0.3f, h * 0.15f); path.lineTo(h * 0.5f, -h * 0.65f)
                path.moveTo(-h * 0.15f, -h * 0.7f); path.lineTo(h * 0.55f, -h * 0.7f); path.lineTo(h * 0.55f, 0f)
            }
            else -> {
                path.moveTo(-h * 0.5f, h * 0.85f); path.lineTo(-h * 0.5f, h * 0.05f)
                path.quadTo(-h * 0.5f, -h * 0.35f, -h * 0.1f, -h * 0.35f); path.lineTo(h * 0.75f, -h * 0.35f)
                path.moveTo(h * 0.3f, -h * 0.82f); path.lineTo(h * 0.78f, -h * 0.35f); path.lineTo(h * 0.3f, h * 0.12f)
            }
        }
        stroke.strokeJoin = Paint.Join.ROUND
        c.drawPath(path, stroke)
        c.restore()
    }

    /** Segnaposto con la punta in [x],[y] e alto [s]. */
    fun drawPin(c: Canvas, x: Float, y: Float, s: Float, color: Int, path: Path, fill: Paint) {
        val r = s * 0.34f
        val top = y - s + r
        path.reset()
        path.moveTo(x, y)
        path.cubicTo(x - r * 0.25f, y - s * 0.28f, x - r, y - s * 0.38f, x - r, top)
        path.arcTo(x - r, top - r, x + r, top + r, 180f, 180f, false)
        path.cubicTo(x + r, y - s * 0.38f, x + r * 0.25f, y - s * 0.28f, x, y)
        path.close()
        fill.color = color
        c.drawPath(path, fill)
        fill.color = 0xFF10151B.toInt()
        c.drawCircle(x, top, r * 0.42f, fill)
    }

    private const val TURN_S = 2.4f
    private const val SCAN_S = 3.2f
}
