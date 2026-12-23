package dev.openboxauto.car

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils

/** I pulsanti della striscia dei messaggi ([MessageBanner]): grandi, da premere al volo. */
class BannerButtons(private val context: Context) {

    private val rects = mutableListOf<Pair<RectF, String>>()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }

    fun clear() = rects.clear()

    /** Il pulsante sotto ([x], [y]), in pixel della striscia. Chi tocca fra due prende il piu' vicino. */
    fun hit(x: Float, y: Float): String? {
        val near = rects.filter { y >= it.first.top - SLOP * scale && x >= it.first.left - SLOP * scale && x <= it.first.right + SLOP * scale }
        return near.minByOrNull { kotlin.math.abs(it.first.centerX() - x) }?.second
    }

    private var scale = 1f

    /** Disegna [list] in fila dentro [area]; [stacked]: icona sopra la scritta, se no accanto. */
    fun draw(c: Canvas, area: RectF, list: List<MessageBanner.Button>, scale: Float, stacked: Boolean) {
        this.scale = scale
        rects.clear()
        if (list.isEmpty()) return
        val gap = 6f * scale
        val each = (area.width() - gap * (list.size - 1)) / list.size
        list.forEachIndexed { i, b ->
            val left = area.left + i * (each + gap)
            val r = RectF(left, area.top + if (stacked) gap else 0f, left + each, area.bottom - if (stacked) gap else 0f)
            rects += r to b.id
            fill.color = if (b.primary) 0xFF3D8BFF.toInt() else 0xFF2B323C.toInt()
            c.drawRoundRect(r, 12f * scale, 12f * scale, fill)
            text.color = 0xFFFFFFFF.toInt()
            if (stacked) drawStacked(c, r, b) else drawInline(c, r, b)
        }
    }

    private fun drawStacked(c: Canvas, r: RectF, b: MessageBanner.Button) {
        val icon = 24f * scale
        text.textSize = 12f * scale
        fit(b.label, r.width() - 6f * scale)
        val h = icon + 3f * scale + text.textSize
        val top = r.centerY() - h / 2
        icon(c, b.icon, r.centerX() - icon / 2, top, icon)
        c.drawText(b.label, r.centerX() - text.measureText(b.label) / 2, top + h - text.descent() / 2, text)
    }

    /** Icona e scritta affiancate; senza icona (risposte pronte) la scritta va su due righe. */
    private fun drawInline(c: Canvas, r: RectF, b: MessageBanner.Button) {
        text.textSize = 14f * scale
        val pad = 6f * scale
        if (b.icon == 0) {
            text.textSize = 13f * scale
            val w = (r.width() - 2 * pad).toInt().coerceAtLeast(1)
            val l = StaticLayout.Builder.obtain(b.label, 0, b.label.length, text, w)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build()
            c.save()
            c.translate(r.left + pad, r.centerY() - l.height / 2f)
            l.draw(c)
            c.restore()
            return
        }
        val icon = 22f * scale
        fit(b.label, r.width() - icon - 3 * pad)
        val w = icon + pad + text.measureText(b.label)
        val x = r.centerX() - w / 2
        icon(c, b.icon, x, r.centerY() - icon / 2, icon)
        c.drawText(b.label, x + icon + pad, r.centerY() - (text.ascent() + text.descent()) / 2, text)
    }

    /** Le lingue lunghe: la scritta si rimpicciolisce invece di uscire dal pulsante. */
    private fun fit(label: String, room: Float) {
        val w = text.measureText(label)
        if (w > room && room > 0) text.textSize *= room / w
    }

    private fun icon(c: Canvas, res: Int, x: Float, y: Float, size: Float) {
        context.getDrawable(res)?.mutate()?.apply {
            setTint(0xFFFFFFFF.toInt())
            setBounds(x.toInt(), y.toInt(), (x + size).toInt(), (y + size).toInt())
            draw(c)
        }
    }

    private companion object { const val SLOP = 8f }
}
