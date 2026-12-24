package dev.openboxauto.car

import android.content.Context
import android.text.Layout
import android.widget.TextView

/**
 * Riga di pezzi separati da « · » («Poco nuvoloso · 27°/29°»). Quando non ci sta e ha due righe, va a capo
 * fra un pezzo e l'altro senza lasciare il puntino in fondo alla prima o in testa alla seconda.
 */
class PartsLine(context: Context) : TextView(context) {

    /** I pezzi, da sinistra. Per una frase sola basta [setText]. */
    var parts: List<String> = emptyList()
        set(value) {
            if (value == field) return
            field = value
            text = value.joinToString(SEPARATOR)
            requestLayout() // con la stessa altezza di prima TextView non si rimisura da solo
        }

    private var wrapping = false

    // A capo dove finisce lo spazio, come lo calcola [wrap]: la scelta di serie bilancia le righe.
    init { breakStrategy = Layout.BREAK_STRATEGY_SIMPLE }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val room = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
        if (parts.size > 1 && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && room > 0) {
            val t = if (maxLines == 1) parts.joinToString(SEPARATOR) else wrap(parts, room.toFloat(), paint::measureText)
            if (t != text.toString()) {
                wrapping = true
                text = t
                wrapping = false
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** Il testo cambiato mentre ci si misura non chiede un'altra misura: e' questa. */
    override fun requestLayout() {
        if (!wrapping) super.requestLayout()
    }

    companion object {
        const val SEPARATOR = " · "

        /** Unisce [parts] in righe larghe al piu' [room]: puntino fra due pezzi sulla stessa riga, se no a capo. */
        internal fun wrap(parts: List<String>, room: Float, width: (String) -> Float): String {
            // Quel che resta sull'ultima riga di un testo lungo, andando a capo fra le parole.
            fun last(text: String) = text.split(' ').reduce { line, word ->
                "$line $word".takeIf { width(it) <= room } ?: word
            }
            val out = StringBuilder()
            var line = ""
            for (p in parts) {
                val joined = line + SEPARATOR + p.substringBefore(' ')
                when {
                    out.isEmpty() -> { out.append(p); line = last(p) }
                    width(joined) <= room -> { out.append(SEPARATOR).append(p); line = last(line + SEPARATOR + p) }
                    else -> { out.append('\n').append(p); line = last(p) }
                }
            }
            return out.toString()
        }
    }
}
