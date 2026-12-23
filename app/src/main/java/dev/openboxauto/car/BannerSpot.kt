package dev.openboxauto.car

/**
 * Dove sta la striscia degli avvisi, per i tocchi. Al primo tocco Android Auto mostra il suo pulsante
 * «indietro» e restringe l'area visibile: la striscia scende, e il tocco arriva mezzo secondo dopo dov'era
 * prima. Finiva all'app sotto; cosi' per [KEEP_MS] vale anche il posto vecchio.
 */
class BannerSpot {
    private class Place(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        fun local(x: Float, y: Float, m: Float) =
            if (x < left - m || x > right + m || y < top - m || y > bottom + m) null else (x - left) to (y - top)
        fun sameSize(o: Place) = right - left == o.right - o.left && bottom - top == o.bottom - o.top
        fun same(o: Place) = sameSize(o) && left == o.left && top == o.top
    }

    private var now: Place? = null
    private var before: Place? = null
    private var movedAt = 0L

    fun place(left: Float, top: Float, right: Float, bottom: Float, time: Long) {
        val p = Place(left, top, right, bottom)
        val old = now
        if (old != null && p.same(old)) return
        // Con un'altra misura i pulsanti sono altrove: il posto vecchio non dice piu' niente.
        before = old?.takeIf { it.sameSize(p) }
        movedAt = time
        now = p
    }

    /** Avviso nuovo: un tocco dov'era quello di prima non e' per lui. */
    fun forget() { now = null; before = null }

    /** Il punto toccato, dall'angolo della striscia; null = fuori. [margin]: in auto si tocca al volo. */
    fun local(x: Float, y: Float, margin: Float, time: Long): Pair<Float, Float>? =
        now?.local(x, y, margin) ?: before?.takeIf { time - movedAt < KEEP_MS }?.local(x, y, margin)

    companion object { const val KEEP_MS = 1_200L }
}
