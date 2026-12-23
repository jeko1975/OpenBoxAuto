package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdHistory
import dev.openboxauto.obd.ObdPid
import dev.openboxauto.obd.ObdRecCsv
import dev.openboxauto.obd.ObdRecFile
import dev.openboxauto.obd.ObdRecorder
import dev.openboxauto.obd.ZeroTo100Calc
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Registrazioni OBD: avvio e arresto, a ogni viaggio, spazio con la sua regola, elenco. */
class ObdRecordingsActivity : Activity() {

    private lateinit var page: LinearLayout
    private var state: PhoneUi.Row? = null
    private var button: TextView? = null
    private var recording = false
    private var problem = ObdRecorder.Problem.NONE

    private val tick = object : Runnable {
        override fun run() {
            val s = ObdRecorder.status
            // Finita (o cominciata) da sola: cambia anche l'elenco.
            if (s.recording != recording || s.problem != problem) load() else showState()
            page.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = GarageUi.page(this)
    }

    override fun onResume() {
        super.onResume()
        load()
        page.postDelayed(tick, 1000)
    }

    override fun onPause() {
        page.removeCallbacks(tick)
        super.onPause()
    }

    private fun load() {
        val sim = ObdHistory.simulated(this)
        recording = ObdRecorder.active
        problem = ObdRecorder.status.problem
        ObdRecorder.list(this, sim) { list -> runOnUiThread { if (!isDestroyed) build(sim, list) } }
    }

    private fun build(sim: Boolean, list: List<ObdRecorder.Entry>) {
        page.removeAllViews()
        GarageUi.header(page, getString(R.string.rec_title), getString(R.string.rec_hint))
        if (sim) GarageUi.hint(page, getString(R.string.hist_sim))

        val now = PhoneUi.section(this, "")
        state = PhoneUi.row(now, R.drawable.ic_obd, PhoneUi.GREY, "", "")
        PhoneUi.addSection(page, now)
        button = PhoneUi.button(this, "") {
            when {
                ObdRecorder.active -> ObdRecorder.stop()
                !Obd.configured(this) -> Toast.makeText(this, R.string.rec_no_adapter, Toast.LENGTH_LONG).show()
                else -> ObdRecorder.start(this, manual = true)
            }
            load()
        }.also {
            page.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(this@ObdRecordingsActivity, 10) })
        }
        GarageUi.hint(page, getString(R.string.rec_manual_hint))
        showState()

        val opt = PhoneUi.section(this, "")
        PhoneUi.switchRow(opt, R.drawable.ic_trip, PhoneUi.GREEN, getString(R.string.rec_auto), getString(R.string.rec_auto_off),
            ObdRecorder.auto(this), subtitleOn = getString(R.string.rec_auto_on)) { ObdRecorder.setAuto(this, it) }
        val used = HistoryUi.size(this, list.sumOf { it.bytes })
        PhoneUi.row(opt, R.drawable.ic_memory, PhoneUi.BLUE, getString(R.string.rec_limit),
            getString(R.string.rec_limit_value, ObdRecorder.limitMb(this), used)) { chooseLimit() }
        PhoneUi.addSection(page, opt)
        GarageUi.hint(page, getString(R.string.rec_rule, ObdRecorder.limitMb(this)))

        val done = list.filter { !it.open }
        if (done.isEmpty()) {
            GarageUi.hint(page, getString(R.string.rec_none))
            return
        }
        val sec = PhoneUi.section(this, getString(R.string.rec_list))
        val cars = Garage.cars(this)
        for (e in done) {
            val sub = listOfNotNull(
                HistoryUi.duration(this, e.durationMs / 60_000) + " · " + HistoryUi.size(this, e.bytes),
                // Con piu' auto si dice di quale: solo sullo schermo, nel file c'e' l'id del garage.
                cars.firstOrNull { it.id == e.car }?.title(this)?.takeIf { cars.size > 1 },
                e.newCodes.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.rec_new_codes, it, it) },
                getString(R.string.rec_keep).takeIf { e.keep },
            ).joinToString(" · ")
            PhoneUi.row(sec, if (e.keep) R.drawable.ic_star else R.drawable.ic_obd,
                if (e.newCodes > 0) PhoneUi.AMBER else if (e.keep) PhoneUi.GREEN else PhoneUi.BLUE, ObdRecordingActivity.date(e.start), sub) {
                startActivity(Intent(this, ObdRecordingActivity::class.java)
                    .putExtra(ObdRecordingActivity.EXTRA_NAME, e.name).putExtra(ObdRecordingActivity.EXTRA_SIM, sim)
                    .putExtra(ObdRecordingActivity.EXTRA_KEEP, e.keep))
            }
        }
        PhoneUi.addSection(page, sec)
    }

    private fun showState() {
        val s = ObdRecorder.status
        val row = state ?: return
        row.title.text = getString(if (s.recording) R.string.rec_now else R.string.rec_title)
        row.title.visibility = if (s.recording) android.view.View.VISIBLE else android.view.View.GONE
        row.subtitle.visibility = android.view.View.VISIBLE
        row.subtitle.text = when {
            s.recording && s.start == 0L -> getString(R.string.rec_wait)
            s.recording -> getString(R.string.rec_state, HistoryUi.duration(this, (System.currentTimeMillis() - s.start) / 60_000),
                NumberFormat.getIntegerInstance().format(s.values), HistoryUi.size(this, s.bytes))
            s.problem == ObdRecorder.Problem.FULL -> getString(R.string.rec_problem_full)
            s.problem == ObdRecorder.Problem.NO_SPACE -> getString(R.string.rec_problem_space)
            s.problem == ObdRecorder.Problem.WRITE -> getString(R.string.rec_problem_write)
            else -> getString(R.string.rec_row)
        }
        (row.view.getChildAt(0)?.background as? android.graphics.drawable.GradientDrawable)
            ?.setColor(if (s.recording) PhoneUi.CORAL else if (s.problem != ObdRecorder.Problem.NONE) PhoneUi.AMBER else PhoneUi.GREY)
        button?.text = getString(if (s.recording) R.string.rec_stop else R.string.rec_start)
    }

    private fun chooseLimit() {
        val l = ObdRecorder.LIMITS_MB
        AlertDialog.Builder(this)
            .setTitle(R.string.rec_limit)
            .setSingleChoiceItems(l.map { "$it MB" }.toTypedArray(), l.indexOf(ObdRecorder.limitMb(this))) { d, which ->
                d.dismiss()
                ObdRecorder.setLimitMb(this, l[which])
                load()
            }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }
}

/** Una registrazione: grafico dei valori scelti, 0-100, codici guasto, CSV, da tenere, cancella. */
class ObdRecordingActivity : Activity() {

    companion object {
        const val EXTRA_NAME = "name"
        const val EXTRA_SIM = "sim"
        const val EXTRA_KEEP = "keep"
        private const val REQ_CSV = 0x0C5
        private const val MAX_SHOWN = 4
        private const val KEY_SHOWN = "obd_rec_shown"

        fun date(ms: Long): String =
            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
    }

    private lateinit var page: LinearLayout
    private lateinit var name: String
    private var sim = false
    private var keep = false
    private var rec: ObdRecFile.Recording? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = GarageUi.page(this)
        name = intent.getStringExtra(EXTRA_NAME) ?: return finish()
        sim = intent.getBooleanExtra(EXTRA_SIM, false)
        keep = savedInstanceState?.getBoolean(EXTRA_KEEP) ?: intent.getBooleanExtra(EXTRA_KEEP, false)
        ObdRecorder.load(this, sim, name) { r ->
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (r == null || r.series.isEmpty()) {
                    Toast.makeText(this, R.string.rec_unreadable, Toast.LENGTH_LONG).show()
                    finish()
                } else { rec = r; build(r) }
            }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean(EXTRA_KEEP, keep)
    }

    private fun label(pid: Int) = ObdPid.of(pid)?.label ?: "%02X".format(pid)
    private fun value(pid: Int, v: Double) = ObdPid.of(pid)?.let { "${it.format(v)} ${it.unit}".trim() } ?: "$v"
    private fun num(v: Double) = "%.1f".format(Locale.getDefault(), v)
    private fun clock(r: ObdRecFile.Recording, t: Long): String =
        DateTimeFormatter.ofPattern("HH:mm:ss").format(Instant.ofEpochMilli(r.header.start + t).atZone(ZoneId.systemDefault()))

    /** Valori mostrati: gli ultimi scelti, se questa registrazione li ha. */
    private fun shown(r: ObdRecFile.Recording): List<Int> {
        val saved = LauncherPrefs.prefs(this).getString(KEY_SHOWN, null)?.split(",")?.mapNotNull { it.toIntOrNull(16) }
        return (saved ?: listOf(ObdPid.SPEED.pid, ObdPid.RPM.pid)).filter { it in r.series }.take(MAX_SHOWN).ifEmpty { r.series.keys.take(2) }
    }

    private fun build(r: ObdRecFile.Recording) {
        page.removeAllViews()
        GarageUi.header(page, date(r.header.start), listOfNotNull(HistoryUi.duration(this, r.durationMs / 60_000),
            getString(R.string.hist_sim).takeIf { sim }).joinToString("\n"))

        // ---- grafico ----
        val sec = PhoneUi.section(this, getString(R.string.rec_chart))
        val pad = dp(this, 14)
        val legend = HistoryUi.label(this, "").apply { setPadding(pad, pad, pad, dp(this@ObdRecordingActivity, 6)); setLineSpacing(0f, 1.15f) }
        lateinit var chart: RecChartView
        var cursor: Long? = null
        fun showLegend() {
            legend.text = SpannableStringBuilder().apply {
                for ((i, p) in chart.shown.withIndex()) {
                    if (i > 0) append("\n")
                    append("●", ForegroundColorSpan(p.second), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    append(" " + label(p.first) + "  ")
                    val t = cursor
                    val from = length
                    if (t != null) append(chart.valueAt(p.first, t)?.let { value(p.first, it) } ?: "–")
                    else {
                        val v = r.series.getValue(p.first).v
                        val pid = ObdPid.of(p.first)
                        append(getString(R.string.rec_range, pid?.format(v.min()) ?: "${v.min()}", value(p.first, v.max())))
                        setSpan(ForegroundColorSpan(PhoneUi.MUTED), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
                cursor?.let { append("\n" + clock(r, it), ForegroundColorSpan(PhoneUi.MUTED), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            }
        }
        chart = RecChartView(this, r) { t -> cursor = t; showLegend() }
        // Il colore segue il valore finche' resta scelto, anche togliendone un altro.
        fun apply(pids: List<Int>) {
            val kept = chart.shown.filter { it.first in pids }
            val free = (ChartColors.SERIES.toList() - kept.map { it.second }.toSet()).toMutableList()
            chart.shown = pids.map { p -> kept.firstOrNull { it.first == p } ?: (p to free.removeAt(0)) }
            showLegend()
        }
        apply(shown(r))
        sec.addView(legend)
        sec.addView(chart, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 260)))
        PhoneUi.row(sec, R.drawable.ic_list, PhoneUi.BLUE, getString(R.string.rec_choose)) {
            chooseShown(r, chart.shown.map { it.first }) { apply(it) }
        }
        PhoneUi.addSection(page, sec)
        GarageUi.hint(page, getString(R.string.rec_chart_hint))

        // ---- 0-100: solo se nella registrazione c'e' davvero ----
        val runs = ZeroTo100Calc.find(r)
        if (runs.isNotEmpty()) {
            val z = PhoneUi.section(this, getString(R.string.rec_100))
            for (x in runs) PhoneUi.row(z, R.drawable.ic_speed, PhoneUi.LAVENDER, getString(R.string.rec_100_value, num(x.seconds), num(x.error)), clock(r, x.at))
            PhoneUi.addSection(page, z)
            val s = r.series.getValue(ObdPid.SPEED.pid)
            val steps = (1 until s.size).map { s.t[it] - s.t[it - 1] }.sorted()
            GarageUi.hint(page, getString(R.string.rec_100_note, num(steps[steps.size / 2] / 1000.0)))
        }

        // ---- codici ----
        if (r.codes.isNotEmpty()) {
            val c = PhoneUi.section(this, getString(R.string.rec_codes))
            for (e in r.codes) PhoneUi.row(c, R.drawable.ic_obd, if (e.isNew) PhoneUi.CORAL else PhoneUi.GREY, e.code,
                if (e.isNew) getString(R.string.rec_code_new, clock(r, e.t)) else getString(R.string.rec_code_old))
            PhoneUi.addSection(page, c)
        }

        // ---- file ----
        val f = PhoneUi.section(this, "")
        PhoneUi.switchRow(f, R.drawable.ic_star, PhoneUi.GREEN, getString(R.string.rec_keep), getString(R.string.rec_keep_off), keep,
            subtitleOn = getString(R.string.rec_keep_on)) { keep = it; ObdRecorder.setKeep(this, sim, name, it) }
        PhoneUi.row(f, R.drawable.ic_backup, PhoneUi.BLUE, getString(R.string.rec_export), getString(R.string.rec_export_sub)) { export(r) }
        PhoneUi.row(f, R.drawable.ic_power, PhoneUi.CORAL, getString(R.string.rec_delete)) {
            AlertDialog.Builder(this).setMessage(R.string.rec_delete_ask)
                .setPositiveButton(R.string.hist_delete) { _, _ -> ObdRecorder.delete(this, sim, name) { runOnUiThread { finish() } } }
                .setNegativeButton(R.string.obd_cancel, null).show()
        }
        PhoneUi.addSection(page, f)
    }

    private fun chooseShown(r: ObdRecFile.Recording, current: List<Int>, done: (List<Int>) -> Unit) {
        val pids = r.series.keys.toList()
        val checked = BooleanArray(pids.size) { pids[it] in current }
        AlertDialog.Builder(this)
            .setTitle(R.string.rec_choose)
            .setMultiChoiceItems(pids.map { label(it) }.toTypedArray(), checked) { d, i, on ->
                checked[i] = on
                if (checked.count { it } > MAX_SHOWN) {
                    checked[i] = false
                    (d as AlertDialog).listView.setItemChecked(i, false)
                }
            }
            .setPositiveButton(R.string.obd_save) { _, _ ->
                val chosen = pids.filterIndexed { i, _ -> checked[i] }.ifEmpty { return@setPositiveButton }
                LauncherPrefs.prefs(this).edit().putString(KEY_SHOWN, chosen.joinToString(",") { "%02X".format(it) }).apply()
                done(chosen)
            }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }

    // ---- CSV ----

    private fun export(r: ObdRecFile.Recording) {
        val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm").format(Instant.ofEpochMilli(r.header.start).atZone(ZoneId.systemDefault()))
        runCatching {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/csv").putExtra(Intent.EXTRA_TITLE, "openboxauto-obd-$stamp.csv"), REQ_CSV)
        }.onFailure { Diag.error("esportazione CSV", it) }
    }

    @Deprecated("Activity.onActivityResult")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode != REQ_CSV || resultCode != RESULT_OK) return
        val app = applicationContext
        val headers = listOf(R.string.rec_csv_date, R.string.rec_csv_time, R.string.rec_csv_sec, R.string.rec_codes).map { getString(it) }
        // Si rilegge il file: la schermata puo' essere stata ricreata mentre si sceglieva dove salvare.
        ObdRecorder.load(this, sim, name) { r ->
            val ok = r != null && runCatching {
                app.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter(Charsets.UTF_8).use { csv(r, it, headers) }
            }.onFailure { Diag.error("esportazione CSV", it) }.isSuccess
            runOnUiThread { if (!isDestroyed) exported(uri, ok) }
        }
    }

    internal fun csv(r: ObdRecFile.Recording, out: Appendable, headers: List<String>) =
        ObdRecCsv.write(r, out, Locale.getDefault(), ZoneId.systemDefault(), headers,
            { p -> ObdPid.of(p)?.let { if (it.unit.isBlank()) it.label else "${it.label} (${it.unit})" } ?: "%02X".format(p) },
            { p -> when (val d = ObdPid.of(p)?.decimals ?: 2) { 0 -> if (p == ObdPid.SPEED.pid || p == ObdPid.COOLANT.pid) 0 else 1; else -> maxOf(d, 2) } })

    private fun exported(uri: Uri, ok: Boolean) {
        if (!ok) { Toast.makeText(this, R.string.rec_export_error, Toast.LENGTH_LONG).show(); return }
        val file = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.rec_exported, file))
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.backup_share) { _, _ ->
                val send = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                send.clipData = ClipData.newRawUri(null, uri)
                runCatching { startActivity(Intent.createChooser(send, getString(R.string.backup_share))) }
            }
            .show()
    }
}
