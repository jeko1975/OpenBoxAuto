package dev.openboxauto.car

import android.animation.TimeAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** Tipo di cielo per lo sfondo, dai codici WMO. */
internal enum class Sky {
    CLEAR, PARTLY, CLOUDY, FOG, RAIN, SNOW, STORM;

    companion object {
        fun of(code: Int): Sky = when (code) {
            0, 1 -> CLEAR
            2 -> PARTLY
            3 -> CLOUDY
            45, 48 -> FOG
            in 51..67, in 80..82 -> RAIN
            in 71..77, 85, 86 -> SNOW
            in 95..99 -> STORM
            else -> CLOUDY
        }
    }
}

/**
 * Cielo disegnato nel codice, come le scene di [CarScenes]: sfumatura, sole o luna e stelle,
 * nuvole, pioggia, neve, nebbia o fulmine, al tempo "virtuale" [draw] t (in secondi: [TRAVEL]
 * e' l'immagine ferma). Lo usano lo sfondo della schermata Meteo ([SkyView]) e quello della
 * scheda Meteo del cruscotto ([SkyDrawable]).
 *
 * [card]: disegno per una scheda piccola, con meno particelle e un velo scuro uniforme (i testi
 * della scheda sono piccoli e stanno ovunque); altrimenti velo solo in basso, per il grafico.
 * I colori restano scuri abbastanza da tenere leggibile il testo bianco.
 */
internal class SkyPainter(private val card: Boolean) {
    private var sky = Sky.CLOUDY
    private var night = false
    /** Sotto c'e' una scena di CarScenes (alba/tramonto): niente cielo proprio. */
    private var overScene = false
    private var dim = false

    private var t = TRAVEL
    /** Quante particelle disegnare rispetto alla schermata intera (meno nelle schede). */
    private var amount = 1f

    /** Cielo fisso (sfumatura, sole o luna) alla misura della vista. */
    private var base: Bitmap? = null
    /** Particelle: 4 numeri a caso fra 0 e 1 per ognuna, sempre gli stessi. */
    private val seeds = Random(7).let { r -> FloatArray(4 * PARTICLES) { r.nextFloat() } }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val cloudPath = Path()
    private val rect = RectF()

    /** Nuovo tempo; true se cambia cio' che si vede (allora conviene animarlo). */
    fun configure(sky: Sky, night: Boolean, overScene: Boolean, dim: Boolean): Boolean {
        val changed = sky != this.sky || night != this.night || overScene != this.overScene
        if (!changed && dim == this.dim) return false
        this.sky = sky; this.night = night; this.overScene = overScene; this.dim = dim
        base = null
        return changed
    }

    fun draw(cv: Canvas, w: Float, h: Float, time: Float) {
        if (w <= 0 || h <= 0) return
        t = time
        val b = base
        if (overScene) cv.drawColor(0x4D000000) // velo sopra la scena: testi leggibili
        else cv.drawBitmap(if (b != null && b.width == w.toInt() && b.height == h.toInt()) b
            else makeBase(w, h).also { base?.recycle(); base = it }, 0f, 0f, bitmapPaint)
        // Schede: particelle in proporzione all'area, rispetto a una schermata di 1600x800 px.
        amount = if (card) (w * h / (1600f * 800f)).coerceIn(0.3f, 1f) else 1f
        val u = min(w, h)
        val clearish = sky == Sky.CLEAR || sky == Sky.PARTLY
        if (!overScene && clearish) {
            if (night) stars(cv, w, h) else sunRays(cv, w, h, u)
        }
        clouds(cv, w, h, u)
        when (sky) {
            Sky.FOG -> fog(cv, w, h)
            Sky.RAIN -> rain(cv, w, h, u, 90)
            Sky.STORM -> { rain(cv, w, h, u, 110); storm(cv, w, h, u) }
            Sky.SNOW -> snow(cv, w, h, u)
            else -> Unit
        }
        if (card) {
            // Scheda: velo uniforme e piu' scuro in basso, dove stanno le ore.
            cv.drawColor(0x40000000)
            fillPaint.shader = LinearGradient(0f, h * 0.4f, 0f, h, 0x00000000, 0x73000000, Shader.TileMode.CLAMP)
            cv.drawRect(0f, h * 0.4f, w, h, fillPaint)
        } else {
            // Velo in basso: il grafico delle ore resta leggibile su qualsiasi cielo.
            fillPaint.shader = LinearGradient(0f, h * 0.45f, 0f, h, 0x00000000, 0x80000000.toInt(), Shader.TileMode.CLAMP)
            cv.drawRect(0f, h * 0.45f, w, h, fillPaint)
        }
        fillPaint.shader = null
        if (dim) cv.drawColor(0x80000000.toInt()) // velo notturno dell'auto
    }

    private fun seed(i: Int, k: Int) = seeds[(4 * i + k) % seeds.size]

    private fun count(n: Int) = (n * amount).toInt().coerceAtLeast(1)

    /** Posizione che scorre e rientra dall'altra parte: [start] + [speed]*t, dentro [0, range). */
    private fun wrap(start: Float, speed: Float, range: Float): Float {
        val v = (start + speed * t) % range
        return if (v < 0) v + range else v
    }

    private fun makeBase(w: Float, h: Float): Bitmap {
        val bmp = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val (top, bottom) = colors()
        cv.drawRect(0f, 0f, w, h, Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h, top, bottom, Shader.TileMode.CLAMP)
        })
        val u = min(w, h)
        if (sky == Sky.CLEAR || sky == Sky.PARTLY) {
            if (night) {
                glow(cv, w * 0.78f, h * 0.30f, u * 0.32f, 0x33DDE6FF)
                cv.drawCircle(w * 0.78f, h * 0.30f, u * 0.07f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE9EEF8.toInt() })
            } else {
                // Nella scheda il sole e' piu' tenue: sotto ci sono i testi.
                glow(cv, w * 0.80f, h * 0.22f, u * 0.75f, if (card) 0x40FFE29A else 0x66FFE29A)
                glow(cv, w * 0.80f, h * 0.22f, u * 0.22f, if (card) 0x99FFF1C4.toInt() else 0xCCFFF1C4.toInt())
            }
        }
        if (sky == Sky.STORM) glow(cv, w * (if (card) 0.88f else 0.72f), h * (if (card) 0.22f else 0.32f), u * 0.28f, 0x33FFE9A0)
        return bmp
    }

    /** Sfumatura del cielo: alto e basso. */
    private fun colors(): Pair<Int, Int> = if (night) when (sky) {
        Sky.CLEAR, Sky.PARTLY -> 0xFF070B1E.toInt() to 0xFF1C2A52.toInt()
        Sky.STORM -> 0xFF07080E.toInt() to 0xFF1B1830.toInt()
        Sky.SNOW -> 0xFF101826.toInt() to 0xFF2E3B52.toInt()
        else -> 0xFF0C1016.toInt() to 0xFF242C3A.toInt()
    } else when (sky) {
        Sky.CLEAR -> 0xFF1D5FAE.toInt() to 0xFF5D9CDB.toInt()
        Sky.PARTLY -> 0xFF2A5E98.toInt() to 0xFF6B93BE.toInt()
        Sky.CLOUDY -> 0xFF3D4856.toInt() to 0xFF66717F.toInt()
        Sky.FOG -> 0xFF4F575F.toInt() to 0xFF7A828B.toInt()
        Sky.RAIN -> 0xFF26333F.toInt() to 0xFF465665.toInt()
        Sky.SNOW -> 0xFF4C6382.toInt() to 0xFF8197B3.toInt()
        Sky.STORM -> 0xFF181B28.toInt() to 0xFF39354D.toInt()
    }

    private fun glow(cv: Canvas, x: Float, y: Float, r: Float, color: Int) {
        cv.drawCircle(x, y, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(x, y, r, color, color and 0x00FFFFFF, Shader.TileMode.CLAMP)
        })
    }

    /** Stelle che brillano: ognuna col suo ritmo. */
    private fun stars(cv: Canvas, w: Float, h: Float) {
        fillPaint.shader = null
        for (i in 0 until count(70)) {
            val a = (0x40 + seed(i, 2) * 0x90) * (0.6f + 0.4f * sin(t * (2f + 3f * seed(i, 3)) + i))
            fillPaint.color = (a.toInt().coerceIn(0, 255) shl 24) or 0xFFFFFF
            cv.drawCircle(seed(i, 0) * w, seed(i, 1) * h * 0.6f, 0.8f + seed(i, 3) * 1.6f, fillPaint)
        }
    }

    /** Raggi tenui che girano piano intorno al sole, e un alone che respira. */
    private fun sunRays(cv: Canvas, w: Float, h: Float, u: Float) {
        val cx = w * 0.80f
        val cy = h * 0.22f
        strokePaint.color = 0x2EFFF1C4
        strokePaint.strokeWidth = u * 0.018f
        for (i in 0 until 12) {
            val a = Math.toRadians((i * 30 + t * 9).toDouble())
            val c = cos(a).toFloat()
            val s = sin(a).toFloat()
            cv.drawLine(cx + c * u * 0.27f, cy + s * u * 0.27f, cx + c * u * 0.5f, cy + s * u * 0.5f, strokePaint)
        }
        fillPaint.shader = RadialGradient(cx, cy, u * 0.3f * (1 + 0.08f * sin(t * 2.2f)), 0x33FFF1C4, 0x00FFF1C4, Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, u * 0.34f, fillPaint)
        fillPaint.shader = null
    }

    /** Nuvole che scorrono verso destra, le piu' grandi piu' lente (sembrano piu' vicine). */
    private fun clouds(cv: Canvas, w: Float, h: Float, u: Float) {
        val count = when (sky) {
            Sky.CLEAR, Sky.FOG -> 0
            Sky.PARTLY -> 3
            else -> if (card) 5 else 7
        }
        fillPaint.shader = null
        fillPaint.color = when {
            sky == Sky.STORM -> 0x803A3F55.toInt()
            night -> 0x55606A80
            sky == Sky.RAIN -> if (card) 0x5590A0B4 else 0x7090A0B4
            card -> 0x4DFFFFFF
            else -> 0x60FFFFFF
        }
        for (i in 0 until count) {
            val s = u * (0.10f + seed(i, 2) * 0.10f)
            val range = w + s * 4
            val x = wrap(seed(i, 0) * range, u * (0.10f - seed(i, 2) * 0.4f * 0.10f), range) - s * 2
            cloud(cv, x, h * (0.08f + seed(i, 1) * 0.35f), s)
        }
    }

    /** Nuvola morbida: un solo tracciato, cosi' con la trasparenza le sovrapposizioni non scuriscono. */
    private fun cloud(cv: Canvas, x: Float, y: Float, s: Float) {
        cloudPath.reset()
        rect.set(x - s * 1.6f, y, x + s * 1.6f, y + s * 0.9f)
        cloudPath.addRoundRect(rect, s * 0.45f, s * 0.45f, Path.Direction.CW)
        cloudPath.addCircle(x - s * 0.7f, y + s * 0.1f, s * 0.6f, Path.Direction.CW)
        cloudPath.addCircle(x + s * 0.15f, y - s * 0.15f, s * 0.85f, Path.Direction.CW)
        cloudPath.addCircle(x + s * 0.95f, y + s * 0.15f, s * 0.55f, Path.Direction.CW)
        cv.drawPath(cloudPath, fillPaint)
    }

    /** Banchi di nebbia che ondeggiano a destra e sinistra. */
    private fun fog(cv: Canvas, w: Float, h: Float) {
        fillPaint.shader = null
        // Nella scheda banchi piu' alti e piu' tenui: velatura, non righe dietro i testi.
        fillPaint.color = if (card) 0x17FFFFFF else 0x26FFFFFF
        val band = if (card) 0.12f else 0.06f
        for (i in 0 until 6) {
            val y = h * (0.15f + i * 0.14f) - (if (card) h * 0.03f else 0f)
            val dx = sin(t * 0.9f + i * 1.7f) * w * 0.06f
            rect.set(-w * 0.1f + seed(i, 0) * w * 0.2f + dx, y, w * (0.8f + seed(i, 1) * 0.3f) + dx, y + h * band)
            cv.drawRoundRect(rect, h * band / 2, h * band / 2, fillPaint)
        }
    }

    /** Gocce oblique che cadono e rientrano dall'alto. */
    private fun rain(cv: Canvas, w: Float, h: Float, u: Float, n: Int) {
        strokePaint.color = 0x5599C4FF
        strokePaint.strokeWidth = u * (if (card) 0.009f else 0.006f)
        for (i in 0 until count(n)) {
            val len = u * (0.04f + seed(i, 2) * 0.04f) * (if (card) 1.6f else 1f)
            val speed = h * (0.9f + seed(i, 3) * 0.6f)
            val y = wrap(seed(i, 1) * (h + len), speed, h + len) - len
            val x = wrap(seed(i, 0) * w * 1.2f, -speed * 0.35f, w * 1.2f)
            cv.drawLine(x, y, x - len * 0.35f, y + len, strokePaint)
        }
    }

    /** Fiocchi che scendono piano ondeggiando. */
    private fun snow(cv: Canvas, w: Float, h: Float, u: Float) {
        fillPaint.shader = null
        fillPaint.color = 0x99FFFFFF.toInt()
        val big = if (card) 1.5f else 1f
        for (i in 0 until count(110)) {
            val r = u * (0.004f + seed(i, 2) * 0.008f) * big
            val y = wrap(seed(i, 1) * h, h * (0.08f + seed(i, 3) * 0.12f), h + r * 2) - r
            val x = seed(i, 0) * w + sin(t * (1f + seed(i, 3)) + i) * u * 0.03f
            cv.drawCircle(x, y, r, fillPaint)
        }
    }

    /** Fulmine sempre visibile e, mentre si muove, quattro lampi che illuminano il cielo. */
    private fun storm(cv: Canvas, w: Float, h: Float, u: Float) {
        val flash = maxOf(pulse(0.5f, 0.35f), pulse(2.0f, 0.3f), pulse(5.5f, 0.3f), pulse(8.5f, 0.35f))
        // Nella scheda il fulmine sta nell'angolo, piu' piccolo: accanto c'e' la temperatura.
        val x = w * (if (card) 0.88f else 0.72f)
        val y = h * (if (card) 0.10f else 0.18f)
        val s = u * (if (card) 0.22f else 0.28f)
        cloudPath.reset()
        cloudPath.moveTo(x, y)
        cloudPath.lineTo(x - s * 0.25f, y + s * 0.55f)
        cloudPath.lineTo(x - s * 0.05f, y + s * 0.55f)
        cloudPath.lineTo(x - s * 0.2f, y + s)
        cloudPath.lineTo(x + s * 0.2f, y + s * 0.4f)
        cloudPath.lineTo(x, y + s * 0.4f)
        cloudPath.lineTo(x + s * 0.15f, y)
        cloudPath.close()
        fillPaint.shader = null
        val alpha = if (card) 0x80 else 0xCC
        fillPaint.color = ((alpha + (0x33 * flash)).toInt().coerceAtMost(255) shl 24) or 0xFFE9A0
        cv.drawPath(cloudPath, fillPaint)
        if (flash > 0) cv.drawColor(((0x59 * flash).toInt() shl 24) or 0xFFFFFF)
    }

    /** 1 al tempo [at], 0 a [width] secondi di distanza: un lampo. */
    private fun pulse(at: Float, width: Float) = (1f - abs(t - at) / width).coerceAtLeast(0f)

    companion object {
        /** Tempo virtuale percorso dal movimento: a questo punto l'immagine e' ferma. */
        const val TRAVEL = 10f
        private const val PARTICLES = 128
    }
}

/**
 * Sfondo della schermata Meteo ([CarWeatherActivity]).
 *
 * All'ingresso ([animateIn]) il tempo si muove per circa 15 secondi: la pioggia cade, la neve
 * scende ondeggiando, le nuvole scorrono, i raggi del sole girano, le stelle brillano, il
 * temporale lampeggia. Poi rallenta e si ferma sull'immagine fissa (lo stesso disegno al tempo
 * [SkyPainter.TRAVEL]): durante la guida uno sfondo sempre in movimento distrae e consuma.
 */
internal class SkyView(context: Context) : View(context) {
    private val painter = SkyPainter(card = false)
    private var t = SkyPainter.TRAVEL
    private var animator: ValueAnimator? = null

    /** Nuovo tempo; true se cambia cio' che si vede (allora conviene animarlo). */
    fun configure(sky: Sky, night: Boolean, overScene: Boolean, dim: Boolean): Boolean {
        invalidate()
        return painter.configure(sky, night, overScene, dim)
    }

    /** Qualche secondo di movimento che rallenta fino a fermarsi. */
    fun animateIn() {
        if (AnimationSaver.on) return stop() // telefono caldo: subito l'immagine ferma
        animator?.cancel()
        t = 0f
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ANIM_MS
            interpolator = DecelerateInterpolator(1.2f)
            addUpdateListener { t = SkyPainter.TRAVEL * (it.animatedValue as Float); invalidate() }
            start()
        }
    }

    /** Ferma subito sull'immagine fissa (schermata nascosta). */
    fun stop() {
        animator?.cancel()
        animator = null
        t = SkyPainter.TRAVEL
        invalidate()
    }

    override fun onDraw(cv: Canvas) {
        painter.draw(cv, width.toFloat(), height.toFloat(), t)
    }

    private companion object {
        /** Durata reale del movimento (rallenta fino a fermarsi). */
        const val ANIM_MS = 15_000L
    }
}

/**
 * Sfondo della scheda Meteo del cruscotto: lo stesso cielo della schermata Meteo, alla misura
 * della scheda, con gli angoli arrotondati (contorno per [View.setClipToOutline]).
 *
 * Si muove solo per [ANIM_MS] dopo [animateFrom] (cruscotto apparso, tempo cambiato), poi resta
 * fermo: sull'auto uno sfondo sempre in movimento distrae e ogni fotogramma cambiato va
 * ricodificato nel video verso l'auto. Il movimento e' calcolato dall'istante d'inizio, non da
 * un contatore: una scheda ricostruita a meta' (build() del cruscotto) prosegue senza salti.
 * 30 fotogrammi al secondo, come le icone ([IconClock]), e solo a finestra visibile.
 * Senza dati ([sky] null) e' il fondo scuro delle altre schede.
 */
internal class SkyDrawable(private val radius: Float, private val plain: IntArray) : Drawable() {
    private val painter = SkyPainter(card = true)
    private var sky: Sky? = null
    private var from = 0L
    private var animator: TimeAnimator? = null
    private val plainPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    /** Nuovo tempo ([sky] null = nessun dato); true se cambia cio' che si vede. */
    fun configure(sky: Sky?, night: Boolean, dim: Boolean): Boolean {
        val changed = if (sky == null) this.sky != null
        else painter.configure(sky, night, false, dim) || this.sky == null
        this.sky = sky
        invalidateSelf()
        return changed
    }

    /** Movimento dall'istante [startedAt] (SystemClock.elapsedRealtime), se non e' gia' finito. */
    fun animateFrom(startedAt: Long) {
        from = startedAt
        if (AnimationSaver.on || sky == null || SystemClock.elapsedRealtime() - from >= ANIM_MS) { stop(); return }
        if (animator != null) return
        animator = TimeAnimator().apply {
            var drawn = -FRAME_MS
            setTimeListener { _, total, _ ->
                val view = callback as? View
                // Scheda tolta (cruscotto ricostruito), finestra nascosta o auto su altro: ci si ferma.
                if (view == null || !view.isAttachedToWindow || view.windowVisibility != View.VISIBLE || CarScreen.hides(view) || AnimationSaver.on ||
                    SystemClock.elapsedRealtime() - from >= ANIM_MS) {
                    stop(); return@setTimeListener
                }
                if (total - drawn < FRAME_MS) return@setTimeListener
                drawn = total
                invalidateSelf()
            }
            start()
        }
    }

    /** Ferma sull'immagine fissa. */
    fun stop() {
        animator?.cancel()
        animator = null
        from = 0L
        invalidateSelf()
    }

    /** Tempo virtuale: rallenta fino a fermarsi su [SkyPainter.TRAVEL], come DecelerateInterpolator(1.2). */
    private fun time(): Float {
        if (from == 0L) return SkyPainter.TRAVEL
        val p = ((SystemClock.elapsedRealtime() - from).toFloat() / ANIM_MS).coerceIn(0f, 1f)
        return SkyPainter.TRAVEL * (1f - (1f - p).pow(2.4f))
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        if (sky == null) {
            box.set(b)
            plainPaint.shader = LinearGradient(box.left, box.top, box.right, box.bottom, plain[0], plain[1], Shader.TileMode.CLAMP)
            canvas.drawRoundRect(box, radius, radius, plainPaint)
            return
        }
        canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        painter.draw(canvas, b.width().toFloat(), b.height().toFloat(), time())
        canvas.restore()
    }

    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds, radius)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        /** Durata del movimento della scheda: breve, e' uno sfondo visto con la coda dell'occhio. */
        const val ANIM_MS = 6_000L
        private const val FRAME_MS = 33L
    }
}
