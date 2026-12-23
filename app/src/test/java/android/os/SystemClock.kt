package android.os

/**
 * Orologio dei test: quello di android.jar sul PC risponde sempre 0, e le attese non finirebbero mai.
 * Vale quello vero, o [fixed] se il test lo fa avanzare a mano.
 */
object SystemClock {
    @Volatile @JvmStatic var fixed: Long? = null

    @JvmStatic fun elapsedRealtime(): Long = fixed ?: (System.nanoTime() / 1_000_000)
}
