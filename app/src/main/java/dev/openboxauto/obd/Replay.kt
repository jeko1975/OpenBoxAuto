package dev.openboxauto.obd

import android.os.SystemClock

/** La registrazione che si sta rivedendo sul cruscotto del telefono ([dev.openboxauto.car.PhoneObdActivity]). */
object Replay {
    var rec: ObdRecFile.Recording? = null
        private set
    var t = 0L
    var speed = 1
    var playing = false
        set(v) { field = v; last = SystemClock.elapsedRealtime() }
    private var last = 0L

    fun start(r: ObdRecFile.Recording, at: Long = 0) { rec = r; t = at; speed = 1; playing = true }
    fun stop() { rec = null; playing = false }

    /** Lo stato da mostrare adesso; null se non si riproduce niente. */
    fun state(): Obd.State? {
        val r = rec ?: return null
        val now = SystemClock.elapsedRealtime()
        if (playing) {
            t = minOf(r.durationMs, t + (now - last) * speed)
            if (t >= r.durationMs) playing = false
        }
        last = now
        val codes = r.codes.filter { it.t <= t }.map { it.code }.distinct()
        return Obd.State(Obd.Status.CONNECTED, supported = r.series.keys, values = r.at(t), mil = codes.isNotEmpty(), dtcs = codes)
    }
}
