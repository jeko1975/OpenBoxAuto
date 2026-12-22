package dev.openboxauto

import android.content.Context
import android.content.SharedPreferences
import dev.openboxauto.car.CarTheme
import dev.openboxauto.car.CarWidgetHost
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
 * reinstallare (sezione "Backup" della configurazione, [BackupUi]).
 *
 * Il file e' uno zip con:
 * - "openboxauto-backup.json": formato, versione del formato, versione dell'app, data, e tutte
 *   le SharedPreferences "openbox*" con il tipo di ogni valore (cosi' entrano da sole anche le
 *   impostazioni aggiunte in futuro);
 * - "car_bg/<nome>.jpg": le immagini di sfondo della raccolta (fino a [MAX_IMAGES_BYTES]).
 *
 * Non si trasferiscono: gli id dei widget Android (valgono solo nell'host dell'installazione
 * che li ha creati: al ripristino si tengono solo se sono ancora legati allo stesso provider,
 * gli altri vanno riaggiunti), le app non installate (saltate) e i permessi (non sono
 * impostazioni dell'app). Niente di segreto nel file: indirizzi delle destinazioni, app
 * preferite e recenti sono dati dell'utente e servono.
 */
object Backup {

    const val FORMAT = "openboxauto-backup"
    /** Da aumentare solo se cambia la struttura del file; i file piu' nuovi si rifiutano. */
    const val VERSION = 1

    private const val JSON_ENTRY = "openboxauto-backup.json"
    private const val IMAGE_DIR = "car_bg/"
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
            "car_is_night", "car_bg_ver", // giorno/notte riferito dall'auto, versione dello sfondo
            DrivingPrefs.KEY_SIM_KMH, "drive_sim_route", DrivingPrefs.KEY_SIM_MILES, // simulazioni di debug
            "trip_last", // ultimo viaggio (Trip)
            "update_check_last", // ora dell'ultimo controllo degli aggiornamenti
        ),
    )
    private val STATE_PREFIXES = mapOf(
        LauncherPrefs.PREFS to listOf(
            Parking.KEY_PREFIX, // dove e' parcheggiata l'auto
            dev.openboxauto.obd.ObdVehicle.MODELS_PREFIX, // modelli scaricati da vPIC: si richiedono
            GarageReminder.KEY_NOTIFIED, // promemoria delle scadenze gia' mostrati
        ),
    )

    private fun isState(file: String, key: String) =
        key in STATE_KEYS[file].orEmpty() || STATE_PREFIXES[file].orEmpty().any { key.startsWith(it) }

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

    class ExportResult(val settings: Int, val images: Int, val imagesSkipped: Int, val androidWidgets: List<String>)

    /** Contenuto letto e controllato, pronto per il riepilogo. */
    class Parsed internal constructor(internal val json: JSONObject, internal val images: Map<String, ByteArray>)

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

    private fun encode(v: Any?): JSONObject? = when (v) {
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

    fun export(context: Context, out: OutputStream): ExportResult {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("created", iso.format(Date()))

        var settings = 0
        val prefs = JSONObject()
        for (name in prefsNames(context)) {
            val o = JSONObject()
            context.getSharedPreferences(name, Context.MODE_PRIVATE).all.toSortedMap().forEach { (k, v) ->
                if (!isState(name, k)) encode(v)?.let { o.put(k, it); settings++ }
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

        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(JSON_ENTRY))
            zip.write(root.toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            for (n in included) {
                zip.putNextEntry(ZipEntry("$IMAGE_DIR$n.jpg"))
                CarTheme.imageFileOf(context, n).inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        Diag.log("Backup salvato: $settings impostazioni, ${included.size} immagini" +
            (if (skipped > 0) ", $skipped immagini escluse" else "") +
            (if (widgetNames.isNotEmpty()) ", ${widgetNames.size} widget Android da riaggiungere" else ""))
        return ExportResult(settings, included.size, skipped, widgetNames)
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
        if (b0 == 'P'.code && b1 == 'K'.code) {
            val zip = ZipInputStream(stream)
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory) continue
                when {
                    e.name == JSON_ENTRY -> text = String(readLimited(zip, budget), Charsets.UTF_8)
                    e.name.startsWith(IMAGE_DIR) && e.name.endsWith(".jpg") -> {
                        val n = e.name.removePrefix(IMAGE_DIR).removeSuffix(".jpg")
                        if (NAME_RE.matches(n)) images[n] = readLimited(zip, budget)
                    }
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
        return Parsed(json, images)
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
        val missing = (favorites + autostart).filterNot { AutoStartPrefs.isInstalled(context, it) }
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
            destinations = listOf("home", "work", "fav").count { !savedString(p, main, "dest_$it").isNullOrBlank() },
            images = p.images.size,
            missingApps = missing,
            widgetsToAdd = toAdd,
            backgroundLost = bgLost,
            keptWidgets = kept,
        )
    }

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
            file == AUTOSTART_PREFS && key in AUTOSTART_APP_KEYS ->
                o.takeIf { AutoStartPrefs.isInstalled(context, v) }
            else -> o
        }
    }

    private fun put(e: SharedPreferences.Editor, key: String, o: JSONObject) {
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

        val prefs = p.json.getJSONObject("prefs")
        prefs.keys().forEach { name ->
            if (!isOurPrefs(name)) return@forEach
            val saved = prefs.optJSONObject(name) ?: return@forEach
            val sp = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val e = sp.edit()
            sp.all.keys.filter { !isState(name, it) }.forEach { e.remove(it) }
            saved.keys().forEach { k ->
                if (!isState(name, k)) saved.optJSONObject(k)?.let { adjust(context, name, k, it, plan) }?.let { put(e, k, it) }
            }
            e.commit()
        }
        CarTheme.imagesReplaced(context)

        // Widget Android di questo telefono che il ripristino ha tolto dalle schermate: si liberano.
        val known = WidgetPrefs.allAndroidIds(context)
        runCatching {
            val host = CarWidgetHost.host(context)
            host.appWidgetIds.filter { it !in known }.forEach { runCatching { host.deleteAppWidgetId(it) } }
        }

        Diag.log("Backup ripristinato (app ${plan.appVersion}): ${plan.settings} impostazioni, ${plan.images} immagini" +
            (if (plan.missingApps.isNotEmpty()) ", app saltate: ${plan.missingApps.joinToString()}" else "") +
            (if (plan.widgetsToAdd.isNotEmpty()) ", widget Android da riaggiungere: ${plan.widgetsToAdd.size}" else ""))
    }
}
