package dev.openboxauto.obd

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.os.SystemClock
import dev.openboxauto.BuildConfig
import dev.openboxauto.Diag
import dev.openboxauto.LauncherPrefs
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Prezzo del carburante dai dati aperti del MIMIT (solo Italia, licenza IODL 2.0): per ogni
 * carburante la mediana dei distributori vicini.
 *
 * La posizione non esce dal telefono: si scaricano i file nazionali interi (circa 7,5 MB) e le
 * distanze si calcolano qui. I file si leggono a righe senza salvarli, e resta solo la mediana
 * con il giorno: ne' i distributori ne' il posto.
 *
 * Mediana e non media (i pochi prezzi sbagliati e le autostrade non la spostano), entro
 * [NEAR_KM] o, con meno di [MIN_STATIONS] distributori, entro [FAR_KM]. Benzina e gasolio al self;
 * il GPL in Italia e' quasi tutto servito, quindi vale ogni prezzo. Fuori i prezzi comunicati piu'
 * di [MAX_AGE_DAYS] giorni prima dell'estrazione (l'obbligo e' settimanale) e quelli assurdi.
 */
object FuelPrices {
    const val KEY_ON = "fuel_mimit"
    /** Stato, fuori dal backup: prezzi trovati, prossimo tentativo. */
    const val KEY_DATA = "fuel_mimit_data"
    const val KEY_NEXT = "fuel_mimit_next"

    private const val BASE = "https://www.mimit.gov.it/images/exportCSV/"
    private const val PRICES = BASE + "prezzo_alle_8.csv"
    private const val STATIONS = BASE + "anagrafica_impianti_attivi.csv"

    const val NEAR_KM = 10.0
    const val FAR_KM = 25.0
    const val MIN_STATIONS = 3
    const val MAX_AGE_DAYS = 8L
    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 24 * HOUR_MS
    /** Su rete a consumo si aggiorna solo un prezzo piu' vecchio di cosi'. */
    private const val METERED_MS = 3 * DAY_MS

    /** Nome base nei dati, solo self, prezzi credibili al litro. */
    private enum class Fuel(val type: FuelType, val label: String, val selfOnly: Boolean, val range: ClosedFloatingPointRange<Double>) {
        PETROL(FuelType.PETROL, "Benzina", true, 1.0..3.5),
        DIESEL(FuelType.DIESEL, "Gasolio", true, 1.0..3.5),
        LPG(FuelType.LPG, "GPL", false, 0.4..2.0),
    }

    data class Price(val perLiter: Double, val day: LocalDate, val stations: Int, val km: Int)

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ON, true)

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ON, on).apply()
        nextCheck = 0L
    }

    // La scheda lo chiede ogni secondo: il JSON si rilegge solo se cambia.
    private var cachedRaw: String? = null
    private var cached: Map<String, Price> = emptyMap()

    /** Ultimo prezzo trovato per il carburante, null se spento o mai trovato. */
    @Synchronized
    fun get(context: Context, type: FuelType): Price? {
        if (!enabled(context)) return null
        val raw = prefs(context).getString(KEY_DATA, null) ?: return null
        if (raw != cachedRaw) {
            cachedRaw = raw
            cached = runCatching {
                val o = JSONObject(raw)
                o.keys().asSequence().associateWith { k ->
                    val p = o.getJSONObject(k)
                    Price(p.getDouble("p"), LocalDate.parse(p.getString("day")), p.optInt("n"), p.optInt("km"))
                }
            }.getOrElse { Diag.error("prezzi del carburante illeggibili", it); emptyMap() }
        }
        return cached[type.key]
    }

    @Volatile private var running = false
    @Volatile private var nextCheck = 0L

    /**
     * Dalla scheda visibile: scarica se e' ora, in un thread suo. Al massimo una volta al giorno;
     * dopo un errore di rete si riprova dopo un'ora. Niente se c'e' un prezzo a mano, fuori
     * dall'Italia, senza posizione, o su rete a consumo con un prezzo ancora fresco.
     */
    fun refreshIfDue(context: Context) {
        val up = SystemClock.elapsedRealtime()
        if (running || up < nextCheck) return
        nextCheck = up + 60_000L
        val p = prefs(context)
        if (!enabled(context) || FuelPrefs.manualPerLiter(context) != null) return
        val now = System.currentTimeMillis()
        val next = p.getLong(KEY_NEXT, 0L)
        if (now < next && next - now <= DAY_MS) return // oltre: orologio spostato indietro
        val net = context.getSystemService(ConnectivityManager::class.java)
        if (net.activeNetwork == null) return
        if (net.isActiveNetworkMetered && p.contains(KEY_DATA) && now - next < METERED_MS - DAY_MS) return
        val (lat, lon) = position(context) ?: return
        if (lat !in 35.0..47.5 || lon !in 6.5..18.8) return
        running = true
        val app = context.applicationContext
        Thread({
            val ok = try {
                update(app, lat, lon)
                true
            } catch (e: Exception) {
                Diag.log("Prezzi MIMIT: non aggiornati (${e.javaClass.simpleName}: ${e.message})")
                false
            }
            p.edit().putLong(KEY_NEXT, System.currentTimeMillis() + if (ok) DAY_MS else HOUR_MS).apply()
            running = false
        }, "PrezziMIMIT").apply { isDaemon = true }.start()
    }

    /** Ultima posizione nota al telefono: nessun GPS acceso apposta. */
    private fun position(context: Context): Pair<Double, Double>? {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val lm = context.getSystemService(LocationManager::class.java)
        return lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }?.let { it.latitude to it.longitude }
    }

    /** Scarica, calcola e salva; i carburanti senza distributori vicini tengono il prezzo di prima. Bloccante. */
    fun update(context: Context, lat: Double, lon: Double): Map<FuelType, Price> {
        val near = open(STATIONS) { nearStations(it, lat, lon) }
        val found = if (near.isEmpty()) emptyMap() else open(PRICES) { medians(it, near) }
        // Nel registro niente posto: solo quanti e a che prezzo.
        Diag.log("Prezzi MIMIT: ${near.size} distributori vicini; " + found.entries.joinToString { (t, v) ->
            "${t.key} ${"%.3f".format(java.util.Locale.ROOT, v.perLiter)} (${v.stations} entro ${v.km} km, ${v.day})" })
        if (found.isNotEmpty()) {
            val o = runCatching { JSONObject(prefs(context).getString(KEY_DATA, null) ?: "{}") }.getOrDefault(JSONObject())
            found.forEach { (t, v) ->
                o.put(t.key, JSONObject().put("p", v.perLiter).put("day", v.day.toString()).put("n", v.stations).put("km", v.km))
            }
            prefs(context).edit().putString(KEY_DATA, o.toString()).apply()
        }
        return found
    }

    private fun <T> open(url: String, read: (BufferedReader) -> T): T {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "OpenBoxAuto/${BuildConfig.VERSION_NAME}")
            if (c.responseCode != 200) throw IOException("risposta ${c.responseCode}")
            return c.inputStream.bufferedReader().use(read)
        } finally {
            c.disconnect()
        }
    }

    /** "Estrazione del 2026-12-21" e l'intestazione: se non sono quelle il formato e' cambiato. */
    private fun header(r: BufferedReader, first: String): LocalDate {
        val day = r.readLine()?.let { DAY.find(it)?.value } ?: throw IOException("manca la data di estrazione")
        if (r.readLine()?.startsWith("$first|") != true) throw IOException("intestazione cambiata")
        return LocalDate.parse(day)
    }

    /** Distributori entro [FAR_KM]: id -> km. Le coordinate dal fondo: qualche nome contiene il separatore. */
    fun nearStations(r: BufferedReader, lat: Double, lon: Double): Map<String, Double> {
        header(r, "idImpianto")
        val kmPerLon = 111.32 * cos(Math.toRadians(lat))
        val out = HashMap<String, Double>()
        r.forEachLine { line ->
            val a = line.lastIndexOf('|')
            val b = if (a > 0) line.lastIndexOf('|', a - 1) else -1
            if (b <= 0) return@forEachLine
            val la = line.substring(b + 1, a).toDoubleOrNull() ?: return@forEachLine
            val lo = line.substring(a + 1).toDoubleOrNull() ?: return@forEachLine
            val km = hypot((la - lat) * 111.32, (lo - lon) * kmPerLon)
            if (km <= FAR_KM) out[line.substringBefore('|')] = km
        }
        return out
    }

    /** Mediana per carburante; un distributore conta una volta sola, col prezzo piu' basso. */
    fun medians(r: BufferedReader, near: Map<String, Double>): Map<FuelType, Price> {
        val day = header(r, "idImpianto")
        val prices = Fuel.entries.associateWith { HashMap<String, Double>() }
        r.forEachLine { line ->
            val id = line.substringBefore('|')
            if (id !in near) return@forEachLine
            val f = line.split('|')
            if (f.size < 5) return@forEachLine
            val fuel = Fuel.entries.firstOrNull { it.label == f[1] } ?: return@forEachLine
            if (fuel.selfOnly && f[3] != "1") return@forEachLine
            val price = f[2].toDoubleOrNull()?.takeIf { it in fuel.range } ?: return@forEachLine
            val told = DATE.find(f[4])?.destructured?.let { (d, m, y) ->
                runCatching { LocalDate.of(y.toInt(), m.toInt(), d.toInt()) }.getOrNull() } ?: return@forEachLine
            if (ChronoUnit.DAYS.between(told, day) > MAX_AGE_DAYS) return@forEachLine
            prices.getValue(fuel).merge(id, price) { x, y -> minOf(x, y) }
        }
        return prices.mapNotNull { (fuel, all) ->
            val close = all.filterKeys { near.getValue(it) <= NEAR_KM }
            val use = if (close.size >= MIN_STATIONS) close else all
            if (use.isEmpty()) return@mapNotNull null
            val v = use.values.sorted()
            val median = if (v.size % 2 == 1) v[v.size / 2] else (v[v.size / 2 - 1] + v[v.size / 2]) / 2
            fuel.type to Price(median, day, v.size, (if (use === close) NEAR_KM else FAR_KM).toInt())
        }.toMap()
    }

    private val DAY = Regex("\\d{4}-\\d{2}-\\d{2}")
    private val DATE = Regex("^(\\d{2})/(\\d{2})/(\\d{4})")
}
