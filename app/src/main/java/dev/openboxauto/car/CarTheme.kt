package dev.openboxauto.car

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.media.ExifInterface
import android.net.Uri
import android.view.View
import dev.openboxauto.Diag
import dev.openboxauto.LauncherPrefs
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

    class Gradient(val id: String, val label: String, val colors: IntArray)

    /** Sfumature scure, adatte alla guida di notte. */
    val gradients = listOf(
        Gradient("night", "Notte blu", intArrayOf(0xFF070B14.toInt(), 0xFF0F1A30.toInt(), 0xFF1C2D50.toInt())),
        Gradient("slate", "Ardesia", intArrayOf(0xFF0A0C10.toInt(), 0xFF171B21.toInt(), 0xFF2A3039.toInt())),
        Gradient("forest", "Bosco", intArrayOf(0xFF050D0A.toInt(), 0xFF0C2019.toInt(), 0xFF17382B.toInt())),
        Gradient("plum", "Prugna", intArrayOf(0xFF0C0712.toInt(), 0xFF1D1028.toInt(), 0xFF35194A.toInt())),
        Gradient("ember", "Brace", intArrayOf(0xFF0E0706.toInt(), 0xFF22100C.toInt(), 0xFF401D15.toInt())),
        Gradient("teal", "Petrolio", intArrayOf(0xFF040D10.toInt(), 0xFF0A2128.toInt(), 0xFF0F3A42.toInt())),
    )

    class Accent(val label: String, val color: Int)

    /** Il primo (0) lascia i colori per tipo di scheda. */
    val accents = listOf(
        Accent("Per scheda", 0),
        Accent("Azzurro", 0xFF4FA3FF.toInt()),
        Accent("Verde acqua", 0xFF3DDCB0.toInt()),
        Accent("Ambra", 0xFFFFB547.toInt()),
        Accent("Corallo", 0xFFFF6F61.toInt()),
        Accent("Lavanda", 0xFFB59CFF.toInt()),
        Accent("Bianco", 0xFFE8ECF1.toInt()),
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

    /** Colore del titolo di una scheda: il suo, oppure l'accento unico se scelto. */
    fun titleColor(context: Context, perCard: Int): Int = accent(context).takeIf { it != 0 } ?: perCard

    fun imageFile(context: Context) = File(context.filesDir, "car_background.jpg")

    fun hasImage(context: Context) = imageFile(context).isFile

    // ---- disegno ----

    /** Lo sfondo scelto come Drawable; null = colore predefinito della schermata. */
    fun drawable(context: Context, value: String = background(context)): Drawable? = when {
        value == BG_IMAGE -> image(context)?.let { CoverDrawable(it, VEIL) }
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

    /**
     * Mette lo sfondo scelto sulla vista radice di una schermata dell'auto e lo tiene
     * aggiornato finche' la vista e' attaccata alla finestra. Da chiamare una volta per vista,
     * dopo averle dato il suo colore: quello resta lo sfondo "predefinito".
     */
    fun applyBackground(view: View) {
        val original = view.background
        fun refresh() {
            view.background = drawable(view.context) ?: original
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
    }

    // ---- immagine ----

    private var cache: Pair<Long, Bitmap>? = null

    /** Immagine salvata, decodificata una volta sola per versione (la usano piu' schermate). */
    @Synchronized
    private fun image(context: Context): Bitmap? {
        val ver = prefs(context).getLong(KEY_BG_VER, 0L)
        cache?.let { if (it.first == ver) return it.second }
        val file = imageFile(context)
        if (!file.isFile) return null
        val bmp = runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull() ?: return null
        cache = ver to bmp
        return bmp
    }

    /**
     * Copia l'immagine scelta sul telefono in filesDir, ridotta a [MAX_SIDE] e raddrizzata
     * secondo l'EXIF, e la imposta come sfondo. Lenta: da chiamare fuori dal thread principale.
     */
    fun saveImage(context: Context, uri: Uri): Boolean = runCatching {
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
        val scale = minOf(1f, MAX_SIDE.toFloat() / max(bmp.width, bmp.height))
        if (rotation != 0f || scale < 1f) {
            val m = Matrix().apply { postScale(scale, scale); postRotate(rotation) }
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        val file = imageFile(context)
        val tmp = File(file.path + ".tmp")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) error("salvataggio fallito")
        }
        prefs(context).edit()
            .putLong(KEY_BG_VER, System.currentTimeMillis())
            .putString(KEY_BG, BG_IMAGE)
            .apply()
        Diag.log("Sfondo dell'auto: immagine ${bmp.width}x${bmp.height}")
        true
    }.getOrElse {
        Diag.error("sfondo dell'auto", it)
        false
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
