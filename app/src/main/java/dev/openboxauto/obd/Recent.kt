package dev.openboxauto.obd

import android.os.SystemClock

/** Gli ultimi minuti di ogni valore, per il grafico dal vivo. Solo in memoria, sul thread principale. */
object Recent {
    const val KEEP = 10 * 60_000L

    /** Le letture di un valore in ordine di tempo (ms da [start]). */
    class Line {
        var t = LongArray(256)
            private set
        var v = DoubleArray(256)
            private set
        var n = 0
            private set

        fun add(time: Long, value: Double) {
            if (n == t.size) { t = t.copyOf(n * 2); v = v.copyOf(n * 2) }
            t[n] = time
            v[n++] = value
        }

        /** Toglie le prime [k]. */
        fun drop(k: Int) {
            t.copyInto(t, 0, k, n)
            v.copyInto(v, 0, k, n)
            n -= k
        }

        /** Posto dell'ultima lettura non dopo [time]; -1 se non ce n'e'. */
        fun upTo(time: Long): Int = t.binarySearch(time, 0, n).let { if (it >= 0) it else -it - 2 }
    }

    /** Ora vera della prima lettura, 0 = ancora nessuna. */
    var start = 0L
        private set
    /** Tempo dell'ultima. */
    var ms = 0L
        private set
    val lines = HashMap<ObdPid, Line>()
    /** Collegamento caduto: fra prima e dopo non si sa niente. */
    val gaps = mutableListOf<Long>()
    private val news = NewReadings()
    private var base = 0L

    fun onState(s: Obd.State) {
        if (s.status != Obd.Status.CONNECTED) {
            if (start != 0L && gaps.lastOrNull() != ms) gaps += ms
            return
        }
        if (start == 0L) { start = System.currentTimeMillis(); base = SystemClock.elapsedRealtime() }
        for (r in news.of(s)) {
            val t = (r.at - base).coerceAtLeast(0)
            val l = lines.getOrPut(r.pid) { Line() }
            l.add(t, r.value)
            if (l.n > 1000 && l.t[500] < t - KEEP) l.drop(500)
            ms = maxOf(ms, t)
        }
    }
}
