package dev.openboxauto.smarthome

import org.json.JSONObject

/**
 * Il pulsante che compare arrivando a casa: quale ([actionId]), dove ([lat], [lng]) e da che distanza ([radius], metri).
 * Il punto e' la casa di chi usa l'app: sta solo in [SmartStore], cifrato, e non va mai nel registro ne' nel backup.
 */
class SmartNear(
    val on: Boolean = false,
    val actionId: String? = null,
    val radius: Int = DEFAULT_RADIUS,
    val lat: Double? = null,
    val lng: Double? = null,
) {
    val hasPlace get() = lat != null && lng != null

    fun with(on: Boolean = this.on, actionId: String? = this.actionId, radius: Int = this.radius) =
        SmartNear(on, actionId, radius, lat, lng)

    /** Senza punto la funzione si spegne: non saprebbe quando comparire. */
    fun at(lat: Double?, lng: Double?) = SmartNear(on && lat != null && lng != null, actionId, radius, lat, lng)

    /** Senza coordinate: se finisce in un registro non dice dove. */
    override fun toString() = "SmartNear($on)"

    fun toJson(): String = JSONObject().put("on", on).put("action", actionId).put("radius", radius)
        .put("lat", lat).put("lng", lng).toString()

    companion object {
        val RADII = listOf(100, 200, 500)
        const val DEFAULT_RADIUS = 200

        /** Un punto a meta' o impossibile non vale. */
        fun fromJson(text: String): SmartNear {
            val o = JSONObject(text)
            val lat = o.optDouble("lat").takeIf { it in -90.0..90.0 }
            val lng = o.optDouble("lng").takeIf { it in -180.0..180.0 }
            val ok = lat != null && lng != null
            return SmartNear(ok && o.optBoolean("on"), o.optString("action").ifEmpty { null },
                o.optInt("radius").takeIf { it in RADII } ?: DEFAULT_RADIUS, lat.takeIf { ok }, lng.takeIf { ok })
        }
    }
}

/**
 * Quando si arriva a casa «da fuori», una posizione GPS alla volta. Solo calcolo (SmartNearTest).
 *
 * Bisogna essersi allontanati oltre [awayM]; poi, entrando nel raggio, [Step.ARRIVED] esce una volta sola, e per la
 * prossima serve allontanarsi di nuovo. Chi parte da casa, o passa avanti e indietro sul confine, non la vede.
 * Una posizione sola non basta mai, ne' per «lontano» ne' per «arrivato»: il GPS ogni tanto salta.
 */
class HomeRule(private val radius: Int) {

    enum class Step { NOTHING, ARRIVED, LEFT }

    /** Quanto bisogna allontanarsi: il doppio del raggio, e almeno [EXTRA_M] oltre. */
    val awayM = maxOf(radius * 2, radius + EXTRA_M)

    private var away = false
    private var first = true
    private var far = 0
    private var near = 0
    private var arrived = false

    /** Sessione dell'auto ripresa dopo una sosta breve: «lontano» resta, salvo trovarsi gia' a casa. */
    fun resume() {
        first = true
        far = 0
        near = 0
        arrived = false
    }

    fun onFix(meters: Double, accuracy: Float): Step {
        if (accuracy > MAX_ACCURACY_M) return Step.NOTHING
        val inside = meters <= radius
        if (first) {
            first = false
            if (inside) away = false // si accende l'auto a casa: non e' un arrivo
        }
        far = if (meters - accuracy >= awayM) far + 1 else 0
        near = if (inside) near + 1 else 0
        if (far >= FAR_FIXES) away = true
        if (away && near >= NEAR_FIXES) {
            away = false
            arrived = true
            return Step.ARRIVED
        }
        if (arrived && meters - accuracy > radius + LEAVE_M) {
            arrived = false
            return Step.LEFT
        }
        return Step.NOTHING
    }

    companion object {
        const val EXTRA_M = 300
        /** Quanto oltre il raggio la striscia non serve piu': si e' solo passati vicino. */
        const val LEAVE_M = 100
        const val MAX_ACCURACY_M = 50f
        const val FAR_FIXES = 3
        const val NEAR_FIXES = 2
    }
}
