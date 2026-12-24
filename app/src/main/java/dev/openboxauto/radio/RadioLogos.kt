package dev.openboxauto.radio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** I loghi delle radio, scaricati una volta dal sito di ognuna quando si vedono e tenuti nella cache dell'app. */
internal object RadioLogos {
    private const val SIDE = 192
    private const val MAX_BYTES = 1_500_000
    private const val MAX_FILES = 300
    private val main = Handler(Looper.getMainLooper())
    private val work = Executors.newFixedThreadPool(3)
    private val memory = LruCache<String, Bitmap>(60)
    /** In arrivo, con chi li aspetta; e quelli che non ci sono o non si leggono: non si richiedono. */
    private val waiting = HashMap<String, MutableList<() -> Unit>>()
    private val missing = HashSet<String>()

    /** Dal thread principale: il logo, o null mentre arriva (poi [ready]) o se non c'e'. */
    fun get(context: Context, s: Station, ready: () -> Unit): Bitmap? {
        memory.get(s.id)?.let { return it }
        if (s.logo.isEmpty() || s.id in missing) return null
        waiting[s.id]?.let { it += ready; return null }
        waiting[s.id] = mutableListOf(ready)
        val dir = File(context.cacheDir, "radio_logos")
        work.execute {
            val bmp = runCatching { load(dir, s) }.getOrNull()
            main.post {
                if (bmp != null) memory.put(s.id, bmp) else missing += s.id
                val w = waiting.remove(s.id)
                if (bmp != null) w?.forEach { it() }
            }
        }
        return null
    }

    private fun load(dir: File, s: Station): Bitmap? {
        // L'id viene dalla rete: nel nome del file solo lettere, cifre e trattini.
        val f = File(dir, s.id.filter { it.isLetterOrDigit() || it == '-' }.take(60) + ".png")
        if (f.exists()) BitmapFactory.decodeFile(f.path)?.let { return it }
        val bytes = download(s.logo) ?: return null
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        if (size.outWidth <= 0) return null
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
            inSampleSize = Integer.highestOneBit((maxOf(size.outWidth, size.outHeight) / SIDE).coerceAtLeast(1))
        }) ?: return null
        // Quadrato su fondo bianco: molti loghi sono scritte scure su fondo trasparente.
        val out = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val k = SIDE.toFloat() / maxOf(raw.width, raw.height)
        val w = raw.width * k
        val h = raw.height * k
        Canvas(out).apply {
            drawColor(Color.WHITE)
            drawBitmap(raw, null, RectF((SIDE - w) / 2, (SIDE - h) / 2, (SIDE + w) / 2, (SIDE + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        dir.mkdirs()
        dir.listFiles()?.takeIf { it.size > MAX_FILES }?.sortedBy { it.lastModified() }?.take(50)?.forEach { it.delete() }
        f.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return out
    }

    private fun download(url: String): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 6000
            c.readTimeout = 6000
            c.setRequestProperty("User-Agent", RadioDirectory.agent)
            if (c.responseCode != 200) return null
            val out = ByteArrayOutputStream()
            val b = ByteArray(8192)
            c.inputStream.use { i -> while (true) { val n = i.read(b); if (n < 0) break; out.write(b, 0, n); if (out.size() > MAX_BYTES) return null } }
            return out.toByteArray()
        } finally { c.disconnect() }
    }
}
