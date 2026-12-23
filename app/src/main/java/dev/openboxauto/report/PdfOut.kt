package dev.openboxauto.report

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.widget.Toast
import androidx.core.content.FileProvider
import dev.openboxauto.Diag
import dev.openboxauto.R
import java.io.File

/** Un PDF di `cache/share/`: anteprima delle pagine, condivisione, apertura e stampa. */
object PdfOut {

    /** Le pagine come immagini, al piu' [max]. Bloccante. */
    fun render(context: Context, f: File, max: Int = Int.MAX_VALUE): List<Bitmap> = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { r ->
            val w = context.resources.displayMetrics.widthPixels.coerceIn(480, 1080)
            (0 until minOf(r.pageCount, max)).map { i ->
                r.openPage(i).use { p ->
                    Bitmap.createBitmap(w, w * p.height / p.width, Bitmap.Config.ARGB_8888).also {
                        it.eraseColor(Color.WHITE)
                        p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        }
    }

    private fun send(a: Activity, f: File, make: (Uri) -> Intent) {
        runCatching { a.startActivity(make(FileProvider.getUriForFile(a, "${a.packageName}.share", f))) }.onFailure {
            Diag.error("PDF", it)
            Toast.makeText(a, R.string.rp_no_app, Toast.LENGTH_LONG).show()
        }
    }

    fun share(a: Activity, f: File, title: String) = send(a, f) { uri ->
        val i = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri(null, uri) // il permesso di lettura passa anche alla scelta dell'app
        Intent.createChooser(i, title)
    }

    fun view(a: Activity, f: File) =
        send(a, f) { uri -> Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }

    fun print(a: Activity, f: File, pages: Int, title: String) {
        val bytes = runCatching { f.readBytes() }.getOrNull() ?: return // quello dell'anteprima, anche se nel frattempo si rifa'
        val name = f.name
        runCatching {
            (a.getSystemService(Context.PRINT_SERVICE) as PrintManager).print(title, object : PrintDocumentAdapter() {
                override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?, cb: LayoutResultCallback, extras: Bundle?) {
                    if (cancel?.isCanceled == true) return cb.onLayoutCancelled()
                    cb.onLayoutFinished(PrintDocumentInfo.Builder(name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(pages).build(), old != new)
                }

                override fun onWrite(ranges: Array<out PageRange>?, to: ParcelFileDescriptor, cancel: CancellationSignal?, cb: WriteResultCallback) {
                    runCatching { ParcelFileDescriptor.AutoCloseOutputStream(to).use { it.write(bytes) } }
                        .onSuccess { cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES)) }.onFailure { cb.onWriteFailed(it.message) }
                }
            }, PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
        }.onFailure {
            Diag.error("stampa del PDF", it)
            Toast.makeText(a, R.string.rp_no_app, Toast.LENGTH_LONG).show()
        }
    }
}
