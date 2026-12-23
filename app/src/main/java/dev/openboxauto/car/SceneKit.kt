package dev.openboxauto.car

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Attrezzi per disegnare gli sfondi dell'auto ([SceneArt], [LiveScenes]) senza immagini:
 * rumore frattale, sfumature, nuvole, terreni illuminati, acqua e riflessi.
 *
 * Le parti "a pixel" ([raster], [texture]) si calcolano su una griglia ridotta e si allargano
 * con il filtro bilineare: nuvole, luci e ombre sono morbide e non si nota, mentre i profili
 * (creste, alberi, palazzi) sono tracciati veri e restano nitidi. Le misure orizzontali del
 * rumore sono in altezze dello schermo, cosi' le forme non si stirano sugli schermi larghi.
 */
internal object SceneKit {

    fun c(hex: Long) = hex.toInt()

    // ---- numeri e colori ----

    fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** Passaggio morbido da 0 (fino ad [a]) a 1 (da [b]). */
    fun step(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    /** Colore fra [a] e [b], opacita' compresa. */
    fun mix(a: Int, b: Int, t: Float): Int {
        val k = (t.coerceIn(0f, 1f) * 256).toInt()
        val i = 256 - k
        return ((((a ushr 24) * i + (b ushr 24) * k) shr 8) shl 24) or
            ((((a shr 16 and 255) * i + (b shr 16 and 255) * k) shr 8) shl 16) or
            ((((a shr 8 and 255) * i + (b shr 8 and 255) * k) shr 8) shl 8) or
            (((a and 255) * i + (b and 255) * k) shr 8)
    }

    /** Aggiunge luce: [b] pesato [t], senza superare il bianco. */
    fun add(a: Int, b: Int, t: Float): Int {
        val k = (t.coerceIn(0f, 4f) * 256).toInt()
        fun ch(s: Int) = min(255, (a shr s and 255) + (((b shr s and 255) * k) shr 8))
        return (a and 0xFF000000.toInt()) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    fun alpha(color: Int, a: Float) = (color and 0xFFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)

    /** Colore a [t] (0..1) lungo una scala di colori a passi uguali. */
    fun ramp(colors: IntArray, t: Float): Int {
        val x = t.coerceIn(0f, 1f) * (colors.size - 1)
        val i = min(x.toInt(), colors.size - 2)
        return mix(colors[i], colors[i + 1], x - i)
    }

    fun colors(vararg hex: Long) = IntArray(hex.size) { hex[it].toInt() }

    // ---- rumore ----

    private fun hash(x: Int, y: Int, seed: Int): Float {
        var n = x * 374761393 + y * 668265263 + seed * 1274126177
        n = (n xor (n ushr 13)) * 1103515245
        n = n xor (n ushr 16)
        return (n and 0xFFFFFF) / 16777216f
    }

    /** Rumore morbido 0..1. */
    fun noise(x: Float, y: Float, seed: Int): Float {
        val fx = floor(x); val fy = floor(y)
        val ix = fx.toInt(); val iy = fy.toInt()
        val tx = x - fx; val ty = y - fy
        val sx = tx * tx * (3 - 2 * tx); val sy = ty * ty * (3 - 2 * ty)
        val a = hash(ix, iy, seed); val b = hash(ix + 1, iy, seed)
        val d = hash(ix, iy + 1, seed); val e = hash(ix + 1, iy + 1, seed)
        val top = a + (b - a) * sx
        return top + (d + (e - d) * sx - top) * sy
    }

    /** Rumore frattale 0..1 con [oct] ottave. */
    fun fbm(x: Float, y: Float, seed: Int, oct: Int): Float {
        var v = 0f; var amp = 0.5f; var tot = 0f; var px = x; var py = y
        for (i in 0 until oct) {
            v += noise(px, py, seed + i * 17) * amp; tot += amp
            amp *= 0.5f; px = px * 2.03f + 11.3f; py = py * 2.03f + 5.7f
        }
        return v / tot
    }

    /** Rumore a creste 0..1: punte aguzze, per le montagne. */
    fun ridged(x: Float, y: Float, seed: Int, oct: Int): Float {
        var v = 0f; var amp = 0.5f; var tot = 0f; var px = x; var py = y
        for (i in 0 until oct) {
            v += (1 - abs(2 * noise(px, py, seed + i * 17) - 1)) * amp; tot += amp
            amp *= 0.46f; px = px * 2.1f + 3.1f; py = py * 2.1f + 7.9f
        }
        return v / tot
    }

    // ---- disegno a pixel ----

    /** Bitmap al massimo [maxSide] sul lato lungo, calcolata punto per punto (u, v da 0 a 1). */
    inline fun pixels(w: Float, h: Float, maxSide: Int, color: (Float, Float) -> Int): Bitmap {
        val s = min(1f, maxSide / max(w, h))
        val bw = max(2, (w * s).toInt()); val bh = max(2, (h * s).toInt())
        val row = IntArray(bw * bh)
        for (j in 0 until bh) {
            val v = (j + 0.5f) / bh
            for (i in 0 until bw) row[j * bw + i] = color((i + 0.5f) / bw, v)
        }
        return Bitmap.createBitmap(row, bw, bh, Bitmap.Config.ARGB_8888)
    }

    /** [pixels] disegnati nel rettangolo dato. */
    inline fun raster(cv: Canvas, l: Float, t: Float, r: Float, b: Float, maxSide: Int, color: (Float, Float) -> Int) {
        if (r - l < 1f || b - t < 1f) return
        val bmp = pixels(r - l, b - t, maxSide, color)
        cv.drawBitmap(bmp, null, RectF(l, t, r, b), Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG))
        bmp.recycle()
    }

    /** Pennello con [bmp] steso sul rettangolo dato: profili nitidi, riempimento a pixel. */
    fun textured(bmp: Bitmap, l: Float, t: Float, r: Float, b: Float) =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply {
            shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { setRectToRect(RectF(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat()), RectF(l, t, r, b), Matrix.ScaleToFit.FILL) })
            }
        }

    // ---- pennelli ----

    fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    fun soft(color: Int, radius: Float) = fill(color).apply { if (radius > 0.3f) maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL) }

    fun stroke(color: Int, width: Float) = fill(color).apply {
        style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    val ADD = PorterDuffXfermode(PorterDuff.Mode.ADD)

    fun vertical(cv: Canvas, w: Float, top: Float, bottom: Float, colors: IntArray, stops: FloatArray? = null) {
        cv.drawRect(0f, top, w, bottom, Paint(Paint.DITHER_FLAG).apply {
            shader = LinearGradient(0f, top, 0f, bottom, colors, stops, Shader.TileMode.CLAMP)
        })
    }

    /** Alone che si spegne come una luce vera (senza bordo visibile). */
    fun glow(cv: Canvas, x: Float, y: Float, r: Float, color: Int, additive: Boolean = false) {
        if (r <= 0f) return
        val a = (color ushr 24) / 255f
        cv.drawCircle(x, y, r, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = RadialGradient(x, y, r,
                intArrayOf(color, alpha(color, a * 0.55f), alpha(color, a * 0.22f), alpha(color, a * 0.06f), alpha(color, 0f)),
                floatArrayOf(0f, 0.2f, 0.45f, 0.72f, 1f), Shader.TileMode.CLAMP)
            if (additive) xfermode = ADD
        })
    }

    /** Bordi appena piu' scuri: l'occhio resta sulle schede. */
    fun vignette(cv: Canvas, w: Float, h: Float, strength: Float) {
        val r = max(w, h) * 0.75f
        cv.save()
        cv.scale(1f, h / w * 1.25f, w / 2, h / 2)
        cv.drawRect(-w, -h * 3, w * 2, h * 4, Paint(Paint.DITHER_FLAG).apply {
            shader = RadialGradient(w / 2, h / 2, r, intArrayOf(0, 0, alpha(0, strength)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        })
        cv.restore()
    }

    fun stars(cv: Canvas, w: Float, h: Float, count: Int, seed: Int, maxY: Float = h) {
        val r = Random(seed)
        val tints = colors(0xFFFFFFFF, 0xFFCFE0FF, 0xFFFFE9CF, 0xFFE3D8FF)
        val p = fill(-1)
        val n = (count * (w / h).coerceIn(0.5f, 3f) / 2f).toInt()
        repeat(n) {
            val x = r.nextFloat() * w; val y = r.nextFloat() * maxY
            val k = r.nextFloat() // poche grandi, tante piccole
            val size = h * (0.0007f + 0.0021f * k * k * k * k)
            p.color = alpha(tints[r.nextInt(tints.size)], (0.25f + 0.75f * r.nextFloat()) * (1 - 0.7f * y / maxY))
            cv.drawCircle(x, y, max(size, 0.5f), p)
            if (k > 0.975f) glow(cv, x, y, h * 0.018f, alpha(tints[r.nextInt(tints.size)], 0.45f))
        }
    }

    // ---- cielo ----

    /**
     * Nuvole nella fascia [top]-[bottom]. [cover] 0..1 quanto cielo coprono; [sx], [sy] grana
     * orizzontale e verticale (per altezza dello schermo); [lit] il lato verso la luce,
     * [shade] quello in ombra; la luce viene da ([lx], [ly]) in frazioni dello schermo.
     */
    fun clouds(cv: Canvas, w: Float, h: Float, top: Float, bottom: Float, cover: Float, sx: Float, sy: Float,
               seed: Int, lit: Int, shade: Int, lx: Float, ly: Float, soft: Float = 0.30f) {
        val asp = w / h
        raster(cv, 0f, top, w, bottom, 560) { u, v ->
            val y = (top + (bottom - top) * v) / h
            val x = u * asp
            val qx = x * sx + fbm(x * sx * 0.7f, y * sy * 0.7f, seed + 90, 2) * 1.1f
            val qy = y * sy
            val n = fbm(qx, qy, seed, 5)
            val edge = min(step(0f, 0.22f, v), step(1f, 0.72f, v))
            val a = step(1 - cover, 1 - cover + soft, n) * edge
            if (a <= 0.004f) 0 else {
                val dx = lx * asp - x; val dy = ly - y
                val d = kotlin.math.sqrt(dx * dx + dy * dy) + 0.001f
                val k = 0.16f
                val n2 = fbm(qx + dx / d * k * sx * 0.5f, qy + dy / d * k * sy * 0.5f, seed, 4)
                val l = (0.5f + (n - n2) * 2.6f + 0.25f * exp(-d * 2.2f)).coerceIn(0f, 1f)
                val col = mix(shade, lit, l)
                alpha(col, a * (col ushr 24) / 255f)
            }
        }
    }

    // ---- terreno ----

    /** Profilo: altezza (0 = in alto, 1 = in basso) a x misurata in altezze dello schermo. */
    fun interface Profile { fun at(x: Float): Float }

    fun outline(w: Float, h: Float, p: Profile): Path = Path().apply {
        moveTo(-2f, h + 2f)
        val n = (w / 2f).toInt().coerceIn(80, 900)
        for (i in 0..n) { val x = w * i / n; lineTo(x + if (i == 0) -2f else if (i == n) 2f else 0f, p.at(x / h) * h) }
        lineTo(w + 2f, h + 2f); close()
    }

    /**
     * Rilievo illuminato di lato. Il lato in luce o in ombra segue la pendenza del profilo,
     * trascinata verso il basso con uno sbandamento ([shear]) e increspata dal rumore ([rough]):
     * ne escono i costoni delle montagne o le lame di luce delle dune. Scendendo il colore
     * sfuma in [haze] (foschia) entro [depth] altezze di schermo.
     */
    fun terrain(cv: Canvas, w: Float, h: Float, p: Profile, light: Int, dark: Int, haze: Int, hazeAmount: Float, depth: Float,
                seed: Int, shear: Float, rough: Float, sharp: Float, eps: Float, fromLeft: Boolean,
                detail: ((Float, Float, Float) -> Float)? = null) {
        val asp = w / h
        var top = 1f
        for (i in 0..200) top = min(top, p.at(asp * i / 200))
        if (top >= 1f) return
        val t = (top * h).coerceAtLeast(0f)
        val side = if (fromLeft) -1f else 1f
        val bmp = pixels(w, h - t, 700) { u, v ->
            val x = u * asp
            val y = (t + (h - t) * v) / h
            val d = y - p.at(x)
            if (d < -0.03f) mix(light, dark, 0.4f) else {
                val dd = max(d, 0f)
                val warp = (fbm(x * 9f, y * 5f, seed + 40, 3) - 0.5f) * rough
                val xs = x + dd * shear + warp * (0.25f + dd * 4f)
                val slope = (p.at(xs + eps) - p.at(xs - eps)) / (2 * eps) * side
                var l = step(-sharp, sharp, slope)
                l += (fbm(x * 22f, y * 30f, seed + 60, 3) - 0.5f) * rough * 1.6f
                if (detail != null) l += detail(x, y, dd)
                mix(mix(dark, light, l), haze, hazeAmount * step(0f, depth, dd))
            }
        }
        cv.drawPath(outline(w, h, p), textured(bmp, 0f, t, w, h))
        bmp.recycle()
    }

    /** Striscia di foschia orizzontale, piu' fitta a [y]. */
    fun mist(cv: Canvas, w: Float, h: Float, y: Float, half: Float, color: Int, seed: Int) {
        val a = (color ushr 24) / 255f
        val asp = w / h
        raster(cv, 0f, y - half, w, y + half, 300) { u, v ->
            val e = 1 - abs(v * 2 - 1)
            alpha(color, a * e * e * (3 - 2 * e) * (0.45f + 0.9f * fbm(u * asp * 2.2f, v * 1.6f, seed, 3)))
        }
    }

    // ---- acqua ----

    /**
     * Acqua dall'orizzonte [hz] al fondo: riflette i colori del cielo ([sky], dal basso verso
     * l'alto) spezzati dalle onde in prospettiva, con la scia di luce [sun] sotto ([sx]).
     */
    fun water(cv: Canvas, w: Float, h: Float, hz: Float, sky: IntArray, deep: Int, deepAmount: Float, sx: Float, sun: Int, sunAmount: Float,
              trail: Float, seed: Int) {
        val asp = w / h
        raster(cv, 0f, hz, w, h, 1100) { u, v ->
            val z = 1f / (v * 0.92f + 0.045f)      // distanza: grande all'orizzonte
            val x = (u - sx) * asp
            val wx = x * z * 2.4f; val wz = z * 7f
            val big = fbm(wx * 0.55f + 40f, wz * 1.5f, seed, 3)
            val small = noise(wx * 2.2f + 10f, wz * 5.5f, seed + 5)
            val wave = big * 0.65f + small * 0.35f
            val refl = (v * 1.05f + (wave - 0.5f) * (0.35f + 0.5f * v)).coerceIn(0f, 1f)
            var col = mix(ramp(sky, refl), deep, (deepAmount * (0.35f + 0.65f * v) + (0.5f - wave) * 0.9f).coerceIn(0f, 1f))
            val half = trail * (0.35f + 1.5f * v)
            val g = exp(-(x * x) / (half * half))
            val spark = step(0.50f - 0.16f * g, 0.66f, wave)
            col = add(col, sun, sunAmount * g * (0.22f + 1.25f * spark))
            col
        }
    }

    /** Specchio d'acqua: il disegno [src] sopra [hz] capovolto, mosso riga per riga e scurito. */
    fun mirror(cv: Canvas, src: Bitmap, w: Float, h: Float, hz: Float, tint: Int, wobble: Float, seed: Int) {
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        val from = Rect(); val to = RectF()
        val rowH = max(1f, h / 500f)
        var y = hz
        while (y < h) {
            val v = (y - hz) / (h - hz)
            val sy = (hz - (y - hz) * 1.02f - 1).toInt().coerceIn(0, src.height - 2)
            val shift = (noise(y / h * 160f / (0.3f + v), 0.5f, seed) - 0.5f) * wobble * h * (0.25f + 1.6f * v) + sin(y / h * 90f) * wobble * h * 0.12f * v
            from.set(0, sy, src.width, sy + max(1, rowH.toInt()))
            to.set(shift - w * 0.02f, y, w * 1.02f + shift, y + rowH + 0.6f)
            cv.drawBitmap(src, from, to, p)
            y += rowH
        }
        vertical(cv, w, hz, h, intArrayOf(alpha(tint, 0.18f), alpha(tint, 0.55f), alpha(tint, 0.88f)))
        val asp = w / h
        raster(cv, 0f, hz, w, h, 700) { u, v ->
            val z = 1f / (v + 0.06f)
            val n = noise((u - 0.5f) * asp * z * 1.7f + 9f, z * 26f, seed + 3)
            alpha(-1, step(0.70f, 0.98f, n) * 0.10f * (1 - v))
        }
    }

    // ---- alberi ----

    /** Abete: [x] al centro, [y] ai piedi, alto [s]. */
    fun pine(path: Path, x: Float, y: Float, s: Float, r: Random) {
        val half = s * (0.17f + r.nextFloat() * 0.05f)
        val tiers = 9
        path.moveTo(x, y - s)
        for (i in 1..tiers) {
            val t = i / tiers.toFloat()
            val yy = y - s * (1 - t * 0.93f)
            val out = half * (0.10f + 0.90f * t) * (0.80f + r.nextFloat() * 0.35f)
            path.lineTo(x + out, yy + s * 0.022f)
            path.lineTo(x + out * 0.48f, yy - s * 0.004f)
        }
        path.lineTo(x + s * 0.014f, y - s * 0.07f); path.lineTo(x + s * 0.014f, y + s * 0.03f)
        path.lineTo(x - s * 0.014f, y + s * 0.03f); path.lineTo(x - s * 0.014f, y - s * 0.07f)
        for (i in tiers downTo 1) {
            val t = i / tiers.toFloat()
            val yy = y - s * (1 - t * 0.93f)
            val out = half * (0.10f + 0.90f * t) * (0.80f + r.nextFloat() * 0.35f)
            path.lineTo(x - out * 0.48f, yy - s * 0.004f)
            path.lineTo(x - out, yy + s * 0.022f)
        }
        path.close()
    }

    /** Fila di abeti sul profilo [ground], con altezze da [low] a [high] (in altezze di schermo). */
    fun pines(cv: Canvas, w: Float, h: Float, ground: Profile, low: Float, high: Float, gap: Float, seed: Int, top: Int, bottom: Int) {
        val r = Random(seed)
        val path = Path() // separato dal suolo: insieme, i versi opposti farebbero buchi
        var x = -gap * r.nextFloat()
        var hi = 1f
        while (x < w / h + gap) {
            val cluster = noise(x * 2.3f, 3f, seed)
            val s = lerp(low, high, (cluster * 0.65f + r.nextFloat() * 0.35f))
            val y = ground.at(x)
            hi = min(hi, y - s)
            pine(path, x * h, (y + 0.012f + s * 0.075f) * h, s * h, r) // i rami bassi entrano nel suolo
            x += gap * (0.45f + r.nextFloat() * 1.1f)
        }
        val p = fill(-1).apply {
            isDither = true
            shader = LinearGradient(0f, hi * h, 0f, h, intArrayOf(top, bottom), null, Shader.TileMode.CLAMP)
        }
        cv.drawPath(path, p)
        cv.drawPath(outline(w, h, ground), p)
    }
}
