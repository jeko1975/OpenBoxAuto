package dev.openboxauto.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import androidx.car.app.CarContext
import androidx.car.app.model.CarIcon
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Distance
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import dev.openboxauto.Diag
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.NavInfo
import dev.openboxauto.R
import dev.openboxauto.tr
import java.lang.ref.WeakReference
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.math.roundToLong

/**
 * Manovra sul quadro strumenti (e head-up display) dell'auto.
 *
 * OpenBoxAuto e' un'app di navigazione per Android Auto: puo' dire all'auto che sta navigando
 * ([NavigationManager.navigationStarted]) e mandarle la prossima manovra
 * ([NavigationManager.updateTrip]). Android Auto la gira al quadro strumenti come "next turn"
 * (tipo di svolta, distanza, via, freccia). Google Maps aperto in un riquadro non lo fa, perche'
 * per Android Auto non e' Maps a navigare ma un'app del telefono su un display nostro: la
 * manovra la leggiamo dalla sua notifica ([NavInfo]) e la passiamo noi.
 *
 * Regole di Android Auto: una sola app per volta naviga. Se l'utente apre la navigazione di
 * un'altra app per Android Auto, o la ferma dall'auto, arriva [NavigationManagerCallback.onStopNavigation]:
 * smettiamo e non riprendiamo finche' la navigazione di Maps non finisce e ne parte un'altra.
 *
 * Si spegne dal telefono (Destinazioni → «Manovra sul quadro strumenti», [setEnabled]).
 */
class ClusterNav(private val carContext: CarContext, lifecycle: Lifecycle) : DefaultLifecycleObserver {

    private val manager: NavigationManager = carContext.getCarService(NavigationManager::class.java)

    /** Abbiamo detto all'auto che stiamo navigando. */
    private var navigating = false

    /** L'auto ci ha fermati: niente fino alla prossima navigazione (manovra che sparisce e torna). */
    private var stoppedByHost = false

    /** Ultimo viaggio mandato, per non ripetere lo stesso (Maps riscrive la notifica spesso). */
    private var lastSent: String? = null

    /** Ultima manovra scritta nel registro: una riga per manovra, non per aggiornamento. */
    private var lastLogged: String? = null

    private val listener: () -> Unit = { refresh() }

    init {
        manager.setNavigationManagerCallback(object : NavigationManagerCallback {
            override fun onStopNavigation() {
                Diag.log("Quadro strumenti: l'auto ferma la nostra navigazione")
                navigating = false
                stoppedByHost = true
                lastSent = null
            }
        })
        lifecycle.addObserver(this)
        NavInfo.addListener(listener)
        active = WeakReference(this)
        refresh()
    }

    override fun onDestroy(owner: LifecycleOwner) {
        NavInfo.removeListener(listener)
        end("sessione chiusa")
        runCatching { manager.clearNavigationManagerCallback() }
        if (active?.get() === this) active = null
    }

    /** Sul thread principale: allinea l'auto alla manovra corrente. */
    fun refresh() {
        val s = NavInfo.current
        if (s == null) {
            stoppedByHost = false
            end("navigazione finita")
            return
        }
        if (!enabled(carContext)) { end("spento dal telefono"); return }
        if (stoppedByHost) return
        val arrow = arrowIcon(s.arrow)
        val sig = "${s.distance}|${s.street}|${s.arrival}|${arrow.hash}"
        if (sig == lastSent && navigating) return
        val trip = runCatching { buildTrip(s, arrow) }
            .onFailure { Diag.error("quadro strumenti, viaggio", it) }.getOrNull() ?: return
        try {
            if (!navigating) {
                manager.navigationStarted()
                navigating = true
                Diag.log("Quadro strumenti: navigazione iniziata (${if (s.pkg == NavInfo.WAZE) "Waze" else "Maps"})")
            }
            manager.updateTrip(trip)
            lastSent = sig
        } catch (e: Exception) {
            Diag.error("quadro strumenti", e)
        }
    }

    private fun end(why: String) {
        lastSent = null
        if (!navigating) return
        navigating = false
        runCatching { manager.navigationEnded() }.onFailure { Diag.error("quadro strumenti, fine", it) }
        Diag.log("Quadro strumenti: navigazione finita ($why)")
    }

    private fun buildTrip(s: NavInfo.State, arrow: Arrow): Trip {
        val now = ZonedDateTime.now()
        val eta = Eta.parse(s.arrival, now)
        val stepMeters = dev.openboxauto.car.NavArrowView.meters(s.distance)
        val stepDistance = displayDistance(s.distance) ?: Distance.create(0.0, Distance.UNIT_METERS)

        val type = ManeuverGuess.fromText(s.street) ?: ManeuverGuess.fromSide(arrow.side) ?: Maneuver.TYPE_UNKNOWN
        val maneuver = Maneuver.Builder(type).apply { arrow.icon?.let { setIcon(it) } }.build()
        if (s.street != lastLogged) {
            lastLogged = s.street
            Diag.log("Quadro strumenti: manovra tipo $type (lato freccia ${arrow.side}) · ${s.street}")
        }
        val step = Step.Builder(s.street.ifEmpty { s.distance }).setManeuver(maneuver)
            .apply { if (s.street.isNotEmpty()) setRoad(s.street) }.build()

        // Tempo alla manovra: la quota del tempo restante pari a quella della distanza, se le
        // conosciamo tutte e due; altrimenti sconosciuto (l'auto mostra solo la distanza).
        val stepSeconds = if (stepMeters != null && eta.meters != null && eta.seconds != null && eta.meters > 0)
            (eta.seconds * (stepMeters / eta.meters).coerceIn(0.0, 1.0)).roundToLong() else null
        val stepArrival = now.plusSeconds(stepSeconds ?: 0)
        val stepEstimate = TravelEstimate.Builder(stepDistance, DateTimeWithZone.create(stepArrival))
            .setRemainingTimeSeconds(stepSeconds ?: TravelEstimate.REMAINING_TIME_UNKNOWN).build()

        // Niente setCurrentRoad: la via della notifica e' quella in cui si svolta, non quella attuale.
        val trip = Trip.Builder().addStep(step, stepEstimate)
        if (eta.arrival != null || eta.seconds != null || eta.distance != null) {
            val arrival = eta.arrival ?: now.plusSeconds(eta.seconds ?: 0)
            val destEstimate = TravelEstimate.Builder(
                eta.distance ?: Distance.create(0.0, Distance.UNIT_METERS),
                DateTimeWithZone.create(arrival),
            ).setRemainingTimeSeconds(
                eta.seconds ?: (arrival.toEpochSecond() - now.toEpochSecond()).coerceAtLeast(0)
            ).build()
            trip.addDestination(Destination.Builder().setName(tr(R.string.cluster_destination)).build(), destEstimate)
        }
        return trip.build()
    }

    private class Arrow(val icon: CarIcon?, val side: Int, val hash: Int)

    /**
     * Freccia di Maps come icona per l'auto: bianca su fondo trasparente (come nella scheda) e
     * da che parte punta, per indovinare il tipo di manovra se il testo non lo dice. L'impronta
     * dei pixel dice se e' cambiata: Maps manda un'icona nuova a ogni aggiornamento.
     */
    private fun arrowIcon(arrow: Icon?): Arrow {
        if (arrow == null) return Arrow(null, 0, 0)
        return runCatching {
            val d = arrow.loadDrawable(carContext) ?: return@runCatching Arrow(null, 0, 0)
            val size = 128
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, size, size)
            val src = (d as? BitmapDrawable)?.bitmap
            val transparent = src == null || Color.alpha(src.getPixel(0, 0)) == 0
            if (transparent) d.colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
            d.draw(Canvas(bmp))
            val pixels = IntArray(size * size).also { bmp.getPixels(it, 0, size, 0, 0, size, size) }
            val side = if (transparent) ManeuverGuess.side(bmp) else 0
            Arrow(CarIcon.Builder(IconCompat.createWithBitmap(bmp)).build(), side, pixels.contentHashCode())
        }.onFailure { Diag.error("quadro strumenti, freccia", it) }.getOrNull() ?: Arrow(null, 0, 0)
    }

    companion object {
        private const val KEY = "cluster_nav"

        @Volatile
        private var active: WeakReference<ClusterNav>? = null

        /** Mandare la manovra al quadro strumenti: acceso di base. */
        fun enabled(context: Context): Boolean = LauncherPrefs.prefs(context).getBoolean(KEY, true)

        fun setEnabled(context: Context, on: Boolean) {
            LauncherPrefs.prefs(context).edit().putBoolean(KEY, on).apply()
            Diag.log("Manovra sul quadro strumenti: ${if (on) "accesa" else "spenta"}")
            // Con l'auto collegata vale subito (refresh vuole il thread principale).
            android.os.Handler(android.os.Looper.getMainLooper()).post { active?.get()?.refresh() }
        }

        /** Distanza come la scrive Maps («210 m», «1,3 km», «0.2 mi»), con la stessa unita'. */
        fun displayDistance(text: String): Distance? {
            val m = DISTANCE.find(text) ?: return null
            val raw = m.groupValues[1]
            val v = raw.replace(',', '.').toDoubleOrNull() ?: return null
            val decimal = raw.contains('.') || raw.contains(',')
            val unit = when (m.groupValues[2].lowercase()) {
                "km" -> if (decimal) Distance.UNIT_KILOMETERS_P1 else Distance.UNIT_KILOMETERS
                "mi" -> if (decimal) Distance.UNIT_MILES_P1 else Distance.UNIT_MILES
                "ft" -> Distance.UNIT_FEET
                "yd" -> Distance.UNIT_YARDS
                else -> Distance.UNIT_METERS
            }
            return Distance.create(v, unit)
        }

        private val DISTANCE = Regex("""(\d+(?:[.,]\d+)?)\s*(km|mi|ft|yd|m)\b""", RegexOption.IGNORE_CASE)
    }
}

/**
 * Tempo, distanza e ora d'arrivo dal sottotesto di Maps: «3 min · 1,3 km · Arrivo 16:50»,
 * «1 h 5 min · 80 km · 17:20 ETA», «12 min · 4.2 mi · 4:50 PM». Quello che non si capisce resta null.
 */
internal class Eta(val seconds: Long?, val distance: Distance?, val meters: Double?, val arrival: ZonedDateTime?) {
    companion object {
        private val HOURS = Regex("""(\d+)\s*(?:h|hr|hrs|hour|hours|ora|ore|std\.?|stunde|stunden)(?![a-z])""", RegexOption.IGNORE_CASE)
        private val MINUTES = Regex("""(\d+)\s*(?:min|mins|minuti|minutes|minuten|minutos)\b\.?""", RegexOption.IGNORE_CASE)
        private val CLOCK = Regex("""\b(\d{1,2})[:.](\d{2})\s*([AaPp])?\.?\s*[Mm]?\.?(?![\d])""")

        fun parse(text: String, now: ZonedDateTime): Eta {
            if (text.isBlank()) return Eta(null, null, null, null)
            // L'ora d'arrivo per prima, e la si toglie: «16:50» non deve sembrare una distanza.
            val clock = CLOCK.findAll(text).lastOrNull()
            val rest = if (clock != null) text.removeRange(clock.range) else text
            val h = HOURS.find(rest)?.groupValues?.get(1)?.toLongOrNull()
            val m = MINUTES.find(rest)?.groupValues?.get(1)?.toLongOrNull()
            val seconds = if (h == null && m == null) null else ((h ?: 0) * 3600 + (m ?: 0) * 60)
            // La distanza: dopo aver tolto i minuti, perche' «5 min» non e' «5 m».
            val noTime = MINUTES.replace(HOURS.replace(rest, " "), " ")
            val distance = ClusterNav.displayDistance(noTime)
            val meters = NavArrowView.meters(noTime)
            val arrival = clock?.let {
                var hh = it.groupValues[1].toInt()
                val mm = it.groupValues[2].toInt()
                when (it.groupValues[3].lowercase()) {
                    "p" -> if (hh < 12) hh += 12
                    "a" -> if (hh == 12) hh = 0
                }
                if (hh > 23 || mm > 59) return@let null
                var t = now.with(LocalTime.of(hh, mm)).withSecond(0).withNano(0)
                if (t.isBefore(now.minusMinutes(1))) t = t.plusDays(1)
                t
            }
            return Eta(seconds, distance, meters, arrival)
        }
    }
}

/**
 * Tipo di manovra per i quadri strumenti che non mostrano la freccia ma un'icona loro.
 * Prima dal testo (quando Maps scrive «Svolta a destra su ...»), poi dal lato verso cui punta
 * la freccia. Se non si capisce, TYPE_UNKNOWN: meglio nessuna svolta che una sbagliata.
 */
internal object ManeuverGuess {
    private fun rx(s: String) = Regex(s, RegexOption.IGNORE_CASE)

    private val U_TURN = rx("""inversione|u-turn|demi-tour|demi tour|wenden|cambio de sentido|media vuelta""")
    private val ROUNDABOUT = rx("""rotatoria|rotonda|roundabout|rond-point|kreisverkehr|glorieta""")
    private val LEFT = rx("""\b(sinistra|left|gauche|links|izquierda)\b""")
    private val RIGHT = rx("""\b(destra|right|droite|rechts|derecha)\b""")
    private val SLIGHT = rx("""leggermente|slight|légèrement|leicht|ligeramente""")
    private val SHARP = rx("""bruscamente|stretta|sharp|serrez|scharf|cerrada""")
    private val KEEP = rx("""mantieni|tieni|keep|restez|serrez|halten|mantente|mantén|manténgase""")
    private val STRAIGHT = rx("""dritto|diritto|rimani|resta su|straight|stay on|tout droit|restez sur|geradeaus|bleiben sie|recto|sigue por|continua|continue|weiter""")

    fun fromText(text: String): Int? {
        if (text.isBlank()) return null
        val left = LEFT.containsMatchIn(text)
        val right = RIGHT.containsMatchIn(text)
        if (U_TURN.containsMatchIn(text)) return if (right) Maneuver.TYPE_U_TURN_RIGHT else Maneuver.TYPE_U_TURN_LEFT
        // Rotatoria senza numero d'uscita sicuro: solo "entra" (senso antiorario, guida a destra).
        if (ROUNDABOUT.containsMatchIn(text)) return Maneuver.TYPE_ROUNDABOUT_ENTER_CCW
        if (left == right) return if (STRAIGHT.containsMatchIn(text)) Maneuver.TYPE_STRAIGHT else null
        return when {
            KEEP.containsMatchIn(text) -> if (left) Maneuver.TYPE_KEEP_LEFT else Maneuver.TYPE_KEEP_RIGHT
            SLIGHT.containsMatchIn(text) -> if (left) Maneuver.TYPE_TURN_SLIGHT_LEFT else Maneuver.TYPE_TURN_SLIGHT_RIGHT
            SHARP.containsMatchIn(text) -> if (left) Maneuver.TYPE_TURN_SHARP_LEFT else Maneuver.TYPE_TURN_SHARP_RIGHT
            else -> if (left) Maneuver.TYPE_TURN_NORMAL_LEFT else Maneuver.TYPE_TURN_NORMAL_RIGHT
        }
    }

    /** -1 sinistra, +1 destra, 0 non si capisce. */
    fun fromSide(side: Int): Int? = when (side) {
        -1 -> Maneuver.TYPE_TURN_NORMAL_LEFT
        1 -> Maneuver.TYPE_TURN_NORMAL_RIGHT
        else -> null
    }

    /**
     * Da che parte punta una freccia di svolta (sagoma opaca su fondo trasparente): le frecce
     * di Maps partono dal basso al centro e la punta sta in alto, a destra o a sinistra. Si
     * guarda il baricentro della meta' alta; serve uno spostamento netto, se no 0.
     */
    fun side(bmp: Bitmap): Int {
        val w = bmp.width
        val h = bmp.height / 2
        var sum = 0.0
        var n = 0
        val row = IntArray(w)
        for (y in 0 until h) {
            bmp.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) if (Color.alpha(row[x]) > 128) { sum += x; n++ }
        }
        if (n < w) return 0
        val offset = (sum / n - (w - 1) / 2.0) / w
        return when {
            offset > 0.12 -> 1
            offset < -0.12 -> -1
            else -> 0
        }
    }
}
