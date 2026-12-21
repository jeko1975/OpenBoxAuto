package dev.openboxauto

import android.app.AlertDialog
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import java.text.DateFormat

/**
 * Sezione "Backup" della configurazione: salva le impostazioni in un file scelto dall'utente
 * e le ripristina da un file ([Backup]). Va creata come proprieta' dell'Activity, perche' i
 * selettori di file (Storage Access Framework) si registrano prima di onStart.
 */
class BackupUi(private val activity: ComponentActivity, private val onRestored: () -> Unit) {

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
            runCatching { createDoc.launch(Backup.suggestedFileName()) }.onFailure { noPicker(it) }
        }
        PhoneUi.row(card, R.drawable.ic_restore, PhoneUi.BLUE, s(R.string.backup_import_title), s(R.string.backup_import_sub)) {
            // Tutti i tipi: secondo l'app dei file uno zip puo' risultare anche octet-stream.
            runCatching { openDoc.launch(arrayOf("*/*")) }.onFailure { noPicker(it) }
        }
        PhoneUi.addSection(page, card)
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

    private fun export(uri: Uri) {
        val app = activity.applicationContext
        Thread {
            val result = runCatching {
                app.contentResolver.openOutputStream(uri)?.use { Backup.export(app, it) }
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
                    if (r.imagesSkipped > 0) lines += s(R.string.backup_done_images_skipped, r.imagesSkipped)
                    if (r.androidWidgets.isNotEmpty()) lines += s(R.string.backup_done_widgets, r.androidWidgets.joinToString(", "))
                    lines += s(R.string.backup_note_permissions)
                    AlertDialog.Builder(activity)
                        .setTitle(s(R.string.backup_done_title))
                        .setMessage(lines.joinToString("\n\n"))
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                }.onFailure {
                    Diag.error("salvataggio del backup", it)
                    Toast.makeText(activity, s(R.string.backup_err_write, it.message ?: it.javaClass.simpleName), Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    // ---- ripristino ----

    /** Legge il file, poi riepilogo e conferma (anche dalle prove di debug, `debug_restore`). */
    fun load(uri: Uri) {
        val app = activity.applicationContext
        Thread {
            val result = runCatching {
                val parsed = app.contentResolver.openInputStream(uri)?.use { Backup.read(it) } ?: error("file non apribile")
                Backup.plan(app, parsed)
            }
            activity.runOnUiThread {
                if (!alive()) return@runOnUiThread
                result.onSuccess { confirm(it) }.onFailure {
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
                }
            }
        }.start()
    }

    /** Riepilogo del contenuto e di cio' che non si trasferisce, prima di toccare qualcosa. */
    private fun confirm(plan: Backup.Plan) {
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
        ).joinToString("\n")
        if (plan.missingApps.isNotEmpty()) lines += s(R.string.backup_summary_missing_apps, plan.missingApps.joinToString(", "))
        if (plan.widgetsToAdd.isNotEmpty()) lines += s(R.string.backup_summary_widgets, plan.widgetsToAdd.joinToString(", "))
        if (plan.backgroundLost) lines += s(R.string.backup_summary_background_lost)
        lines += s(R.string.backup_note_permissions)
        lines += s(R.string.backup_summary_replace)
        AlertDialog.Builder(activity)
            .setTitle(s(R.string.backup_summary_title))
            .setMessage(lines.joinToString("\n\n"))
            .setPositiveButton(s(R.string.backup_restore)) { _, _ -> restore(plan) }
            .setNegativeButton(s(R.string.setup_cancel), null)
            .show()
    }

    private fun restore(plan: Backup.Plan) {
        val app = activity.applicationContext
        Thread {
            val result = runCatching { Backup.apply(app, plan) }
            activity.runOnUiThread {
                result.onFailure {
                    Diag.error("ripristino del backup", it)
                    if (alive()) Toast.makeText(activity, s(R.string.backup_err_read, it.message ?: it.javaClass.simpleName), Toast.LENGTH_LONG).show()
                }
                if (result.isFailure || !alive()) return@runOnUiThread
                onRestored() // la pagina si ricostruisce con i valori ripristinati
                val todo = mutableListOf<String>()
                if (plan.widgetsToAdd.isNotEmpty()) todo += s(R.string.backup_summary_widgets, plan.widgetsToAdd.joinToString(", "))
                if (plan.missingApps.isNotEmpty()) todo += s(R.string.backup_summary_missing_apps, plan.missingApps.joinToString(", "))
                if (todo.isEmpty()) {
                    Toast.makeText(activity, s(R.string.backup_restored), Toast.LENGTH_SHORT).show()
                } else {
                    AlertDialog.Builder(activity)
                        .setTitle(s(R.string.backup_restored))
                        .setMessage(todo.joinToString("\n\n"))
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                }
            }
        }.start()
    }
}
