package dev.openboxauto.obd

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.openboxauto.BuildConfig
import dev.openboxauto.Diag
import dev.openboxauto.Garage
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.Refuels
import dev.openboxauto.UpdateCheck
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.concurrent.Executors

/** Colonnina di OpenStreetMap. [ac] e [dc]: null = non detto, 0 = c'e' ma non si sa la potenza, se no i kW massimi. */
data class Charger(
    val lat: Double, val lon: Double, val name: String, val ac: Double?, val dc: Double?,
    /** Euro al kWh, 0 = gratis, null = non detto (quasi sempre). */
    val price: Double?,
    /** Quando la scheda e' stata controllata o modificata: il prezzo e' di allora o di prima. */
    val day: LocalDate?, val points: Int, val customers: Boolean,
    /** Il listino del gestore, quando si riconosce. */
    val list: ListPrice? = null,
) {
    fun km(lat: Double, lon: Double): Double = FuelStation(this.lat, this.lon, "", false, emptyList()).km(lat, lon)
}

data class ChargerStop(val charger: Charger, val km: Double)

/** Elenco di un paese preparato da `tools/chargers.py`; solo calcolo, si prova con ChargersTest. */
object ChargerList {
    private const val UNTOLD_KM = 2.0
    private const val HEAD = "#chargers\t1\t"

    /** Tutto l'elenco, o solo cio' che sta entro [km] da un punto. Null se il file non e' di [iso]; righe rovinate saltate. */
    fun parse(lines: Sequence<String>, iso: String, lat: Double = 0.0, lon: Double = 0.0, km: Double = Double.MAX_VALUE): List<Charger>? {
        val it = lines.iterator()
        if (!it.hasNext() || !it.next().startsWith("$HEAD$iso\t")) return null
        val out = ArrayList<Charger>()
        while (it.hasNext()) {
            val f = it.next().split('\t')
            if (f.size != 9) continue
            fun kw(s: String) = if (s == "+") 0.0 else s.toDoubleOrNull()
            val c = Charger(f[0].toDoubleOrNull() ?: continue, f[1].toDoubleOrNull() ?: continue, f[2], kw(f[3]), kw(f[4]), f[5].toDoubleOrNull(),
                runCatching { LocalDate.parse(f[6]) }.getOrNull(), f[7].toIntOrNull() ?: 0, 'c' in f[8])
            if (km == Double.MAX_VALUE || c.km(lat, lon) <= km) out += c
        }
        return out
    }

    /**
     * I piu' vicini. Il prezzo manca quasi sempre, quindi non si ordina per prezzo; quelle che non dicono il tipo contano
     * come [UNTOLD_KM] piu' lontane, se no nelle poche righe finiscono solo loro.
     */
    fun nearest(all: List<Charger>, lat: Double, lon: Double, km: Double, max: Int): List<ChargerStop> =
        all.map { ChargerStop(it, it.km(lat, lon)) }.filter { it.km <= km }.sortedBy { it.km + if (it.charger.ac == null && it.charger.dc == null) UNTOLD_KM else 0.0 }.take(max)

    /**
     * Righe della scheda divise fra distributori e colonnine: meta' per uno, quella in piu' ai distributori; se da una parte
     * sono meno, i posti passano all'altra.
     */
    fun share(rows: Int, stops: Int, chargers: Int): Pair<Int, Int> {
        val c = minOf(chargers, maxOf(rows / 2, rows - stops))
        return minOf(stops, rows - c) to c
    }
}

/**
 * Le colonnine nella scheda «Distributori», per elettriche e plug-in. La posizione non esce dal telefono: si scarica da
 * GitHub l'elenco del paese intero (`data/chargers/`, qualche centinaio di KB) e le distanze si calcolano qui.
 */
object Chargers {
    private const val KEY_SHOW = "stations_chargers"
    /** Stato, fuori dal backup come quello dei paesi esteri. */
    private const val KEY_NEXT = FuelCountries.STATE_PREFIX + "chargers_next_"
    private const val BASE = "https://raw.githubusercontent.com/${UpdateCheck.REPO}/main/data/chargers/"
    private const val HOUR_MS = 3_600_000L
    private const val REFRESH_MS = 7 * 24 * HOUR_MS
    /** Il listino dei gestori: pochi KB, si scarica ogni giorno su qualsiasi rete. Solo l'Italia. */
    private const val PRICES = "prices_IT"
    private const val PRICES_MS = 24 * HOUR_MS
    private const val POSITION_MS = HOUR_MS
    private const val MAX_BYTES = 8 * 1024 * 1024
    private const val AROUND_KM = 60.0
    private const val MOVED_KM = 9.0
    private const val SAME_KM = 0.05

    /** Quando mostrarle: AUTO = solo con un'auto che si ricarica dalla presa. */
    enum class Show(val key: String) { AUTO("auto"), ALWAYS("always"), NEVER("never") }

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    fun show(context: Context): Show = prefs(context).getString(KEY_SHOW, null).let { k -> Show.entries.firstOrNull { it.key == k } } ?: Show.AUTO
    fun setShow(context: Context, s: Show) = prefs(context).edit().putString(KEY_SHOW, s.key).apply()

    fun electric(context: Context): Boolean = Garage.current(context)?.fuel.let { it == Refuels.ELECTRIC || it.isNullOrEmpty() && Obd.state.fuelType == 8 }

    fun wanted(context: Context): Boolean = when (show(context)) {
        Show.ALWAYS -> true
        Show.NEVER -> false
        Show.AUTO -> electric(context) || Garage.current(context)?.let { DualFuel.of(it.fuel)?.plugIn == true || Ev.plugIn(it.make, it.model) } == true
    }

    enum class Status { OFF, OK, NO_PERMISSION, NO_POSITION, OUTSIDE, WAITING, EMPTY }
    data class Result(val status: Status, val stops: List<ChargerStop> = emptyList())

    private data class Ask(val country: FuelCountry, val file: Long, val prices: Long, val lat: Double, val lon: Double, val radius: Int) {
        fun same(o: Ask?) = o != null && copy(lat = o.lat, lon = o.lon) == o && moved(o.lat, o.lon) < SAME_KM
        fun moved(la: Double, lo: Double) = FuelStation(la, lo, "", false, emptyList()).km(lat, lon)
    }

    private class Around(val ask: Ask, val all: List<Charger>)

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "Colonnine").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1 } }
    private val main = Handler(Looper.getMainLooper())
    // Solo thread principale.
    private var asked: Ask? = null
    private var answer = Result(Status.WAITING)
    private var busy = false
    // Solo worker.
    private var around: Around? = null

    private fun file(context: Context, c: FuelCountry) = File(context.noBackupFilesDir, "chargers_${c.name}.tsv")
    private fun prices(context: Context) = File(context.noBackupFilesDir, "chargers_$PRICES.tsv")

    /** Dalla scheda visibile, ogni secondo: l'ultima risposta, subito; se la domanda e' cambiata la ricalcola a parte e chiama [changed]. */
    fun get(context: Context, changed: () -> Unit): Result {
        if (!wanted(context)) return Result(Status.OFF)
        val pos = FuelPrices.position(context, POSITION_MS)
            ?: return Result(if (FuelPrices.canLocate(context)) Status.NO_POSITION else Status.NO_PERMISSION)
        val country = FuelCountries.here(context, pos.first, pos.second) ?: return Result(Status.OUTSIDE)
        val f = file(context, country)
        refreshIfDue(context, country, f)
        if (!f.exists()) return Result(Status.WAITING)
        val ask = Ask(country, f.lastModified(), if (country == FuelCountry.IT) prices(context).lastModified() else 0L, pos.first, pos.second, FuelStops.radius(context))
        if (ask.same(asked)) return answer
        if (!busy) {
            busy = true
            val listed = prices(context)
            worker.execute {
                val r = runCatching {
                    val near = around?.takeIf { it.ask.country == country && it.ask.file == ask.file && it.ask.prices == ask.prices && ask.moved(it.ask.lat, it.ask.lon) < MOVED_KM }
                        ?: Around(ask, f.bufferedReader().useLines { ChargerList.parse(it, country.name, ask.lat, ask.lon, AROUND_KM) } ?: throw IOException("elenco non riconosciuto")).let { a ->
                            val p = if (ask.prices == 0L) null else listed.bufferedReader().useLines { ChargerPrices.parse(it, LocalDate.now()) }
                            if (p == null) a else Around(ask, a.all.map { it.copy(list = p.of(it)) })
                        }.also {
                            around = it
                            Diag.log("Colonnine: ${it.all.size} nei dintorni, ${it.all.count { c -> c.list != null }} col listino")
                        }
                    ChargerList.nearest(near.all, ask.lat, ask.lon, ask.radius.toDouble(), FuelStops.MAX)
                        .let { Result(if (it.isEmpty()) Status.EMPTY else Status.OK, it) }
                }.getOrElse { Diag.error("colonnine", it); f.delete(); Result(Status.WAITING) }
                main.post { busy = false; asked = ask; answer = r; changed() }
            }
        }
        return answer
    }

    @Volatile private var downloading = false
    private var nextCheck = 0L
    private var checked: FuelCountry? = null

    /** L'elenco una volta alla settimana e in Wi-Fi, il listino ogni giorno; cio' che manca, subito e su qualsiasi rete. Dopo un errore si riprova dopo un'ora. */
    private fun refreshIfDue(context: Context, c: FuelCountry, f: File) {
        val up = SystemClock.elapsedRealtime()
        if (downloading || up < nextCheck && c == checked) return
        checked = c
        nextCheck = up + 60_000L
        val net = context.getSystemService(ConnectivityManager::class.java)
        if (net.activeNetwork == null) return
        val now = System.currentTimeMillis()
        fun due(name: String, f: File, every: Long): Boolean {
            val next = prefs(context).getLong(KEY_NEXT + name, 0L)
            return now >= next || next - now > if (f.exists()) every else HOUR_MS // oltre: orologio spostato, o copia sparita
        }
        val p = prices(context)
        val list = due(c.name, f, REFRESH_MS) && !(f.exists() && net.isActiveNetworkMetered)
        val listed = c == FuelCountry.IT && due(PRICES, p, PRICES_MS)
        if (!list && !listed) return
        downloading = true
        val app = context.applicationContext
        Thread({
            fun load(name: String, f: File, every: Long, good: (Sequence<String>) -> Boolean) {
                val ok = try {
                    Diag.log("Colonnine $name: ${download(name, f, good)} byte")
                    true
                } catch (e: Exception) {
                    Diag.log("Colonnine $name: non scaricato (${e.javaClass.simpleName}: ${e.message})")
                    false
                }
                prefs(app).edit().putLong(KEY_NEXT + name, System.currentTimeMillis() + if (ok) every else HOUR_MS).apply()
            }
            if (list) load(c.name, f, REFRESH_MS) { !ChargerList.parse(it, c.name).isNullOrEmpty() }
            if (listed) load(PRICES, p, PRICES_MS) { ChargerPrices.parse(it, LocalDate.now()) != null }
            downloading = false
        }, "ColonnineRete").apply { isDaemon = true }.start()
    }

    /** Scarica, controlla e solo dopo sostituisce il file di prima; quanti byte. Bloccante. */
    private fun download(name: String, f: File, good: (Sequence<String>) -> Boolean): Int {
        val h = URL("$BASE$name.tsv").openConnection() as HttpURLConnection
        val bytes = try {
            h.connectTimeout = 15_000
            h.readTimeout = 30_000
            h.setRequestProperty("User-Agent", "OpenBoxAuto/${BuildConfig.VERSION_NAME}")
            if (h.responseCode != 200) throw IOException("risposta ${h.responseCode}")
            h.inputStream.use { s ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = s.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_BYTES) throw IOException("file troppo grande")
                }
                out.toByteArray()
            }
        } finally {
            h.disconnect()
        }
        if (!good(bytes.inputStream().bufferedReader().lineSequence())) throw IOException("file non riconosciuto")
        val tmp = File(f.path + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(f)) throw IOException("file non salvato")
        return bytes.size
    }
}
