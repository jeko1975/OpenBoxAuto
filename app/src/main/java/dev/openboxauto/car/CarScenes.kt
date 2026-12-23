package dev.openboxauto.car

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import android.view.View
import androidx.annotation.StringRes
import dev.openboxauto.Diag
import dev.openboxauto.R
import dev.openboxauto.tr
import java.util.concurrent.Executors

/**
 * Sfondi gia' pronti per lo schermo dell'auto, disegnati nel codice e divisi per categoria:
 * paesaggi, cielo e spazio, citta' e strada, astratti, animati. Nessuna immagine da scaricare
 * (niente licenze, APK piccolo) e si adattano a qualsiasi misura del riquadro. I disegni
 * stanno in [SceneArt] (fermi) e [LiveScenes] (animati), gli attrezzi in [SceneKit].
 *
 * Una scena si calcola una volta sola alla misura della vista, su un thread a parte (le piu'
 * ricche chiedono qualche decimo di secondo), e poi si copia: intanto si vede il suo colore.
 */
object CarScenes {

    /** [id] e' quello salvato ("s:<id>"); il nome mostrato viene dalle risorse. */
    class Scene internal constructor(
        val id: String, @StringRes private val labelRes: Int,
        /** Colore d'attesa, vicino a quello del disegno. */
        internal val tint: Long,
        /** Solo per gli animati: prepara lo sfondo alla misura data. */
        internal val live: ((Float, Float) -> LiveScenes.Frame)? = null,
        private val art: ((Canvas, Float, Float) -> Unit)? = null,
    ) {
        val label: String get() = tr(labelRes)
        val animated: Boolean get() = live != null

        /** Disegno fermo; per gli animati, un istante scelto. */
        internal fun draw(canvas: Canvas, w: Float, h: Float) {
            if (live != null) live.invoke(w, h).draw(canvas, STILL_AT) else art!!(canvas, w, h)
        }
    }

    class Category internal constructor(val id: String, @StringRes private val labelRes: Int, val scenes: List<Scene>) {
        val label: String get() = tr(labelRes)
    }

    // Gli id restano per sempre: sono nelle impostazioni salvate ("prism" oggi sono i cristalli).
    val categories = listOf(
        Category("landscapes", R.string.car_cat_landscapes, listOf(
            Scene("sunset_sea", R.string.car_scene_sunset_sea, 0xFF7A3A70, art = SceneArt::sunsetSea),
            Scene("mountains", R.string.car_scene_mountains, 0xFF7A4080, art = SceneArt::mountains),
            Scene("tropical", R.string.car_scene_tropical, 0xFF4A7CA8, art = SceneArt::tropical),
            Scene("hills", R.string.car_scene_hills, 0xFF7C9C70, art = SceneArt::hills),
            Scene("desert", R.string.car_scene_desert, 0xFFA8625A, art = SceneArt::desert),
            Scene("fjord", R.string.car_scene_fjord, 0xFF2C4C68, art = SceneArt::fjord),
            Scene("forest", R.string.car_scene_forest, 0xFF6C9088, art = { cv, w, h -> SceneArt.forest(cv, w, h, night = false) }),
        )),
        Category("space", R.string.car_cat_space, listOf(
            Scene("milky_way", R.string.car_scene_milky_way, 0xFF14264A, art = SceneArt::milkyWay),
            Scene("planet", R.string.car_scene_planet, 0xFF141038, art = SceneArt::planet),
            Scene("cloud_sea", R.string.car_scene_cloud_sea, 0xFF8C96C0, art = SceneArt::cloudSea),
        )),
        Category("city", R.string.car_cat_city, listOf(
            Scene("skyline", R.string.car_scene_skyline, 0xFF2C2858, art = SceneArt::skyline),
            Scene("night_road", R.string.car_scene_night_road, 0xFF1C2450, art = SceneArt::nightRoad),
            Scene("neon", R.string.car_scene_neon, 0xFF3A1060, art = SceneArt::neonGrid),
        )),
        Category("abstract", R.string.car_cat_abstract, listOf(
            Scene("flow", R.string.car_scene_flow, 0xFF3A3A9C, art = SceneArt::flow),
            Scene("mesh", R.string.car_scene_mesh, 0xFF6A3CA8, art = SceneArt::mesh),
            Scene("poly", R.string.car_scene_poly, 0xFF7A4CC8, art = SceneArt::poly),
            Scene("candy", R.string.car_scene_candy, 0xFFC0B8EC, art = SceneArt::candy),
            Scene("prism", R.string.car_scene_prism, 0xFF24408C, art = SceneArt::crystals),
            Scene("silk", R.string.car_scene_silk, 0xFF5C1838, art = SceneArt::silk),
            Scene("paper", R.string.car_scene_paper, 0xFF9C4C7C, art = SceneArt::paper),
        )),
        Category("animated", R.string.car_cat_animated, listOf(
            Scene("aurora", R.string.car_scene_aurora, 0xFF0C2438, live = LiveScenes::aurora),
            Scene("moon_sea", R.string.car_scene_moon_sea, 0xFF1C3464, live = LiveScenes::moonSea),
            Scene("fireflies", R.string.car_scene_fireflies, 0xFF143038, live = LiveScenes::fireflies),
            Scene("living", R.string.car_scene_living, 0xFF3A2C8C, live = LiveScenes::livingColors),
            Scene("ribbons", R.string.car_scene_ribbons, 0xFF0C1840, live = LiveScenes::lightRibbons),
        )),
    )

    val all = categories.flatMap { it.scenes }

    fun drawable(id: String): Drawable? = all.firstOrNull { it.id == id }?.let { if (it.animated) LiveDrawable(it) else StillDrawable(it) }

    /** Istante mostrato dove l'animazione non serve (bande sfocate, disegni su bitmap). */
    private const val STILL_AT = 14f
    /** Pausa fra due fotogrammi: il movimento e' lento, 20 al secondo bastano e il telefono scalda meno. */
    private const val FRAME_MS = 50L
    private const val HIDDEN_MS = 500L
    private const val MAX_STEP_MS = 250L

    /**
     * Lato lungo massimo di un disegno: gli schermi grandi (15 pollici, 2560x1440) e i riquadri a
     * risoluzione tripla ([RenderScale]) lo allargano, e la differenza non si vede. A piena
     * misura uno sfondo occuperebbe anche 30 MB e ogni fotogramma costerebbe il quadruplo.
     */
    private const val MAX_SIDE = 1920

    private fun capped(w: Int, h: Int): Pair<Int, Int> {
        val s = minOf(1f, MAX_SIDE.toFloat() / maxOf(w, h))
        return maxOf(1, (w * s).toInt()) to maxOf(1, (h * s).toInt())
    }

    private val worker by lazy {
        Executors.newSingleThreadExecutor { r -> Thread(r, "OpenBoxSfondi").apply { priority = Thread.NORM_PRIORITY - 1; isDaemon = true } }
    }
    private val main = Handler(Looper.getMainLooper())

    /** Disegni gia' fatti: la stessa scena torna in piu' schermate e a ogni tocco sul telefono. */
    private val ready = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private abstract class Base(protected val scene: Scene) : Drawable() {
        protected val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        /** Misura in preparazione sul thread a parte. */
        private var pending = 0L

        protected fun size() = (bounds.width().toLong() shl 32) or bounds.height().toLong()

        /** Prepara fuori dal thread principale; [done] torna qui solo se la misura serve ancora. */
        protected fun <T> prepare(make: (Int, Int) -> T, done: (T) -> Unit) {
            val want = size()
            if (pending == want) return
            pending = want
            val (w, h) = capped(bounds.width(), bounds.height())
            worker.execute {
                val made = runCatching { make(w, h) }.onFailure { Diag.error("sfondo ${scene.id}", it) }.getOrNull()
                main.post { if (pending == want && made != null) { done(made); pending = 0L; invalidateSelf() } }
            }
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.OPAQUE
    }

    private class StillDrawable(scene: Scene) : Base(scene) {
        private var bitmap: Bitmap? = null

        private fun make(w: Int, h: Int): Bitmap {
            val key = "${scene.id}/$w/$h"
            return ready.get(key) ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                scene.draw(Canvas(it), w.toFloat(), h.toFloat())
                ready.put(key, it)
            }
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.isEmpty) return
            val (w, h) = capped(b.width(), b.height())
            if (bitmap?.let { it.width == w && it.height == h } != true) {
                val known = ready.get("${scene.id}/$w/$h")
                if (known != null) bitmap = known
                else if (canvas.isHardwareAccelerated) prepare(::make) { bitmap = it }
                else bitmap = make(w, h) // disegno su bitmap: serve subito
            }
            // Misura nuova in preparazione: intanto la vecchia, allargata; la prima volta il colore.
            bitmap?.let { canvas.drawBitmap(it, null, b, paint) } ?: canvas.drawRect(b, Paint().apply { color = scene.tint.toInt() })
        }
    }

    /**
     * Sfondo animato. Ogni disegno prenota il successivo: se la schermata non si vede non si
     * disegna, e quindi si ferma da sola; sui display dell'auto aspetta anche che l'auto torni
     * a mostrarli ([CarScreen]) o che il telefono caldo si raffreddi ([AnimationSaver]), guardando due volte al secondo senza ridisegnare. Si muove anche con le animazioni di Android spente: chi
     * lo sceglie lo vuole animato, e per lo schermo fermo ci sono tutti gli altri.
     */
    private class LiveDrawable(scene: Scene) : Base(scene) {
        private var frame: LiveScenes.Frame? = null
        private var made = 0L
        private val madeFor = Rect()
        /** Tempo della scena: avanza coi fotogrammi, cosi' dopo una pausa riprende da dov'era. */
        private var played = (STILL_AT * 1000).toLong()
        private var last = 0L
        private val next: Runnable = object : Runnable {
            override fun run() {
                if (!CarScreen.hides(host()) && !AnimationSaver.on) invalidateSelf()
                else scheduleSelf(this, SystemClock.uptimeMillis() + HIDDEN_MS)
            }
        }

        private fun host(): View? {
            var c: Drawable.Callback? = callback
            while (c is Drawable) c = c.callback // dentro lo strato col velo della notte
            return c as? View
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.isEmpty) return
            if (!canvas.isHardwareAccelerated) {
                canvas.save(); canvas.translate(b.left.toFloat(), b.top.toFloat())
                scene.draw(canvas, b.width().toFloat(), b.height().toFloat())
                canvas.restore()
                return
            }
            if (made != size()) {
                val key = size(); val (w, h) = capped(b.width(), b.height())
                prepare({ pw, ph -> scene.live!!(pw.toFloat(), ph.toFloat()) }) { frame = it; made = key; madeFor.set(0, 0, w, h) }
            }
            val f = frame ?: return canvas.drawRect(b, Paint().apply { color = scene.tint.toInt() })
            canvas.save()
            canvas.clipRect(b)
            canvas.translate(b.left.toFloat(), b.top.toFloat())
            if (b.width() != madeFor.width() || b.height() != madeFor.height()) canvas.scale(b.width().toFloat() / madeFor.width(), b.height().toFloat() / madeFor.height())
            val now = SystemClock.uptimeMillis()
            if (!AnimationSaver.on) played += (now - last).coerceIn(0, MAX_STEP_MS)
            last = now
            f.draw(canvas, played / 1000f)
            canvas.restore()
            unscheduleSelf(next)
            scheduleSelf(next, SystemClock.uptimeMillis() + if (AnimationSaver.on) HIDDEN_MS else FRAME_MS)
        }

        override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
            val changed = super.setVisible(visible, restart)
            if (!visible) unscheduleSelf(next) else if (changed) invalidateSelf()
            return changed
        }
    }
}
