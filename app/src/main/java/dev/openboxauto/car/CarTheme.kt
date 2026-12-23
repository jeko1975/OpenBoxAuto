package dev.openboxauto.car

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.SystemClock
import android.view.View
import androidx.annotation.StringRes
import dev.openboxauto.Diag
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.tr
import java.io.File
import kotlin.math.max

/**
 * Sfondo e colore d'accento dello schermo dell'auto (cruscotto e griglia delle app).
 * Si scelgono dall'app sul telefono ("Sfondo e tema dell'auto", `CarThemeActivity`).
 *
 * Sfondo: il colore scuro di ciascuna schermata (predefinito), una sfumatura scura fra quelle
 * qui sotto, oppure un'immagine del telefono, copiata e ridotta in filesDir con un velo scuro
 * sopra perche' le schede restino leggibili.
 *
 * Accento: "Per scheda" lascia i colori dei titoli per tipo di scheda; un colore li rende tutti
 * uguali (accento unico).
 *
 * Le schermate dell'auto chiamano solo [applyBackground] sulla vista radice: lo sfondo si
 * aggiorna da solo quando cambia la preferenza.
 */
object CarTheme {

    /** "default", "g:<id>" di una sfumatura, "s:<id>" di una scena ([CarScenes]), oppure "image". */
    private const val KEY_BG = "car_bg"
    /** Cambia a ogni nuova immagine: invalida la copia in memoria e avvisa le schermate. */
    private const val KEY_BG_VER = "car_bg_ver"
    /** 0 = colori per scheda, altrimenti il colore ARGB dei titoli. */
    private const val KEY_ACCENT = "car_accent"

    const val BG_DEFAULT = "default"
    const val BG_IMAGE = "image"

    /** Colore predefinito del cruscotto, per le anteprime sul telefono. */
    const val DEFAULT_COLOR = 0xFF0B0E12.toInt()

    /** Velo sopra l'immagine: nero al 55%. */
    private const val VEIL = 0x8C000000.toInt()

    /** Lato lungo massimo dell'immagine salvata: basta per gli schermi delle auto. */
    private const val MAX_SIDE = 1920

    /** [id] e' quello salvato ("g:<id>"); il nome mostrato viene dalle risorse. */
    class Gradient(val id: String, @StringRes private val labelRes: Int, val colors: IntArray) {
        val label: String get() = tr(labelRes)
    }

    /** Sfumature scure, adatte alla guida di notte. */
    val gradients = listOf(
        Gradient("night", R.string.car_gradient_night, intArrayOf(0xFF070B14.toInt(), 0xFF0F1A30.toInt(), 0xFF1C2D50.toInt())),
        Gradient("slate", R.string.car_gradient_slate, intArrayOf(0xFF0A0C10.toInt(), 0xFF171B21.toInt(), 0xFF2A3039.toInt())),
        Gradient("forest", R.string.car_gradient_forest, intArrayOf(0xFF050D0A.toInt(), 0xFF0C2019.toInt(), 0xFF17382B.toInt())),
        Gradient("plum", R.string.car_gradient_plum, intArrayOf(0xFF0C0712.toInt(), 0xFF1D1028.toInt(), 0xFF35194A.toInt())),
        Gradient("ember", R.string.car_gradient_ember, intArrayOf(0xFF0E0706.toInt(), 0xFF22100C.toInt(), 0xFF401D15.toInt())),
        Gradient("teal", R.string.car_gradient_teal, intArrayOf(0xFF040D10.toInt(), 0xFF0A2128.toInt(), 0xFF0F3A42.toInt())),
    )

    /** Si salva il colore ([color]), non il nome: il nome mostrato viene dalle risorse. */
    class Accent(@StringRes private val labelRes: Int, val color: Int) {
        val label: String get() = tr(labelRes)
    }

    /** Il primo (0) lascia i colori per tipo di scheda. */
    val accents = listOf(
        Accent(R.string.car_accent_per_card, 0),
        Accent(R.string.car_accent_blue, 0xFF4FA3FF.toInt()),
        Accent(R.string.car_accent_aqua, 0xFF3DDCB0.toInt()),
        Accent(R.string.car_accent_amber, 0xFFFFB547.toInt()),
        Accent(R.string.car_accent_coral, 0xFFFF6F61.toInt()),
        Accent(R.string.car_accent_lavender, 0xFFB59CFF.toInt()),
        Accent(R.string.car_accent_white, 0xFFE8ECF1.toInt()),
    )

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    // ---- preferenze ----

    fun background(context: Context): String = prefs(context).getString(KEY_BG, BG_DEFAULT) ?: BG_DEFAULT

    fun setBackground(context: Context, value: String) {
        prefs(context).edit().putString(KEY_BG, value).apply()
        Diag.log("Sfondo dell'auto: $value")
    }

    fun accent(context: Context): Int = prefs(context).getInt(KEY_ACCENT, 0)

    fun setAccent(context: Context, color: Int) {
        prefs(context).edit().putInt(KEY_ACCENT, color).apply()
    }

    // ---- giorno e notte ----

    /**
     * Scelta "Giorno/notte" sul telefono: [MODE_CAR] segue l'auto (fari, sensore o impostazione
     * di Android Auto), [MODE_SUN] l'alba e il tramonto calcolati dalla posizione, poi sempre
     * giorno o sempre notte.
     */
    private const val KEY_DAY_NIGHT = "car_day_night"
    const val MODE_CAR = "car"
    const val MODE_SUN = "sun"
    const val MODE_DAY = "day"
    const val MODE_NIGHT = "night"
    val modes = listOf(MODE_CAR, MODE_SUN, MODE_DAY, MODE_NIGHT)

    /** Prima versione: interruttore "Sfondo scuro di notte". Spento vuol dire sempre giorno. */
    private const val KEY_NIGHT_DIM = "car_night_dim"
    /** Stato giorno/notte riferito dall'auto (scritto dalla sessione di Android Auto). */
    private const val KEY_CAR_NIGHT = "car_is_night"
    /** Notte in vigore ora, secondo la scelta: e' la chiave che le schermate ascoltano. */
    private const val KEY_NIGHT_NOW = "car_night_now"
    /** Velo in piu' di notte sopra sfondi colorati e immagini: nero al 50% (c'e' anche il filtro). */
    private const val NIGHT_VEIL_ALPHA = 0x80
    /** Durata del passaggio fra giorno e notte. */
    private const val NIGHT_FADE_MS = 2500L
    /** Ogni quanto si ricontrolla il sole con la scelta "alba/tramonto". */
    private const val SUN_CHECK_MS = 60_000L

    fun dayNightMode(context: Context): String {
        val p = prefs(context)
        p.getString(KEY_DAY_NIGHT, null)?.let { if (it in modes) return it }
        return if (p.getBoolean(KEY_NIGHT_DIM, true)) MODE_CAR else MODE_DAY
    }

    fun setDayNightMode(context: Context, mode: String) {
        if (mode !in modes) return
        prefs(context).edit().putString(KEY_DAY_NIGHT, mode).apply()
        Diag.log("Giorno/notte dell'auto: $mode")
        refreshNight(context)
    }

    fun modeLabel(mode: String): String = tr(when (mode) {
        MODE_SUN -> R.string.car_daynight_sun
        MODE_DAY -> R.string.car_daynight_day
        MODE_NIGHT -> R.string.car_daynight_night
        else -> R.string.car_daynight_auto
    })

    fun carNight(context: Context) = prefs(context).getBoolean(KEY_CAR_NIGHT, false)

    fun setCarNight(context: Context, night: Boolean) {
        if (carNight(context) != night) {
            prefs(context).edit().putBoolean(KEY_CAR_NIGHT, night).apply()
            Diag.log("Auto: ${if (night) "notte" else "giorno"}")
        }
        refreshNight(context)
    }

    /** Ultima posizione nota del telefono, per il sole; null senza permesso o senza fix. */
    @android.annotation.SuppressLint("MissingPermission")
    private fun lastLocation(context: Context): android.location.Location? {
        val granted = context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted) return null
        val lm = context.getSystemService(android.location.LocationManager::class.java) ?: return null
        return lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
    }

    /** Notte secondo la scelta. Alba/tramonto senza posizione: segue l'auto. */
    private fun computeNight(context: Context): Boolean = when (dayNightMode(context)) {
        MODE_DAY -> false
        MODE_NIGHT -> true
        MODE_SUN -> lastLocation(context)?.let { SunPosition.isNight(it.latitude, it.longitude) } ?: carNight(context)
        else -> carNight(context)
    }

    /** Ricalcola la notte in vigore e la scrive se cambia: le schermate se ne accorgono da sole. */
    fun refreshNight(context: Context) {
        val night = computeNight(context)
        val p = prefs(context)
        if (p.contains(KEY_NIGHT_NOW) && p.getBoolean(KEY_NIGHT_NOW, false) == night) return
        p.edit().putBoolean(KEY_NIGHT_NOW, night).apply()
        Diag.log("Cruscotto: tema ${if (night) "notte" else "giorno"} (${dayNightMode(context)})")
    }

    /** Tema notte in vigore ora sull'auto. */
    fun dimmed(context: Context): Boolean {
        val p = prefs(context)
        return if (p.contains(KEY_NIGHT_NOW)) p.getBoolean(KEY_NIGHT_NOW, false) else computeNight(context)
    }

    /**
     * Variante notte dei colori: un po' meno saturi, piu' bassi e piu' caldi. Il bianco pieno
     * diventa un grigio caldo (circa 190/180/155): si legge ma non abbaglia.
     */
    private val NIGHT_MATRIX = ColorMatrix().apply {
        setSaturation(0.75f)
        postConcat(ColorMatrix(floatArrayOf(
            0.74f, 0f, 0f, 0f, 0f,
            0f, 0.70f, 0f, 0f, 0f,
            0f, 0f, 0.60f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )))
    }

    /** Filtro della notte a [level] (0 = giorno, 1 = notte piena); null di giorno. */
    fun nightFilter(level: Float): ColorMatrixColorFilter? {
        if (level <= 0.001f) return null
        val n = NIGHT_MATRIX.array
        val m = FloatArray(20) { i ->
            val id = if (i % 6 == 0) 1f else 0f // identita' 4x5: 1 sulla diagonale
            id + (n[i] - id) * level.coerceAtMost(1f)
        }
        return ColorMatrixColorFilter(m)
    }

    /** Filtro della notte in vigore ora (dock disegnato a parte, anteprime). */
    fun nightFilter(context: Context): ColorMatrixColorFilter? = if (dimmed(context)) nightFilter(1f) else null

    /**
     * Tema notte su una schermata dell'auto: un filtro di colore su tutta la vista [view]
     * (strato hardware, solo mentre serve) e, se c'e', il velo [veil] sullo sfondo. Il passaggio
     * dura [NIGHT_FADE_MS] e non ricrea nulla: cambiano solo i colori del disegno. Con la scelta
     * "alba/tramonto" ricontrolla il sole ogni minuto finche' la vista e' attaccata.
     */
    fun applyNight(view: View, veil: ColorDrawable? = null) {
        val paint = Paint()
        var level = -1f
        var fade: Runnable? = null
        fun paintLevel(l: Float) {
            level = l
            veil?.alpha = (NIGHT_VEIL_ALPHA * l).toInt()
            val filter = nightFilter(l)
            if (filter == null) {
                if (view.layerType != View.LAYER_TYPE_NONE) view.setLayerType(View.LAYER_TYPE_NONE, null)
                return
            }
            paint.colorFilter = filter
            if (view.layerType != View.LAYER_TYPE_HARDWARE) view.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
            else view.setLayerPaint(paint)
        }
        fun sync(animate: Boolean) {
            val target = if (dimmed(view.context)) 1f else 0f
            if (fade == null && level == target) return
            fade?.let { view.removeCallbacks(it) }
            fade = null
            if (!animate || level < 0f) { paintLevel(target); return }
            // Orologio proprio e non un ValueAnimator: con le animazioni di Android spente
            // il salto di luce sarebbe netto, ed e' proprio cio' che abbaglia.
            val from = level
            val start = SystemClock.uptimeMillis()
            val length = (NIGHT_FADE_MS * kotlin.math.abs(target - from)).coerceAtLeast(1f)
            fade = object : Runnable {
                override fun run() {
                    val t = ((SystemClock.uptimeMillis() - start) / length).coerceIn(0f, 1f)
                    paintLevel(from + (target - from) * t * t * (3 - 2 * t))
                    if (t < 1f) view.postOnAnimation(this) else fade = null
                }
            }.also { view.postOnAnimation(it) }
        }
        val ticker = object : Runnable {
            override fun run() {
                refreshNight(view.context)
                view.postDelayed(this, SUN_CHECK_MS)
            }
        }
        // Le SharedPreferences tengono gli ascoltatori con riferimenti deboli: lo tiene la vista.
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_NIGHT_NOW) view.post { sync(true) }
        }
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                prefs(v.context).registerOnSharedPreferenceChangeListener(listener)
                v.removeCallbacks(ticker)
                ticker.run()
                sync(level >= 0f) // cambiata mentre era nascosta: passaggio morbido anche ora
            }
            override fun onViewDetachedFromWindow(v: View) {
                prefs(v.context).unregisterOnSharedPreferenceChangeListener(listener)
                v.removeCallbacks(ticker)
                fade?.let { v.removeCallbacks(it) }
                fade = null
            }
        })
        if (view.isAttachedToWindow) {
            prefs(view.context).registerOnSharedPreferenceChangeListener(listener)
            ticker.run()
        }
        sync(false)
    }

    /** Colore del titolo di una scheda: il suo, oppure l'accento unico se scelto. */
    fun titleColor(context: Context, perCard: Int): Int = accent(context).takeIf { it != 0 } ?: perCard

    // ---- raccolta delle immagini scelte dal telefono ----

    /** Prima versione: una sola immagine, valore "image". Si sposta nella raccolta. */
    private fun legacyFile(context: Context) = File(context.filesDir, "car_background.jpg")

    private fun imageDir(context: Context) = File(context.filesDir, "car_bg").apply { mkdirs() }

    private fun imageFile(context: Context, name: String) = File(imageDir(context), "$name.jpg")

    /** File di un'immagine della raccolta, per il salvataggio delle impostazioni ([dev.openboxauto.Backup]). */
    fun imageFileOf(context: Context, name: String): File = imageFile(context, name)

    /** Immagini scritte da fuori (ripristino): si scorda la copia in memoria e si avvisano le schermate. */
    fun imagesReplaced(context: Context) {
        releaseImage()
        prefs(context).edit().putLong(KEY_BG_VER, System.currentTimeMillis()).apply()
    }

    /** Le immagini salvate, dalla piu' recente. I nomi sono quelli di "img:<nome>". */
    fun images(context: Context): List<String> {
        migrateLegacy(context)
        return imageDir(context).listFiles { f -> f.isFile && f.name.endsWith(".jpg") }
            ?.sortedByDescending { it.lastModified() }
            ?.map { it.name.removeSuffix(".jpg") }
            ?: emptyList()
    }

    @Synchronized
    private fun migrateLegacy(context: Context) {
        val old = legacyFile(context)
        if (!old.isFile) return
        val name = "img${old.lastModified()}"
        if (old.renameTo(imageFile(context, name)) && background(context) == BG_IMAGE) {
            prefs(context).edit().putString(KEY_BG, "img:$name").apply()
        }
    }

    /** Toglie un'immagine dalla raccolta; se era lo sfondo, torna quello predefinito. */
    fun removeImage(context: Context, name: String) {
        if (background(context) == "img:$name") setBackground(context, BG_DEFAULT)
        imageFile(context, name).delete()
        synchronized(this) { if (cache?.first == name) cache = null }
    }

    /** Miniatura per le anteprime sul telefono (decodifica ridotta, non tocca la cache). */
    fun thumbnail(context: Context, name: String, maxSide: Int): Bitmap? {
        val file = imageFile(context, name)
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, o)
        if (o.outWidth <= 0) return null
        var sample = 1
        while (max(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    fun thumbnailDrawable(context: Context, name: String, maxSide: Int): Drawable? =
        thumbnail(context, name, maxSide)?.let { CoverDrawable(it, VEIL) }

    // ---- disegno ----

    /** Lo sfondo scelto come Drawable; null = colore predefinito della schermata. */
    fun drawable(context: Context, value: String = background(context)): Drawable? = when {
        value == BG_IMAGE -> { migrateLegacy(context); drawable(context, background(context).takeIf { it != BG_IMAGE } ?: BG_DEFAULT) }
        value.startsWith("img:") -> image(context, value.removePrefix("img:"))?.let { CoverDrawable(it, VEIL) }
        else -> {
            if (value == background(context)) releaseImage() // non serve piu': si libera la memoria
            if (value.startsWith("g:")) gradients.firstOrNull { "g:${it.id}" == value }?.let { gradient(it) }
            else if (value.startsWith("s:")) CarScenes.drawable(value.removePrefix("s:"))
            else null
        }
    }

    @Synchronized
    private fun releaseImage() {
        cache = null
    }

    fun gradient(g: Gradient) = GradientDrawable(GradientDrawable.Orientation.TL_BR, g.colors)

    /** Preferenze che cambiano l'aspetto dello sfondo (scelta, nuova immagine, velo notturno). */
    fun isBackgroundKey(key: String?) = key == KEY_BG || key == KEY_BG_VER || key == KEY_NIGHT_NOW

    /** Riduzione dello sfondo delle bande rispetto allo schermo: la sfocatura la nasconde. */
    private const val BACKDROP_SCALE = 8
    /** Raggio della sfocatura, in pixel della bitmap ridotta (tre passate: quasi gaussiana). */
    private const val BACKDROP_BLUR = 3
    /** Velo sopra lo sfondo delle bande: nero al 35%, perche' l'occhio resti sull'app. */
    private const val BACKDROP_VEIL = 0x59000000

    /**
     * Sfondo per le bande ai lati di un'app bloccata in verticale sullo schermo dell'auto
     * ([Compositor]): lo sfondo scelto, disegnato piccolo per uno schermo [width]x[height],
     * sfocato, scurito e con il velo notturno quando serve. Il compositore lo allarga: la
     * sfocatura nasconde la bassa risoluzione. Con lo sfondo predefinito e' il colore del
     * cruscotto, comunque meglio del nero. Si puo' chiamare da qualsiasi thread.
     */
    fun backdrop(context: Context, width: Int, height: Int): Bitmap {
        val w = (width / BACKDROP_SCALE).coerceAtLeast(16)
        val h = (height / BACKDROP_SCALE).coerceAtLeast(16)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bg = drawable(context)
        if (bg == null) {
            canvas.drawColor(DEFAULT_COLOR)
        } else {
            bg.setBounds(0, 0, w, h)
            bg.draw(canvas)
            boxBlur(bmp, BACKDROP_BLUR)
        }
        canvas.drawColor(BACKDROP_VEIL)
        if (dimmed(context)) {
            // Come le schermate: velo e colori della notte.
            canvas.drawColor(NIGHT_VEIL_ALPHA shl 24)
            val night = bmp.copy(Bitmap.Config.ARGB_8888, true)
            Canvas(night).apply { drawColor(0, android.graphics.PorterDuff.Mode.CLEAR) }
                .drawBitmap(bmp, 0f, 0f, Paint().apply { colorFilter = nightFilter(1f) })
            return night
        }
        return bmp
    }

    /** Sfocatura a scatola, tre passate orizzontali e verticali; bordi ripetuti. Bitmap opaca. */
    private fun boxBlur(bmp: Bitmap, radius: Int, passes: Int = 3) {
        val w = bmp.width
        val h = bmp.height
        val a = IntArray(w * h)
        val b = IntArray(w * h)
        bmp.getPixels(a, 0, w, 0, 0, w, h)
        repeat(passes) {
            blurLines(a, b, lines = h, length = w, lineStep = w, step = 1, radius = radius)
            blurLines(b, a, lines = w, length = h, lineStep = 1, step = w, radius = radius)
        }
        bmp.setPixels(a, 0, w, 0, 0, w, h)
    }

    /** Media mobile lungo ogni riga (o colonna) da [src] a [dst]. */
    private fun blurLines(src: IntArray, dst: IntArray, lines: Int, length: Int, lineStep: Int, step: Int, radius: Int) {
        val n = 2 * radius + 1
        for (line in 0 until lines) {
            val base = line * lineStep
            fun px(i: Int) = src[base + i.coerceIn(0, length - 1) * step]
            var r = 0
            var g = 0
            var bl = 0
            for (k in -radius..radius) {
                val p = px(k)
                r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; bl += p and 0xFF
            }
            for (i in 0 until length) {
                dst[base + i * step] = (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (bl / n)
                val out = px(i - radius)
                val inn = px(i + radius + 1)
                r += ((inn shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                g += ((inn shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                bl += (inn and 0xFF) - (out and 0xFF)
            }
        }
    }

    /**
     * Mette lo sfondo scelto sulla vista radice di una schermata dell'auto e lo tiene
     * aggiornato finche' la vista e' attaccata alla finestra. Da chiamare una volta per vista,
     * dopo averle dato il suo colore: quello resta lo sfondo "predefinito".
     */
    fun applyBackground(view: View, phone: Boolean = false) {
        val original = view.background
        // Di notte (solo sull'auto) un velo scuro in piu' sopra sfondi colorati e immagini:
        // l'opacita' la muove [applyNight], insieme ai colori.
        val veil = if (phone) null else ColorDrawable(0xFF000000.toInt()).apply { alpha = 0 }
        var shown: String? = null
        fun refresh() {
            // Uguale a prima (schermata riattaccata): si tiene, cosi' non si riprepara il disegno.
            val key = background(view.context) + "/" + prefs(view.context).getLong(KEY_BG_VER, 0L)
            if (key == shown) return
            shown = key
            val bg = drawable(view.context)
            view.background = if (bg != null && veil != null) LayerDrawable(arrayOf(bg, veil)) else bg ?: original
        }
        // Le SharedPreferences tengono gli ascoltatori con riferimenti deboli: lo tiene la vista.
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                KEY_BG, KEY_BG_VER -> view.post { refresh() }
                // I titoli si colorano quando si costruiscono le schede: si ricrea il cruscotto.
                KEY_ACCENT -> (view.context as? CarDashboardActivity)?.let { a -> view.post { a.recreate() } }
            }
        }
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                prefs(v.context).registerOnSharedPreferenceChangeListener(listener)
                refresh() // puo' essere cambiato mentre la schermata era nascosta
            }
            override fun onViewDetachedFromWindow(v: View) {
                prefs(v.context).unregisterOnSharedPreferenceChangeListener(listener)
            }
        })
        if (view.isAttachedToWindow) prefs(view.context).registerOnSharedPreferenceChangeListener(listener)
        refresh()
        if (!phone) applyNight(view, veil)
    }

    // ---- immagine ----

    /** Una sola immagine piena in memoria (quella dello sfondo): nome e bitmap. */
    private var cache: Pair<String, Bitmap>? = null

    /** Immagine salvata, decodificata una volta sola (la usano piu' schermate). */
    @Synchronized
    private fun image(context: Context, name: String): Bitmap? {
        cache?.let { if (it.first == name) return it.second }
        val file = imageFile(context, name)
        if (!file.isFile) return null
        val bmp = runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull() ?: return null
        cache = name to bmp
        return bmp
    }

    /**
     * Copia l'immagine scelta sul telefono (galleria o qualsiasi cartella) nella raccolta,
     * ridotta a [MAX_SIDE] e raddrizzata secondo l'EXIF; se [select], la imposta come sfondo.
     * Lenta: da chiamare fuori dal thread principale.
     */
    fun saveImage(context: Context, uri: Uri, select: Boolean = true): Boolean = runCatching {
        val cr = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("immagine non leggibile")
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        var bmp = cr.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: error("decodifica fallita")
        val rotation = runCatching {
            cr.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            }
        }.getOrNull() ?: 0f
        if (rotation != 0f) {
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation) }, true)
        }
        storeBitmap(context, bmp, select)
    }.getOrElse {
        Diag.error("sfondo dell'auto", it)
        false
    }

    /**
     * Mette lo sfondo attuale del telefono nella raccolta. Serve il permesso di lettura della
     * memoria (Android lo chiede per leggere lo sfondo). Lenta: fuori dal thread principale.
     */
    fun savePhoneWallpaper(context: Context): Boolean = runCatching {
        val d = android.app.WallpaperManager.getInstance(context).drawable ?: error("nessuno sfondo leggibile")
        val bmp = (d as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: run {
            val w = d.intrinsicWidth.takeIf { it > 0 } ?: 1080
            val h = d.intrinsicHeight.takeIf { it > 0 } ?: 1920
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
                d.setBounds(0, 0, w, h); d.draw(Canvas(b))
            }
        }
        storeBitmap(context, bmp, true)
    }.getOrElse {
        Diag.error("sfondo del telefono", it)
        false
    }

    /** Riduce, salva nella raccolta con un nome nuovo e, se [select], la mette come sfondo. */
    private fun storeBitmap(context: Context, source: Bitmap, select: Boolean): Boolean {
        val scale = minOf(1f, MAX_SIDE.toFloat() / max(source.width, source.height))
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(source, (source.width * scale).toInt(), (source.height * scale).toInt(), true) else source
        val name = "img${System.currentTimeMillis()}"
        val file = imageFile(context, name)
        val tmp = File(file.path + ".tmp")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        if (!tmp.renameTo(file)) error("salvataggio fallito")
        val e = prefs(context).edit().putLong(KEY_BG_VER, System.currentTimeMillis())
        if (select) e.putString(KEY_BG, "img:$name")
        e.apply()
        Diag.log("Sfondo dell'auto: immagine ${bmp.width}x${bmp.height} nella raccolta")
        return true
    }

    /** Immagine che riempie la vista senza deformarsi (ritaglio al centro) con un velo sopra. */
    class CoverDrawable(private val bitmap: Bitmap, private val veil: Int) : Drawable() {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val matrix = Matrix()

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.isEmpty) return
            val s = max(b.width().toFloat() / bitmap.width, b.height().toFloat() / bitmap.height)
            matrix.reset()
            matrix.postScale(s, s)
            matrix.postTranslate(b.left + (b.width() - bitmap.width * s) / 2f, b.top + (b.height() - bitmap.height * s) / 2f)
            canvas.save()
            canvas.clipRect(b)
            canvas.drawBitmap(bitmap, matrix, paint)
            canvas.drawColor(veil)
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.OPAQUE
    }
}
