package dev.openboxauto.service

/** Dove SurfaceFlinger disegna un display, letto da `dumpsys SurfaceFlinger`. */
object Projection {

    // Android 11: destinationClip=[0 0 1080 2400]; dal 12: displaySpace=ProjectionSpace{..., content=Rect(0, 0, 1080, 2400), ...}
    private val area = Regex("""(?:destinationClip=\[|\bdisplaySpace=.*content=Rect\()(-?\d+),? (-?\d+),? (-?\d+),? (-?\d+)""")
    private val stack = Regex("""\blayerStack=(\d+)""")

    /**
     * True se il display [displayId], ora largo [width] e alto [height], si disegna ancora nell'area di prima: quella
     * giusta e' sempre centrata (piena, o con le bande se l'app e' ruotata). Null se non si trova.
     */
    fun stale(lines: Sequence<String>, displayId: Int, width: Int, height: Int): Boolean? {
        var mine = false
        for (l in lines) {
            stack.find(l)?.let { mine = it.groupValues[1].toInt() == displayId }
            if (!mine) continue
            val (x0, y0, x1, y1) = area.find(l)?.destructured ?: continue
            return kotlin.math.abs(x0.toInt() + x1.toInt() - width) > 2 || kotlin.math.abs(y0.toInt() + y1.toInt() - height) > 2
        }
        return null
    }
}
