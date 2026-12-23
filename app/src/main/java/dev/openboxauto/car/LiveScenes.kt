package dev.openboxauto.car

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import dev.openboxauto.car.SceneKit.Profile
import dev.openboxauto.car.SceneKit.alpha
import dev.openboxauto.car.SceneKit.c
import dev.openboxauto.car.SceneKit.clouds
import dev.openboxauto.car.SceneKit.colors
import dev.openboxauto.car.SceneKit.fbm
import dev.openboxauto.car.SceneKit.fill
import dev.openboxauto.car.SceneKit.glow
import dev.openboxauto.car.SceneKit.lerp
import dev.openboxauto.car.SceneKit.mix
import dev.openboxauto.car.SceneKit.noise
import dev.openboxauto.car.SceneKit.pines
import dev.openboxauto.car.SceneKit.pixels
import dev.openboxauto.car.SceneKit.ridged
import dev.openboxauto.car.SceneKit.stars
import dev.openboxauto.car.SceneKit.step
import dev.openboxauto.car.SceneKit.terrain
import dev.openboxauto.car.SceneKit.vertical
import dev.openboxauto.car.SceneKit.vignette
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Gli sfondi animati. Tutto cio' che sta fermo si prepara una volta in bitmap; a ogni
 * fotogramma si spostano solo poche sagome gia' pronte, cosi' costa poco anche ai telefoni
 * vecchi. Il movimento e' lento e senza lampi: e' uno sfondo, non deve chiamare lo sguardo.
 */
internal object LiveScenes {

    /** Uno sfondo animato gia' preparato alla sua misura; [draw] lo disegna al secondo t. */
    fun interface Frame { fun draw(cv: Canvas, t: Float) }

    private const val TAU = 2 * PI.toFloat()

    private fun still(w: Float, h: Float, draw: (Canvas) -> Unit): Bitmap =
        Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }

    private fun paint() = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    /** Macchia di luce tonda, da spostare e allargare. */
    private fun blob(size: Int, color: Int, core: Float = 0f): Bitmap = pixels(size.toFloat(), size.toFloat(), size) { u, v ->
        val d = kotlin.math.sqrt((u - .5f) * (u - .5f) + (v - .5f) * (v - .5f)) * 2
        val a = (1 - d).coerceIn(0f, 1f)
        val s = a * a * (3 - 2 * a)
        val hot = if (core > 0f) step(core + 0.02f, core * 0.5f, d) else 0f
        // un filo di grana: allargata non mostra gradini
        val grain = ((u * 9973f + v * 7919f) * 97f).let { it - kotlin.math.floor(it) - 0.5f } / 255f
        alpha(mix(color, -1, hot * 0.9f), if (s <= 0f) 0f else max(s * (color ushr 24) / 255f, hot) + grain)
    }

    // ---- aurora sul lago ----

    fun aurora(w: Float, h: Float): Frame {
        val asp = w / h
        val hz = h * 0.70f
        val sky = still(w, h) { cv ->
            vertical(cv, w, 0f, hz, colors(0xFF040A1C, 0xFF08182F, 0xFF0D2C42, 0xFF1B4A56))
            stars(cv, w, h, 420, 23, hz)
            vertical(cv, w, hz, h, colors(0xFF123640, 0xFF0A2030, 0xFF050E1A))
        }
        val front = still(w, h) { cv ->
            cv.save(); cv.clipRect(0f, 0f, w, hz)
            terrain(cv, w, h, Profile { x -> 0.72f - 0.20f * (ridged(x * 1.5f, 0.5f, 44, 6) - 0.35f) }, c(0xFF35606C), c(0xFF10263A), c(0xFF1C4250), 0.6f, 0.14f, 44, 0.4f, 0.25f, 0.9f, 0.012f, true)
            pines(cv, w, h, Profile { x -> 0.706f - 0.02f * noise(x * 2f, 1f, 5) }, 0.015f, 0.05f, 0.014f, 6, c(0xFF081622), c(0xFF050D16))
            cv.restore()
            // riva davanti, con gli abeti ai lati
            pines(cv, w, h, Profile { x -> val d = abs(x / asp - 0.5f) * 2; 1.03f - 0.10f * step(0.45f, 1f, d) + 0.01f * noise(x * 5f, 3f, 9) }, 0.05f, 0.24f, 0.040f, 15, c(0xFF050C16), c(0xFF02060C))
        }
        // una lama di luce: bordo basso netto e verde, poi su fino al viola
        val blade = pixels(24f, 256f, 256) { u, v ->
            val side = 1 - abs(u * 2 - 1); val s = side * side * (3 - 2 * side)
            val up = 1 - v
            val a = step(0f, 0.07f, up) * (1 - step(0.05f, 1f, up)).pow(1.5f)
            alpha(SceneKit.ramp(colors(0xFFB8FFD0, 0xFF46F0A0, 0xFF22C8A8, 0xFF3C80D0, 0xFF8048C8, 0xFF8048C8), up * 1.15f), a * s)
        }
        val add = paint().apply { xfermode = SceneKit.ADD }
        val plain = paint()
        val at = RectF()
        val curtains = 3
        val n = (asp * 38).toInt().coerceIn(24, 90)
        return Frame { cv, t ->
            cv.drawBitmap(sky, 0f, 0f, plain)
            for (mirrored in 0..1) {
                cv.save()
                if (mirrored == 0) cv.clipRect(0f, 0f, w, hz)
                else { cv.clipRect(0f, hz, w, h); cv.scale(1f, -0.62f, 0f, hz) }
                for (k in 0 until curtains) {
                    val drift = t * (0.020f + 0.007f * k)
                    val stepX = w * 1.3f / n
                    for (i in 0 until n) {
                        val f = i / n.toFloat() * asp
                        val fold = 0.085f * sin(f * 2.3f + drift * 5f + k * 2.1f) + 0.045f * sin(f * 5.1f - drift * 7f + k)
                        val glow = noise(f * 2.6f + drift * 4f + k * 9f, t * 0.05f + k, 3)
                        val ray = 0.60f + 0.40f * noise(f * 15f - drift * 9f, t * 0.16f, 11 + k)
                        val a = step(0.22f, 0.78f, glow) * ray * (0.50f - 0.09f * k)
                        if (a < 0.015f) continue
                        val x = -w * 0.15f + i * stepX + fold * h * 0.9f
                        val foot = (0.50f - 0.10f * k + fold) * h
                        val tall = h * (0.34f + 0.26f * glow + 0.05f * k)
                        at.set(x - stepX * 1.25f, foot - tall, x + stepX * 1.25f, foot)
                        add.alpha = (a * 255 * if (mirrored == 0) 1f else 0.42f).toInt()
                        cv.drawBitmap(blade, null, at, add)
                    }
                }
                cv.restore()
            }
            cv.drawBitmap(front, 0f, 0f, plain)
        }
    }

    // ---- mare di luna ----

    fun moonSea(w: Float, h: Float): Frame {
        val asp = w / h
        val hz = h * 0.56f
        val mx = w * 0.64f; val my = h * 0.25f
        val base = still(w, h) { cv ->
            vertical(cv, w, 0f, hz, colors(0xFF081230, 0xFF142A5C, 0xFF31538C, 0xFF6C86B0))
            stars(cv, w, h, 260, 71, hz * 0.8f)
            glow(cv, mx, my, h * 0.75f, c(0x8CB8D0FF))
            glow(cv, mx, my, h * 0.20f, c(0xB3E6EEFF))
            val r = h * 0.060f
            val moon = pixels(r * 2, r * 2, 160) { u, v -> mix(c(0xFFFBF9EC), c(0xFFC2C8DC), step(0.40f, 0.78f, fbm(u * 3.2f, v * 3.2f, 6, 4)) * 0.55f) }
            cv.drawCircle(mx, my, r, SceneKit.textured(moon, mx - r, my - r, mx + r, my + r))
            SceneKit.water(cv, w, h, hz, colors(0xFF5C78A8, 0xFF2E4E88, 0xFF18305F, 0xFF0C1A3E), c(0xFF060E26), 0.45f, 0.64f, c(0xFFBFD2F4), 0.42f, 0.12f, 9)
            vignette(cv, w, h, 0.35f)
        }
        val veil = still(w * 1.6f / 3, hz / 3) { cv ->
            clouds(cv, w * 1.6f / 3, h / 3, 0f, hz / 3, 0.47f, 0.9f, 6f, 52, c(0xCCB8C8E8), c(0x99304674), 0.4f, 0.4f)
        }
        val lens = blob(64, c(0xFFEAF1FF))
        class Spark(val x: Float, val y: Float, val half: Float, val thick: Float, val speed: Float, val phase: Float, val power: Float)
        val r = Random(5)
        val sparks = List((asp * 95).toInt()) {
            val v = r.nextFloat().pow(1.35f)
            val spread = (0.035f + 0.30f * v) * (r.nextFloat() + r.nextFloat() + r.nextFloat() - 1.5f) / 0.75f
            Spark(mx + spread * h, hz + h * 0.004f + (h - hz) * v, h * (0.007f + 0.050f * v) * (0.6f + r.nextFloat() * 0.8f), h * (0.0014f + 0.0065f * v), 0.5f + r.nextFloat() * 0.8f, r.nextFloat() * TAU, 0.35f + 0.65f * r.nextFloat())
        }
        val plain = paint(); val add = paint().apply { xfermode = SceneKit.ADD }
        val at = RectF()
        return Frame { cv, t ->
            cv.drawBitmap(base, 0f, 0f, plain)
            // nuvole sottili: due copie sfalsate che si danno il cambio, senza giunta
            val span = w * 1.6f
            for (k in 0..1) {
                val phase = ((t / 260f + k * 0.5f) % 1f)
                plain.alpha = (255 * 0.75f * sin(phase * PI.toFloat())).toInt()
                val x = -w * 0.5f + (phase - 0.5f) * w * 0.9f + w * 0.2f
                at.set(x, 0f, x + span, hz)
                cv.save(); cv.clipRect(0f, 0f, w, hz); cv.drawBitmap(veil, null, at, plain); cv.restore()
            }
            plain.alpha = 255
            for (s in sparks) {
                val a = (0.5f + 0.5f * sin(t * s.speed + s.phase)).pow(2.2f) * s.power
                if (a < 0.02f) continue
                val x = s.x + sin(t * 0.21f + s.phase * 3f) * s.half * 0.6f
                val y = s.y + sin(t * 0.5f + s.phase) * s.thick * 0.8f
                val hw = s.half * (0.7f + 0.6f * a)
                at.set(x - hw, y - s.thick, x + hw, y + s.thick)
                add.alpha = (a * 215).toInt()
                cv.drawBitmap(lens, null, at, add)
            }
        }
    }

    // ---- lucciole nel bosco ----

    fun fireflies(w: Float, h: Float): Frame {
        val asp = w / h
        val base = still(w, h) { SceneArt.forest(it, w, h, night = true) }
        val fog = pixels(480f, 120f, 480) { u, v ->
            val e = 1 - abs(v * 2 - 1)
            // rientra su se stessa ai bordi: scorre senza giunta
            val n = lerp(fbm(u * 5f, v * 2f, 6, 4), fbm(u * 5f - 5f, v * 2f, 6, 4), step(0.6f, 1f, u))
            alpha(c(0xFF8FCFC4), e * e * step(0.32f, 0.85f, n) * 0.42f)
        }
        val halo = blob(96, c(0xB3D8F070)); val core = blob(32, c(0xFFFFF6B0), 0.5f)
        val r = Random(17)
        class Fly(val x: Float, val y: Float, val size: Float, val a: FloatArray)
        val flies = List((asp * 15).toInt() + 6) {
            val depth = r.nextFloat()
            Fly(r.nextFloat() * asp, 0.42f + 0.52f * r.nextFloat(), 0.0035f + 0.0065f * depth * depth, FloatArray(6) { r.nextFloat() })
        }
        val plain = paint(); val add = paint().apply { xfermode = SceneKit.ADD }
        val at = RectF()
        return Frame { cv, t ->
            cv.drawBitmap(base, 0f, 0f, plain)
            for (k in 0..1) {
                val fw = w * (1.5f + 0.4f * k); val y = h * (0.62f + 0.16f * k); val half = h * 0.13f
                var x = -((t * h * (0.010f + 0.006f * k)) % fw)
                while (x < w) { at.set(x, y - half, x + fw + 1, y + half); cv.drawBitmap(fog, null, at, plain); x += fw }
            }
            for (f in flies) {
                val a = f.a
                val x = f.x + 0.075f * sin(t * (0.10f + 0.12f * a[0]) + a[1] * TAU) + 0.028f * sin(t * (0.33f + 0.25f * a[2]) + a[3] * TAU)
                val y = f.y + 0.050f * cos(t * (0.12f + 0.12f * a[1]) + a[2] * TAU) + 0.020f * sin(t * (0.41f + 0.2f * a[0]) + a[4] * TAU)
                // si accende piano, resta un po', si spegne
                val on = step(-0.25f, 0.65f, sin(t * (0.45f + 0.35f * a[4]) + a[5] * TAU))
                if (on < 0.02f) continue
                val cx = x * h; val cy = y * h; val hs = f.size * h * 6.5f; val cs = f.size * h
                add.alpha = (on * 190).toInt()
                at.set(cx - hs, cy - hs, cx + hs, cy + hs); cv.drawBitmap(halo, null, at, add)
                add.alpha = (on * 255).toInt()
                at.set(cx - cs, cy - cs, cx + cs, cy + cs); cv.drawBitmap(core, null, at, add)
            }
        }
    }

    // ---- colori vivi ----

    fun livingColors(w: Float, h: Float): Frame {
        val tints = colors(0xE63A5BF0, 0xE67A3CE0, 0xD9E0508C, 0xCCFF8A66, 0xE61C9CC0, 0xE64A2AA8)
        val blobs = tints.map { blob(192, it) }
        val r = Random(33)
        val p = List(tints.size) { FloatArray(6) { r.nextFloat() } }
        val plain = paint()
        val floor = Paint(Paint.DITHER_FLAG).apply { shader = LinearGradient(0f, 0f, w, h, c(0xFF1A1450), c(0xFF0E2A5A), Shader.TileMode.CLAMP) }
        val shade = Paint(Paint.DITHER_FLAG).apply { shader = RadialGradient(w / 2, h / 2, max(w, h) * 0.72f, intArrayOf(0, 0, c(0x66060420)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP) }
        val at = RectF()
        return Frame { cv, t ->
            cv.drawRect(0f, 0f, w, h, floor)
            for (i in blobs.indices) {
                val a = p[i]
                val x = w * (0.5f + 0.48f * sin(t * (0.045f + 0.035f * a[0]) + a[1] * TAU + i))
                val y = h * (0.5f + 0.46f * cos(t * (0.055f + 0.035f * a[2]) + a[3] * TAU + i * 2f))
                val rx = max(w * 0.42f, h * 0.62f) * (0.85f + 0.25f * a[4] + 0.10f * sin(t * 0.11f + a[5] * TAU))
                val ry = h * (0.72f + 0.2f * a[5])
                at.set(x - rx, y - ry, x + rx, y + ry)
                cv.drawBitmap(blobs[i], null, at, plain)
            }
            cv.drawRect(0f, 0f, w, h, shade)
        }
    }

    // ---- nastri di luce ----

    fun lightRibbons(w: Float, h: Float): Frame {
        val asp = w / h
        val base = still(w, h) { cv ->
            cv.drawPaint(Paint(Paint.DITHER_FLAG).apply { shader = LinearGradient(0f, 0f, w * 0.6f, h, intArrayOf(c(0xFF050A20), c(0xFF0A1C44), c(0xFF120E38)), null, Shader.TileMode.CLAMP) })
            glow(cv, w * 0.25f, h * 0.75f, h * 0.9f, c(0x5930A0E0)); glow(cv, w * 0.80f, h * 0.25f, h * 0.9f, c(0x597A4AE0))
            vignette(cv, w, h, 0.35f)
        }
        val ribbons = 2; val lines = 15
        val segments = (asp * 26).toInt().coerceIn(20, 70)
        val pts = FloatArray(segments * 4)
        val plain = paint()
        val pens = Array(ribbons) { k -> Array(lines) { i ->
            val f = i / (lines - 1f)
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                val a = if (k == 0) c(0xFF3FD8F0) else c(0xFFA57CFF); val b = if (k == 0) c(0xFF3F7CFF) else c(0xFFFF7CC0)
                val col = mix(a, b, f); val o = 0.24f + 0.60f * (1 - abs(f * 2 - 1)).pow(2)
                // sfuma verso i lati dello schermo
                shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(alpha(col, o * 0.15f), alpha(col, o), alpha(col, o * 0.55f), alpha(col, o), alpha(col, o * 0.15f)), null, Shader.TileMode.CLAMP)
                strokeWidth = max(1f, h * (0.0022f + 0.0030f * (1 - abs(f * 2 - 1)))); strokeCap = Paint.Cap.BUTT; xfermode = SceneKit.ADD
            }
        } }
        return Frame { cv, t ->
            cv.drawBitmap(base, 0f, 0f, plain)
            for (k in 0 until ribbons) for (i in 0 until lines) {
                val f = i / (lines - 1f) - 0.5f
                var px = 0f; var py = 0f
                for (s in 0..segments) {
                    val x = s / segments.toFloat() * asp
                    // il nastro si torce: le righe si avvicinano, si incrociano e si riaprono
                    val twist = sin(x * 1.7f + t * 0.13f + k * 2.4f) * 0.75f + 0.25f * sin(x * 0.8f - t * 0.09f)
                    val y = 0.5f + (if (k == 0) 0.12f else -0.10f) + 0.17f * sin(x * 1.25f - t * 0.16f + k * 1.9f) + 0.07f * sin(x * 2.9f + t * 0.11f + k) + f * 0.30f * twist
                    val nx = x * h; val ny = y * h
                    if (s > 0) { val o = (s - 1) * 4; pts[o] = px; pts[o + 1] = py; pts[o + 2] = nx; pts[o + 3] = ny }
                    px = nx; py = ny
                }
                cv.drawLines(pts, pens[k][i])
            }
        }
    }
}
