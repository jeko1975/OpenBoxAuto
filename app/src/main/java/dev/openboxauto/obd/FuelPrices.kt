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
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.zip.GZIPOutputStream

/**
 * Dati aperti del MIMIT (Italia, licenza IODL 2.0), scaricati una volta sola per due usi: la
 * mediana dei distributori vicini, per il costo del viaggio, e i piu' convenienti ([FuelStops]).
 * In Francia e Spagna lo stesso con le loro fonti ([FuelCountry], [FrenchFuel], [SpanishFuel]):
 * ogni paese ha la sua copia, le sue mediane e il suo giorno, e quello in uso segue la posizione.
 *
 * La posizione non esce dal telefono: si scaricano i file nazionali interi (circa 7,5 MB) e le
 * distanze si calcolano qui. Resta sul telefono una copia ridotta di tutta Italia ([dataFile],
 * dati pubblici, senza il posto) e la mediana col suo giorno.
 *
 * Mediana e non media (i pochi prezzi sbagliati e le autostrade non la spostano), entro 10 km o,
 * con meno di 3 distributori, entro 25. Benzina e gasolio al self; il GPL in Italia e' quasi tutto
 * servito, quindi vale ogni prezzo. Fuori i prezzi comunicati piu' di 8 giorni prima
 * dell'estrazione (l'obbligo e' settimanale) e quelli assurdi: vedi [MimitData].
 */
object FuelPrices {
    const val KEY_ON = "fuel_mimit"
    /** Stato, fuori dal backup: prezzi trovati, prossimo tentativo. */
    const val KEY_DATA = "fuel_mimit_data"
    const val KEY_NEXT = "fuel_mimit_next"

    /** Le stesse cose per gli altri paesi, con la sigla in fondo; [KEY_HAVE]: i prodotti nella copia. */
    private const val KEY_HAVE = FuelCountries.STATE_PREFIX + "have_"
    private const val KEY_HERE = FuelCountries.STATE_PREFIX + "here"
    private fun dataKey(c: FuelCountry) = if (c == FuelCountry.IT) KEY_DATA else FuelCountries.STATE_PREFIX + "data_" + c.name
    private fun nextKey(c: FuelCountry) = if (c == FuelCountry.IT) KEY_NEXT else FuelCountries.STATE_PREFIX + "next_" + c.name

    private const val BASE = "https://www.mimit.gov.it/images/exportCSV/"
    private const val PRICES = BASE + "prezzo_alle_8.csv"
    private const val STATIONS = BASE + "anagrafica_impianti_attivi.csv"

    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 24 * HOUR_MS
    /** Su rete a consumo si aggiorna solo un prezzo piu' vecchio di cosi'. */
    private const val METERED_MS = 3 * DAY_MS

    data class Price(val perLiter: Double, val day: LocalDate, val stations: Int, val km: Int, val country: FuelCountry = FuelCountry.IT)

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ON, true)

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ON, on).apply()
        nextCheck = 0L
    }

    // La scheda lo chiede ogni secondo: il JSON si rilegge solo se cambia.
    private var cachedRaw: String? = null
    private var cached: Map<String, Price> = emptyMap()

    /** Il paese del prezzo in uso: cambia solo quando di quello nuovo il prezzo c'e' ([settle]). */
    private fun priced(context: Context) = FuelCountry.of(prefs(context).getString(KEY_HERE, null)) ?: FuelCountry.IT

    /** Dove le benzine sono piu' d'una la mediana e' quella della scelta. */
    private fun priceKey(c: FuelCountry, type: FuelType, petrol: PetrolChoice) =
        if (c != FuelCountry.IT && type == FuelType.PETROL) "${type.key}_${petrol.key}" else type.key

    /** Passato il confine: da qui in poi vale il prezzo di [c], se per [type] e' gia' arrivato. */
    private fun settle(context: Context, c: FuelCountry, type: FuelType) {
        if (c == priced(context)) return
        val raw = prefs(context).getString(dataKey(c), null) ?: return
        if (runCatching { JSONObject(raw).has(priceKey(c, type, FuelCountries.petrol(context))) }.getOrDefault(false)) {
            prefs(context).edit().putString(KEY_HERE, c.name).apply()
            Diag.log("Prezzi del carburante: paese ${c.name}")
        }
    }

    /** Ultimo prezzo trovato per il carburante, null se spento o mai trovato. */
    @Synchronized
    fun get(context: Context, type: FuelType): Price? {
        if (!enabled(context)) return null
        val c = priced(context)
        val raw = prefs(context).getString(dataKey(c), null) ?: return null
        if (raw != cachedRaw) {
            cachedRaw = raw
            cached = runCatching {
                val o = JSONObject(raw)
                o.keys().asSequence().associateWith { k ->
                    val p = o.getJSONObject(k)
                    Price(p.getDouble("p"), LocalDate.parse(p.getString("day")), p.optInt("n"), p.optInt("km"), c)
                }
            }.getOrElse { Diag.error("prezzi del carburante illeggibili", it); emptyMap() }
        }
        return cached[priceKey(c, type, FuelCountries.petrol(context))]
    }

    /** Scelta cambiata: si riguarda subito, senza aspettare il minuto. */
    fun recheck() { nextCheck = 0L }

    /** Scaricamento in corso. */
    @Volatile var running = false
        private set
    @Volatile private var nextCheck = 0L

    /** Copia ridotta di tutti i distributori, per [FuelStops]; fuori dal backup. */
    fun dataFile(context: Context, c: FuelCountry = FuelCountry.IT) =
        File(context.noBackupFilesDir, if (c == FuelCountry.IT) "mimit_stations.gz" else "stations_${c.name}.gz")

    /** La copia c'e' e ha i prezzi di [type]: quella spagnola ha solo i prodotti chiesti. */
    fun has(context: Context, c: FuelCountry, type: FuelType): Boolean {
        if (!dataFile(context, c).exists()) return false
        if (c != FuelCountry.ES) return true
        val have = prefs(context).getString(KEY_HAVE + c.name, null).orEmpty().split(',')
        return PumpFuel.wanted(c, type, FuelCountries.petrol(context)).all { it.code in have }
    }

    /**
     * Dalle schede visibili (Consumi e Distributori): scarica se e' ora, in un thread suo. Al
     * massimo una volta al giorno; dopo un errore di rete si riprova dopo un'ora. Niente se non
     * serve a nessuna delle due (prezzo a mano, scheda Distributori spenta o senza carburante), fuori dai
     * paesi coi dati, senza posizione, o su rete a consumo con dati ancora freschi.
     */
    fun refreshIfDue(context: Context) {
        val up = SystemClock.elapsedRealtime()
        if (running || up < nextCheck) return
        nextCheck = up + 60_000L
        val p = prefs(context)
        val stops = FuelStops.wantsData(context)
        val cost = enabled(context) && FuelPrefs.manualPerLiter(context) == null
        if (!stops && !cost) return
        val (lat, lon) = position(context) ?: return
        val c = FuelCountries.here(context, lat, lon) ?: return
        val costType = FuelCalc.car(context, Obd.state).type
        settle(context, c, costType)
        val types = setOfNotNull(FuelStops.fuel(context).takeIf { stops }, FuelStops.tankFuel(context).takeIf { stops }, costType.takeIf { cost }).filter { it in c.fuels }
        if (c != FuelCountry.IT && types.isEmpty()) return
        val now = System.currentTimeMillis()
        val next = p.getLong(nextKey(c), 0L)
        // Scheda Distributori appena accesa: la mediana c'e' gia', la copia no. Non si aspetta
        // domani, ma dopo un errore si' (riprova entro l'ora).
        val missing = if (c == FuelCountry.IT) stops && !dataFile(context).exists() else types.any { !has(context, c, it) }
        if (now < next && next - now <= if (missing) HOUR_MS else DAY_MS) return // oltre un giorno: orologio spostato indietro
        val net = context.getSystemService(ConnectivityManager::class.java)
        if (net.activeNetwork == null) return
        if (net.isActiveNetworkMetered && p.contains(dataKey(c)) && !missing && now - next < METERED_MS - DAY_MS) return
        running = true
        val app = context.applicationContext
        Thread({
            val ok = try {
                if (c == FuelCountry.IT) update(app, lat, lon) else updateAbroad(app, c, types, lat, lon)
                settle(app, c, costType)
                true
            } catch (e: Exception) {
                Diag.log("Prezzi ${c.source}: non aggiornati (${e.javaClass.simpleName}: ${e.message})")
                false
            }
            p.edit().putLong(nextKey(c), System.currentTimeMillis() + if (ok) DAY_MS else HOUR_MS).apply()
            running = false
        }, "PrezziMIMIT").apply { isDaemon = true }.start()
    }

    fun canLocate(context: Context) =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Posizione inventata per le prove e le schermate (DebugObdActivity), null = quella vera. */
    @Volatile var testPosition: Pair<Double, Double>? = null

    /** Ultima posizione nota al telefono, non piu' vecchia di [maxAgeMs]: nessun GPS acceso apposta. */
    fun position(context: Context, maxAgeMs: Long = Long.MAX_VALUE): Pair<Double, Double>? {
        testPosition?.let { return it }
        if (!canLocate(context)) return null
        val lm = context.getSystemService(LocationManager::class.java)
        return lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }?.takeIf { System.currentTimeMillis() - it.time <= maxAgeMs }
            ?.let { it.latitude to it.longitude }
    }

    /** Scarica, calcola e salva; i carburanti senza distributori vicini tengono il prezzo di prima. Bloccante. */
    fun update(context: Context, lat: Double, lon: Double): Map<FuelType, Price> {
        val all = open(STATIONS) { MimitData.readStations(it) }
        val data = open(PRICES) { MimitData.readPrices(it, all) }
        if (data.stations.size < MIN_NATIONAL) throw IOException("solo ${data.stations.size} distributori")
        val found = MimitData.medians(data, lat, lon)
        // Nel registro niente posto: solo quanti e a che prezzo.
        Diag.log("Prezzi MIMIT: ${data.stations.size} distributori del ${data.day}; " + found.entries.joinToString { (t, v) ->
            "${t.key} ${"%.3f".format(java.util.Locale.ROOT, v.perLiter)} (${v.stations} entro ${v.km} km, ${v.day})" })
        if (found.isNotEmpty()) {
            val o = runCatching { JSONObject(prefs(context).getString(KEY_DATA, null) ?: "{}") }.getOrDefault(JSONObject())
            found.forEach { (t, v) ->
                o.put(t.key, JSONObject().put("p", v.perLiter).put("day", v.day.toString()).put("n", v.stations).put("km", v.km))
            }
            prefs(context).edit().putString(KEY_DATA, o.toString()).apply()
        }
        save(dataFile(context), data)
        return found
    }

    /** Come [update] per Francia e Spagna; [types]: i carburanti che servono (la Spagna si scarica un prodotto alla volta). */
    fun updateAbroad(context: Context, c: FuelCountry, types: Collection<FuelType>, lat: Double, lon: Double) {
        val petrol = FuelCountries.petrol(context)
        var have = emptyList<String>()
        val data = if (c == FuelCountry.FR) open(FrenchFuel.URL) { FrenchFuel.read(it, LocalDate.now()) } else {
            val all = HashMap<String, FuelStation>(16_384)
            var day = LocalDate.MAX
            for (fuel in types.flatMap { PumpFuel.wanted(c, it, petrol) }.distinct()) {
                day = minOf(day, open(SpanishFuel.url(fuel)) { SpanishFuel.read(it, fuel, all) })
                have = have + fuel.code
            }
            FuelStationData(day, all.values.toList())
        }
        val least = if (c == FuelCountry.ES && types.all { it == FuelType.LPG }) MIN_LPG else MIN_ABROAD
        if (data.stations.size < least) throw IOException("solo ${data.stations.size} distributori")
        save(dataFile(context, c), data)
        val o = runCatching { JSONObject(prefs(context).getString(dataKey(c), null) ?: "{}") }.getOrDefault(JSONObject())
        val found = ArrayList<String>()
        for (type in c.fuels) for (choice in if (type == FuelType.PETROL) PetrolChoice.entries else listOf(petrol)) {
            val v = MimitData.median(data, lat, lon) { it.type == type && PumpFuel.fits(it, choice) } ?: continue
            val key = priceKey(c, type, choice)
            o.put(key, JSONObject().put("p", v.perLiter).put("day", v.day.toString()).put("n", v.stations).put("km", v.km))
            found += "$key ${"%.3f".format(java.util.Locale.ROOT, v.perLiter)} (${v.stations} entro ${v.km} km)"
        }
        prefs(context).edit().putString(dataKey(c), o.toString()).putString(KEY_HAVE + c.name, have.joinToString(",")).apply()
        Diag.log("Prezzi ${c.source}: ${data.stations.size} distributori del ${data.day}; ${found.joinToString()}")
    }

    /** Prima un file a parte e poi il cambio di nome: chi legge trova sempre una copia intera. */
    private fun save(file: File, data: FuelStationData) {
        val tmp = File(file.path + ".tmp")
        GZIPOutputStream(tmp.outputStream()).bufferedWriter().use { MimitData.write(it, data) }
        if (!tmp.renameTo(file)) throw IOException("copia dei distributori non salvata")
    }

    /** Meno distributori di cosi' in tutta Italia (sono 22.000): file a meta', si tiene la copia di prima. */
    private const val MIN_NATIONAL = 5_000
    /** Lo stesso per la Francia (9.900) e la Spagna (11.300; col GPL 1.000). */
    private const val MIN_ABROAD = 3_000
    private const val MIN_LPG = 300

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
}
