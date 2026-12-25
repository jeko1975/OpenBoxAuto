package dev.openboxauto

import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import dev.openboxauto.obd.FaultHistory
import java.text.DateFormat

/**
 * Sezione "Backup" della configurazione: salva le impostazioni in un file scelto dall'utente
 * e le ripristina da un file ([Backup]). Va creata come proprieta' dell'Activity, perche' i
 * selettori di file (Storage Access Framework) si registrano prima di onStart.
 */
class BackupUi(private val activity: ComponentActivity, private val onRestored: () -> Unit) {

    /** Le copie periodiche, nella stessa sezione. */
    val auto = AutoBackupUi(activity, ::load)

    /** Casella del salvataggio: indirizzi delle destinazioni nel file. */
    private var withAddresses = true
    /** Caselle del diario dei viaggi: i viaggi, e a parte i luoghi di partenza e arrivo. */
    private var withTrips = true
    private var withPlaces = false
    private var withFaults = true
    private var withRefuels = true

    private val createDoc = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) export(uri)
    }

    private val openDoc = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) load(uri)
    }

    private fun s(id: Int, vararg args: Any) = activity.getString(id, *args)

    fun addSection(page: LinearLayout) {
        val card = PhoneUi.section(activity, s(R.string.backup_section))
        PhoneUi.row(card, R.drawable.ic_backup, PhoneUi.BLUE, s(R.string.backup_export_title), s(R.string.backup_export_sub)) {
            askAddressesThenSave()
        }
        importRow(card)
        PhoneUi.addSection(page, card)
        auto.addSection(page)
    }

    /** Configurazione guidata: chi ha gia' una configurazione salvata la ripristina qui, prima di rifare tutto a mano. */
    fun addRestoreSection(page: LinearLayout) {
        val card = PhoneUi.section(activity, s(R.string.autobackup_guide_section))
        auto.restoreRow(card)
        importRow(card)
        PhoneUi.addSection(page, card)
    }

    private fun importRow(card: LinearLayout) {
        PhoneUi.row(card, R.drawable.ic_restore, PhoneUi.BLUE, s(R.string.backup_import_title), s(R.string.backup_import_sub)) {
            // Tutti i tipi: secondo l'app dei file uno zip puo' risultare anche octet-stream.
            runCatching { openDoc.launch(arrayOf("*/*")) }.onFailure { noPicker(it) }
        }
    }

    private fun noPicker(t: Throwable) {
        Diag.error("selettore dei file", t)
        Toast.makeText(activity, s(R.string.backup_err_no_picker), Toast.LENGTH_LONG).show()
    }

    private fun alive() = !activity.isFinishing && !activity.isDestroyed

    private fun fileName(uri: Uri): String = runCatching {
        activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()

    // ---- salvataggio ----

    /**
     * Con indirizzi delle destinazioni o viaggi salvati, prima del selettore le caselle per
     * lasciarli fuori: il file si puo' condividere senza dire dove abita l'utente ne' quando
     * guida. I luoghi dei viaggi hanno una casella loro, spenta.
     */
    private fun askAddressesThenSave() {
        fun pick() = runCatching { createDoc.launch(Backup.suggestedFileName()) }.onFailure { noPicker(it) }
        withAddresses = true; withTrips = true; withPlaces = false; withFaults = true; withRefuels = true
        val store = TripLog.store(activity)
        val boxes = listOfNotNull(
            Triple(R.string.backup_include_addresses, true) { on: Boolean -> withAddresses = on }.takeIf { Backup.hasAddresses(activity) },
            Triple(R.string.triplog_backup_include, true) { on: Boolean -> withTrips = on }.takeIf { store.trips().isNotEmpty() },
            Triple(R.string.triplog_backup_places, false) { on: Boolean -> withPlaces = on }.takeIf { store.hasPlaces() },
            Triple(R.string.fh_backup_include, true) { on: Boolean -> withFaults = on }.takeIf { FaultHistory.any(activity) },
            Triple(R.string.refuel_backup_include, true) { on: Boolean -> withRefuels = on }.takeIf { Refuels.any(activity) },
        )
        if (boxes.isEmpty()) { pick(); return }
        val checked = BooleanArray(boxes.size) { boxes[it].second }
        AlertDialog.Builder(activity)
            .setTitle(s(R.string.backup_export_title))
            .setMultiChoiceItems(boxes.map { s(it.first) }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton(s(R.string.backup_continue)) { _, _ ->
                boxes.forEachIndexed { i, b -> b.third(checked[i]) }
                pick()
            }
            .setNegativeButton(s(R.string.setup_cancel), null)
            .show()
    }

    /** Salva in [uri] senza selettore (prove di debug, `debug_backup`). */
    fun saveTo(uri: Uri, addresses: Boolean, places: Boolean = false) {
        withAddresses = addresses; withTrips = true; withPlaces = places; withFaults = true; withRefuels = true
        export(uri)
    }

    private fun export(uri: Uri) {
        val app = activity.applicationContext
        val addresses = withAddresses
        val trips = withTrips
        val places = withPlaces
        val faults = withFaults
        val refuels = withRefuels
        Thread {
            val result = runCatching {
                app.contentResolver.openOutputStream(uri)?.use { Backup.export(app, it, addresses, if (trips) TripLog.store(app).trips() else emptyList(), places,
                    if (faults) FaultHistory.all(app) else emptyMap(), if (refuels) Refuels.all(app) else emptyMap()) }
                    ?: error("file non apribile")
            }
            activity.runOnUiThread {
                if (!alive()) return@runOnUiThread
                result.onSuccess { r ->
                    val lines = mutableListOf(
                        s(R.string.backup_done_file, fileName(uri)),
                        s(R.string.backup_count_settings, r.settings),
                        s(R.string.backup_count_images, r.images),
                    )
                    if (r.sounds > 0) lines += s(R.string.backup_count_sounds, r.sounds)
                    if (r.trips > 0) lines += s(R.string.triplog_backup_count, r.trips) +
                        if (!r.places && TripLog.store(app).hasPlaces()) ". " + s(R.string.triplog_backup_no_places) else ""
                    if (r.faults > 0) lines += s(R.string.fh_backup_count, r.faults)
                    if (r.refuels > 0) lines += s(R.string.refuel_backup_count, r.refuels)
                    if (r.imagesSkipped > 0) lines += s(R.string.backup_done_images_skipped, r.imagesSkipped)
                    if (!r.addresses) lines += s(R.string.backup_done_no_addresses)
                    if (r.garagePrivate) lines += s(R.string.backup_done_garage_private)
                    if (r.androidWidgets.isNotEmpty()) lines += s(R.string.backup_done_widgets, r.androidWidgets.joinToString(", "))
                    lines += s(R.string.backup_note_permissions)
                    AlertDialog.Builder(activity)
                        .setTitle(s(R.string.backup_done_title))
                        .setMessage(lines.joinToString("\n\n"))
                        .setPositiveButton(android.R.string.ok, null)
                        .apply { if (uri.scheme == "content") setNeutralButton(s(R.string.backup_share)) { _, _ -> share(uri) } }
                        .show()
                }.onFailure {
                    Diag.error("salvataggio del backup", it)
                    Toast.makeText(activity, s(R.string.backup_err_write, it.message ?: it.javaClass.simpleName), Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    /** Manda il file appena salvato a un'altra app (Quick Share, posta, Drive...). */
    private fun share(uri: Uri) {
        val send = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri) // il permesso di lettura passa anche alla scelta dell'app
        runCatching { activity.startActivity(Intent.createChooser(send, s(R.string.backup_share))) }
            .onFailure { Diag.error("condivisione del backup", it) }
    }

    // ---- ripristino ----

    /**
     * Legge il file, poi riepilogo e conferma (anche dalle prove di debug, `debug_restore`). [after] arriva una volta
     * sola, alla fine: vero se il ripristino e' stato fatto, falso se il file non va o l'utente ha annullato.
     */
    fun load(uri: Uri, after: (Boolean) -> Unit = {}) {
        val app = activity.applicationContext
        Thread {
            val result = runCatching {
                val parsed = app.contentResolver.openInputStream(uri)?.use { Backup.read(it) } ?: error("file non apribile")
                Backup.plan(app, parsed)
            }
            activity.runOnUiThread {
                if (!alive()) return@runOnUiThread
                result.onSuccess { confirm(it, after) }.onFailure {
                    if (it is Backup.BadFile) {
                        Diag.log("Ripristino rifiutato: ${it.message}")
                        AlertDialog.Builder(activity)
                            .setTitle(s(R.string.backup_import_title))
                            .setMessage(it.message)
                            .setPositiveButton(android.R.string.ok, null)
                            .show()
                    } else {
                        Diag.error("lettura del backup", it)
                        Toast.makeText(activity, s(R.string.backup_err_read, it.message ?: it.javaClass.simpleName), Toast.LENGTH_LONG).show()
                    }
                    after(false)
                }
            }
        }.start()
    }

    /** Riepilogo del contenuto e di cio' che non si trasferisce, prima di toccare qualcosa. */
    private fun confirm(plan: Backup.Plan, after: (Boolean) -> Unit) {
        var going = false
        val lines = mutableListOf<String>()
        val date = plan.created?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(it) } ?: "?"
        lines += s(R.string.backup_summary_from, date, plan.appVersion)
        lines += listOfNotNull(
            s(R.string.backup_count_settings, plan.settings),
            s(R.string.backup_count_car_cards, plan.carCards),
            plan.phoneCards.takeIf { it >= 0 }?.let { s(R.string.backup_count_phone_cards, it) },
            s(R.string.backup_count_favorites, plan.favorites),
            s(R.string.backup_count_destinations, plan.destinations),
            s(R.string.backup_count_images, plan.images),
            plan.sounds.takeIf { it > 0 }?.let { s(R.string.backup_count_sounds, it) },
            plan.trips.takeIf { it > 0 }?.let { s(R.string.triplog_backup_count, it) },
            plan.faults.takeIf { it > 0 }?.let { s(R.string.fh_backup_count, it) },
            plan.refuels.takeIf { it > 0 }?.let { s(R.string.refuel_backup_count, it) },
        ).joinToString("\n")
        if (plan.addressesKept) lines += s(R.string.backup_summary_addresses_kept)
        if (plan.missingApps.isNotEmpty()) lines += s(R.string.backup_summary_missing_apps, plan.missingApps.joinToString(", "))
        if (plan.widgetsToAdd.isNotEmpty()) lines += s(R.string.backup_summary_widgets, plan.widgetsToAdd.joinToString(", "))
        if (plan.backgroundLost) lines += s(R.string.backup_summary_background_lost)
        lines += if (plan.missingPermissions.isEmpty()) s(R.string.backup_summary_permissions_ok)
        else s(R.string.backup_summary_permissions, plan.missingPermissions.joinToString(", "))
        if (plan.garageCars > 0) lines += s(R.string.backup_summary_garage_private)
        if (plan.trips > 0) lines += s(R.string.triplog_backup_added)
        if (plan.faults > 0) lines += s(R.string.fh_backup_added)
        if (plan.refuels > 0) lines += s(R.string.refuel_backup_added)
        lines += s(R.string.backup_summary_replace)
        AlertDialog.Builder(activity)
            .setTitle(s(R.string.backup_summary_title))
            .setMessage(lines.joinToString("\n\n"))
            .setPositiveButton(s(R.string.backup_restore)) { _, _ -> going = true; restore(plan, after) }
            .setNegativeButton(s(R.string.setup_cancel), null)
            .setOnDismissListener { if (!going) after(false) }
            .show()
    }

    private fun restore(plan: Backup.Plan, after: (Boolean) -> Unit) {
        val app = activity.applicationContext
        Thread {
            val result = runCatching { Backup.apply(app, plan) }
            activity.runOnUiThread {
                result.onFailure {
                    Diag.error("ripristino del backup", it)
                    if (alive()) Toast.makeText(activity, s(R.string.backup_err_read, it.message ?: it.javaClass.simpleName), Toast.LENGTH_LONG).show()
                }
                if (result.isSuccess) restores++
                if (!alive()) return@runOnUiThread
                if (result.isFailure) { after(false); return@runOnUiThread }
                onRestored() // la pagina si ricostruisce con i valori ripristinati
                val todo = mutableListOf<String>()
                if (plan.widgetsToAdd.isNotEmpty()) todo += s(R.string.backup_summary_widgets, plan.widgetsToAdd.joinToString(", "))
                if (plan.missingApps.isNotEmpty()) todo += s(R.string.backup_summary_missing_apps, plan.missingApps.joinToString(", "))
                if (plan.missingPermissions.isNotEmpty()) todo += s(R.string.backup_summary_permissions, plan.missingPermissions.joinToString(", "))
                if (todo.isEmpty()) {
                    Toast.makeText(activity, s(R.string.backup_restored), Toast.LENGTH_SHORT).show()
                    after(true)
                } else {
                    AlertDialog.Builder(activity)
                        .setTitle(s(R.string.backup_restored))
                        .setMessage(todo.joinToString("\n\n"))
                        .setPositiveButton(android.R.string.ok, null)
                        .setOnDismissListener { after(true) }
                        .show()
                }
            }
        }.start()
    }

    companion object {
        /** Ripristini fatti da quando l'app e' aperta: la pagina che era sotto un'altra sa di doversi ricostruire. */
        var restores = 0
            private set
    }
}
