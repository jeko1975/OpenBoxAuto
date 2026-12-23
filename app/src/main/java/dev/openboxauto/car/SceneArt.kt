package dev.openboxauto.car

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import dev.openboxauto.car.SceneKit.Profile
import dev.openboxauto.car.SceneKit.add
import dev.openboxauto.car.SceneKit.alpha
import dev.openboxauto.car.SceneKit.c
import dev.openboxauto.car.SceneKit.clouds
import dev.openboxauto.car.SceneKit.colors
import dev.openboxauto.car.SceneKit.fbm
import dev.openboxauto.car.SceneKit.fill
import dev.openboxauto.car.SceneKit.glow
import dev.openboxauto.car.SceneKit.lerp
import dev.openboxauto.car.SceneKit.mirror
import dev.openboxauto.car.SceneKit.mist
import dev.openboxauto.car.SceneKit.mix
import dev.openboxauto.car.SceneKit.noise
import dev.openboxauto.car.SceneKit.outline
import dev.openboxauto.car.SceneKit.pines
import dev.openboxauto.car.SceneKit.pixels
import dev.openboxauto.car.SceneKit.ramp
import dev.openboxauto.car.SceneKit.raster
import dev.openboxauto.car.SceneKit.ridged
import dev.openboxauto.car.SceneKit.soft
import dev.openboxauto.car.SceneKit.stars
import dev.openboxauto.car.SceneKit.step
import dev.openboxauto.car.SceneKit.stroke
import dev.openboxauto.car.SceneKit.terrain
import dev.openboxauto.car.SceneKit.textured
import dev.openboxauto.car.SceneKit.vertical
import dev.openboxauto.car.SceneKit.vignette
import dev.openboxauto.car.SceneKit.water
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Gli sfondi fermi dell'auto, uno per funzione. L'elenco con nomi e categorie e' in [CarScenes]. */
internal object SceneArt {

    // ==== paesaggi ====

    fun sunsetSea(cv: Canvas, w: Float, h: Float) {
        val hz = h * 0.60f
        val sky = colors(0xFFFFC46B, 0xFFFF8A4C, 0xFFE8506A, 0xFF9C3580, 0xFF4B2170, 0xFF1E1148)
        vertical(cv, w, 0f, hz, sky.reversedArray())
        val sx = 0.62f
        glow(cv, w * sx, hz, h * 0.95f, c(0x99FFB45E))
        clouds(cv, w, h, 0f, hz * 0.80f, 0.50f, 1.1f, 6.5f, 21, c(0xE6FF9F6E), c(0xCC5A2370), sx, 0.62f)
        clouds(cv, w, h, hz * 0.45f, hz * 0.99f, 0.46f, 1.6f, 16f, 27, c(0xE6FFD08A), c(0xB3A63A6E), sx, 0.62f)
        cv.save(); cv.clipRect(0f, 0f, w, hz)
        glow(cv, w * sx, hz - h * 0.02f, h * 0.34f, c(0xCCFFE2A0))
        cv.drawCircle(w * sx, hz - h * 0.022f, h * 0.072f, fill(-1).apply {
            shader = LinearGradient(0f, hz - h * 0.09f, 0f, hz, c(0xFFFFFBE0), c(0xFFFFC966), Shader.TileMode.CLAMP)
        })
        cv.restore()
        // promontori lontani
        terrain(cv, w, hz, Profile { x -> 0.965f - 0.09f * step(0.75f, 0f, x) * (0.6f + 0.6f * fbm(x * 5f, 1f, 5, 4)) + 0.04f * step(0.6f, 0.9f, x) },
            c(0xFF8A3A6A), c(0xFF4A1F58), c(0xFFC65A6A), 0.5f, 0.1f, 5, 0.4f, 0.1f, 0.6f, 0.02f, false)
        water(cv, w, h, hz, sky, c(0xFF1A1145), 0.55f, sx, c(0xFFFFC27A), 0.85f, 0.11f, 7)
        vignette(cv, w, h, 0.35f)
    }

    private fun alps(seed: Int, base: Float, amp: Float, freq: Float) = Profile { x ->
        base - amp * (ridged(x * freq, 0.5f, seed, 6) - 0.45f) * 1.7f
    }

    fun mountains(cv: Canvas, w: Float, h: Float) {
        vertical(cv, w, 0f, h * 0.8f, colors(0xFF1D1B52, 0xFF4A2F86, 0xFFA8488F, 0xFFF27F78, 0xFFFFC58A))
        stars(cv, w, h, 90, 4, h * 0.3f)
        glow(cv, w * 0.70f, h * 0.52f, h * 0.9f, c(0xB3FFC48A))
        clouds(cv, w, h, h * 0.05f, h * 0.55f, 0.44f, 1.0f, 7f, 31, c(0xCCFFB39A), c(0x99704090), 0.70f, 0.55f)
        terrain(cv, w, h, alps(11, 0.52f, 0.24f, 1.5f), c(0xFFFFB79A), c(0xFF9A5A92), c(0xFFF09A92), 0.75f, 0.30f, 11, 0.45f, 0.25f, 0.9f, 0.012f, false)
        mist(cv, w, h, h * 0.62f, h * 0.12f, c(0x99FFC9A8), 3)
        terrain(cv, w, h, alps(23, 0.66f, 0.26f, 1.25f), c(0xFFE9828C), c(0xFF5A3278), c(0xFFC06A8E), 0.75f, 0.34f, 23, 0.5f, 0.30f, 0.9f, 0.012f, false)
        mist(cv, w, h, h * 0.78f, h * 0.12f, c(0x80E890A0), 5)
        terrain(cv, w, h, alps(37, 0.84f, 0.18f, 1.4f), c(0xFF8E4A84), c(0xFF33205A), c(0xFF6A3A78), 0.7f, 0.25f, 37, 0.5f, 0.30f, 0.9f, 0.012f, false)
        pines(cv, w, h, Profile { x -> 0.985f - 0.05f * noise(x * 1.6f, 2f, 8) }, 0.05f, 0.13f, 0.035f, 41, c(0xFF2A1A4C), c(0xFF140C2C))
        vignette(cv, w, h, 0.3f)
    }

    /** Palma con fronde a foglioline, inclinata di [lean] (in altezze della palma). */
    private fun palm(cv: Canvas, x: Float, y: Float, s: Float, lean: Float, color: Int, seed: Int) {
        val r = Random(seed)
        val tx = x + s * lean; val ty = y - s
        val trunk = Path()
        val n = 26
        val left = ArrayList<Pair<Float, Float>>(); val right = ArrayList<Pair<Float, Float>>()
        for (i in 0..n) {
            val t = i / n.toFloat()
            val px = lerp(x, tx, t * t); val py = lerp(y, ty, t)
            val half = s * lerp(0.032f, 0.014f, t.pow(0.6f)) * (1f + 0.10f * (i % 2))
            left += (px - half) to py; right += (px + half) to py
        }
        trunk.moveTo(left[0].first, left[0].second)
        left.forEach { trunk.lineTo(it.first, it.second) }
        right.reversed().forEach { trunk.lineTo(it.first, it.second) }
        trunk.close()
        cv.drawPath(trunk, fill(color))
        val spine = stroke(color, s * 0.009f)
        val leaf = Path()
        for (deg in listOf(-172f, -148f, -122f, -96f, -70f, -44f, -20f, 6f, 24f, -196f, -214f)) {
            val a = (deg + r.nextFloat() * 10 - 5) * PI.toFloat() / 180f
            val len = s * (0.46f + r.nextFloat() * 0.12f)
            val ex = tx + cos(a) * len; val ey = ty + sin(a) * len * 0.75f + len * 0.42f
            val mx = tx + cos(a) * len * 0.55f; val my = ty + sin(a) * len * 0.85f - len * 0.06f
            cv.drawPath(Path().apply { moveTo(tx, ty); quadTo(mx, my, ex, ey) }, spine)
            for (k in 2..34) {
                val t = k / 34f; val q = 1 - t
                val px = q * q * tx + 2 * q * t * mx + t * t * ex
                val py = q * q * ty + 2 * q * t * my + t * t * ey
                val dx = 2 * q * (mx - tx) + 2 * t * (ex - mx); val dy = 2 * q * (my - ty) + 2 * t * (ey - my)
                val d = sqrt(dx * dx + dy * dy); val ux = dx / d; val uy = dy / d
                val l = len * 0.26f * sin(PI.toFloat() * (0.12f + 0.84f * t)).pow(0.7f)
                for (side in intArrayOf(-1, 1)) {
                    val nx = -uy * side; val ny = ux * side
                    val hx = px + (ux * 0.55f + nx * 0.62f) * l; val hy = py + (uy * 0.55f + ny * 0.62f) * l + l * 0.34f
                    leaf.moveTo(px - ux * s * 0.006f, py - uy * s * 0.006f)
                    leaf.lineTo(hx, hy)
                    leaf.lineTo(px + ux * s * 0.008f, py + uy * s * 0.008f)
                    leaf.close()
                }
            }
        }
        cv.drawPath(leaf, fill(color))
        for (k in 0..2) cv.drawCircle(tx + (k - 1) * s * 0.022f, ty + s * 0.026f, s * 0.018f, fill(color))
    }

    fun tropical(cv: Canvas, w: Float, h: Float) {
        val hz = h * 0.56f
        val sky = colors(0xFFFFE3AE, 0xFFFFB98A, 0xFFF58E93, 0xFFA97BC0, 0xFF4E6FC0, 0xFF27489C)
        vertical(cv, w, 0f, hz, sky.reversedArray())
        val sx = 0.66f
        glow(cv, w * sx, hz * 0.9f, h * 0.8f, c(0x99FFE0A0))
        clouds(cv, w, h, 0f, hz * 0.95f, 0.47f, 1.5f, 5f, 61, c(0xF2FFE2C8), c(0x99B07AB8), sx, 0.5f)
        glow(cv, w * sx, hz * 0.86f, h * 0.22f, c(0xE6FFF3C8))
        cv.drawCircle(w * sx, hz * 0.86f, h * 0.042f, fill(c(0xFFFFFBE6)))
        // isole lontane
        terrain(cv, w, h, Profile { x -> 0.575f - 0.085f * exp(-((x - w / h * 0.42f) / 0.20f).pow(2)) * (0.75f + 0.5f * fbm(x * 9f, 1f, 6, 4)) - 0.05f * exp(-((x - w / h * 0.90f) / 0.16f).pow(2)) * (0.7f + 0.5f * fbm(x * 9f, 4f, 6, 4)) },
            c(0xFF8C86B4), c(0xFF55639E), c(0xFFC79AB4), 0.5f, 0.1f, 6, 0.4f, 0.2f, 0.8f, 0.012f, false)
        water(cv, w, h, hz, colors(0xFF8FE3D8, 0xFF3FC4C6, 0xFF17A0B4, 0xFF0C7A9C, 0xFF0A5A86), c(0xFF075E80), 0.45f, sx, c(0xFFFFE9B8), 0.60f, 0.10f, 13)
        // spiaggia con la risacca
        val asp = w / h
        val shore = Profile { x -> 0.985f - 0.20f * step(asp * 0.62f, -0.1f, x) + 0.012f * sin(x * 7f) }
        cv.drawPath(outline(w, h, Profile { x -> shore.at(x) - 0.030f }), soft(c(0x66BFFFF0), h * 0.012f))
        cv.drawPath(outline(w, h, Profile { x -> shore.at(x) - 0.010f + 0.004f * noise(x * 30f, 1f, 3) }), soft(c(0xD9FFFFFF), h * 0.003f))
        terrain(cv, w, h, shore, c(0xFFF6D2A0), c(0xFFD9A273), c(0xFFB57F5C), 0.6f, 0.2f, 9, 0.3f, 0.35f, 1.2f, 0.05f, false)
        val dark = c(0xFF1C2340)
        palm(cv, w * 0.085f, h * 1.04f, h * 0.74f, 0.20f, dark, 3)
        palm(cv, w * 0.030f, h * 1.04f, h * 0.52f, -0.06f, dark, 8)
        vignette(cv, w, h, 0.28f)
    }

    private fun cypress(cv: Canvas, x: Float, y: Float, s: Float, light: Int, dark: Int) {
        val hw = s * 0.115f
        val p = Path().apply {
            moveTo(x, y - s)
            cubicTo(x + hw * 0.9f, y - s * 0.72f, x + hw * 1.35f, y - s * 0.25f, x + hw * 0.5f, y)
            lineTo(x - hw * 0.5f, y)
            cubicTo(x - hw * 1.35f, y - s * 0.25f, x - hw * 0.9f, y - s * 0.72f, x, y - s)
            close()
        }
        // ombra lunga sul prato
        cv.drawPath(Path().apply { moveTo(x - hw * 0.4f, y); lineTo(x - s * 0.95f, y + s * 0.20f); lineTo(x - s * 0.80f, y + s * 0.24f); lineTo(x + hw * 0.5f, y); close() }, soft(c(0x40102010), s * 0.03f))
        cv.drawPath(p, fill(-1).apply { shader = LinearGradient(x - hw, y, x + hw, y, dark, light, Shader.TileMode.CLAMP) })
    }

    fun hills(cv: Canvas, w: Float, h: Float) {
        val asp = w / h
        vertical(cv, w, 0f, h * 0.65f, colors(0xFF3F86C6, 0xFF7DB6DE, 0xFFC9DFE2, 0xFFFFE9C2))
        glow(cv, w * 0.86f, h * 0.36f, h * 0.9f, c(0xB3FFF0C0))
        clouds(cv, w, h, 0f, h * 0.48f, 0.47f, 1.7f, 3.6f, 72, c(0xFFFFFFFF), c(0xCC9DB6D0), 0.86f, 0.3f)
        fun roll(seed: Int, base: Float, amp: Float, f: Float) = Profile { x -> base - amp * (fbm(x * f, 0.3f, seed, 2) - 0.5f) * 2f }
        terrain(cv, w, h, roll(3, 0.50f, 0.10f, 1.5f), c(0xFFB9CBC2), c(0xFF8FAFB4), c(0xFFE2DFC4), 0.7f, 0.14f, 3, 0.8f, 0.06f, 0.5f, 0.05f, false)
        terrain(cv, w, h, roll(7, 0.585f, 0.17f, 1.5f), c(0xFFC4D07E), c(0xFF6F9A62), c(0xFFDCDDA2), 0.6f, 0.16f, 7, 1.0f, 0.06f, 0.45f, 0.05f, false)
        mist(cv, w, h, h * 0.62f, h * 0.07f, c(0x80FFF2D0), 2)
        // campi a filari
        val mid = roll(13, 0.70f, 0.12f, 1.05f)
        terrain(cv, w, h, mid, c(0xFFD8D26A), c(0xFF5F8E42), c(0xFF8DB054), 0.5f, 0.22f, 13, 1.1f, 0.05f, 0.42f, 0.06f, false) { x, _, d ->
            val field = step(0.48f, 0.54f, noise(x * 1.6f + d * 2f, d * 5f, 88))
            sin((x * 0.55f + d * 1.9f) * 150f) * 0.13f * field * step(0.005f, 0.05f, d)
        }
        for (i in 0 until 9) { val x = asp * 0.30f + i * 0.052f; cypress(cv, x * h, (mid.at(x) + 0.010f) * h, h * (0.095f + 0.014f * ((i * 7) % 3)), c(0xFF6C8A3E), c(0xFF24452E)) }
        // casale
        val bx = asp * 0.30f + 0.52f; val by = mid.at(bx) + 0.012f
        cv.drawRect(bx * h, (by - 0.036f) * h, (bx + 0.075f) * h, by * h, fill(c(0xFFEBC898)))
        cv.drawRect(bx * h, (by - 0.036f) * h, (bx + 0.030f) * h, by * h, fill(c(0xFFC79A72)))
        cv.drawPath(Path().apply { moveTo((bx - 0.006f) * h, (by - 0.035f) * h); lineTo((bx + 0.012f) * h, (by - 0.056f) * h); lineTo((bx + 0.063f) * h, (by - 0.056f) * h); lineTo((bx + 0.081f) * h, (by - 0.035f) * h); close() }, fill(c(0xFFB2603E)))
        val near = roll(29, 0.90f, 0.12f, 0.95f)
        terrain(cv, w, h, near, c(0xFFA9BE4C), c(0xFF3C6E34), c(0xFF2F5C2E), 0.6f, 0.22f, 29, 1.0f, 0.12f, 0.42f, 0.06f, false)
        // papaveri e margherite
        val r = Random(55)
        val tints = colors(0xFFE8412F, 0xFFF0563A, 0xFFFFF6DC, 0xFFF7D24A)
        repeat((asp * 260).toInt()) {
            val x = r.nextFloat() * asp; val d = r.nextFloat().pow(0.8f)
            val y = near.at(x) + 0.02f + d * 0.2f
            if (y < 1.01f && noise(x * 4f, y * 12f, 66) > 0.42f) {
                val s = h * (0.0016f + 0.0048f * d)
                cv.drawOval(RectF(x * h - s, y * h - s * 0.75f, x * h + s, y * h + s * 0.75f), fill(tints[r.nextInt(tints.size)]))
            }
        }
        vignette(cv, w, h, 0.22f)
    }

    fun desert(cv: Canvas, w: Float, h: Float) {
        vertical(cv, w, 0f, h * 0.65f, colors(0xFF2E3A72, 0xFF7C5C93, 0xFFE08A7A, 0xFFFFC98C))
        glow(cv, w * 0.24f, h * 0.44f, h * 0.85f, c(0xB3FFD9A0))
        clouds(cv, w, h, 0f, h * 0.42f, 0.42f, 0.8f, 9f, 81, c(0xB3FFD0B0), c(0x669A6A98), 0.24f, 0.45f)
        glow(cv, w * 0.24f, h * 0.43f, h * 0.2f, c(0xE6FFF0C8))
        cv.drawCircle(w * 0.24f, h * 0.43f, h * 0.045f, fill(c(0xFFFFF8DE)))
        // cresta di duna: archi con la cima a lama, smussata un filo
        fun dune(seed: Int, base: Float, amp: Float, f: Float) = Profile { x ->
            val p = x * f + 0.35f * noise(x * f * 0.9f, 2f, seed) + seed * 0.37f
            val s = abs(sin(p * PI.toFloat()))
            base - amp * (1 - (s * s + 0.004f).pow(0.42f)) * (0.55f + 0.75f * noise(x * f * 0.7f, 7f, seed)) - amp * 0.25f * noise(x * 0.9f, 4f, seed + 1)
        }
        fun ripples(f: Float, a: Float) = { x: Float, y: Float, d: Float -> sin((y * 1.0f + x * 0.22f + 0.05f * noise(x * 7f, y * 9f, 5)) * f) * a * step(0.02f, 0.12f, d) }
        terrain(cv, w, h, dune(2, 0.60f, 0.13f, 0.9f), c(0xFFFFC48C), c(0xFFB56F72), c(0xFFF2A987), 0.6f, 0.2f, 2, 0.9f, 0.03f, 0.10f, 0.02f, true)
        terrain(cv, w, h, dune(5, 0.74f, 0.20f, 0.62f), c(0xFFFFB266), c(0xFF8E4A55), c(0xFFDD8A58), 0.6f, 0.3f, 5, 1.0f, 0.03f, 0.09f, 0.02f, true, ripples(230f, 0.05f))
        terrain(cv, w, h, dune(9, 0.97f, 0.27f, 0.50f), c(0xFFF39A4E), c(0xFF5C2C40), c(0xFF9E5238), 0.6f, 0.35f, 9, 1.1f, 0.03f, 0.08f, 0.02f, true, ripples(170f, 0.09f))
        vignette(cv, w, h, 0.32f)
    }

    fun fjord(cv: Canvas, w: Float, h: Float) {
        val asp = w / h
        val hz = h * 0.60f
        val top = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
        Canvas(top).let { t ->
            vertical(t, w, 0f, hz, colors(0xFF10264A, 0xFF25517C, 0xFF6C93A8, 0xFFF0C6A0))
            stars(t, w, h, 80, 9, h * 0.25f)
            glow(t, w * 0.52f, hz, h * 0.7f, c(0x99FFD2A0))
            clouds(t, w, h, 0f, hz * 0.8f, 0.42f, 1.0f, 7f, 47, c(0xB3FFD8C0), c(0x80385A80), 0.52f, 0.6f)
            // valle al centro, pareti ai lati
            fun walls(seed: Int, floor: Float, high: Float, gap: Float) = Profile { x ->
                val d = abs(x / asp - 0.52f) * 2
                floor - high * step(gap, 1.0f, d).pow(0.75f) * (0.72f + 0.55f * ridged(x * 1.7f, 0.5f, seed, 6)) - 0.02f * noise(x * 4f, 1f, seed)
            }
            // neve sulle cime
            val snow = { x: Float, y: Float, _: Float -> step(0.42f, 0.22f, y + 0.12f * fbm(x * 12f, y * 12f, 3, 3)) * 0.55f }
            terrain(t, w, h, walls(4, 0.60f, 0.26f, -0.1f), c(0xFFB7C4CE), c(0xFF587C98), c(0xFFD9C2B4), 0.6f, 0.2f, 4, 0.4f, 0.3f, 1.2f, 0.012f, false, snow)
            mist(t, w, h, hz - h * 0.03f, h * 0.08f, c(0xB3FFE0C4), 7)
            terrain(t, w, h, walls(8, 0.605f, 0.42f, 0.14f), c(0xFF9FB4C2), c(0xFF2C4C68), c(0xFF6C8496), 0.6f, 0.4f, 8, 0.4f, 0.18f, 1.3f, 0.015f, false, snow)
            mist(t, w, h, hz - h * 0.02f, h * 0.05f, c(0x80F6DCC8), 17)
            terrain(t, w, h, walls(15, 0.612f, 0.60f, 0.40f), c(0xFF54788A), c(0xFF12283E), c(0xFF1C3A4C), 0.5f, 0.5f, 15, 0.4f, 0.12f, 1.3f, 0.02f, false)
            pines(t, w, h, Profile { x -> val d = abs(x / asp - 0.52f) * 2; 0.604f - 0.03f * step(0.45f, 1f, d) + 0.03f * step(0.42f, 0.30f, d) }, 0.02f, 0.055f, 0.016f, 5, c(0xFF11283A), c(0xFF081624))
            // casette rosse sulla riva
            for ((i, f) in floatArrayOf(0.205f, 0.232f, 0.268f).withIndex()) {
                val x = w * f; val s = h * (0.020f - 0.002f * i); val y = hz - h * 0.002f
                t.drawRect(x, y - s, x + s * 1.3f, y, fill(c(0xFF9C3A30)))
                t.drawPath(Path().apply { moveTo(x - s * 0.15f, y - s); lineTo(x + s * 0.65f, y - s * 1.7f); lineTo(x + s * 1.45f, y - s); close() }, fill(c(0xFF22222C)))
                t.drawRect(x + s * 0.45f, y - s * 0.7f, x + s * 0.8f, y - s * 0.35f, fill(c(0xFFFFE09A)))
                glow(t, x + s * 0.6f, y - s * 0.5f, s * 2.4f, c(0x73FFCB70))
            }
        }
        cv.save(); cv.clipRect(0f, 0f, w, hz); cv.drawBitmap(top, 0f, 0f, null); cv.restore()
        mirror(cv, top, w, h, hz, c(0xFF0A2036), 0.010f, 4)
        top.recycle()
        vignette(cv, w, h, 0.3f)
    }

    /** Bosco nella nebbia; [night] = versione notturna, sotto le lucciole animate. */
    fun forest(cv: Canvas, w: Float, h: Float, night: Boolean) {
        val far = if (night) c(0xFF2E5560) else c(0xFFC4D6CC)
        val near = if (night) c(0xFF040D12) else c(0xFF0C2826)
        vertical(cv, w, 0f, h, if (night) colors(0xFF0B1E2C, 0xFF1E4450, 0xFF3A6A6A, 0xFF1C3C40) else colors(0xFF8FB4B4, 0xFFC9DACB, 0xFFF3E9C8, 0xFFB9CDBC))
        val lx = if (night) 0.70f else 0.66f
        glow(cv, w * lx, h * 0.26f, h * 0.9f, if (night) c(0x80A8E0D0) else c(0xCCFFF6D6))
        if (night) { stars(cv, w, h, 70, 12, h * 0.4f); cv.drawCircle(w * lx, h * 0.24f, h * 0.045f, fill(c(0xFFEAF7EC))) }
        for (i in 0..4) {
            val t = i / 4f
            val col = mix(far, near, t.pow(0.8f))
            val base = 0.56f + 0.092f * i
            pines(cv, w, h, Profile { x -> base - 0.09f * (noise(x * 1.3f + i * 5f, 1f, 20 + i) - 0.5f) }, 0.10f + 0.05f * i, 0.22f + 0.085f * i, 0.030f + 0.022f * i, 30 + i, mix(col, far, 0.18f), col)
            if (i < 4) mist(cv, w, h, h * (base + 0.04f), h * 0.15f, alpha(mix(far, if (night) c(0xFF7FC0B8) else c(0xFFFFF8E0), 0.35f), 0.85f - 0.14f * i), 50 + i)
            if (i == 2 && !night) {
                // raggi di sole fra gli alberi
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = SceneKit.ADD; maskFilter = BlurMaskFilter(h * 0.02f, BlurMaskFilter.Blur.NORMAL) }
                val r = Random(6)
                for (k in 0 until 9) {
                    val a = 1.02f + k * 0.125f + r.nextFloat() * 0.06f; val o = 0.010f + r.nextFloat() * 0.020f
                    val len = h * 2.1f; val oy = -h * 0.75f
                    p.shader = RadialGradient(w * lx, oy, len, intArrayOf(c(0x33FFF2C4), c(0x33FFF2C4), c(0x1AFFF2C4), 0), floatArrayOf(0f, 0.45f, 0.75f, 1f), Shader.TileMode.CLAMP)
                    cv.drawPath(Path().apply {
                        moveTo(w * lx, oy); lineTo(w * lx + cos(a - o) * len, oy + sin(a - o) * len); lineTo(w * lx + cos(a + o) * len, oy + sin(a + o) * len); close()
                    }, p)
                }
            }
        }
        vignette(cv, w, h, 0.35f)
    }

    // ==== cielo e spazio ====

    fun milkyWay(cv: Canvas, w: Float, h: Float) {
        val asp = w / h
        raster(cv, 0f, 0f, w, h, 640) { u, v ->
            val x = u * asp; val y = v
            var col = ramp(colors(0xFF050A1E, 0xFF0B1A3A, 0xFF16345A, 0xFF2C5A78), v)
            // la fascia attraversa il cielo in diagonale
            val d = (y - 0.40f) * 0.82f + (x - asp * 0.52f) * 0.52f + (fbm(x * 1.6f, y * 1.6f, 9, 3) - 0.5f) * 0.22f
            val band = exp(-(d * d) / 0.034f); val core = exp(-(d * d) / 0.006f)
            val cloud = fbm(x * 4.2f, y * 4.2f, 14, 5)
            val dust = step(0.46f, 0.66f, fbm(x * 5f + 3f, y * 5f, 33, 5)) * exp(-((d + 0.015f) * (d + 0.015f)) / 0.0085f)
            val tint = mix(c(0xFF6E7CD8), c(0xFFE89AB8), step(0.35f, 0.65f, fbm(x * 2f, y * 2f, 71, 3)))
            col = add(col, tint, band * (0.22f + 0.75f * step(0.3f, 0.85f, cloud)) * 0.58f)
            col = add(col, c(0xFFFFE2C0), core * 0.30f * step(0.3f, 0.75f, cloud))
            mix(col, c(0xFF0A0C1E), dust * 0.72f)
        }
        // stelle, piu' fitte nella fascia
        val r = Random(77)
        val p = fill(-1)
        repeat((asp * 1500).toInt()) {
            val x = r.nextFloat() * asp; val y = r.nextFloat() * 0.92f
            val d = (y - 0.40f) * 0.82f + (x - asp * 0.52f) * 0.52f
            if (r.nextFloat() < 0.28f + 0.72f * exp(-(d * d) / 0.02f)) {
                val k = r.nextFloat().pow(6)
                p.color = alpha(mix(c(0xFFCFE0FF), c(0xFFFFE8D0), r.nextFloat()), 0.25f + 0.7f * r.nextFloat())
                cv.drawCircle(x * h, y * h, max(0.5f, h * (0.0007f + 0.0022f * k)), p)
                if (k > 0.86f) glow(cv, x * h, y * h, h * 0.014f, c(0x80D8E4FF))
            }
        }
        glow(cv, w * 0.30f, h * 0.98f, h * 0.6f, c(0x5978C0C8))
        terrain(cv, w, h, alps(52, 0.88f, 0.10f, 1.5f), c(0xFF24405C), c(0xFF14263E), c(0xFF2C4C62), 0.6f, 0.15f, 52, 0.4f, 0.2f, 1f, 0.012f, true)
        pines(cv, w, h, Profile { x -> 0.985f - 0.05f * noise(x * 1.5f, 6f, 12) - 0.10f * step(asp * 0.30f, 0f, x) }, 0.05f, 0.17f, 0.034f, 62, c(0xFF070E1C), c(0xFF03060E))
    }

    fun planet(cv: Canvas, w: Float, h: Float) {
        val asp = w / h
        raster(cv, 0f, 0f, w, h, 520) { u, v ->
            val x = u * asp
            val n = fbm(x * 1.7f + fbm(x * 2f, v * 2f, 3, 3), v * 1.7f, 5, 5); val m = fbm(x * 2.1f + 7f, v * 2.1f, 8, 4)
            var col = mix(c(0xFF060818), c(0xFF10123A), v)
            col = add(col, c(0xFF5A3AA8), step(0.45f, 0.85f, n) * 0.9f)
            add(col, c(0xFF1E8C9C), step(0.52f, 0.85f, m) * 0.55f)
        }
        stars(cv, w, h, 520, 31)
        val cx = w * 0.76f; val cy = h * 0.52f; val rad = h * 0.30f
        glow(cv, cx, cy, rad * 2.3f, c(0x66E8A070))
        val tilt = -20f
        fun ring(front: Boolean) {
            cv.save(); cv.rotate(tilt, cx, cy)
            cv.saveLayer(cx - rad * 3f, cy - rad * 3f, cx + rad * 3f, cy + rad * 3f, null)
            cv.clipRect(cx - rad * 3f, if (front) cy else cy - rad * 3f, cx + rad * 3f, if (front) cy + rad * 3f else cy)
            val r = Random(9)
            var k = 1.32f
            while (k < 2.25f) {
                val gapHere = abs(k - 1.86f) < 0.035f
                val a = (if (gapHere) 0.05f else 0.30f + 0.5f * noise(k * 26f, 1f, 4)) * step(1.30f, 1.42f, k) * step(2.27f, 2.10f, k)
                val col = mix(c(0xFFF4D0A8), c(0xFFB98CA8), r.nextFloat() * 0.5f + (k - 1.32f) * 0.4f)
                val rr = rad * k
                cv.drawOval(RectF(cx - rr, cy - rr * 0.20f, cx + rr, cy + rr * 0.20f), stroke(alpha(col, a), rad * 0.0125f))
                k += 0.0118f
            }
            // ombra del pianeta sull'anello
            if (!front) cv.drawRect(cx + rad * 0.25f, cy - rad, cx + rad * 1.9f, cy, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(cx + rad * 0.2f, 0f, cx + rad * 1.9f, 0f, intArrayOf(c(0xD9060818), c(0xB3060818), 0), null, Shader.TileMode.CLAMP)
                xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP) })
            cv.restore(); cv.restore()
        }
        ring(false)
        val tex = pixels(rad * 2, rad * 2, 520) { u, v ->
            val x = u * 2 - 1; val y = v * 2 - 1
            val z = sqrt(max(0f, 1 - x * x - y * y))
            val a = tilt * PI.toFloat() / 180
            val lat = -x * sin(a) + y * cos(a); val lon = x * cos(a) + y * sin(a)
            val wob = (fbm(lon * 3f, lat * 9f, 12, 4) - 0.5f)
            val b = fbm(1f, lat * 6.5f + wob * 0.9f, 19, 4)
            var col = ramp(colors(0xFF8A4A5C, 0xFFD98A66, 0xFFF6CFA0, 0xFFE09A74, 0xFFF9E0BC), (b - 0.2f) * 1.6f)
            val light = (-0.62f * x - 0.42f * y + 0.66f * z).coerceIn(0f, 1f)
            col = mix(c(0xFF120A24), col, light.pow(0.85f) * 1.08f)
            val rim = (1 - z).pow(3) * step(0.05f, 0.5f, light)
            add(col, c(0xFFFFD0B0), rim * 0.5f)
        }
        cv.drawCircle(cx, cy, rad, textured(tex, cx - rad, cy - rad, cx + rad, cy + rad))
        tex.recycle()
        ring(true)
        // luna piccola
        val mx = w * 0.30f; val my = h * 0.30f; val mr = h * 0.045f
        glow(cv, mx, my, mr * 3f, c(0x4DBFD0FF))
        cv.drawCircle(mx, my, mr, fill(-1).apply { shader = RadialGradient(mx - mr * 0.5f, my - mr * 0.4f, mr * 1.6f, intArrayOf(c(0xFFF0F2FF), c(0xFF9AA4D0), c(0xFF14163A)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP) })
    }

    fun cloudSea(cv: Canvas, w: Float, h: Float) {
        vertical(cv, w, 0f, h * 0.6f, colors(0xFF1E3C78, 0xFF4C78B4, 0xFFA7B4D4, 0xFFFFD0B0, 0xFFFFE6BE))
        val lx = 0.36f
        glow(cv, w * lx, h * 0.47f, h * 0.9f, c(0xCCFFE4B4))
        clouds(cv, w, h, 0f, h * 0.36f, 0.40f, 0.9f, 8f, 91, c(0xCCFFE9DC), c(0x668FA0CC), lx, 0.5f)
        cv.drawCircle(w * lx, h * 0.455f, h * 0.040f, fill(c(0xFFFFFCEB)))
        glow(cv, w * lx, h * 0.455f, h * 0.18f, c(0xCCFFF3CC))
        val asp = w / h
        fun bank(seed: Int, base: Float, amp: Float, f: Float, lit: Int, shade: Int, deep: Int) {
            fun top(x: Float) = base - amp * (1 - abs(2 * noise(x * f, 1f, seed) - 1)) * 0.65f - amp * 0.35f * (1 - abs(2 * noise(x * f * 2.7f, 2f, seed + 3) - 1)) - amp * 0.13f * fbm(x * f * 9f, 3f, seed + 5, 3)
            val t0 = (base - amp * 1.2f) * h
            raster(cv, 0f, t0, w, h, 620) { u, v ->
                val x = u * asp; val y = (t0 + (h - t0) * v) / h
                val d = y - top(x)
                val a = step(-0.004f, 0.022f + 0.02f * noise(x * 14f, y * 14f, seed + 8), d)
                if (a <= 0f) 0 else {
                    val puff = 1 - abs(2 * fbm(x * f * 1.9f + d * 2f, y * f * 3.4f, seed + 11, 4) - 1)
                    val l = (exp(-d * 11f) * 0.85f + (puff - 0.72f) * 1.3f + 0.22f * exp(-abs(x - lx * asp) * 1.6f)).coerceIn(0f, 1f)
                    alpha(mix(mix(shade, deep, step(0f, 0.34f, d)), lit, l), a)
                }
            }
        }
        bank(1, 0.57f, 0.05f, 3.4f, c(0xFFFFEBD0), c(0xFFDDB0B8), c(0xFFB9A3C6))
        // cime che spuntano
        terrain(cv, w, h, Profile { x -> 0.76f - 0.36f * exp(-abs(x - asp * 0.74f) * 4.4f) * (0.8f + 0.42f * ridged(x * 3.2f, 0.5f, 5, 5)) - 0.17f * exp(-abs(x - asp * 0.90f) * 6f) * (0.8f + 0.4f * ridged(x * 4f, 0.5f, 6, 5)) },
            c(0xFFE8B4A4), c(0xFF4A5688), c(0xFFC9AEC4), 0.7f, 0.30f, 5, 0.45f, 0.12f, 1.0f, 0.015f, true)
        bank(2, 0.69f, 0.09f, 2.3f, c(0xFFFFF0DC), c(0xFFC9A6C0), c(0xFF8E90C2))
        bank(3, 0.83f, 0.13f, 1.6f, c(0xFFFFE9DA), c(0xFFA595C4), c(0xFF6476B0))
        bank(4, 1.00f, 0.15f, 1.2f, c(0xFFEED8E0), c(0xFF7F86BE), c(0xFF445A98))
        vignette(cv, w, h, 0.25f)
    }

    // ==== citta' e strada ====

    fun skyline(cv: Canvas, w: Float, h: Float) {
        val hz = h * 0.72f
        val asp = w / h
        val top = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
        val t = Canvas(top)
        vertical(t, w, 0f, hz, colors(0xFF0B1233, 0xFF24265E, 0xFF5E3C82, 0xFFC45E80, 0xFFFFA878))
        stars(t, w, h, 90, 17, h * 0.3f)
        clouds(t, w, h, h * 0.08f, hz * 0.95f, 0.42f, 0.9f, 8f, 19, c(0x99FFA08A), c(0x80402A68), 0.4f, 0.75f)
        glow(t, w * 0.42f, hz, h * 0.8f, c(0x80FFB07A))
        fun row(seed: Int, low: Float, high: Float, wide: Float, face: Int, foot: Int, lights: Float) {
            val r = Random(seed)
            var x = -0.03f
            while (x < asp + 0.03f) {
                val bw = wide * (0.55f + r.nextFloat() * 0.9f)
                val downtown = exp(-((x / asp - 0.55f) / 0.27f).pow(2))
                val bh = lerp(low, high, (0.15f + 0.85f * downtown) * (0.35f + 0.65f * r.nextFloat()))
                val l = x * h; val rgt = (x + bw) * h; val y = hz - bh * h
                val body = fill(-1).apply { shader = LinearGradient(0f, y, 0f, hz, face, foot, Shader.TileMode.CLAMP) }
                t.drawRect(l, y, rgt, hz + 1, body)
                when (r.nextInt(5)) { // cime diverse
                    0 -> { t.drawRect(l + bw * h * 0.2f, y - h * 0.018f, rgt - bw * h * 0.2f, y + 1, body); t.drawRect(l + bw * h * 0.48f, y - h * 0.075f, l + bw * h * 0.52f + 1, y, body)
                        if (lights > 0) glow(t, l + bw * h * 0.5f, y - h * 0.075f, h * 0.012f, c(0xE6FF5A5A)) }
                    1 -> t.drawPath(Path().apply { moveTo(l, y + 1); lineTo(rgt, y + 1); lineTo(rgt, y - h * 0.035f); close() }, body)
                    2 -> t.drawRect(l + bw * h * 0.3f, y - h * 0.022f, rgt - bw * h * 0.1f, y + 1, body)
                }
                if (lights > 0f) {
                    val cw = h * 0.0088f; val ch = h * 0.0125f
                    val warm = r.nextFloat() < 0.72f
                    val p = Paint()
                    var yy = y + ch
                    while (yy < hz - ch) {
                        val floorOn = r.nextFloat() < 0.12f
                        var xx = l + cw * 0.7f
                        while (xx < rgt - cw) {
                            if (floorOn || r.nextFloat() < lights) {
                                p.color = alpha(if (warm) mix(c(0xFFFFB65C), c(0xFFFFE9B8), r.nextFloat()) else mix(c(0xFF8FD0FF), c(0xFFEAF6FF), r.nextFloat()), 0.35f + 0.65f * r.nextFloat())
                                t.drawRect(xx, yy, xx + cw * 0.56f, yy + ch * 0.52f, p)
                            }
                            xx += cw
                        }
                        yy += ch
                    }
                    // bordo illuminato dal tramonto
                    t.drawRect(l, y, l + max(1f, h * 0.0016f), hz, fill(c(0x59FFB490)))
                }
                x += bw + if (r.nextFloat() < 0.35f) wide * 0.25f * r.nextFloat() else 0f
            }
        }
        row(3, 0.10f, 0.40f, 0.055f, c(0xFF7A4A84), c(0xFFC06A84), 0f)
        mist(t, w, h, hz - h * 0.04f, h * 0.14f, c(0x80FFA08A), 4)
        row(8, 0.07f, 0.46f, 0.070f, c(0xFF33285E), c(0xFF5A3A70), 0.20f)
        row(21, 0.04f, 0.27f, 0.085f, c(0xFF17173C), c(0xFF241D48), 0.30f)
        t.drawRect(0f, hz - h * 0.008f, w, hz + 2, fill(c(0xFF0E0F2A)))
        val r = Random(5)
        var x = 0.01f
        while (x < asp) { glow(t, x * h, hz - h * 0.008f, h * 0.012f, c(0xCCFFD08A)); x += 0.035f + r.nextFloat() * 0.02f }
        cv.save(); cv.clipRect(0f, 0f, w, hz); cv.drawBitmap(top, 0f, 0f, null); cv.restore()
        mirror(cv, top, w, h, hz, c(0xFF0A0E2C), 0.013f, 8)
        top.recycle()
        vignette(cv, w, h, 0.3f)
    }

    fun nightRoad(cv: Canvas, w: Float, h: Float) {
        val asp = w / h
        val hz = h * 0.54f
        vertical(cv, w, 0f, hz, colors(0xFF070C22, 0xFF142250, 0xFF34408A, 0xFF8C5C9A, 0xFFE8937E))
        stars(cv, w, h, 260, 44, hz * 0.8f)
        glow(cv, w * 0.60f, hz, h * 0.6f, c(0x80FFB08A))
        terrain(cv, w, h, alps(71, 0.50f, 0.13f, 1.3f), c(0xFF6A5490), c(0xFF33346E), c(0xFFA06C94), 0.6f, 0.14f, 71, 0.4f, 0.25f, 0.9f, 0.012f, false)
        terrain(cv, w, h, Profile { x -> 0.565f - 0.05f * fbm(x * 1.6f, 1f, 15, 4) }, c(0xFF2A2C58), c(0xFF161A3C), c(0xFF10142E), 0.8f, 0.3f, 15, 0.3f, 0.3f, 1.2f, 0.03f, false)
        raster(cv, 0f, h * 0.545f, w, h, 700) { u, v ->
            // campi al buio: chiazze in prospettiva, foschia chiara lontano
            val z = 1f / (v + 0.05f)
            val n = fbm((u - 0.6f) * asp * z * 0.9f + 20f, z * 1.6f, 4, 4)
            val far = mix(c(0xFF3A3468), c(0xFF0A0D20), step(0f, 0.42f, v))
            alpha(mix(far, c(0xFF2A2C5C), step(0.45f, 0.75f, n) * 0.55f * (1 - 0.6f * v)), step(0f, 0.05f, v))
        }
        // strada in curva: p = 0 all'orizzonte, 1 ai nostri piedi
        val y0 = 0.565f
        fun yAt(p: Float) = y0 + (1.03f - y0) * p.pow(1.75f)
        fun half(p: Float) = 0.004f + 0.60f * p.pow(1.75f)
        fun mid(p: Float) = asp * 0.60f - 0.10f * asp * sin(p * 2.6f) + 0.05f * asp * sin(p * 6.5f) * (1 - p) - 0.02f * asp * p
        fun strip(a: Float, b: Float): Path = Path().apply {
            val n = 90
            for (i in 0..n) { val p = i / n.toFloat(); val x = (mid(p) + half(p) * a) * h; if (i == 0) moveTo(x, yAt(p) * h) else lineTo(x, yAt(p) * h) }
            for (i in n downTo 0) { val p = i / n.toFloat(); lineTo((mid(p) + half(p) * b) * h, yAt(p) * h) }
            close()
        }
        cv.drawPath(strip(-1.06f, 1.06f), fill(-1).apply { shader = LinearGradient(0f, y0 * h, 0f, h, c(0xFF2A2C50), c(0xFF10121F), Shader.TileMode.CLAMP) })
        cv.drawPath(strip(-0.965f, -0.945f), fill(c(0x99E8E6F0))); cv.drawPath(strip(0.945f, 0.965f), fill(c(0x99E8E6F0)))
        // scie: bianche quelle che vengono, rosse quelle che vanno
        fun trail(o: Float, width: Float, color: Int, core: Int, blur: Float) {
            val s = strip(o - width, o + width)
            cv.drawPath(strip(o - width * 5f, o + width * 5f), soft(alpha(color, 0.30f), blur * 2.2f).apply { xfermode = SceneKit.ADD })
            cv.drawPath(strip(o - width * 1.8f, o + width * 1.8f), soft(alpha(color, 0.65f), blur * 0.5f).apply { xfermode = SceneKit.ADD })
            cv.drawPath(s, fill(core))
        }
        val r = Random(3)
        for (o in floatArrayOf(-0.72f, -0.60f, -0.36f, -0.26f)) trail(o + r.nextFloat() * 0.03f, 0.006f + r.nextFloat() * 0.005f, c(0xFFFFC27A), c(0xFFFFF4DC), h * 0.010f)
        for (o in floatArrayOf(0.24f, 0.35f, 0.58f, 0.70f)) trail(o + r.nextFloat() * 0.03f, 0.006f + r.nextFloat() * 0.005f, c(0xFFFF2E3E), c(0xFFFF8E86), h * 0.010f)
        glow(cv, mid(0f) * h, y0 * h, h * 0.10f, c(0x99FFD2A0), true)
        vignette(cv, w, h, 0.35f)
    }

    fun neonGrid(cv: Canvas, w: Float, h: Float) {
        val hz = h * 0.60f
        val asp = w / h
        vertical(cv, w, 0f, hz, colors(0xFF0B0626, 0xFF230C4E, 0xFF5A1478, 0xFFC02C8C))
        stars(cv, w, h, 220, 8, hz * 0.8f)
        val cx = w * 0.5f; val r = h * 0.24f; val cy = hz - h * 0.15f
        glow(cv, cx, cy, r * 2.6f, c(0x99FF4FA0))
        // sole a fasce: le fessure lasciano vedere il cielo
        cv.saveLayer(cx - r - 2, cy - r - 2, cx + r + 2, cy + r + 2, null)
        cv.drawCircle(cx, cy, r, fill(-1).apply { shader = LinearGradient(0f, cy - r, 0f, cy + r, intArrayOf(c(0xFFFFE67A), c(0xFFFF9A5A), c(0xFFFF3D8E), c(0xFFD02CA8)), null, Shader.TileMode.CLAMP) })
        val cut = Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR) }
        for (i in 0 until 7) { val y = cy - r * 0.02f + i * r * 0.145f; cv.drawRect(cx - r, y, cx + r, y + r * (0.018f + 0.011f * i), cut) }
        cv.restore()
        // monti ai lati
        val range = Profile { x -> val d = abs(x / asp - 0.5f) * 2; 0.605f - 0.20f * step(0.32f, 0.95f, d) * (0.35f + ridged(x * 2.2f, 0.5f, 14, 4)) }
        terrain(cv, w, h, range, c(0xFF8A2C9C), c(0xFF1C0C40), c(0xFF2A0E56), 0.5f, 0.2f, 14, 0.4f, 0.2f, 0.8f, 0.012f, false)
        cv.save(); cv.clipRect(0f, 0f, w, hz)
        cv.drawPath(outline(w, h, range), stroke(c(0x99FF6AD0), h * 0.0022f))
        cv.restore()
        vertical(cv, w, hz, h, colors(0xFF4A1070, 0xFF1C0840, 0xFF0A0420))
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, a: Float) {
            cv.drawLine(x1, y1, x2, y2, stroke(alpha(c(0xFFFF3DBE), 0.30f * a), h * 0.010f).apply { maskFilter = BlurMaskFilter(h * 0.006f, BlurMaskFilter.Blur.NORMAL) })
            cv.drawLine(x1, y1, x2, y2, stroke(alpha(c(0xFFFF9AE6), 0.85f * a), h * 0.0022f))
        }
        cv.save(); cv.clipRect(0f, hz, w, h)
        for (i in 0 until 14) { val z = i / 13f; val y = hz + (h - hz) * z.pow(2.3f); line(0f, y, w, y, 0.25f + 0.75f * z) }
        val n = (asp * 9).toInt()
        for (i in -n..n) line(cx + i * h * 0.045f, hz, cx + i * h * 0.36f, h, 0.55f)
        cv.restore()
        glow(cv, cx, hz, h * 0.5f, c(0x66FF5AB4), true)
        cv.drawRect(0f, hz - h * 0.0015f, w, hz + h * 0.0015f, fill(c(0xFFFFB0E6)))
        vignette(cv, w, h, 0.35f)
    }

    // ==== astratti ====

    /** Nastri ondulati che si sovrappongono, con luce sul bordo e ombra sotto. */
    fun flow(cv: Canvas, w: Float, h: Float) {
        val asp = w / h
        cv.drawPaint(Paint(Paint.DITHER_FLAG).apply { shader = LinearGradient(0f, 0f, w, h, c(0xFF150A38), c(0xFF33206E), Shader.TileMode.CLAMP) })
        glow(cv, w * 0.8f, 0f, h * 0.8f, c(0x667F5AF0))
        val pairs = listOf(
            0xFF5B3BD6 to 0xFF9A6BFF, 0xFF1F6FE0 to 0xFF46C2FF, 0xFF0A9C9C to 0xFF3FE0BE,
            0xFFE08A2C to 0xFFFFD06A, 0xFFE0485C to 0xFFFF8E72, 0xFFA8287C to 0xFFF060A8,
        )
        pairs.forEachIndexed { i, (a, b) ->
            val base = 0.26f + i * 0.142f
            val p = Profile { x -> base + 0.080f * sin(x * (2.2f + 0.22f * i) + i * 1.35f) + 0.035f * sin(x * (4.3f - 0.3f * i) + i * 2.4f) }
            val path = outline(w, h, p)
            cv.drawPath(path, fill(c(a)).apply { setShadowLayer(h * 0.045f, 0f, -h * 0.012f, c(0x99080420)) })
            cv.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
                shader = LinearGradient(if (i % 2 == 0) 0f else w, base * h, if (i % 2 == 0) w else 0f, (base + 0.15f) * h, c(a), c(b), Shader.TileMode.CLAMP) })
            // luce sulla cresta, che si spegne scendendo
            val bmp = pixels(asp * h, h * 0.42f, 900) { u, v ->
                val x = u * asp; val d = base - 0.14f + v * 0.42f - p.at(x)
                val l = 0.55f + 0.45f * sin(x * 2.1f + i * 1.9f)
                if (d < 0f) alpha(-1, 0.42f * l) else if (d < 0.16f) alpha(-1, 0.42f * l * exp(-d * 34f)) else alpha(c(0xFF0A0428), 0.42f * step(0.10f, 0.30f, d))
            }
            cv.drawPath(path, textured(bmp, 0f, (base - 0.14f) * h, w, (base + 0.28f) * h))
            bmp.recycle()
        }
        vignette(cv, w, h, 0.25f)
    }

    /** Macchie di colore che si fondono come inchiostro nell'acqua. */
    fun mesh(cv: Canvas, w: Float, h: Float) {
        val asp = w / h
        val pts = floatArrayOf(0.05f, 0.10f, 0.42f, 0.02f, 0.95f, 0.08f, 0.10f, 0.62f, 0.55f, 0.52f, 0.98f, 0.55f, 0.28f, 1.0f, 0.74f, 0.98f)
        val cols = colors(0xFF2B1B78, 0xFF6A35D0, 0xFFFF7E6A, 0xFF1766C8, 0xFFB13CB4, 0xFFFFB070, 0xFF12A5A8, 0xFF4A2A9C)
        raster(cv, 0f, 0f, w, h, 480) { u, v ->
            val x = u * asp
            val qx = u + (fbm(x * 1.1f, v * 1.1f, 5, 3) - 0.5f) * 0.75f
            val qy = v + (fbm(x * 1.1f + 9f, v * 1.1f, 6, 3) - 0.5f) * 0.75f
            var r = 0f; var g = 0f; var b = 0f; var t = 0f
            for (i in cols.indices) {
                val dx = (qx - pts[i * 2]) * 1.25f; val dy = qy - pts[i * 2 + 1]
                val k = 1f / (dx * dx + dy * dy + 0.02f); val kk = k * k
                val col = cols[i]
                // si media la luce (quadrato), non il valore: le fusioni non ingrigiscono
                val cr = (col shr 16 and 255).toFloat(); val cg = (col shr 8 and 255).toFloat(); val cb = (col and 255).toFloat()
                r += cr * cr * kk; g += cg * cg * kk; b += cb * cb * kk; t += kk
            }
            val s = 0.90f + 0.26f * sin((qx * 3.2f + qy * 4.4f) * 2.2f + 0.6f)
            fun ch(z: Float) = (sqrt(z / t) * s).toInt().coerceIn(0, 255)
            c(0xFF000000) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
        }
        vignette(cv, w, h, 0.25f)
    }

    /** Superficie sfaccettata, illuminata come un foglio piegato, dal rosa all'azzurro. */
    fun poly(cv: Canvas, w: Float, h: Float) {
        val asp = w / h
        val cell = 0.17f
        val cols = max(3, (asp / cell).toInt() + 1); val rows = (1 / cell).toInt() + 1
        val r = Random(121)
        class P(val x: Float, val y: Float, val z: Float)
        val g = Array(rows + 3) { j -> Array(cols + 3) { i ->
            val x = (i - 1 + (r.nextFloat() - 0.5f) * 0.78f + if (j % 2 == 0) 0.25f else -0.25f) * asp / cols; val y = (j - 1 + (r.nextFloat() - 0.5f) * 0.78f) / rows
            P(x, y, fbm(x * 2.1f, y * 2.1f, 40, 2) * 0.34f + r.nextFloat() * 0.075f)
        } }
        val pal = colors(0xFFFF8E86, 0xFFE85AA0, 0xFF8E4EE0, 0xFF4A6CF0, 0xFF2CB8F4)
        fun tri(a: P, b: P, d: P) {
            val ux = b.x - a.x; val uy = b.y - a.y; val uz = b.z - a.z
            val vx = d.x - a.x; val vy = d.y - a.y; val vz = d.z - a.z
            var nx = uy * vz - uz * vy; var ny = uz * vx - ux * vz; var nz = ux * vy - uy * vx
            val s = (if (nz < 0) -1 else 1) / sqrt(nx * nx + ny * ny + nz * nz)
            nx *= s; ny *= s; nz *= s
            val light = (nx * -0.50f + ny * -0.62f + nz * 0.60f).coerceIn(0f, 1f)
            val t = ((a.x + b.x + d.x) / 3 / asp * 0.62f + (a.y + b.y + d.y) / 3 * 0.38f)
            val base = ramp(pal, t)
            val dark = mix(c(0xFF170B3C), base, 0.42f)
            val col = if (light < 0.62f) mix(dark, base, light / 0.62f) else mix(base, -1, (light - 0.62f) * 0.85f)
            val path = Path().apply { moveTo(a.x * h, a.y * h); lineTo(b.x * h, b.y * h); lineTo(d.x * h, d.y * h); close() }
            // ogni faccia ha una sua sfumatura leggera; il bordo la salda alle vicine
            val shade = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
                shader = LinearGradient(a.x * h, a.y * h, (b.x + d.x) / 2 * h, (b.y + d.y) / 2 * h, mix(col, -1, 0.07f), mix(col, c(0xFF12082E), 0.16f), Shader.TileMode.CLAMP)
                style = Paint.Style.FILL_AND_STROKE; strokeWidth = 1.2f; strokeJoin = Paint.Join.ROUND
            }
            cv.drawPath(path, shade)
            cv.drawLine(a.x * h, a.y * h, b.x * h, b.y * h, stroke(alpha(-1, 0.05f + 0.13f * light), max(0.8f, h * 0.0014f)))
        }
        for (j in 0..rows + 1) for (i in 0..cols + 1) {
            val a = g[j][i]; val b = g[j][i + 1]; val d = g[j + 1][i]; val e = g[j + 1][i + 1]
            if (r.nextBoolean()) { tri(a, b, d); tri(b, e, d) } else { tri(a, b, e); tri(a, e, d) }
        }
        vignette(cv, w, h, 0.25f)
    }

    /** Bolle di sapone su un cielo pastello. */
    fun candy(cv: Canvas, w: Float, h: Float) {
        val asp = w / h
        raster(cv, 0f, 0f, w, h, 360) { u, v ->
            val n = (fbm(u * asp * 1.2f, v * 1.2f, 4, 3) - 0.5f) * 0.7f
            ramp(colors(0xFFF7B4CF, 0xFFD9B2EC, 0xFFB0B9F2, 0xFFA2D6EE, 0xFFB4EBDD), (u * 0.72f + v * 0.36f) + n)
        }
        val r = Random(104)
        // luci sfocate dietro
        repeat((asp * 9).toInt()) { val s = h * (0.05f + 0.12f * r.nextFloat()); cv.drawCircle(r.nextFloat() * w, r.nextFloat() * h, s, soft(alpha(-1, 0.10f + 0.12f * r.nextFloat()), s * 0.18f)) }
        val placed = ArrayList<FloatArray>()
        var tries = 0
        while (placed.size < (asp * 15).toInt() && tries++ < 900) {
            val s = 0.018f + 0.115f * r.nextFloat().pow(2.1f); val x = r.nextFloat() * asp; val y = r.nextFloat()
            if (placed.any { val dx = it[0] - x; val dy = it[1] - y; sqrt(dx * dx + dy * dy) < it[2] + s + 0.008f }) continue
            placed += floatArrayOf(x, y, s)
        }
        placed.forEach { (bx, by, bs) ->
            val x = bx * h; val y = by * h; val s = bs * h
            cv.drawCircle(x + s * 0.10f, y + s * 0.22f, s * 0.98f, soft(c(0x26503C8C), s * 0.22f))
            // vetro: quasi vuota al centro, colorata verso il bordo
            cv.drawCircle(x, y, s, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
                shader = RadialGradient(x, y, s, intArrayOf(c(0x14FFFFFF), c(0x1FFFFFFF), c(0x59F4C8FF), c(0x99C8E4FF), c(0xCCFFFFFF)), floatArrayOf(0f, 0.55f, 0.80f, 0.94f, 1f), Shader.TileMode.CLAMP) })
            cv.drawCircle(x, y, s, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(x - s, y + s, x + s, y - s, intArrayOf(c(0x66FF8FC4), c(0x00FFFFFF), c(0x5978D8FF)), null, Shader.TileMode.CLAMP) })
            cv.drawArc(RectF(x - s * 0.80f, y - s * 0.80f, x + s * 0.80f, y + s * 0.80f), 200f, 58f, false, stroke(c(0xE6FFFFFF), s * 0.085f).apply { maskFilter = BlurMaskFilter(max(0.5f, s * 0.035f), BlurMaskFilter.Blur.NORMAL) })
            cv.drawArc(RectF(x - s * 0.82f, y - s * 0.82f, x + s * 0.82f, y + s * 0.82f), 30f, 42f, false, stroke(c(0x80FFFFFF), s * 0.045f).apply { maskFilter = BlurMaskFilter(max(0.5f, s * 0.03f), BlurMaskFilter.Blur.NORMAL) })
            cv.drawCircle(x - s * 0.36f, y - s * 0.56f, s * 0.055f, fill(c(0xF2FFFFFF)))
        }
    }

    /** Cristalli di ghiaccio: grandi lame sfaccettate, solo blu e viola. */
    fun crystals(cv: Canvas, w: Float, h: Float) {
        val asp = w / h
        raster(cv, 0f, 0f, w, h, 360) { u, v -> mix(ramp(colors(0xFF070B24, 0xFF101C4A, 0xFF1A2E70), v), c(0xFF2C3F94), 0.6f * step(0.4f, 0.8f, fbm(u * asp * 1.5f, v * 1.5f, 3, 4))) }
        glow(cv, w * 0.5f, h * 1.05f, h * 1.1f, c(0x9950A0FF))
        val r = Random(16)
        fun shard(x: Float, y: Float, len: Float, half: Float, ang: Float, lightness: Float) {
            cv.save(); cv.translate(x * h, y * h); cv.rotate(ang)
            val l = len * h; val s = half * h; val ridge = (r.nextFloat() - 0.5f) * 0.7f * s
            val shoulder = l * (0.74f + r.nextFloat() * 0.12f); val tip = (r.nextFloat() - 0.5f) * s * 0.7f
            val hueA = mix(c(0xFF6FD2FF), c(0xFFA48CFF), r.nextFloat()); val hueB = mix(c(0xFF1B3FA8), c(0xFF4A2CA0), r.nextFloat())
            fun face(a: Int, b: Int, vararg p: Float) {
                val path = Path().apply { moveTo(p[0], p[1]); for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1]); close() }
                cv.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply { shader = LinearGradient(p[0], -l, p[0] + s * 0.4f, 0f, a, b, Shader.TileMode.CLAMP) })
            }
            val hi = mix(hueA, -1, 0.35f * lightness)
            face(alpha(hi, 0.92f * lightness), alpha(hueB, 0.55f), -s, 0f, -s, -shoulder * 0.94f, ridge, -shoulder, ridge, 0f)
            face(alpha(mix(hueA, hueB, 0.55f), 0.90f * lightness), alpha(mix(hueB, c(0xFF080C2C), 0.5f), 0.7f), ridge, 0f, ridge, -shoulder, s, -shoulder * 0.90f, s, 0f)
            face(alpha(mix(hi, -1, 0.45f), 0.95f * lightness), alpha(hi, 0.8f), -s, -shoulder * 0.94f, tip, -l, ridge, -shoulder)
            face(alpha(mix(hueA, hueB, 0.25f), 0.95f * lightness), alpha(hueA, 0.7f), ridge, -shoulder, tip, -l, s, -shoulder * 0.90f)
            val e = stroke(alpha(-1, 0.55f * lightness), max(0.8f, h * 0.0016f))
            cv.drawLine(ridge, -l * 0.1f, ridge, -shoulder, e); cv.drawLine(ridge, -shoulder, tip, -l, e); cv.drawLine(-s, -shoulder * 0.94f, ridge, -shoulder, e); cv.drawLine(ridge, -shoulder, s, -shoulder * 0.9f, e)
            // riflesso interno
            cv.drawRect(-s * 0.72f, -shoulder * 0.80f, -s * 0.56f, -shoulder * 0.12f, soft(alpha(-1, 0.22f * lightness), s * 0.08f))
            cv.restore()
        }
        for (layer in 0..2) {
            val n = (asp * (5 + layer)).toInt() + 2
            for (i in 0 until n) {
                val x = (i + 0.5f + (r.nextFloat() - 0.5f) * 0.7f) / n * asp
                val side = (x / asp - 0.5f) * 2
                val size = (0.42f + 0.58f * abs(side)) * (1f - 0.20f * layer)
                shard(x, 1.06f, (0.30f + 0.52f * r.nextFloat()) * size + 0.12f, 0.030f + 0.042f * r.nextFloat(), side * 24f + (r.nextFloat() - 0.5f) * 26f, 0.42f + 0.29f * layer)
            }
            if (layer < 2) cv.drawRect(0f, 0f, w, h, Paint(Paint.DITHER_FLAG).apply { shader = LinearGradient(0f, h * 0.3f, 0f, h, 0, c(0x8C101C58), Shader.TileMode.CLAMP) })
        }
        repeat((asp * 34).toInt()) { val x = r.nextFloat() * w; val y = r.nextFloat() * h * 0.85f; val s = h * (0.002f + 0.006f * r.nextFloat().pow(3)); glow(cv, x, y, s * 3.4f, c(0x99BFE4FF)); cv.drawCircle(x, y, s * 0.45f, fill(c(0xE6FFFFFF))) }
        vignette(cv, w, h, 0.3f)
    }

    /** Seta: pieghe morbide di larghezza diversa, con la lucentezza del tessuto. */
    fun silk(cv: Canvas, w: Float, h: Float) {
        val asp = w / h
        // due campi che si deformano a vicenda: le pieghe nascono, si stringono e muoiono
        fun height(px: Float, py: Float): Float {
            val a = px * 0.55f + py * 0.95f
            val q = a + 0.42f * sin(px * 1.3f - py * 0.9f + 0.6f) + 0.50f * (noise(px * 0.9f + 3f, py * 0.9f, 12) - 0.5f)
            val z = q + 0.10f * sin(q * 7.5f + px * 1.9f)
            return 0.50f * sin(z * 5.2f) + 0.24f * sin(z * 10.7f + py * 2.2f + 1f) + 0.11f * sin(z * 21f - px * 2.6f)
        }
        val e = 0.004f
        raster(cv, 0f, 0f, w, h, 760) { u, v ->
            val x = u * asp
            val z = height(x, v)
            val gx = (height(x + e, v) - z) / e * 0.075f; val gy = (height(x, v + e) - z) / e * 0.075f
            val n = 1f / sqrt(gx * gx + gy * gy + 1)
            val diff = ((gx * 0.42f + gy * 0.52f + 0.74f) * n).coerceIn(0f, 1f)
            val spec = ((gx * 0.20f + gy * 0.36f + 0.91f) * n).coerceIn(0f, 1f)
            val col = ramp(colors(0xFF1C0A2A, 0xFF4A1440, 0xFF86244F, 0xFFB43C58, 0xFFD0606A), (diff - 0.10f) * 0.98f + 0.05f * z)
            add(col, c(0xFFFFC4AC), spec.pow(34) * 0.34f + spec.pow(9) * 0.06f)
        }
        vignette(cv, w, h, 0.4f)
    }

    /** Fogli di carta ritagliati, uno sull'altro, con la luce in fondo. */
    fun paper(cv: Canvas, w: Float, h: Float) {
        val asp = w / h
        cv.drawPaint(Paint(Paint.DITHER_FLAG).apply { shader = LinearGradient(0f, 0f, 0f, h, c(0xFFFFE9C4), c(0xFFFFC79A), Shader.TileMode.CLAMP) })
        val cx = w * 0.56f; val cy = h * 0.46f
        glow(cv, cx, cy, h * 0.7f, c(0xCCFFFBEA))
        cv.drawCircle(cx, cy, h * 0.105f, fill(c(0xFFFFFDF2)).apply { setShadowLayer(h * 0.02f, 0f, h * 0.006f, c(0x4DB06A3A)) })
        val sheets = colors(0xFFFFB98A, 0xFFF58F7C, 0xFFD96A78, 0xFF9C4C7C, 0xFF5E3A78, 0xFF2E2A5E)
        for (i in sheets.indices) {
            val open = 0.38f + i * 0.13f // quanto e' larga l'apertura (in altezze)
            val path = Path().apply {
                fillType = Path.FillType.EVEN_ODD
                addRect(-w, -h, w * 2, h * 2, Path.Direction.CW)
                val n = 220
                for (k in 0..n) {
                    val a = k / n.toFloat() * 2 * PI.toFloat()
                    val ca = cos(a); val sa = sin(a)
                    val wob = 1f + 0.30f * (noise(ca * 1.35f + 5.4f, sa * 1.35f + 3.3f + i * 0.30f, 63) - 0.5f) * 2f
                    val rx = open * 1.12f * (0.50f + 0.50f * min(asp, 2.4f)) * wob; val ry = open * 0.60f * wob
                    val x = cx + ca * rx * h; val y = cy + sa * ry * h
                    if (k == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
            cv.drawPath(path, fill(sheets[i]).apply { setShadowLayer(h * 0.040f, h * 0.004f, h * 0.016f, c(0x80301030)) })
            cv.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply { shader = LinearGradient(0f, 0f, w * 0.4f, h, alpha(-1, 0.13f), alpha(c(0xFF200A30), 0.20f), Shader.TileMode.CLAMP) })
            cv.drawPath(path, stroke(alpha(-1, 0.30f), max(1f, h * 0.0022f)))
        }
    }
}
