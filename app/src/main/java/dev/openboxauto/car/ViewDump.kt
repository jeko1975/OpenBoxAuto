package dev.openboxauto.car

/**
 * Dove sono le viste di un'altra app, da `dumpsys activity <pacchetto>` (View Hierarchy): lo stesso elenco che si vede
 * con adb, senza servizi di accessibilita'. Di ogni vista c'e' il nome e il posto dentro la madre; qui si sommano.
 */
object ViewDump {

    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top
    }

    // "      android.widget.ImageView{2c2e1d5 VFED..C.. ........ 10,20-30,40 #7f0b0a app:id/fullscreen_button}"
    // Le righe dei fragment («mView=...») ripetono viste gia' viste, senza la madre: fuori.
    private val VIEW = Regex("""^( *)[^\s=]+\{\w+ ([VIG])\S* \S+ (-?\d+),(-?\d+)-(-?\d+),(-?\d+)(.*)\}""")
    private val NAME = Regex(""":id/(\w+)""")

    /** La finestra: la prima vista dell'elenco. */
    const val ROOT = ""

    /**
     * Le viste visibili con uno di questi nomi (senza "app:id/") e la finestra ([ROOT]), in coordinate della finestra;
     * di ogni nome la prima. Una vista dentro una nascosta non si vede e non conta.
     */
    fun find(lines: Sequence<String>, names: Set<String>): Map<String, Box> {
        class Parent(val indent: Int, val x: Int, val y: Int, val shown: Boolean)
        val out = LinkedHashMap<String, Box>()
        val path = ArrayDeque<Parent>()
        for (line in lines) {
            val m = VIEW.find(line) ?: continue
            val g = m.groupValues
            val indent = g[1].length
            while (path.isNotEmpty() && path.last().indent >= indent) path.removeLast()
            val up = path.lastOrNull()
            val x = up?.x ?: 0
            val y = up?.y ?: 0
            val shown = up?.shown != false && g[2] == "V"
            path.addLast(Parent(indent, x + g[3].toInt(), y + g[4].toInt(), shown))
            if (!shown) continue
            val box = Box(x + g[3].toInt(), y + g[4].toInt(), x + g[5].toInt(), y + g[6].toInt())
            if (up == null) out.putIfAbsent(ROOT, box)
            NAME.find(g[7])?.groupValues?.get(1)?.let { if (it in names) out.putIfAbsent(it, box) }
        }
        return out
    }
}
