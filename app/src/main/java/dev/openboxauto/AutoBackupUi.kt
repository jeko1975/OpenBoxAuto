package dev.openboxauto

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import dev.openboxauto.AutoBackupRules.Every
import dev.openboxauto.AutoBackupRules.Problem
import dev.openboxauto.PhoneUi.dp
import java.text.DateFormat
import java.time.ZoneId
import java.util.Date

/**
 * Backup automatico nella sezione Backup: interruttore, cartella, ogni quanto, copie da tenere, che cosa c'e' nel file,
 * ultima copia e «Fai adesso»; e la ricerca delle copie in una cartella, anche dalla configurazione guidata dopo una
 * reinstallazione. Il file scelto lo apre il ripristino di sempre ([BackupUi.load], che alla fine dice se e' stato fatto).
 */
class AutoBackupUi(private val activity: ComponentActivity, private val load: (Uri, (Boolean) -> Unit) -> Unit) {

    /** La parte della pagina che si ridisegna da sola quando lo stato cambia. */
    private var box: LinearLayout? = null
    private var drawn = ""

    /** Cartella per le copie. */
    private val pickFolder = activity.registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) enable(uri, lookForCopies = true) else refresh(force = true)
    }

    /** Cartella in cui cercare le copie da ripristinare: finche' non si accende il backup il permesso non si tiene. */
    private val findFolder = activity.registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) listCopies(uri)
    }

    private fun s(id: Int, vararg args: Any) = activity.getString(id, *args)
    private fun alive() = !activity.isFinishing && !activity.isDestroyed
    private fun toast(text: String) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
    private fun date(t: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(t))

    // ---- pagina ----

    fun addSection(page: LinearLayout) {
        val b = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        page.addView(b)
        box = b
        refresh(force = true)
    }

    /** Dalla pagina aperta, una volta al secondo: ridisegna solo se qualcosa e' cambiato. */
    fun refresh(force: Boolean = false) {
        val b = box ?: return
        val a = activity
        val key = listOf(AutoBackup.on(a), AutoBackup.folderName(a), AutoBackup.every(a), AutoBackup.keep(a), AutoBackup.contents(a),
            AutoBackup.lastCopy(a), AutoBackup.lastCheck(a), AutoBackup.problem(a), AutoBackup.running).joinToString("|")
        if (!force && key == drawn) return
        drawn = key
        b.removeAllViews()
        draw(b)
    }

    private fun draw(b: LinearLayout) {
        val on = AutoBackup.on(activity)
        val card = PhoneUi.section(activity, s(R.string.autobackup_title))
        PhoneUi.switchRow(card, R.drawable.ic_backup, PhoneUi.GREEN, s(R.string.autobackup_title),
            s(if (on) R.string.autobackup_on else R.string.autobackup_off), on, lines = 10) { want ->
            if (want) askEnable { pick() }
            else { AutoBackup.turnOff(activity); toast(s(R.string.autobackup_turned_off)); refresh(force = true) }
        }
        if (on) {
            val problem = AutoBackup.problem(activity)
            PhoneUi.row(card, R.drawable.ic_clock, if (problem != null) PhoneUi.AMBER else PhoneUi.BLUE, s(R.string.autobackup_last), status(),
                PhoneUi.button(activity, s(R.string.autobackup_now), primary = problem != null) { now() }.apply {
                    textSize = 13f
                    setPadding(dp(activity, 14), dp(activity, 8), dp(activity, 14), dp(activity, 8))
                    isEnabled = !AutoBackup.running
                    alpha = if (AutoBackup.running) 0.5f else 1f
                }).subtitle.maxLines = 10
            PhoneUi.row(card, R.drawable.ic_list, PhoneUi.BLUE, s(R.string.autobackup_folder), AutoBackup.folderName(activity)) { pick() }
            PhoneUi.row(card, R.drawable.ic_event, PhoneUi.BLUE, s(R.string.autobackup_every), s(label(AutoBackup.every(activity)))) { chooseEvery() }
            PhoneUi.row(card, R.drawable.ic_settings, PhoneUi.GREY, s(R.string.autobackup_keep), s(R.string.autobackup_keep_sub, AutoBackup.keep(activity))) { chooseKeep() }
            PhoneUi.row(card, R.drawable.ic_settings, PhoneUi.GREY, s(R.string.autobackup_contents), contentsText()) { chooseContents() }.subtitle.maxLines = 10
        }
        restoreRow(card)
        PhoneUi.addSection(b, card)
    }

    /** «Ripristina da una copia automatica», anche nella configurazione guidata. */
    fun restoreRow(card: LinearLayout) {
        PhoneUi.row(card, R.drawable.ic_restore, PhoneUi.BLUE, s(R.string.autobackup_find), s(R.string.autobackup_find_sub)) { find() }
    }

    private fun status(): String {
        val a = activity
        if (AutoBackup.running) return s(R.string.autobackup_running)
        val last = AutoBackup.lastCopy(a)
        val done = if (last > 0) date(last) else s(R.string.autobackup_never)
        AutoBackup.problem(a)?.let { return s(R.string.autobackup_failed, s(text(it)), done) }
        val check = AutoBackup.lastCheck(a)
        return if (last > 0 && check > last) s(R.string.autobackup_unchanged_since, done, date(check)) else done
    }

    private fun label(e: Every) = when (e) {
        Every.DAY -> R.string.autobackup_every_day
        Every.WEEK -> R.string.autobackup_every_week
        Every.MONTH -> R.string.autobackup_every_month
    }

    private fun text(p: Problem) = when (p) {
        Problem.PERMISSION -> R.string.autobackup_err_permission
        Problem.FOLDER -> R.string.autobackup_err_folder
        Problem.SPACE -> R.string.autobackup_err_space
        Problem.CHECK -> R.string.autobackup_err_check
        Problem.WRITE -> R.string.autobackup_err_write
    }

    // ---- caselle ----

    /** Le caselle del backup a mano, tutte: i dati che oggi non ci sono possono arrivare domani. */
    private val boxes = listOf(R.string.backup_include_addresses, R.string.triplog_backup_include, R.string.triplog_backup_places,
        R.string.fh_backup_include, R.string.refuel_backup_include)

    private fun flags(c: AutoBackup.Contents) = booleanArrayOf(c.addresses, c.trips, c.places, c.faults, c.refuels)
    private fun contents(f: BooleanArray) = AutoBackup.Contents(f[0], f[1], f[1] && f[2], f[3], f[4])

    private fun contentsText(): String {
        val f = flags(AutoBackup.contents(activity))
        val short = listOf(R.string.autobackup_c_addresses, R.string.autobackup_c_trips, R.string.autobackup_c_places,
            R.string.autobackup_c_faults, R.string.autobackup_c_refuels)
        return (listOf(s(R.string.autobackup_c_settings)) + short.filterIndexed { i, _ -> f[i] }.map { s(it) }).joinToString(", ")
    }

    /** Testo e caselle insieme: i dialoghi di Android fanno vedere o l'uno o le altre. */
    private fun contentsView(message: String): Pair<ScrollView, () -> AutoBackup.Contents> {
        val now = flags(AutoBackup.contents(activity))
        val col = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 24), dp(activity, 12), dp(activity, 24), 0)
        }
        col.addView(TextView(activity).apply { text = message; textSize = 15f; setPadding(0, 0, 0, dp(activity, 10)) })
        val views = boxes.mapIndexed { i, id ->
            CheckBox(activity).apply { text = s(id); isChecked = now[i]; textSize = 15f }.also { col.addView(it) }
        }
        // I luoghi stanno dentro i viaggi: senza viaggi non ci sono.
        fun places() { views[2].isEnabled = views[1].isChecked }
        views[1].setOnCheckedChangeListener { _, _ -> places() }
        places()
        return ScrollView(activity).apply { addView(col) } to { contents(BooleanArray(boxes.size) { views[it].isChecked }) }
    }

    private fun chooseContents() {
        val (view, chosen) = contentsView(s(R.string.autobackup_never_in))
        AlertDialog.Builder(activity).setTitle(s(R.string.autobackup_contents)).setView(view)
            .setPositiveButton(s(R.string.setup_save)) { _, _ -> AutoBackup.setContents(activity, chosen()); refresh(force = true) }
            .setNegativeButton(s(R.string.setup_cancel), null).show()
    }

    private fun chooseEvery() {
        val all = Every.entries
        AlertDialog.Builder(activity).setTitle(s(R.string.autobackup_every))
            .setSingleChoiceItems(all.map { s(label(it)) }.toTypedArray(), all.indexOf(AutoBackup.every(activity))) { d, i ->
                AutoBackup.setEvery(activity, all[i]); refresh(force = true); d.dismiss()
            }.setNegativeButton(s(R.string.setup_cancel), null).show()
    }

    private fun chooseKeep() {
        val all = AutoBackupRules.KEEP_CHOICES
        AlertDialog.Builder(activity).setTitle(s(R.string.autobackup_keep))
            .setSingleChoiceItems(all.map { it.toString() }.toTypedArray(), all.indexOf(AutoBackup.keep(activity))) { d, i ->
                AutoBackup.setKeep(activity, all[i]); refresh(force = true); d.dismiss()
            }.setNegativeButton(s(R.string.setup_cancel), null).show()
    }

    // ---- accendere ----

    /** Prima di tutto si dice che cosa si salva e dove va; poi [next]. */
    private fun askEnable(next: () -> Unit) {
        val (view, chosen) = contentsView(s(R.string.autobackup_explain) + "\n\n" + s(R.string.autobackup_never_in))
        AlertDialog.Builder(activity).setTitle(s(R.string.autobackup_title)).setView(view)
            .setPositiveButton(s(R.string.backup_continue)) { _, _ -> AutoBackup.setContents(activity, chosen()); next() }
            .setNegativeButton(s(R.string.setup_cancel), null)
            .setOnDismissListener { refresh(force = true) } // annullato: l'interruttore torna spento
            .show()
    }

    private fun pick(launcher: androidx.activity.result.ActivityResultLauncher<Uri?> = pickFolder) {
        runCatching { launcher.launch(AutoBackup.tree(activity)?.let(Uri::parse)) }.onFailure {
            Diag.log("Backup automatico: selettore delle cartelle non disponibile (${it.javaClass.simpleName})")
            toast(s(R.string.backup_err_no_picker))
            refresh(force = true)
        }
    }

    /** Tiene il permesso sulla cartella, prova che ci si possa scrivere e accende. */
    private fun enable(uri: Uri, lookForCopies: Boolean) {
        val app = activity.applicationContext
        val tree = uri.toString()
        val hadIt = SafFolder.held(app, tree)
        Thread {
            val result = runCatching {
                app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                val folder = SafFolder(app, tree)
                folder.check()
                val mine = AutoBackup.copies(app).filter { it.tree == tree }.map { it.id }.toSet()
                folder.name() to (if (lookForCopies) copiesIn(folder).filter { it.first.id !in mine } else emptyList())
            }
            activity.runOnUiThread {
                result.onSuccess { (name, others) ->
                    AutoBackup.turnOn(app, tree, name)
                    if (!alive()) return@onSuccess
                    refresh(force = true)
                    if (others.isEmpty()) now() else offerRestore(tree, others.first())
                }.onFailure {
                    if (!hadIt) AutoBackup.release(app, tree)
                    val p = AutoBackupRules.problemOf(it)
                    Diag.log("Backup automatico: cartella non utilizzabile, ${p.key} (${it.javaClass.simpleName})")
                    if (alive()) { toast(s(R.string.autobackup_err_folder_choice)); refresh(force = true) }
                }
            }
        }.start()
    }

    /** Nella cartella ci sono gia' copie di un'installazione precedente: prima di scriverne altre si offre l'ultima. */
    private fun offerRestore(tree: String, newest: Pair<FolderFile, Long>) {
        var restoring = false
        AlertDialog.Builder(activity).setTitle(s(R.string.autobackup_found_title))
            .setMessage(s(R.string.autobackup_found_text, date(newest.second)))
            .setPositiveButton(s(R.string.backup_restore)) { _, _ ->
                restoring = true
                load(SafFolder(activity, tree).fileUri(newest.first.id)) { now() }
            }
            .setNegativeButton(s(R.string.autobackup_not_now), null)
            .setOnDismissListener { if (!restoring) now() }
            .show()
    }

    private fun now() {
        if (AutoBackup.running) return
        AutoBackup.start(activity, manual = true) { out ->
            if (!alive()) return@start
            refresh(force = true)
            when (out) {
                is AutoBackup.Outcome.Done -> toast(s(R.string.autobackup_done))
                AutoBackup.Outcome.Unchanged -> toast(s(R.string.autobackup_unchanged))
                is AutoBackup.Outcome.Failed -> toast(s(text(out.problem)))
                AutoBackup.Outcome.Skipped -> {}
            }
        }
        refresh(force = true)
    }

    // ---- «Da sistemare» ----

    /** Titolo e spiegazione per «Da sistemare», null se va tutto bene. */
    fun todo(): Pair<String, String>? = AutoBackup.problem(activity)?.let {
        val last = AutoBackup.lastCopy(activity)
        s(R.string.autobackup_todo) to s(R.string.autobackup_failed, s(text(it)), if (last > 0) date(last) else s(R.string.autobackup_never))
    }

    fun fix() {
        val (title, why) = todo() ?: return
        val choose = AutoBackup.problem(activity).let { it == Problem.PERMISSION || it == Problem.FOLDER }
        AlertDialog.Builder(activity).setTitle(title).setMessage(why)
            .setPositiveButton(s(if (choose) R.string.autobackup_choose else R.string.autobackup_now)) { _, _ -> if (choose) pick() else now() }
            .setNeutralButton(s(if (choose) R.string.autobackup_now else R.string.autobackup_choose)) { _, _ -> if (choose) now() else pick() }
            .setNegativeButton(s(R.string.setup_cancel), null).show()
    }

    // ---- cercare una copia da ripristinare ----

    private fun find() {
        val tree = AutoBackup.tree(activity)
        if (tree != null && SafFolder.held(activity, tree)) listCopies(Uri.parse(tree)) else pick(findFolder)
    }

    /** Le copie automatiche nella cartella con la loro data, dalla piu' recente. */
    private fun copiesIn(folder: BackupFolder): List<Pair<FolderFile, Long>> = folder.list().mapNotNull { f ->
        AutoBackupRules.madeAt(f.name)?.let { f to it.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
    }.sortedByDescending { it.second }

    private fun listCopies(uri: Uri) {
        val app = activity.applicationContext
        val tree = uri.toString()
        Thread {
            val result = runCatching {
                if (!SafFolder.held(app, tree)) app.contentResolver.takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                val mine = AutoBackup.copies(app).filter { it.tree == tree }.map { it.id }.toSet()
                copiesIn(SafFolder(app, tree)).take(MAX_LISTED).map { Triple(it.first, it.second, it.first.id in mine) }
            }
            activity.runOnUiThread {
                if (!alive()) return@runOnUiThread
                result.onSuccess { showCopies(tree, it) }.onFailure {
                    Diag.log("Backup automatico: cartella non leggibile (${it.javaClass.simpleName})")
                    dropUnused(tree)
                    toast(s(R.string.autobackup_err_folder_choice))
                }
            }
        }.start()
    }

    private fun showCopies(tree: String, copies: List<Triple<FolderFile, Long, Boolean>>) {
        var chosen = false
        val d = AlertDialog.Builder(activity)
            .setTitle(s(if (copies.isEmpty()) R.string.autobackup_none_title else R.string.autobackup_pick_title))
            .setNeutralButton(s(R.string.autobackup_other_folder)) { _, _ -> pick(findFolder) }
            .setNegativeButton(s(R.string.setup_cancel), null)
            .setOnDismissListener { if (!chosen) dropUnused(tree) }
        if (copies.isEmpty()) d.setMessage(s(R.string.autobackup_none_text))
        else d.setItems(copies.mapIndexed { i, (_, at, mine) ->
            listOfNotNull(date(at), s(R.string.autobackup_newest).takeIf { i == 0 }, s(R.string.autobackup_other_install).takeIf { !mine }).joinToString(" · ")
        }.toTypedArray()) { _, i ->
            chosen = true
            load(SafFolder(activity, tree).fileUri(copies[i].first.id)) { restored ->
                if (restored && !AutoBackup.on(activity)) offerToContinue(tree) else dropUnused(tree)
            }
        }
        d.show()
    }

    /** Dopo un ripristino col backup automatico spento: continuare nella stessa cartella? */
    private fun offerToContinue(tree: String) {
        if (!alive()) return
        AlertDialog.Builder(activity).setTitle(s(R.string.autobackup_title)).setMessage(s(R.string.autobackup_continue))
            .setPositiveButton(s(R.string.autobackup_turn_on)) { _, _ -> askEnable { enable(Uri.parse(tree), lookForCopies = false) } }
            .setNegativeButton(s(R.string.autobackup_not_now)) { _, _ -> dropUnused(tree) }
            .show()
    }

    /** Il permesso su una cartella guardata soltanto non si tiene. */
    private fun dropUnused(tree: String) {
        if (AutoBackup.tree(activity) != tree) AutoBackup.release(activity, tree)
    }

    private companion object { const val MAX_LISTED = 30 }
}
