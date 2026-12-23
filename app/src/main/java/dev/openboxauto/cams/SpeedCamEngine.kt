package dev.openboxauto.cams

import java.time.Instant
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Regole degli avvisi autovelox: quale postazione c'e' davanti, quando avvisare, quando tacere.
 * Solo calcolo, senza Android, cosi' si prova con i test unitari (SpeedCamEngineTest); lo usa
 * [SpeedCams]. Il formato dei dati lo scrive `tools/speedcams.py`.
 */

/** Limite scritto su OpenStreetMap, nella sua unita'. */
data class SpeedLimit(val value: Int, val mph: Boolean)

/**
 * Senso di marcia controllato, in gradi. [both]: si sa la strada ma non il verso, quindi vale nei
 * due sensi.
 */
data class CamDirection(val degrees: Double, val both: Boolean) {
    /** Quanto [heading] si scosta da questo senso, 0..180 (0..90 se vale nei due sensi). */
    fun off(heading: Double): Double {
        val d = angle(heading, degrees)
        return if (both) minOf(d, 180 - d) else d
    }
}

/** Postazione fissa. [limit] null e [directions] vuoto = OpenStreetMap non lo dice. */
data class SpeedCam(
    val lat: Double,
    val lon: Double,
    val limit: SpeedLimit? = null,
    val directions: List<CamDirection> = emptyList(),
    /** Controllo della velocita' media su un tratto. */
    val average: Boolean = false,
)

/** Angolo fra due direzioni, 0..180. */
internal fun angle(a: Double, b: Double): Double = abs((((a - b + 180) % 360) + 360) % 360 - 180)

/** Elenco di un paese: [day] e' la data dei dati di OpenStreetMap, non quella dello scaricamento. */
class SpeedCamList(val country: String, val day: Instant, val cams: List<SpeedCam>) {

    private val cells: Map<Long, List<SpeedCam>> = cams.groupBy { key(floor(it.lat / CELL).toInt(), floor(it.lon / CELL).toInt()) }

    /** Postazioni nelle celle entro circa [meters] da un punto (qualcuna e' piu' lontana). */
    fun around(lat: Double, lon: Double, meters: Double): List<SpeedCam> {
        val dLat = meters / M_PER_DEG
        val dLon = meters / (M_PER_DEG * cos(Math.toRadians(lat)).coerceAtLeast(0.05))
        val out = ArrayList<SpeedCam>()
        for (y in floor((lat - dLat) / CELL).toInt()..floor((lat + dLat) / CELL).toInt())
            for (x in floor((lon - dLon) / CELL).toInt()..floor((lon + dLon) / CELL).toInt())
                cells[key(y, x)]?.let { out += it }
        return out
    }

    companion object {
        private const val CELL = 0.02
        const val VERSION = "1"

        private fun key(y: Int, x: Int) = (y.toLong() shl 32) or (x.toLong() and 0xFFFFFFFFL)

        /** Legge il file; null se non e' il nostro o e' vuoto. Le righe rovinate si saltano. */
        fun parse(lines: Sequence<String>): SpeedCamList? {
            val it = lines.iterator()
            if (!it.hasNext()) return null
            val head = it.next().split('\t')
            if (head.size < 4 || head[0] != "#speedcams" || head[1] != VERSION) return null
            val day = runCatching { Instant.parse(head[3]) }.getOrNull() ?: return null
            val cams = it.asSequence().mapNotNull(::cam).toList()
            return if (cams.isEmpty()) null else SpeedCamList(head[2], day, cams)
        }

        private fun cam(line: String): SpeedCam? {
            val f = line.split('\t')
            if (f.size < 5) return null
            val lat = f[0].toDoubleOrNull()?.takeIf { it in -90.0..90.0 } ?: return null
            val lon = f[1].toDoubleOrNull()?.takeIf { it in -180.0..180.0 } ?: return null
            val limit = f[2].removeSuffix(" mph").toIntOrNull()?.takeIf { it in 5..200 }?.let { SpeedLimit(it, f[2].endsWith("mph")) }
            val dirs = f[3].split(',').mapNotNull { d ->
                d.removeSuffix("a").toDoubleOrNull()?.let { CamDirection(it, d.endsWith("a")) }
            }
            return SpeedCam(lat, lon, limit, dirs, f[4] == "s")
        }
    }
}

private const val M_PER_DEG = 111_320.0

/** Posizione dell'auto: [heading] in gradi, null se non si sa (fermi). [at] in ms. */
data class CamFix(val lat: Double, val lon: Double, val kmh: Double, val heading: Double?, val at: Long)

/** Postazione davanti all'auto, a [meters] in linea d'aria. */
data class CamAhead(val cam: SpeedCam, val meters: Double)

class SpeedCamEngine(private val list: SpeedCamList) {

    /** Cosa dire adesso: [next] la prima davanti, [near] se si e' alla distanza dell'avviso, [alert] solo la prima volta. */
    data class Result(val next: CamAhead?, val near: Boolean, val alert: Boolean)

    /** Postazioni gia' avvisate, con l'ora: tacciono finche' non ci si allontana davvero. */
    private val told = HashMap<SpeedCam, Long>()
    private var heading: Double? = null
    private var headingAt = 0L

    fun onFix(fix: CamFix): Result {
        forget(fix)
        // Sotto questa velocita' la direzione del GPS e' a caso: vale l'ultima buona, per poco.
        if (fix.heading != null && fix.kmh >= HEADING_KMH) {
            heading = fix.heading
            headingAt = fix.at
        } else if (fix.at - headingAt > HEADING_KEEP_MS) heading = null
        val dir = heading ?: return Result(null, near = false, alert = false)

        val next = list.around(fix.lat, fix.lon, LOOK_M).mapNotNull { ahead(it, fix, dir) }.minByOrNull { it.meters }
            ?: return Result(null, near = false, alert = false)
        val near = next.meters <= warnMeters(fix.kmh)
        if (!near) return Result(next, near = false, alert = false)
        // Da fermi (in coda) non si avvisa: lo si fara' ripartendo.
        val fresh = fix.kmh >= HEADING_KMH && told.keys.none { meters(it.lat, it.lon, next.cam.lat, next.cam.lon) <= SAME_PLACE_M }
        if (fresh) told[next.cam] = fix.at
        return Result(next, near = true, alert = fresh)
    }

    private fun ahead(cam: SpeedCam, fix: CamFix, dir: Double): CamAhead? {
        val east = (cam.lon - fix.lon) * M_PER_DEG * cos(Math.toRadians(fix.lat))
        val north = (cam.lat - fix.lat) * M_PER_DEG
        val rad = Math.toRadians(dir)
        val forward = east * sin(rad) + north * cos(rad)
        val side = abs(east * cos(rad) - north * sin(rad))
        // Davanti, in un cono: da lontano la strada puo' curvare, da vicino deve essere li'.
        if (forward <= 0 || forward > LOOK_M || side > SIDE_M + forward * SIDE_SLOPE) return null
        if (cam.directions.isNotEmpty() && cam.directions.none { it.off(dir) <= DIRECTION_OFF }) return null
        return CamAhead(cam, hypot(east, north))
    }

    private fun forget(fix: CamFix) {
        told.entries.removeAll { (cam, at) ->
            fix.at - at >= REPEAT_MS && meters(cam.lat, cam.lon, fix.lat, fix.lon) >= REPEAT_M
        }
    }

    companion object {
        /** Fin dove si cerca la prossima (tasto RADAR). */
        const val LOOK_M = 3_000.0
        const val HEADING_KMH = 8.0
        const val HEADING_KEEP_MS = 60_000L

        // Cono davanti all'auto: mezza larghezza vicino, e quanto si apre a ogni metro (circa 14 gradi).
        private const val SIDE_M = 25.0
        private const val SIDE_SLOPE = 0.25
        /** Scarto massimo fra la marcia e il senso controllato. */
        const val DIRECTION_OFF = 45.0

        /** Due pali cosi' vicini sono la stessa postazione: un avviso solo. */
        const val SAME_PLACE_M = 150.0
        /** Lo stesso punto si ripete solo dopo essersene andati, e non subito. */
        const val REPEAT_M = 2_000.0
        const val REPEAT_MS = 3 * 60_000L

        /** Circa 22 secondi di strada: 300 m a 50 km/h, 800 m a 130. */
        fun warnMeters(kmh: Double): Double = (kmh / 3.6 * 22).coerceIn(250.0, 1_000.0)

        fun meters(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double =
            hypot((bLat - aLat) * M_PER_DEG, (bLon - aLon) * M_PER_DEG * cos(Math.toRadians(aLat)))
    }
}
