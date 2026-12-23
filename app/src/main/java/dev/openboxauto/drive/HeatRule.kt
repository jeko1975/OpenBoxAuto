package dev.openboxauto.drive

import dev.openboxauto.obd.ObdAlert
import dev.openboxauto.obd.ObdAlertKind

/**
 * Telefono caldo: lo stato termico di Android (PowerManager, da 0 a 6) e la temperatura della batteria.
 * Solo calcolo, senza Android (HeatRuleTest); lo usa [DriveAlerts].
 *
 * Un avviso quando il telefono comincia a rallentare e uno solo se peggiora. Finche' e' caldo [saving]
 * e' vero e le animazioni stanno ferme ([dev.openboxauto.car.AnimationSaver]); torna falso quando si e'
 * raffreddato da [COOL_MS], con un margine. Senza dati non cambia niente.
 */
class HeatRule {

    /** Da risparmiare: animazioni ferme. */
    var saving = false
        private set

    /** Il livello piu' alto gia' detto: 1 rallenta, 2 molto caldo. */
    private var told = 0
    private var toldAt = 0L
    /** Da quando e' almeno a quel livello (indice 1 e 2), e da quando e' freddo; -1 = non lo e'. */
    private val since = longArrayOf(-1, -1, -1)

    /** [status]: PowerManager.THERMAL_STATUS_*; [battery] in °C; null = il telefono non lo dice. */
    fun onTick(now: Long, status: Int?, battery: Double?): ObdAlert? {
        val b = battery?.takeIf { it in SANE }
        if (status == null && b == null) {
            since.fill(-1)
            return null
        }
        val level = maxOf(
            when { status == null || status < MODERATE -> 0; status == MODERATE -> 1; else -> 2 },
            when { b == null || b < BATTERY_WARM -> 0; b < BATTERY_HOT -> 1; else -> 2 },
        )
        fun hold(i: Int, yes: Boolean, ms: Long): Boolean {
            if (!yes) since[i] = -1 else if (since[i] < 0) since[i] = now
            return yes && now - since[i] >= ms
        }
        val warm = hold(1, level >= 1, HOLD_MS)
        val hot = hold(2, level >= 2, HOLD_MS)
        val cool = hold(0, level == 0 && (b == null || b <= BATTERY_WARM - BATTERY_BACK), COOL_MS)

        if (saving && cool) saving = false
        if (!warm) return null
        // Riscaldato di nuovo poco dopo: si risparmia, ma non lo si ridice.
        if (!saving && now - toldAt >= QUIET_MS) told = 0
        saving = true
        val reached = if (hot) 2 else 1
        if (reached <= told) return null
        told = reached
        toldAt = now
        return ObdAlert(if (hot) ObdAlertKind.PHONE_HOTTER else ObdAlertKind.PHONE_HOT, b?.takeIf { it >= BATTERY_WARM })
    }

    companion object {
        /** THERMAL_STATUS_MODERATE: il telefono comincia a rallentare; da SEVERE (3) si vede. */
        const val MODERATE = 2
        const val BATTERY_WARM = 45.0
        const val BATTERY_HOT = 50.0
        const val BATTERY_BACK = 3.0
        const val HOLD_MS = 15_000L
        const val COOL_MS = 2 * 60_000L
        const val QUIET_MS = 20 * 60_000L
        private val SANE = -30.0..100.0
    }
}
