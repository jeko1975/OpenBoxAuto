package dev.openboxauto.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PartsLineTest {

    /** Ogni lettera larga 1. */
    private fun wrap(room: Int, vararg parts: String) = PartsLine.wrap(parts.toList(), room.toFloat()) { it.length.toFloat() }

    @Test fun puntinoSoloSullaStessaRiga() {
        assertEquals("Poco nuvoloso · 27°/29°", wrap(23, "Poco nuvoloso", "27°/29°"))
        assertEquals("Poco nuvoloso\n27°/29°", wrap(22, "Poco nuvoloso", "27°/29°"))
        assertEquals("Sereno", wrap(3, "Sereno"))
    }

    @Test fun unTestoLungoVaACapoFraLeParole() {
        // «Temporale con» / «grandine · 27°/29°»: i gradi stanno accanto all'ultima parola.
        assertEquals("Temporale con grandine · 27°/29°", wrap(18, "Temporale con grandine", "27°/29°"))
        assertEquals("Temporale con grandine\n27°/29°", wrap(17, "Temporale con grandine", "27°/29°"))
        assertEquals("agg. 8:15 · Sereno\n27°/29° · Bolzano", wrap(20, "agg. 8:15", "Sereno", "27°/29°", "Bolzano"))
    }

    /** A qualunque larghezza, andando a capo fra le parole come fa Android, nessuna riga comincia o finisce col puntino. */
    @Test fun maiIlPuntinoAlBordo() {
        for (room in 8..60) for (line in wrap(room, "agg. 8:15", "Parzialmente nuvoloso", "27°/29°", "San Candido").split('\n')) {
            var row = ""
            val rows = mutableListOf<String>()
            for (w in line.split(' ')) if (row.isEmpty()) row = w else if (row.length + 1 + w.length <= room) row += " $w" else { rows += row; row = w }
            for (r in rows + row) assertFalse("$room: $r", r.startsWith("·") || r.endsWith("·"))
        }
    }
}
