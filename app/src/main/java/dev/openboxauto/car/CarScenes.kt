package dev.openboxauto.car

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.annotation.StringRes
import dev.openboxauto.R
import dev.openboxauto.tr
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Sfondi gia' pronti per lo schermo dell'auto: paesaggi e scene di fantasia, colorati,
 * disegnati nel codice. Nessuna immagine da scaricare (niente licenze, APK piccolo) e si
 * adattano a qualsiasi misura del riquadro. Le schede del cruscotto sono opache, quindi
 * restano leggibili anche sopra uno sfondo chiaro.
 *
 * Ogni scena si disegna una volta in una bitmap della misura della vista e poi si copia:
 * il cruscotto ridisegna lo sfondo a ogni scorrimento.
 */
object CarScenes {

    /** [id] e' quello salvato ("s:<id>"); il nome mostrato viene dalle risorse. */
    class Scene(val id: String, @StringRes private val labelRes: Int, val draw: (Canvas, Float, Float) -> Unit) {
        val label: String get() = tr(labelRes)
    }

    /** Cinque paesaggi. */
    val landscapes = listOf(
        Scene("sunset_sea", R.string.car_scene_sunset_sea, ::sunsetSea),
        Scene("mountains", R.string.car_scene_mountains, ::mountains),
        Scene("tropical", R.string.car_scene_tropical, ::tropical),
        Scene("hills", R.string.car_scene_hills, ::hills),
        Scene("desert", R.string.car_scene_desert, ::desert),
    )

    /** Cinque astratti colorati. */
    val abstracts = listOf(
        Scene("flow", R.string.car_scene_flow, ::flow),
        Scene("mesh", R.string.car_scene_mesh, ::mesh),
        Scene("poly", R.string.car_scene_poly, ::poly),
        Scene("candy", R.string.car_scene_candy, ::candy),
        Scene("prism", R.string.car_scene_prism, ::prism),
    )

    val all = landscapes + abstracts

    fun drawable(id: String): Drawable? = all.firstOrNull { it.id == id }?.let { SceneDrawable(it) }

    /** Copia in cache della scena alla misura attuale; si ridisegna se cambia la misura. */
    private class SceneDrawable(private val scene: Scene) : Drawable() {
        private var cache: Bitmap? = null
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.isEmpty) return
            var bmp = cache
            if (bmp == null || bmp.width != b.width() || bmp.height != b.height()) {
                bmp = Bitmap.createBitmap(b.width(), b.height(), Bitmap.Config.ARGB_8888)
                scene.draw(Canvas(bmp), b.width().toFloat(), b.height().toFloat())
                cache = bmp
            }
            canvas.drawBitmap(bmp, b.left.toFloat(), b.top.toFloat(), paint)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.OPAQUE
    }

    // ---- aiuti ----

    private fun c(hex: Long) = hex.toInt()

    /** Sfumatura verticale da [top] a [bottom] con i colori dati (ARGB come Long). */
    private fun vertical(cv: Canvas, w: Float, top: Float, bottom: Float, vararg colors: Long) {
        cv.drawRect(0f, top, w, bottom, Paint().apply {
            shader = LinearGradient(0f, top, 0f, bottom, colors.map { it.toInt() }.toIntArray(), null, Shader.TileMode.CLAMP)
        })
    }

    private fun glow(cv: Canvas, x: Float, y: Float, r: Float, color: Long) {
        if (r <= 0f) return
        val col = color.toInt()
        cv.drawCircle(x, y, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(x, y, r, col, col and 0x00FFFFFF, Shader.TileMode.CLAMP)
        })
    }

    private fun fill(color: Long) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color.toInt() }

    /** Sole o luna: disco con sfumatura verticale e alone. */
    private fun sun(cv: Canvas, x: Float, y: Float, r: Float, top: Long, bottom: Long, halo: Long) {
        glow(cv, x, y, r * 2.6f, halo)
        cv.drawCircle(x, y, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, y - r, 0f, y + r, top.toInt(), bottom.toInt(), Shader.TileMode.CLAMP)
        })
    }

    /** Cresta (montagne, colline, dune) da [base] in giu', con [peaks] punte. */
    private fun ridge(cv: Canvas, w: Float, h: Float, base: Float, amp: Float, peaks: Int, seed: Int, paint: Paint, smooth: Boolean) {
        val r = Random(seed)
        val n = peaks * 2
        val pts = (0..n).map { i ->
            val y = base - if (i % 2 == 1) amp * (0.55f + r.nextFloat() * 0.45f) else amp * r.nextFloat() * 0.3f
            (w * i / n) to y
        }
        val path = Path().apply {
            moveTo(0f, h)
            lineTo(pts[0].first, pts[0].second)
            for (i in 1..n) {
                val (x, y) = pts[i]
                val (px, py) = pts[i - 1]
                if (smooth) cubicTo(px + (x - px) / 2, py, px + (x - px) / 2, y, x, y) else lineTo(x, y)
            }
            lineTo(w, h); close()
        }
        cv.drawPath(path, paint)
    }

    private fun stars(cv: Canvas, w: Float, h: Float, count: Int, seed: Int, maxY: Float = h) {
        val r = Random(seed)
        val p = fill(0xFFFFFFFF)
        repeat(count) {
            p.alpha = 70 + r.nextInt(170)
            cv.drawCircle(r.nextFloat() * w, r.nextFloat() * maxY, 0.5f + r.nextFloat() * 1.4f, p)
        }
    }

    private fun cloud(cv: Canvas, x: Float, y: Float, s: Float, color: Long) {
        val p = fill(color).apply { maskFilter = BlurMaskFilter(s * 0.25f, BlurMaskFilter.Blur.NORMAL) }
        cv.drawOval(RectF(x - s, y - s * 0.25f, x + s, y + s * 0.25f), p)
        cv.drawCircle(x - s * 0.35f, y - s * 0.15f, s * 0.38f, p)
        cv.drawCircle(x + s * 0.2f, y - s * 0.25f, s * 0.48f, p)
    }

    // ---- scene ----

    private fun sunsetSea(cv: Canvas, w: Float, h: Float) {
        val horizon = h * 0.62f
        vertical(cv, w, 0f, horizon, 0xFF2B1055, 0xFF7B2C8F, 0xFFD53A9D, 0xFFFF7B54, 0xFFFFB86B)
        cloud(cv, w * 0.22f, h * 0.22f, w * 0.12f, 0x66FF9EC7)
        cloud(cv, w * 0.75f, h * 0.15f, w * 0.10f, 0x55FFB3D9)
        cv.save(); cv.clipRect(0f, 0f, w, horizon)
        sun(cv, w * 0.5f, horizon - h * 0.04f, h * 0.13f, 0xFFFFF3A0, 0xFFFF8A3D, 0x66FFB86B)
        cv.restore()
        vertical(cv, w, horizon, h, 0xFF5B2A86, 0xFF2A1659, 0xFF120A30)
        // riflesso del sole sull'acqua
        val r = Random(3)
        val p = fill(0xCCFFC27A)
        var y = horizon + 3f
        var k = 0
        while (y < h) {
            val half = h * 0.12f * (1f - (y - horizon) / (h - horizon) * 0.5f) * (0.5f + r.nextFloat() * 0.5f)
            p.alpha = (200 - k * 14).coerceAtLeast(40)
            cv.drawRoundRect(RectF(w * 0.5f - half, y, w * 0.5f + half, y + 3f), 2f, 2f, p)
            y += 7f + k * 1.2f; k++
        }
    }

    private fun mountains(cv: Canvas, w: Float, h: Float) {
        vertical(cv, w, 0f, h, 0xFF4A2A8A, 0xFFB13A8C, 0xFFFF6F61, 0xFFFFC371)
        sun(cv, w * 0.68f, h * 0.48f, h * 0.10f, 0xFFFFF4C2, 0xFFFFB36B, 0x88FFD59A)
        ridge(cv, w, h, h * 0.58f, h * 0.30f, 4, 11, fill(0xFFE07A8F), false)
        ridge(cv, w, h, h * 0.70f, h * 0.28f, 5, 12, fill(0xFFB24E86), false)
        ridge(cv, w, h, h * 0.82f, h * 0.24f, 6, 13, fill(0xFF7A3376), false)
        ridge(cv, w, h, h * 0.94f, h * 0.18f, 8, 14, fill(0xFF3E1E55), false)
    }

    private fun palm(cv: Canvas, x: Float, y: Float, s: Float, color: Long) {
        val trunk = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.toInt(); style = Paint.Style.STROKE; strokeWidth = s * 0.06f; strokeCap = Paint.Cap.ROUND
        }
        val topX = x + s * 0.25f
        val topY = y - s
        cv.drawPath(Path().apply { moveTo(x, y); quadTo(x + s * 0.02f, y - s * 0.6f, topX, topY) }, trunk)
        val leaf = fill(color)
        for (a in listOf(-160f, -125f, -90f, -55f, -20f, 15f)) {
            cv.save(); cv.rotate(a, topX, topY)
            cv.drawPath(Path().apply {
                moveTo(topX, topY)
                quadTo(topX + s * 0.25f, topY - s * 0.16f, topX + s * 0.5f, topY + s * 0.06f)
                quadTo(topX + s * 0.25f, topY - s * 0.04f, topX, topY)
            }, leaf)
            cv.restore()
        }
    }

    private fun tropical(cv: Canvas, w: Float, h: Float) {
        val horizon = h * 0.60f
        vertical(cv, w, 0f, horizon, 0xFFFF5F6D, 0xFFFF8C5A, 0xFFFFC371)
        sun(cv, w * 0.62f, horizon - h * 0.06f, h * 0.10f, 0xFFFFF7D6, 0xFFFFB347, 0x88FFE29F)
        cloud(cv, w * 0.30f, h * 0.18f, w * 0.10f, 0x88FFD1B3)
        vertical(cv, w, horizon, h, 0xFF19C3C9, 0xFF0B8AA8, 0xFF07506E)
        val shine = fill(0x66FFFFFF)
        val r = Random(41)
        repeat(40) {
            val y = horizon + r.nextFloat() * (h - horizon)
            val x = r.nextFloat() * w
            cv.drawRect(x, y, x + 6f + r.nextFloat() * 18f, y + 1.5f, shine)
        }
        // isola con palme
        val island = RectF(-w * 0.05f, horizon - h * 0.03f, w * 0.45f, horizon + h * 0.10f)
        cv.drawOval(island, fill(0xFF2A1A2E))
        palm(cv, w * 0.12f, horizon + h * 0.01f, h * 0.30f, 0xFF2A1A2E)
        palm(cv, w * 0.24f, horizon, h * 0.22f, 0xFF2A1A2E)
    }

    private fun hills(cv: Canvas, w: Float, h: Float) {
        vertical(cv, w, 0f, h, 0xFF4FACFE, 0xFF8FD3FE, 0xFFD7F1FF)
        sun(cv, w * 0.82f, h * 0.18f, h * 0.07f, 0xFFFFFDE4, 0xFFFFE27A, 0x88FFF3B0)
        cloud(cv, w * 0.22f, h * 0.20f, w * 0.10f, 0xEEFFFFFF)
        cloud(cv, w * 0.55f, h * 0.12f, w * 0.08f, 0xDDFFFFFF)
        ridge(cv, w, h, h * 0.62f, h * 0.18f, 3, 51, fill(0xFF9BE15D), true)
        ridge(cv, w, h, h * 0.74f, h * 0.18f, 3, 52, fill(0xFF6CC24A), true)
        ridge(cv, w, h, h * 0.86f, h * 0.16f, 4, 53, fill(0xFF3E9E3E), true)
        ridge(cv, w, h, h * 0.97f, h * 0.12f, 4, 54, fill(0xFF2A7A3B), true)
        // fiori sparsi sul prato davanti
        val r = Random(55)
        val colors = longArrayOf(0xFFFFE066, 0xFFFF6B9A, 0xFFFFFFFF, 0xFFB388FF)
        repeat((w / 6).toInt()) {
            cv.drawCircle(r.nextFloat() * w, h * (0.90f + r.nextFloat() * 0.10f), 1.5f + r.nextFloat() * 1.5f, fill(colors[r.nextInt(colors.size)]))
        }
    }

    private fun desert(cv: Canvas, w: Float, h: Float) {
        vertical(cv, w, 0f, h, 0xFFFF512F, 0xFFF09819, 0xFFFFE29F)
        sun(cv, w * 0.25f, h * 0.30f, h * 0.10f, 0xFFFFFBEA, 0xFFFFD36E, 0x88FFF1C1)
        ridge(cv, w, h, h * 0.62f, h * 0.14f, 3, 91, fill(0xFFF2B468), true)
        ridge(cv, w, h, h * 0.75f, h * 0.15f, 3, 92, fill(0xFFE0954F), true)
        ridge(cv, w, h, h * 0.88f, h * 0.14f, 3, 93, fill(0xFFC0703A), true)
        ridge(cv, w, h, h * 0.99f, h * 0.10f, 4, 94, fill(0xFF8F4E2A), true)
    }

    // ---- astratti ----

    /** Nastri ondulati sovrapposti, dal viola all'arancio. */
    private fun flow(cv: Canvas, w: Float, h: Float) {
        vertical(cv, w, 0f, h, 0xFF1A0B3D, 0xFF2D1B69)
        val colors = longArrayOf(0xDD7F5AF0, 0xDD2CB1FF, 0xDD00D4B8, 0xDDFFC14D, 0xDDFF6B6B, 0xDDE84393)
        colors.forEachIndexed { i, col ->
            val base = h * (0.18f + i * 0.15f)
            val amp = h * (0.08f + (i % 3) * 0.025f)
            val freq = 1.0 + i * 0.22
            val path = Path().apply { moveTo(0f, h) }
            var x = 0f
            while (x <= w) {
                path.lineTo(x, base + sin(x / w * 2 * PI * freq + i * 0.9).toFloat() * amp)
                x += w / 90
            }
            path.lineTo(w, h); path.close()
            cv.drawPath(path, fill(col))
        }
    }

    /** Grandi macchie di colore sfumate una nell'altra (stile "mesh gradient"). */
    private fun mesh(cv: Canvas, w: Float, h: Float) {
        cv.drawColor(c(0xFF3A1C71))
        val spots = listOf(
            Triple(0.15f, 0.20f, 0xFFFF6A88), Triple(0.80f, 0.15f, 0xFFFFB86B),
            Triple(0.55f, 0.55f, 0xFF7F5AF0), Triple(0.10f, 0.85f, 0xFF00D4B8),
            Triple(0.90f, 0.85f, 0xFF2CB1FF), Triple(0.45f, 0.05f, 0xFFE84393),
        )
        val rad = max(w, h) * 0.55f
        spots.forEach { (fx, fy, col) -> glow(cv, w * fx, h * fy, rad, col) }
    }

    /** Triangoli colorati (low poly) che sfumano dal rosa all'azzurro. */
    private fun poly(cv: Canvas, w: Float, h: Float) {
        val cols = 10
        val rows = max(4, (cols * h / w).toInt() + 1)
        val r = Random(121)
        val cw = w / cols
        val ch = h / rows
        // vertici della griglia, spostati un po' a caso
        val px = Array(rows + 1) { j -> FloatArray(cols + 1) { i ->
            i * cw + if (i in 1 until cols) (r.nextFloat() - 0.5f) * cw * 0.6f else 0f } }
        val py = Array(rows + 1) { j -> FloatArray(cols + 1) { i ->
            j * ch + if (j in 1 until rows) (r.nextFloat() - 0.5f) * ch * 0.6f else 0f } }
        val a = intArrayOf(0xFF, 0x6A, 0x88) // rosa
        val b = intArrayOf(0x2C, 0xB1, 0xFF) // azzurro
        val m = intArrayOf(0x7F, 0x5A, 0xF0) // viola
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fun tri(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
            val t = (((x1 + x2 + x3) / 3 / w) + ((y1 + y2 + y3) / 3 / h)) / 2 // 0 in alto a sinistra
            val (from, to, k) = if (t < 0.5f) Triple(a, m, t * 2) else Triple(m, b, (t - 0.5f) * 2)
            val shade = 0.85f + r.nextFloat() * 0.3f
            fun ch(i: Int) = ((from[i] + (to[i] - from[i]) * k) * shade).toInt().coerceIn(0, 255)
            p.color = Color.rgb(ch(0), ch(1), ch(2))
            cv.drawPath(Path().apply { moveTo(x1, y1); lineTo(x2, y2); lineTo(x3, y3); close() }, p)
        }
        for (j in 0 until rows) for (i in 0 until cols) {
            tri(px[j][i], py[j][i], px[j][i + 1], py[j][i + 1], px[j + 1][i], py[j + 1][i])
            tri(px[j][i + 1], py[j][i + 1], px[j + 1][i + 1], py[j + 1][i + 1], px[j + 1][i], py[j + 1][i])
        }
    }

    /** Fasci di luce diagonali con i colori dell'arcobaleno su fondo scuro. */
    private fun prism(cv: Canvas, w: Float, h: Float) {
        vertical(cv, w, 0f, h, 0xFF0F0C29, 0xFF302B63, 0xFF24243E)
        val colors = longArrayOf(0xCCFF3B5C, 0xCCFF8A3D, 0xCCFFD93D, 0xCC3DDC84, 0xCC2CB1FF, 0xCC7F5AF0, 0xCCE84393)
        val band = w * 0.07f
        cv.save()
        cv.rotate(-28f, w / 2, h / 2)
        val start = w / 2 - band * colors.size / 2
        colors.forEachIndexed { i, col ->
            val x = start + i * band
            cv.drawRect(x, -h, x + band * 0.92f, h * 2, fill(col).apply {
                maskFilter = BlurMaskFilter(band * 0.25f, BlurMaskFilter.Blur.NORMAL)
            })
        }
        cv.restore()
        glow(cv, w * 0.5f, h * 0.5f, min(w, h) * 0.5f, 0x55FFFFFF)
    }

    private fun candy(cv: Canvas, w: Float, h: Float) {
        cv.drawRect(0f, 0f, w, h, Paint().apply {
            shader = LinearGradient(0f, 0f, w, h, intArrayOf(c(0xFFFBC2EB), c(0xFFC7B8F5), c(0xFFA6C1EE), c(0xFF9DF5E0)), null, Shader.TileMode.CLAMP)
        })
        val r = Random(101)
        val colors = longArrayOf(0x66FFFFFF, 0x55FF8FC7, 0x5578C7FF, 0x55B388FF, 0x55FFE27A)
        repeat(26) {
            val rad = min(w, h) * (0.03f + r.nextFloat() * 0.12f)
            val x = r.nextFloat() * w
            val y = r.nextFloat() * h
            cv.drawCircle(x, y, rad, fill(colors[r.nextInt(colors.size)]))
            cv.drawCircle(x - rad * 0.35f, y - rad * 0.35f, rad * 0.18f, fill(0x88FFFFFF))
        }
        // stelline
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = 1.6f }
        repeat(30) {
            val x = r.nextFloat() * w
            val y = r.nextFloat() * h
            val s = 3f + r.nextFloat() * 5f
            p.alpha = 120 + r.nextInt(130)
            cv.drawLine(x - s, y, x + s, y, p); cv.drawLine(x, y - s, x, y + s, p)
        }
    }

}
