package dev.openboxauto.report

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Disegna le pagine di [ReportLayout] in un PDF A4, con le lettere vere del telefono. */
object ReportPdf {

    private fun paints(): Map<TextStyle, Paint> = TextStyle.entries.associateWith { s ->
        // Misure lineari: in punti, e senza arrotondare ai pixel, come saranno sulla carta.
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            hinting = Paint.HINTING_OFF
            textSize = s.size
            typeface = Typeface.create(if (s.mono) Typeface.MONOSPACE else Typeface.SANS_SERIF, if (s.bold) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    /** Scrive il PDF in [out], intero o niente: chi sta leggendo quello di prima non se lo trova a meta'. */
    fun write(blocks: List<Block>, footer: String, pageLabel: (Int, Int) -> String, out: File): Int {
        val paints = paints()
        val pages = ReportLayout({ text, style -> paints.getValue(style).measureText(text) }, footer, pageLabel).pages(blocks)
        val fill = Paint()
        val doc = PdfDocument()
        try {
            pages.forEachIndexed { i, p ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(ReportLayout.WIDTH, ReportLayout.HEIGHT, i + 1).create())
                for (o in p.ops) when (o) {
                    is Op.Rect -> page.canvas.drawRect(o.x, o.y, o.x + o.w, o.y + o.h, fill.apply { color = o.color })
                    is Op.Text -> page.canvas.drawText(o.text, o.x, o.baseline, paints.getValue(o.style).apply { color = o.color })
                }
                doc.finishPage(page)
            }
            out.parentFile?.mkdirs()
            val tmp = File(out.path + ".tmp")
            tmp.outputStream().use { doc.writeTo(it) }
            Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            doc.close()
        }
        return pages.size
    }
}
