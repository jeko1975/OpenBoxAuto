package dev.openboxauto

import android.content.Context
import android.content.SharedPreferences
import dev.openboxauto.car.CarTheme
import dev.openboxauto.car.CarWidgetHost
import dev.openboxauto.obd.FaultHistory
import dev.openboxauto.obd.FaultLog
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Salvataggio e ripristino di tutte le impostazioni in un file, per cambiare telefono o
 * reinstallare (sezione "Backup" della configurazione, [BackupUi]). Le copie periodiche sono di [AutoBackup].
 *
 * Il file e' uno zip con:
 * - "openboxauto-backup.json": formato, versione del formato, versione dell'app, data, e tutte
 *   le SharedPreferences "openbox*" con il tipo di ogni valore (cosi' entrano da sole anche le
 *   impostazioni aggiunte in futuro; anche le schermate delle altre auto, [CarScreens], col solo id dell'auto);
 * - "car_bg/<nome>.jpg": le immagini di sfondo della raccolta (fino a [MAX_IMAGES_BYTES]);
 * - "kitt_sounds/<slot>": i suoni scelti dall'utente per il cruscotto K.I.T.T. (stesso limite);
 * - "trips.json": il diario dei viaggi ([TripLog]), solo con la sua casella; al ripristino i viaggi
 *   si aggiungono a quelli del telefono;
 * - "faults.json": lo storico dei guasti per id dell'auto ([FaultHistory]), solo con la sua casella; al
 *   ripristino si unisce a quello del telefono. Codici, date e valori: ne' telaio ne' targa;
 * - "refuels.json": il registro dei rifornimenti per id dell'auto ([Refuels]), con le stesse regole.
 *
 * Non si trasferiscono: gli id dei widget Android (valgono solo nell'host dell'installazione
 * che li ha creati: al ripristino si tengono solo se sono ancora legati allo stesso provider,
 * gli altri vanno riaggiunti), le app non installate (saltate) e i permessi (non sono
 * impostazioni dell'app: il riepilogo elenca quelli che mancano sul telefono che ripristina).
 *
 * Dati personali: targa e telaio delle auto del garage non escono mai dal telefono (al
 * ripristino restano quelli dell'auto con lo stesso id, se c'e'); gli indirizzi delle
 * destinazioni entrano solo se al salvataggio si lascia la casella (campo "dest_addresses"); i
 * luoghi di partenza e arrivo del diario solo con una casella loro, spenta di base.
 * Nessun segreto nelle preferenze "openbox*": l'accoppiamento del servizio sta in
 * "service_starter", la chiave adb, i pulsanti della domotica (indirizzi segreti) e i contatti delle Chiamate in no_backup/, tutti fuori dal file.
 */
object Backup {

    const val FORMAT = "openboxauto-backup"
    /** Da aumentare solo se cambia la struttura del file; i file piu' nuovi si rifiutano. */
    const val VERSION = 1

    private const val JSON_ENTRY = "openboxauto-backup.json"
    private const val IMAGE_DIR = "car_bg/"
    private const val SOUND_DIR = "kitt_sounds/"
    private const val TRIPS_ENTRY = "trips.json"
    private const val FAULTS_ENTRY = "faults.json"
    private const val REFUELS_ENTRY = "refuels.json"
    /** Nome mostrato del suono K.I.T.T. scelto ([KittSfx.soundFile]): vale solo col suo file. */
    private const val KITT_NAME_PREFIX = "kitt_sound_name_"
    /** Indirizzi delle destinazioni (i nomi restano): nel file solo con la casella. */
    private val DEST_ADDRESS_KEYS = setOf("dest_home", "dest_work", "dest_fav")
    /** Campi personali di ogni auto in [Garage.KEY_CARS]: mai nel file. */
    private val GARAGE_PRIVATE_FIELDS = listOf("plate", "vin")
    private const val PREFS_PREFIX = "openbox"
    private const val AUTOSTART_PREFS = "openbox_autostart"
    /** Oltre questa somma le immagini restano fuori (con avviso): il file deve restare piccolo. */
    private const val MAX_IMAGES_BYTES = 20L * 1024 * 1024
    /** Limite di lettura di un file da ripristinare (zip malformati o enormi). */
    private const val MAX_READ_BYTES = 48L * 1024 * 1024

    /**
     * Stato e non impostazioni: non si salvano e il ripristino li lascia come sono. Da
     * aggiornare quando una funzione nuova tiene uno stato nelle preferenze "openbox*".
     * La posizione del parcheggio resta fuori anche per riservatezza.
     */
    private val STATE_KEYS = mapOf(
        LauncherPrefs.PREFS to setOf(
            "car_is_night", "car_night_now", "car_bg_ver", // giorno/notte riferito dall'auto e in vigore, versione dello sfondo
            DrivingPrefs.KEY_SIM_KMH, "drive_sim_route", DrivingPrefs.KEY_SIM_MILES, // simulazioni di debug
            "trip_last", // ultimo viaggio (Trip)
            dev.openboxauto.drive.DriveAlerts.KEY_BREAK_STATE, // tempo di guida dall'ultima sosta
            "fuel_trip", "fuel_avg", // viaggio dei consumi e media dei viaggi lunghi (FuelTrip)
            dev.openboxauto.obd.FuelPrices.KEY_DATA, dev.openboxauto.obd.FuelPrices.KEY_NEXT, // prezzi MIMIT scaricati
            dev.openboxauto.cams.SpeedCams.KEY_NEXT, dev.openboxauto.cams.SpeedCams.KEY_SEEN_ISO, // autovelox: scaricamento e paese della rete
            "update_check_last", // ora dell'ultimo controllo degli aggiornamenti
            TripLog.KEY_PLACES, // luoghi del diario: chiedono al Geocoder, si accendono a mano su ogni telefono
            TripLog.KEY_TEST, TripLog.KEY_TEST_DB, // diario dei viaggi finti delle prove
            RefuelReminder.KEY_PENDING, RefuelReminder.KEY_TEST, // domanda sul rifornimento in sospeso, prove
            dev.openboxauto.radio.RadioResume.KEY_WAS_ON, // la radio suonava quando l'auto si e' scollegata
            "radio_bluetooth", "radio_recent", // Bluetooth dell'auto (vale su questo telefono) e cronologia di stazioni e brani
            "obd_vin", // telaio della prima versione della scheda OBD (personale; Garage lo sposta)
        ),
    )
    private val STATE_PREFIXES = mapOf(
        LauncherPrefs.PREFS to listOf(
            Parking.KEY_PREFIX, // dove e' parcheggiata l'auto
            dev.openboxauto.obd.ObdVehicle.MODELS_PREFIX, // modelli scaricati da vPIC: si richiedono
            dev.openboxauto.obd.ObdAlerts.SEEN_PREFIX, // codici guasto gia' visti per auto
            dev.openboxauto.obd.FuelCountries.STATE_PREFIX, // prezzi dei carburanti fuori dall'Italia
            dev.openboxauto.cams.SpeedCams.KEY_DAY, // data degli elenchi degli autovelox scaricati
            GarageReminder.KEY_NOTIFIED, // promemoria delle scadenze gia' mostrati
            RefuelReminder.LEVEL_PREFIX, Refuels.FACTOR_PREFIX, // livello a fine viaggio e correzione della stima: si ricalcola
        ),
    )

    private fun isState(file: String, key: String) =
        key in STATE_KEYS[file].orEmpty() || STATE_PREFIXES[file].orEmpty().any { key.startsWith(it) } ||
            (file == LauncherPrefs.PREFS && CarKm.isState(key))

    /** Elenchi di schede, che possono contenere widget Android ("aw:<id>"). */
    private val CARD_LIST_KEYS = listOf(WidgetPrefs.KEY_ENABLED, WidgetPrefs.KEY_ORDER).flatMap {
        listOf(it, WidgetPrefs.PHONE_PREFIX + it)
    }.toSet()

    /** Elenchi di app "pacchetto/classe" separati da a capo ([LauncherPrefs]). */
    private val APP_LIST_KEYS = setOf("favorites", "recents")
    /** App singole dell'avvio automatico ([AutoStartPrefs]). */
    private val AUTOSTART_APP_KEYS = setOf("left", "right", "last_left", "last_right")

    private val NAME_RE = Regex("[A-Za-z0-9_\\-]{1,80}")

    /** File che non e' un backup, o di una versione piu' nuova: [message] e' gia' tradotto. */
    class BadFile(message: String) : Exception(message)

    class ExportResult(
        val settings: Int, val images: Int, val imagesSkipped: Int, val androidWidgets: List<String>,
        val sounds: Int, val addresses: Boolean, val garagePrivate: Boolean,
        val trips: Int, val places: Boolean, val faults: Int = 0, val refuels: Int = 0,
    )

    /** Contenuto letto e controllato, pronto per il riepilogo. */
    class Parsed internal constructor(
        internal val json: JSONObject,
        internal val images: Map<String, ByteArray>,
        internal val sounds: Map<String, ByteArray>,
        internal val trips: List<TripRecord>,
        internal val faults: Map<String, FaultLog>,
        internal val refuels: Map<String, List<Refuel>>,
    ) {
        /** Il file ha gli indirizzi delle destinazioni (i backup di prima della casella li hanno). */
        internal val addresses: Boolean get() = json.optBoolean("dest_addresses", true)
    }

    /** Riepilogo di cosa fara' il ripristino su questo telefono. */
    class Plan internal constructor(
        internal val parsed: Parsed,
        val created: Date?,
        val appVersion: String,
        val settings: Int,
        val carCards: Int,
        val phoneCards: Int,
        val favorites: Int,
        val destinations: Int,
        val images: Int,
        /** App salvate (preferiti, avvio automatico) che qui non ci sono: si saltano. */
        val missingApps: List<String>,
        /** Widget Android da riaggiungere a mano (nome e app). */
        val widgetsToAdd: List<String>,
        /** Lo sfondo era un'immagine rimasta fuori dal file: torna quello predefinito. */
        val backgroundLost: Boolean,
        /** Suoni K.I.T.T. personali nel file. */
        val sounds: Int,
        /** Il file non ha gli indirizzi delle destinazioni: restano quelli di questo telefono. */
        val addressesKept: Boolean,
        /** Permessi e accessi che mancano su questo telefono (nomi gia' tradotti). */
        val missingPermissions: List<String>,
        /** Auto del garage nel file (senza targa e telaio). */
        val garageCars: Int,
        /** Viaggi del diario nel file. */
        val trips: Int,
        /** Auto con lo storico dei guasti nel file. */
        val faults: Int,
        /** Rifornimenti nel file. */
        val refuels: Int,
        internal val keptWidgets: Set<Int>,
    )

    // ---- salvataggio ----

    /** Nomi dei file di preferenze dell'app ("openbox", "openbox_autostart", ...). */
    private fun prefsNames(context: Context): List<String> {
        val dir = File(context.applicationInfo.dataDir, "shared_prefs")
        val found = dir.listFiles()?.map { it.name }.orEmpty()
            .filter { it.endsWith(".xml") }.map { it.removeSuffix(".xml") }
            .filter { isOurPrefs(it) }
        return (found + LauncherPrefs.PREFS).distinct().sorted()
    }

    private fun isOurPrefs(name: String) = name.startsWith(PREFS_PREFIX) && NAME_RE.matches(name)

    internal fun encode(v: Any?): JSONObject? = when (v) {
        is String -> JSONObject().put("type", "string").put("value", v)
        is Int -> JSONObject().put("type", "int").put("value", v)
        is Long -> JSONObject().put("type", "long").put("value", v)
        is Float -> JSONObject().put("type", "float").put("value", v.toDouble())
        is Boolean -> JSONObject().put("type", "boolean").put("value", v)
        is Set<*> -> JSONObject().put("type", "set").put("value", JSONArray(v.map { it.toString() }.sorted()))
        else -> null
    }

    fun suggestedFileName(): String =
        "OpenBoxAuto-" + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date()) + ".zip"

    /** Il garage senza targa e telaio; null se illeggibile (allora resta fuori). */
    private fun garageWithoutPrivate(raw: String): String? = runCatching {
        val a = JSONArray(raw)
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { car -> GARAGE_PRIVATE_FIELDS.forEach { car.remove(it) } }
        a.toString()
    }.getOrNull()

    private fun garageHasPrivate(raw: String?): Boolean = raw != null && runCatching {
        val a = JSONArray(raw)
        (0 until a.length()).any { i -> GARAGE_PRIVATE_FIELDS.any { a.optJSONObject(i)?.optString(it).isNullOrBlank().not() } }
    }.getOrDefault(false)

    /** Ci sono indirizzi delle destinazioni da chiedere se includere. */
    fun hasAddresses(context: Context): Boolean =
        DEST_ADDRESS_KEYS.any { !LauncherPrefs.prefs(context).getString(it, null).isNullOrBlank() }

    /**
     * Scrive il file. [addresses] = includere gli indirizzi delle destinazioni (casella del
     * salvataggio), [trips] i viaggi del diario da mettere nel file e [places] anche i loro luoghi,
     * [faults] gli storici dei guasti e [refuels] i rifornimenti, per id dell'auto; [log] = scriverlo nel registro;
     * targa e telaio del garage restano fuori sempre.
     */
    fun export(context: Context, out: OutputStream, addresses: Boolean = true,
               trips: List<TripRecord> = emptyList(), places: Boolean = false, faults: Map<String, FaultLog> = emptyMap(),
               refuels: Map<String, List<Refuel>> = emptyMap(), log: Boolean = true): ExportResult {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("created", iso.format(Date()))
            .put("dest_addresses", addresses)

        val main = LauncherPrefs.PREFS
        val sounds = dev.openboxauto.car.KittSfx.Slot.entries
            .filter { dev.openboxauto.car.KittSfx.soundFile(context, it).length() > 0 }.map { it.key }
        var settings = 0
        var garagePrivate = false
        val prefs = JSONObject()
        for (name in prefsNames(context)) {
            val o = JSONObject()
            context.getSharedPreferences(name, Context.MODE_PRIVATE).all.toSortedMap().forEach { (k, v) ->
                if (isState(name, k)) return@forEach
                var value = v
                if (name == main) {
                    if (k in DEST_ADDRESS_KEYS && !addresses) return@forEach
                    if (k.startsWith(KITT_NAME_PREFIX) && k.removePrefix(KITT_NAME_PREFIX) !in sounds) return@forEach
                    if (k == Garage.KEY_CARS && v is String) {
                        garagePrivate = garageHasPrivate(v)
                        value = garageWithoutPrivate(v) ?: return@forEach
                    }
                }
                encode(value)?.let { o.put(k, it); settings++ }
            }
            if (o.length() > 0) prefs.put(name, o)
        }
        root.put("prefs", prefs)

        // Widget Android: solo per riconoscerli al ripristino e per dire quali riaggiungere.
        val widgets = JSONArray()
        val widgetNames = mutableListOf<String>()
        WidgetPrefs.allAndroidIds(context).sorted().forEach { id ->
            val info = CarWidgetHost.info(context, id) ?: return@forEach
            val label = CarWidgetHost.describe(context, info)
            widgetNames += label
            widgets.put(JSONObject().put("id", id).put("provider", info.provider.flattenToString()).put("label", label))
        }
        root.put("android_widgets", widgets)

        // Immagini di sfondo: quella scelta per prima, poi le altre finche' c'e' posto.
        val bg = CarTheme.background(context)
        val selected = if (bg.startsWith("img:")) bg.removePrefix("img:") else null
        val names = CarTheme.images(context).sortedBy { if (it == selected) 0 else 1 }
        val included = mutableListOf<String>()
        var skipped = 0
        var total = 0L
        for (n in names) {
            if (!NAME_RE.matches(n)) continue
            val len = CarTheme.imageFileOf(context, n).length()
            if (len <= 0) continue
            if (total + len > MAX_IMAGES_BYTES) { skipped++; continue }
            total += len
            included += n
        }
        root.put("images", JSONArray(included))
        root.put("images_skipped", skipped)
        // Suoni K.I.T.T. scelti dall'utente, nello stesso limite delle immagini.
        val soundFiles = mutableListOf<String>()
        for (key in sounds) {
            val slot = dev.openboxauto.car.KittSfx.Slot.entries.first { it.key == key }
            val len = dev.openboxauto.car.KittSfx.soundFile(context, slot).length()
            if (total + len > MAX_IMAGES_BYTES) { skipped++; continue }
            total += len
            soundFiles += key
        }
        root.put("kitt_sounds", JSONArray(soundFiles))
        root.put("trips", trips.size)
        root.put("faults", faults.size)
        root.put("refuels", refuels.values.sumOf { it.size })

        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(JSON_ENTRY))
            zip.write(root.toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            if (trips.isNotEmpty()) {
                zip.putNextEntry(ZipEntry(TRIPS_ENTRY))
                zip.write(TripStore.toJson(trips, places).toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            if (faults.isNotEmpty()) {
                zip.putNextEntry(ZipEntry(FAULTS_ENTRY))
                zip.write(JSONObject().apply { faults.forEach { (id, l) -> put(id, l.toJson()) } }.toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            if (refuels.isNotEmpty()) {
                zip.putNextEntry(ZipEntry(REFUELS_ENTRY))
                zip.write(JSONObject().apply { refuels.forEach { (id, l) -> put(id, Refuel.listToJson(l)) } }.toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            for (n in included) {
                zip.putNextEntry(ZipEntry("$IMAGE_DIR$n.jpg"))
                CarTheme.imageFileOf(context, n).inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            for (key in soundFiles) {
                val slot = dev.openboxauto.car.KittSfx.Slot.entries.first { it.key == key }
                zip.putNextEntry(ZipEntry("$SOUND_DIR$key"))
                dev.openboxauto.car.KittSfx.soundFile(context, slot).inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        if (log) Diag.log("Backup salvato: $settings impostazioni, ${included.size} immagini, ${soundFiles.size} suoni, ${trips.size} viaggi" +
            (if (skipped > 0) ", $skipped file esclusi" else "") +
            (if (!addresses) ", senza indirizzi" else "") +
            (if (widgetNames.isNotEmpty()) ", ${widgetNames.size} widget Android da riaggiungere" else ""))
        return ExportResult(settings, included.size, skipped, widgetNames, soundFiles.size, addresses, garagePrivate,
            trips.size, places, faults.size, refuels.values.sumOf { it.size })
    }

    // ---- lettura ----

    private fun readLimited(input: InputStream, budget: LongArray): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            budget[0] -= n
            if (budget[0] < 0) throw BadFile(tr(R.string.backup_err_too_big))
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** Voce che non si usa: si salta, ma quello che contiene conta nel limite. */
    private fun skipLimited(input: InputStream, budget: LongArray) {
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) return
            budget[0] -= n
            if (budget[0] < 0) throw BadFile(tr(R.string.backup_err_too_big))
        }
    }

    /** Legge e controlla il file (zip, o il solo JSON estratto). */
    fun read(input: InputStream): Parsed {
        val budget = longArrayOf(MAX_READ_BYTES)
        val stream = BufferedInputStream(input)
        stream.mark(4)
        val b0 = stream.read()
        val b1 = stream.read()
        stream.reset()
        var text: String? = null
        val images = mutableMapOf<String, ByteArray>()
        val sounds = mutableMapOf<String, ByteArray>()
        var trips: List<TripRecord>? = null
        var faults: Map<String, FaultLog>? = null
        var refuels: Map<String, List<Refuel>>? = null
        val slots = dev.openboxauto.car.KittSfx.Slot.entries.map { it.key }.toSet()
        val isZip = b0 == 'P'.code && b1 == 'K'.code
        if (isZip) {
            val zip = ZipInputStream(stream)
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory) continue
                when {
                    e.name == JSON_ENTRY -> text = String(readLimited(zip, budget), Charsets.UTF_8)
                    e.name == TRIPS_ENTRY -> trips = String(readLimited(zip, budget), Charsets.UTF_8).let { raw ->
                        runCatching { TripStore.fromJson(JSONArray(raw)) }.onFailure { Diag.error("diario nel backup", it) }.getOrNull()
                    }
                    e.name == FAULTS_ENTRY -> faults = String(readLimited(zip, budget), Charsets.UTF_8).let { raw ->
                        runCatching {
                            JSONObject(raw).let { o -> o.keys().asSequence().mapNotNull { id -> o.optJSONObject(id)?.let { id to FaultLog.fromJson(it) } }.toMap() }
                        }.onFailure { Diag.error("storico dei guasti nel backup", it) }.getOrNull()
                    }
                    e.name == REFUELS_ENTRY -> refuels = String(readLimited(zip, budget), Charsets.UTF_8).let { raw ->
                        runCatching {
                            JSONObject(raw).let { o -> o.keys().asSequence().mapNotNull { id -> o.optJSONArray(id)?.let { id to Refuel.listFromJson(it) } }.toMap() }
                        }.onFailure { Diag.error("rifornimenti nel backup", it) }.getOrNull()
                    }
                    e.name.startsWith(IMAGE_DIR) && e.name.endsWith(".jpg") -> {
                        val n = e.name.removePrefix(IMAGE_DIR).removeSuffix(".jpg")
                        if (NAME_RE.matches(n)) images[n] = readLimited(zip, budget)
                    }
                    e.name.startsWith(SOUND_DIR) && e.name.removePrefix(SOUND_DIR) in slots ->
                        sounds[e.name.removePrefix(SOUND_DIR)] = readLimited(zip, budget)
                    else -> skipLimited(zip, budget)
                }
            }
        } else {
            text = String(readLimited(stream, budget), Charsets.UTF_8).trimStart('﻿', ' ', '\n', '\r', '\t')
        }
        val json = text?.takeIf { it.startsWith("{") }?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?: throw BadFile(tr(R.string.backup_err_not_backup))
        if (json.optString("format") != FORMAT || json.optJSONObject("prefs") == null) {
            throw BadFile(tr(R.string.backup_err_not_backup))
        }
        val version = json.optInt("version", 0)
        if (version > VERSION) throw BadFile(tr(R.string.backup_err_newer, json.optString("app_version", "?")))
        if (version < 1) throw BadFile(tr(R.string.backup_err_not_backup))
        // Zip tagliato fra un file e l'altro: si leggerebbe lo stesso, senza dire cosa manca.
        fun listed(key: String) = json.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        if (isZip && (listed("images").any { NAME_RE.matches(it) && it !in images } || listed("kitt_sounds").any { it in slots && it !in sounds } ||
                (json.optInt("trips") > 0 && trips == null) || (json.optInt("faults") > 0 && faults == null) ||
                (json.optInt("refuels") > 0 && refuels == null))) {
            throw BadFile(tr(R.string.backup_err_incomplete))
        }
        return Parsed(json, images, sounds, trips.orEmpty(), faults.orEmpty(), refuels.orEmpty())
    }

    // ---- riepilogo ----

    private fun saved(p: Parsed, file: String, key: String): JSONObject? =
        p.json.getJSONObject("prefs").optJSONObject(file)?.optJSONObject(key)

    private fun savedString(p: Parsed, file: String, key: String): String? =
        saved(p, file, key)?.takeIf { it.optString("type") == "string" }?.optString("value")

    private fun cards(value: String?): List<String> =
        value.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }

    private fun apps(value: String?): List<String> = value.orEmpty().split("\n").filter { it.isNotBlank() }

    private fun pkg(component: String) = component.substringBefore('/')

    fun plan(context: Context, p: Parsed): Plan {
        val main = LauncherPrefs.PREFS
        // Widget Android: si tiene un id solo se qui e' ancora legato allo stesso provider.
        val savedWidgets = p.json.optJSONArray("android_widgets") ?: JSONArray()
        val kept = mutableSetOf<Int>()
        val toAdd = mutableListOf<String>()
        for (i in 0 until savedWidgets.length()) {
            val w = savedWidgets.optJSONObject(i) ?: continue
            val id = w.optInt("id", -1)
            val here = if (id > 0) CarWidgetHost.info(context, id) else null
            if (here != null && here.provider.flattenToString() == w.optString("provider")) kept += id
            else toAdd += w.optString("label").ifBlank { w.optString("provider").substringBefore('/') }
        }

        val favorites = apps(savedString(p, main, "favorites"))
        val autostart = AUTOSTART_APP_KEYS.filter { it == "left" || it == "right" }
            .mapNotNull { savedString(p, AUTOSTART_PREFS, it) }
        val otherCars = p.json.getJSONObject("prefs").optJSONObject(main)?.keys()?.asSequence().orEmpty()
            .filter { it.startsWith(CarScreens.PREFIX) }.mapNotNull { savedString(p, main, it) }
            .flatMap { apps(CarScreens.textIn(it, LauncherPrefs.KEY_FAV)) }.toList()
        val missing = (favorites + autostart + otherCars).filterNot { AutoStartPrefs.isInstalled(context, it) }
            .map { pkg(it) }.distinct()

        val bg = savedString(p, main, "car_bg")
        val bgLost = bg != null && bg.startsWith("img:") && bg.removePrefix("img:").let { n ->
            n !in p.images && !CarTheme.imageFileOf(context, n).isFile
        }

        val prefs = p.json.getJSONObject("prefs")
        var settings = 0
        prefs.keys().forEach { settings += prefs.optJSONObject(it)?.length() ?: 0 }
        fun cardCount(key: String, default: Int) =
            savedString(p, main, key)?.let { v -> cards(v).count { WidgetPrefs.androidId(it).let { id -> id == null || id in kept } } } ?: default

        // Permessi e accessi che qui mancano: quelli che servono a tutte le schede, piu' il
        // calendario se il file accende la scheda Agenda.
        val calendarCard = listOf(WidgetPrefs.KEY_ENABLED, WidgetPrefs.PHONE_PREFIX + WidgetPrefs.KEY_ENABLED)
            .any { "calendar" in cards(savedString(p, main, it)) }
        val missingPermissions = buildList {
            if (!SetupChecks.serviceReady() && !(dev.openboxauto.adb.ServiceStarter.supported && SetupChecks.servicePaired(context))) {
                add(tr(if (dev.openboxauto.adb.ServiceStarter.supported) R.string.guide_service_pair_title else R.string.guide_service_pc_title))
            }
            if (!SetupChecks.location(context)) add(tr(R.string.guide_perm_location_title))
            if (!SetupChecks.microphone(context)) add(tr(R.string.guide_perm_mic_title))
            if (!SetupChecks.notifications(context)) add(tr(R.string.guide_perm_notif_title))
            if (!SetupChecks.appNotifications(context)) add(tr(R.string.backup_perm_app_notifications))
            if (calendarCard && !SetupChecks.calendar(context)) add(tr(R.string.backup_perm_calendar))
        }
        val destinations = if (p.addresses) {
            DEST_ADDRESS_KEYS.count { !savedString(p, main, it).isNullOrBlank() }
        } else {
            DEST_ADDRESS_KEYS.count { !LauncherPrefs.prefs(context).getString(it, null).isNullOrBlank() }
        }

        return Plan(
            parsed = p,
            created = p.json.optString("created").takeIf { it.isNotBlank() }?.let { s ->
                runCatching {
                    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s)
                }.getOrNull()
            },
            appVersion = p.json.optString("app_version", "?"),
            settings = settings,
            carCards = cardCount(WidgetPrefs.KEY_ENABLED, WidgetPrefs.all.size),
            phoneCards = cardCount(WidgetPrefs.PHONE_PREFIX + WidgetPrefs.KEY_ENABLED, -1),
            favorites = favorites.count { AutoStartPrefs.isInstalled(context, it) },
            destinations = destinations,
            images = p.images.size,
            missingApps = missing,
            widgetsToAdd = toAdd,
            backgroundLost = bgLost,
            sounds = p.sounds.size,
            addressesKept = !p.addresses,
            missingPermissions = missingPermissions,
            garageCars = runCatching { JSONArray(savedString(p, main, Garage.KEY_CARS) ?: "[]").length() }.getOrDefault(0),
            trips = p.trips.size,
            faults = p.faults.size,
            refuels = p.refuels.values.sumOf { it.size },
            keptWidgets = kept,
        )
    }

    /**
     * Chiavi di questo telefono che il ripristino lascia come sono: lo stato, gli indirizzi se
     * il file non li ha, il nome di un suono K.I.T.T. che il file non porta (il file del suono
     * qui resta, e con lui il suo nome), i chilometri delle auto di cui il file non parla.
     */
    private fun keepLocal(file: String, key: String, p: Parsed): Boolean = isState(file, key) ||
        (file == LauncherPrefs.PREFS && key in DEST_ADDRESS_KEYS && !p.addresses) ||
        (file == LauncherPrefs.PREFS && CarKm.isReading(key) && saved(p, file, key) == null) ||
        (file == LauncherPrefs.PREFS && key.startsWith(KITT_NAME_PREFIX) && key.removePrefix(KITT_NAME_PREFIX) !in p.sounds)

    /**
     * Il garage del file con targa e telaio di questo telefono, per le auto con lo stesso id
     * (ripristino sullo stesso telefono, o su uno a cui il garage era gia' stato copiato).
     */
    private fun garageWithLocalPrivate(context: Context, raw: String): String = runCatching {
        val local = LauncherPrefs.prefs(context).getString(Garage.KEY_CARS, null)?.let { JSONArray(it) } ?: JSONArray()
        val byId = (0 until local.length()).mapNotNull { local.optJSONObject(it) }.associateBy { it.optString("id") }
        val a = JSONArray(raw)
        for (i in 0 until a.length()) {
            val car = a.optJSONObject(i) ?: continue
            val here = byId[car.optString("id")] ?: continue
            GARAGE_PRIVATE_FIELDS.forEach { f ->
                if (car.optString(f).isBlank() && here.optString(f).isNotBlank()) car.put(f, here.optString(f))
            }
        }
        a.toString()
    }.getOrDefault(raw)

    // ---- ripristino ----

    /** Valore da scrivere per una chiave salvata, corretto per questo telefono; null = non scriverla. */
    private fun adjust(context: Context, file: String, key: String, o: JSONObject, plan: Plan): JSONObject? {
        if (o.optString("type") != "string") {
            if (file == LauncherPrefs.PREFS && key.startsWith(WidgetPrefs.KEY_SIZE)) {
                return o.takeIf { key.removePrefix(WidgetPrefs.KEY_SIZE).toIntOrNull() in plan.keptWidgets }
            }
            return o
        }
        val v = o.optString("value")
        fun str(s: String) = JSONObject().put("type", "string").put("value", s)
        return when {
            file == LauncherPrefs.PREFS && key in CARD_LIST_KEYS ->
                str(cards(v).filter { WidgetPrefs.androidId(it).let { id -> id == null || id in plan.keptWidgets } }.joinToString(","))
            file == LauncherPrefs.PREFS && key.startsWith(WidgetPrefs.KEY_SIZE) ->
                o.takeIf { key.removePrefix(WidgetPrefs.KEY_SIZE).toIntOrNull() in plan.keptWidgets }
            file == LauncherPrefs.PREFS && key in APP_LIST_KEYS ->
                str(apps(v).filter { AutoStartPrefs.isInstalled(context, it) }.joinToString("\n"))
            file == LauncherPrefs.PREFS && key == "car_bg" && plan.backgroundLost -> null
            file == LauncherPrefs.PREFS && key == Garage.KEY_CARS -> str(garageWithLocalPrivate(context, v))
            // Schermata di un'auto non in uso: dentro ci sono le stesse chiavi, con le stesse correzioni.
            file == LauncherPrefs.PREFS && key.startsWith(CarScreens.PREFIX) -> CarScreens.adjusted(v) { k, o1 ->
                val bg = if (k == CarTheme.KEY_BG) o1.optString("value") else ""
                if (k == CarTheme.KEY_BG) o1.takeIf { !bg.startsWith("img:") || CarTheme.imageFileOf(context, bg.removePrefix("img:")).isFile }
                else adjust(context, file, k, o1, plan)
            }?.let(::str)
            file == AUTOSTART_PREFS && key in AUTOSTART_APP_KEYS ->
                o.takeIf { AutoStartPrefs.isInstalled(context, v) }
            else -> o
        }
    }

    /**
     * Il tipo e' quello che la chiave ha gia' su questo telefono (se c'e'). Con un altro tipo
     * l'app si chiuderebbe leggendola, a ogni avvio: meglio il valore predefinito.
     */
    internal fun sameType(here: Any?, o: JSONObject): Boolean = when (here) {
        null -> true
        is String -> "string"
        is Int -> "int"
        is Long -> "long"
        is Float -> "float"
        is Boolean -> "boolean"
        is Set<*> -> "set"
        else -> null
    }.let { it == true || it == o.optString("type") }

    internal fun put(e: SharedPreferences.Editor, key: String, o: JSONObject) {
        when (o.optString("type")) {
            "string" -> e.putString(key, o.optString("value"))
            "int" -> e.putInt(key, o.optInt("value"))
            "long" -> e.putLong(key, o.optLong("value"))
            "float" -> e.putFloat(key, o.optDouble("value").toFloat())
            "boolean" -> e.putBoolean(key, o.optBoolean("value"))
            "set" -> o.optJSONArray("value")?.let { a -> e.putStringSet(key, (0 until a.length()).map { a.optString(it) }.toSet()) }
        }
    }

    /**
     * Applica il ripristino. I file di preferenze presenti nel backup si sostituiscono per intero
     * (tranne lo stato, [isState]); quelli che il backup non ha restano come sono.
     */
    fun apply(context: Context, plan: Plan) {
        val p = plan.parsed
        // Prima le immagini, cosi' lo sfondo scelto le trova gia' al suo posto.
        for ((name, bytes) in p.images) {
            val file = CarTheme.imageFileOf(context, name)
            val tmp = File(file.path + ".tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(file)) { tmp.delete(); Diag.log("Ripristino: immagine $name non scritta") }
        }
        for ((key, bytes) in p.sounds) {
            val slot = dev.openboxauto.car.KittSfx.Slot.entries.firstOrNull { it.key == key } ?: continue
            val file = dev.openboxauto.car.KittSfx.soundFile(context, slot)
            val tmp = File(file.path + ".tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(file)) { tmp.delete(); Diag.log("Ripristino: suono $key non scritto") }
        }

        val prefs = p.json.getJSONObject("prefs")
        prefs.keys().forEach { name ->
            if (!isOurPrefs(name)) return@forEach
            val saved = prefs.optJSONObject(name) ?: return@forEach
            val sp = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val e = sp.edit()
            val here = sp.all
            here.keys.filter { !keepLocal(name, it, p) }.forEach { e.remove(it) }
            saved.keys().forEach { k ->
                if (keepLocal(name, k, p)) return@forEach
                val v = saved.optJSONObject(k) ?: return@forEach
                if (!sameType(here[k], v)) { Diag.log("Ripristino: $k saltata, tipo ${v.optString("type")} sbagliato"); return@forEach }
                // Chilometri dell'auto: la lettura piu' recente fra quella di qui e quella del file.
                val value = if (name == LauncherPrefs.PREFS && CarKm.isReading(k)) CarKm.newest(here[k] as? String, v.optString("value"))
                    ?.let { JSONObject().put("type", "string").put("value", it) } else adjust(context, name, k, v, plan)
                value?.let { put(e, k, it) }
            }
            e.commit()
        }
        SetupProfiles.forget(context)
        CarTheme.imagesReplaced(context)
        val trips = if (p.trips.isEmpty()) 0 else TripLog.restore(context, p.trips)
        val faults = if (p.faults.isEmpty()) 0 else FaultHistory.restore(context, p.faults) // dopo il garage: vale per le sue auto
        val refuels = Refuels.restore(context, p.refuels) // dopo i viaggi: rifa' anche la correzione della stima

        // Widget Android di questo telefono che il ripristino ha tolto dalle schermate: si liberano.
        CarScreens.freeWidgets(context)

        Diag.log("Backup ripristinato (app ${plan.appVersion}): ${plan.settings} impostazioni, ${plan.images} immagini, $trips viaggi aggiunti, guasti di $faults auto, $refuels rifornimenti" +
            (if (plan.missingApps.isNotEmpty()) ", app saltate: ${plan.missingApps.joinToString()}" else "") +
            (if (plan.widgetsToAdd.isNotEmpty()) ", widget Android da riaggiungere: ${plan.widgetsToAdd.size}" else ""))
    }
}
