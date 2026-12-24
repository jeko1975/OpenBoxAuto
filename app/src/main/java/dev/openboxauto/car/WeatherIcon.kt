package dev.openboxauto.car

import android.animation.TimeAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Icona del tempo disegnata e animata, per la scheda Meteo del cruscotto e la schermata Meteo:
 * sole con i raggi che girano, luna con le stelle che brillano, nuvola che ondeggia, gocce che
 * cadono, fiocchi che scendono, fulmine che lampeggia, nebbia che scorre.
 *
 * Disegnata nel codice e non con le emoji: quelle di ColorOS non si animano e alcune (nebbia)
 * sono riquadri grigi. Si muove sempre, su richiesta, ma solo mentre la finestra e' visibile
 * ([IconClock]): con un'app aperta sopra l'animazione si ferma e non ridisegna per niente.
 */
class WeatherIconView(context: Context) : View(context) {

    private var code = -1
    private var isDay = true
    private val painter = WeatherIconPainter()
    private val clock = IconClock(this)

    /** Sfasamento in secondi: icone vicine non si muovono tutte insieme. */
    var phase = 0f

    /** Per la scheda del cruscotto, che resta sullo schermo per ore: vedi [IconClock.fps]. */
    fun calm() = apply { clock.fps = IconClock.CALM_FPS }

    /** Tempo da mostrare (codice WMO). */
    fun setWeather(code: Int, isDay: Boolean) {
        if (code == this.code && isDay == this.isDay) return
        this.code = code
        this.isDay = isDay
        invalidate()
        clock.update(code >= 0)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        clock.update(code >= 0)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        clock.update(code >= 0)
    }

    override fun onDetachedFromWindow() {
        clock.stop()
        super.onDetachedFromWindow()
    }

    override fun onDraw(cv: Canvas) {
        val s = min(width, height).toFloat()
        cv.save()
        cv.translate((width - s) / 2, (height - s) / 2)
        painter.draw(cv, code, isDay, s, clock.t + phase)
        cv.restore()
    }
}

/**
 * Tempo delle icone animate di una vista: un TimeAnimator a 30 fotogrammi al secondo che la
 * ridisegna, solo mentre la vista e' attaccata, la sua finestra si vede e l'auto mostra
 * OpenBoxAuto ([CarScreen]) e il telefono non e' caldo ([AnimationSaver]). La vista chiama [update] quando cambia qualcosa (attacco, visibilita', dati) e [stop] quando si stacca.
 */
class IconClock(private val view: View) {
    /** Secondi di animazione, avvolti su un'ora (i float restano precisi dopo giorni). */
    var t = 0f
        private set
    /**
     * Fotogrammi al secondo delle schede che restano a lungo sullo schermo ([CALM_FPS], [TRIP_FPS]), sullo
     * stesso battito per tutte; 0 = 30, ognuna per conto suo. Ogni fotogramma, anche di un'icona piccola, fa
     * ricomporre lo schermo al telefono e codificare il video per l'auto: cinque icone ognuna col suo tempo
     * tenevano il cruscotto a 30. Si puo' cambiare mentre si muove, ma non da o verso 0.
     */
    var fps = 0
    private var animator: TimeAnimator? = null
    private var ticking = false
    private var tickFrom = 0f
    private var tickStart = 0L
    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            t = (tickFrom + (now - tickStart) / 1000f) % 3600f
            if (view.getGlobalVisibleRect(seen)) view.invalidate()
            view.postDelayed(this, untilNext(now, fps))
        }
    }
    private var active = false
    private val seen = android.graphics.Rect()
    private val onScreen: () -> Unit = { sync() }

    fun update(active: Boolean) {
        this.active = active
        if (view.isAttachedToWindow) { CarScreen.listen(onScreen); AnimationSaver.listen(onScreen) }
        sync()
    }

    private fun sync() {
        val run = active && view.isAttachedToWindow && view.windowVisibility == View.VISIBLE && !CarScreen.hides(view) && !AnimationSaver.on
        if (run && fps > 0) {
            if (ticking) return
            ticking = true
            // Il tempo riparte da dove era, come sotto.
            tickFrom = t
            tickStart = SystemClock.uptimeMillis()
            view.postDelayed(tick, untilNext(tickStart, fps))
        } else if (run && animator == null) {
            animator = TimeAnimator().apply {
                // Il tempo riparte da dove era: niente salti quando la schermata torna visibile.
                val from = t
                var drawn = -FRAME_MS
                setTimeListener { _, total, _ ->
                    // 30 fotogrammi al secondo bastano per icone piccole e dimezzano il lavoro
                    // di disegno e di codifica video per l'auto rispetto ai 60 dello schermo.
                    if (total - drawn < FRAME_MS) return@setTimeListener
                    drawn = total
                    t = (from + total / 1000f) % 3600f
                    // Una scheda scorsa fuori dallo schermo non si ridisegna.
                    if (view.getGlobalVisibleRect(seen)) view.invalidate()
                }
                start()
            }
        } else if (!run) halt()
    }

    /** Da chiamare quando la vista si stacca. */
    fun stop() {
        CarScreen.unlisten(onScreen)
        AnimationSaver.unlisten(onScreen)
        halt()
    }

    private fun halt() {
        animator?.cancel()
        animator = null
        if (ticking) { ticking = false; view.removeCallbacks(tick) }
    }

    internal companion object {
        /** Un fotogramma ogni 33 ms: circa 30 al secondo. */
        private const val FRAME_MS = 33L
        /** Movimenti lenti che restano sullo schermo per ore: icone del Meteo, Navigazione in attesa. */
        const val CALM_FPS = 10
        /** Navigazione con un viaggio: la manovra si muove piu' in fretta. */
        const val TRIP_FPS = 15

        /** Millisecondi da [now] al prossimo battito di [fps] al secondo: chi aspetta cosi' si sveglia insieme agli altri. */
        fun untilNext(now: Long, fps: Int): Long = ((now * fps / 1000 + 1) * 1000 + fps - 1) / fps - now
    }
}

/** Disegno delle icone del tempo, usato da [WeatherIconView] e dal grafico delle ore. */
class WeatherIconPainter {

    /** Tempo in secondi del disegno in corso. */
    private var t = 0f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val path = Path()
    private val rect = RectF()

    /** Disegna l'icona del codice WMO [code] nel quadrato (0,0)-(s,s), al tempo [time] in secondi. */
    fun draw(cv: Canvas, code: Int, isDay: Boolean, s: Float, time: Float) {
        if (s <= 0 || code < 0) return
        t = time
        cv.save()
        when (code) {
            0 -> if (isDay) sun(cv, s * 0.5f, s * 0.5f, s * 0.24f) else moon(cv, s, s * 0.5f, s * 0.5f, s * 0.28f, true)
            1, 2 -> {
                if (isDay) sun(cv, s * 0.62f, s * 0.36f, s * 0.19f) else moon(cv, s, s * 0.64f, s * 0.36f, s * 0.2f, false)
                cloud(cv, s, s * 0.44f, s * 0.64f, s * 0.16f, CLOUD_LIGHT)
            }
            3 -> {
                cloud(cv, s, s * 0.62f, s * 0.42f, s * 0.12f, CLOUD_GREY)
                cloud(cv, s, s * 0.44f, s * 0.6f, s * 0.17f, CLOUD_LIGHT)
            }
            45, 48 -> {
                cloud(cv, s, s * 0.5f, s * 0.36f, s * 0.15f, CLOUD_GREY)
                fog(cv, s)
            }
            51, 53, 55, 56, 57 -> { cloud(cv, s, s * 0.5f, s * 0.38f, s * 0.17f, CLOUD_RAIN); drops(cv, s, 3, 0.6f) }
            61, 63, 65, 66, 67, 80, 81, 82 -> { cloud(cv, s, s * 0.5f, s * 0.38f, s * 0.17f, CLOUD_RAIN); drops(cv, s, 4, 1f) }
            71, 73, 75, 77, 85, 86 -> { cloud(cv, s, s * 0.5f, s * 0.38f, s * 0.17f, CLOUD_LIGHT); flakes(cv, s) }
            95, 96, 99 -> {
                cloud(cv, s, s * 0.5f, s * 0.36f, s * 0.17f, CLOUD_STORM)
                drops(cv, s, 3, 1f)
                bolt(cv, s)
            }
            else -> cloud(cv, s, s * 0.5f, s * 0.5f, s * 0.17f, CLOUD_GREY)
        }
        cv.restore()
    }

    /** Sole: alone che respira, raggi che girano, disco caldo. */
    private fun sun(cv: Canvas, x: Float, y: Float, r: Float) {
        // Le sfumature prendono la trasparenza del pennello: senza questa riga il sole disegnato
        // dopo un fulmine resta sbiadito.
        fill.alpha = 255
        fill.shader = RadialGradient(x, y, r * 2.2f, 0x66FFD54F, 0x00FFD54F, Shader.TileMode.CLAMP)
        cv.drawCircle(x, y, r * (2f + 0.15f * sin(t * 2.5f)), fill)
        fill.shader = null
        stroke.color = SUN
        stroke.strokeWidth = r * 0.22f
        for (i in 0 until 8) {
            val a = Math.toRadians((i * 45 + t * 40).toDouble())
            val c = cos(a).toFloat()
            val sn = sin(a).toFloat()
            cv.drawLine(x + c * r * 1.35f, y + sn * r * 1.35f, x + c * r * 1.75f, y + sn * r * 1.75f, stroke)
        }
        fill.shader = RadialGradient(x - r * 0.3f, y - r * 0.3f, r * 1.3f, 0xFFFFE58A.toInt(), 0xFFFFB300.toInt(), Shader.TileMode.CLAMP)
        cv.drawCircle(x, y, r, fill)
        fill.shader = null
    }

    /** Falce di luna; di sereno anche due stelle che brillano. */
    private fun moon(cv: Canvas, s: Float, x: Float, y: Float, r: Float, stars: Boolean) {
        path.reset()
        path.addCircle(x, y, r, Path.Direction.CW)
        val cut = Path().apply { addCircle(x + r * 0.55f, y - r * 0.35f, r * 0.85f, Path.Direction.CW) }
        path.op(cut, Path.Op.DIFFERENCE)
        fill.shader = null
        fill.color = MOON
        cv.drawPath(path, fill)
        if (stars) {
            star(cv, s * 0.78f, s * 0.22f, s * 0.05f, 0.5f + 0.5f * sin(t * 3f))
            star(cv, s * 0.84f, s * 0.58f, s * 0.035f, 0.5f + 0.5f * sin(t * 2.3f + 2f))
        }
    }

    private fun star(cv: Canvas, x: Float, y: Float, r: Float, k: Float) {
        stroke.color = (((0.35f + 0.65f * k) * 255).toInt() shl 24) or 0xFFFFFF
        stroke.strokeWidth = r * 0.35f
        cv.drawLine(x - r, y, x + r, y, stroke)
        cv.drawLine(x, y - r, x, y + r, stroke)
    }

    /** Nuvola morbida che ondeggia piano a destra e sinistra. */
    private fun cloud(cv: Canvas, s: Float, x0: Float, y: Float, r: Float, color: Int) {
        val x = x0 + sin(t * 1.4f + x0) * s * 0.035f
        path.reset()
        // Path.op della luna lascia il riempimento pari-dispari e reset() non lo azzera: senza questa
        // riga i cerchi sovrapposti della nuvola si bucano.
        path.fillType = Path.FillType.WINDING
        rect.set(x - r * 1.9f, y - r * 0.1f, x + r * 1.9f, y + r * 0.95f)
        path.addRoundRect(rect, r * 0.52f, r * 0.52f, Path.Direction.CW)
        path.addCircle(x - r * 0.75f, y, r * 0.7f, Path.Direction.CW)
        path.addCircle(x + r * 0.2f, y - r * 0.3f, r, Path.Direction.CW)
        path.addCircle(x + r * 1.05f, y + r * 0.12f, r * 0.62f, Path.Direction.CW)
        fill.shader = null
        fill.color = color
        cv.drawPath(path, fill)
    }

    /** Gocce che cadono sotto la nuvola e ricominciano dall'alto, sfumando in fondo. */
    private fun drops(cv: Canvas, s: Float, count: Int, size: Float) {
        stroke.strokeWidth = s * 0.045f * size
        val top = s * 0.6f
        val fall = s * 0.32f
        for (i in 0 until count) {
            val p = ((t * 1.3f + i / count.toFloat()) % 1f)
            val x = s * (0.3f + 0.4f * i / (count - 1).coerceAtLeast(1)) - p * s * 0.05f
            val y = top + p * fall
            stroke.color = (((1f - p) * 255).toInt().coerceIn(0, 255) shl 24) or (RAIN and 0xFFFFFF)
            cv.drawLine(x, y, x - s * 0.025f, y + s * 0.09f * size, stroke)
        }
    }

    /** Fiocchi che scendono ondeggiando. */
    private fun flakes(cv: Canvas, s: Float) {
        for (i in 0 until 3) {
            val p = ((t * 0.55f + i / 3f) % 1f)
            val x = s * (0.32f + 0.18f * i) + sin(t * 2f + i * 2f) * s * 0.04f
            val y = s * 0.62f + p * s * 0.32f
            val a = (if (p > 0.7f) (1f - p) / 0.3f else 1f).coerceIn(0f, 1f)
            stroke.color = ((a * 255).toInt() shl 24) or 0xFFFFFF
            stroke.strokeWidth = s * 0.025f
            val r = s * 0.045f
            for (k in 0 until 3) {
                val ang = Math.toRadians((k * 60 + t * 60).toDouble())
                val c = cos(ang).toFloat() * r
                val sn = sin(ang).toFloat() * r
                cv.drawLine(x - c, y - sn, x + c, y + sn, stroke)
            }
        }
    }

    /** Fulmine che lampeggia: acceso pieno ogni tanto, tenue fra un lampo e l'altro. */
    private fun bolt(cv: Canvas, s: Float) {
        val phase = (t * 0.7f) % 1f
        val k = if (phase < 0.12f) 1f - abs(phase - 0.06f) / 0.06f * 0.5f else 0.55f
        path.reset()
        path.moveTo(s * 0.55f, s * 0.5f)
        path.lineTo(s * 0.42f, s * 0.72f)
        path.lineTo(s * 0.52f, s * 0.72f)
        path.lineTo(s * 0.45f, s * 0.93f)
        path.lineTo(s * 0.64f, s * 0.65f)
        path.lineTo(s * 0.54f, s * 0.65f)
        path.lineTo(s * 0.62f, s * 0.5f)
        path.close()
        fill.shader = null
        fill.color = ((k * 255).toInt().coerceIn(0, 255) shl 24) or (SUN and 0xFFFFFF)
        cv.drawPath(path, fill)
    }

    /** Righe di nebbia che scorrono avanti e indietro. */
    private fun fog(cv: Canvas, s: Float) {
        stroke.color = 0xCCE3E9F0.toInt()
        stroke.strokeWidth = s * 0.06f
        for (i in 0 until 3) {
            val y = s * (0.62f + i * 0.13f)
            val dx = sin(t * 1.5f + i * 1.8f) * s * 0.07f
            val inset = if (i == 1) 0.12f else 0.2f
            cv.drawLine(s * inset + dx, y, s * (1 - inset) + dx, y, stroke)
        }
    }

    companion object {
        private const val SUN = 0xFFFFC94A.toInt()
        private const val MOON = 0xFFE8EEF8.toInt()
        private const val RAIN = 0xFF6CB6FF.toInt()
        private const val CLOUD_LIGHT = 0xFFF2F5F9.toInt()
        private const val CLOUD_GREY = 0xFFB9C3CF.toInt()
        private const val CLOUD_RAIN = 0xFFA9B6C6.toInt()
        private const val CLOUD_STORM = 0xFF7F8899.toInt()
    }
}
