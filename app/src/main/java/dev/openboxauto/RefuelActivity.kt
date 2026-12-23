package dev.openboxauto

import android.app.AlertDialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.obd.FuelPrefs
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Registro dei rifornimenti di un'auto ([Refuels]): inserimento ([RefuelForm]), consumo reale e spesa, grafico, confronto con
 * la stima dell'OBD, elenco, promemoria ed esportazione.
 */
class RefuelActivity : ComponentActivity() {

    companion object {
        const val EXTRA_CAR = "car"
        /** Dal promemoria: si apre subito il rifornimento da scrivere. */
        const val EXTRA_ASK = "ask"
        private const val SHOWN = 20
        private const val BARS = 24
        private const val MONTHS = 12

        fun intent(context: Context, carId: String, ask: Boolean = false): Intent =
            Intent(context, RefuelActivity::class.java).putExtra(EXTRA_CAR, carId).putExtra(EXTRA_ASK, ask)
    }

    private lateinit var page: LinearLayout
    private lateinit var carId: String
    private var spending = false
    private var all = false

    private val createDoc = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> if (uri != null) export(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        carId = intent.getStringExtra(EXTRA_CAR).orEmpty()
        spending = savedInstanceState?.getBoolean("spending") ?: false
        page = GarageUi.page(this)
        if (savedInstanceState == null) askIfAny(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        carId = intent.getStringExtra(EXTRA_CAR).orEmpty()
        askIfAny(intent)
    }

    private fun askIfAny(i: Intent) {
        if (i.getBooleanExtra(EXTRA_ASK, false) && Garage.get(this, carId) != null) RefuelReminder.pending(this, carId)?.let { form(null, it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("spending", spending)
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun form(r: Refuel?, ask: RefuelReminder.Pending? = null) = RefuelForm(this, carId, r, ask) { build() }.show()

    private fun build() {
        val car = Garage.get(this, carId)?.takeIf(Refuels::fits) ?: return finish()
        page.removeAllViews()
        val s = Refuels.summary(this, carId)
        GarageUi.header(page, getString(R.string.refuel_title), car.title(this))
        page.addView(PhoneUi.button(this, getString(R.string.refuel_add)) { form(null) }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(this@RefuelActivity, 14) })

        RefuelReminder.pending(this, carId)?.let { p ->
            val sec = PhoneUi.section(this, null)
            PhoneUi.row(sec, R.drawable.ic_fuel, PhoneUi.AMBER, getString(R.string.refuel_ask_title),
                CarKm.day(p.at) + ". " + getString(R.string.refuel_ask_text, p.before, p.after)) { form(null, p) }
            PhoneUi.row(sec, R.drawable.ic_check, PhoneUi.GREY, getString(R.string.refuel_ask_no)) { RefuelReminder.dismiss(this); build() }
            space(); PhoneUi.addSection(page, sec)
        }

        if (s.refuels.isEmpty()) GarageUi.hint(page, getString(R.string.refuel_empty))
        else {
            space(); page.addView(totals(s))
            chart(s)
            compare(s)
            years(s)
            list(s)
        }

        val options = PhoneUi.section(this, getString(R.string.triplog_section_options))
        PhoneUi.switchRow(options, R.drawable.ic_event, PhoneUi.AMBER, getString(R.string.refuel_ask_switch), getString(R.string.refuel_ask_off),
            RefuelReminder.enabled(this), subtitleOn = getString(R.string.refuel_ask_on)) { RefuelReminder.setEnabled(this, it) }
        if (s.refuels.isNotEmpty()) PhoneUi.row(options, R.drawable.ic_backup, PhoneUi.BLUE, getString(R.string.triplog_export_title), getString(R.string.triplog_export_sub)) {
            runCatching { createDoc.launch(getString(R.string.refuel_export_file) + ".csv") }.onFailure {
                Diag.error("selettore dei file", it)
                Toast.makeText(this, R.string.backup_err_no_picker, Toast.LENGTH_LONG).show()
            }
        }
        PhoneUi.addSection(page, options)
        GarageUi.hint(page, getString(R.string.refuel_rules))
    }

    private fun space() = page.addView(View(this), LinearLayout.LayoutParams(1, dp(this, 16)))

    // ---- riepilogo ----

    private fun totals(s: RefuelSummary): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = PhoneUi.rounded(PhoneUi.SURFACE, dp(context, 20).toFloat())
        setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
        val none = getString(R.string.triplog_missing)
        fun tile(label: String, value: String?) = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply { text = label; textSize = 12f; setTextColor(PhoneUi.MUTED); maxLines = 1 })
            addView(TextView(context).apply {
                text = value ?: none
                setTextColor(if (value == null) PhoneUi.MUTED else PhoneUi.TEXT); typeface = Typeface.DEFAULT_BOLD; maxLines = 1
                setAutoSizeTextTypeUniformWithConfiguration(12, 22, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 32)))
        }
        fun pair(a: View, b: View) = addView(LinearLayout(context).apply {
            for (v in listOf(a, b)) addView(v, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        })
        val last = s.last?.takeIf { it.good }?.l100
        val month = YearMonth.now()
        pair(tile(getString(R.string.refuel_avg), s.avgL100?.let { RefuelUi.economy(context, it) }),
            tile(getString(R.string.refuel_last), last?.let { RefuelUi.economy(context, it) }))
        pair(tile(TripLogUi.month(month), RefuelUi.spent(s.byMonth[month])), tile(month.year.toString(), RefuelUi.spent(s.byYear[month.year])))
        pair(tile(getString(R.string.refuel_per_km), s.perKm?.let { RefuelUi.perKm(context, it) }), tile(getString(R.string.refuel_title), s.refuels.size.toString()))
        val excluded = s.stretches.size - s.good.size
        val unpriced = s.unpriced.values.sum()
        val notes = listOfNotNull(RefuelUi.missing(context, s),
            if (s.good.isNotEmpty()) resources.getQuantityString(R.plurals.refuel_note_good, s.good.size, s.good.size) else null,
            if (excluded > 0) resources.getQuantityString(R.plurals.refuel_note_excluded, excluded, excluded) else null,
            if (unpriced > 0) getString(R.string.refuel_note_unpriced, unpriced) else null)
        addView(TextView(context).apply {
            text = notes.joinToString("\n")
            textSize = 12f
            setTextColor(PhoneUi.MUTED)
            setPadding(0, dp(context, 8), 0, 0)
        })
    }

    // ---- grafico ----

    private fun chart(s: RefuelSummary) {
        val day = TripLogUi.pattern("dMMMyy")
        val zone = ZoneId.systemDefault()
        val unit = FuelPrefs.unit(this)
        val runs = s.stretches.takeLast(BARS)
        val money = s.byMonth.toSortedMap().values.lastOrNull()?.keys?.lastOrNull()
        if (s.good.isEmpty() && money == null) return
        // Tutti i mesi, anche quelli senza spesa: un mese vuoto e' un dato.
        val first = s.byMonth.keys.minOrNull()
        val now = YearMonth.now()
        val months = if (first == null) emptyList()
            else ChronoUnit.MONTHS.between(first, now).coerceIn(0, MONTHS - 1L).let { n -> (n downTo 0).map { now.minusMonths(it) } }

        val sec = PhoneUi.section(this, getString(R.string.rec_chart))
        val pad = dp(this, 14)
        val readout = TextView(this).apply { textSize = 14f; setTextColor(PhoneUi.TEXT); setPadding(pad, pad, pad, 0); minLines = 2 }
        val view = RefuelChart(this) { i ->
            readout.text = if (spending) {
                if (i == null) getString(R.string.refuel_chart_spend, money.orEmpty())
                else TripLogUi.month(months[i]) + "\n" + TripLogUi.money(s.byMonth[months[i]]?.get(money) ?: 0.0, money)
            } else if (i == null) getString(R.string.refuel_chart_economy, unit.economyLabel) + "\n" +
                s.avgL100?.let { getString(R.string.refuel_chart_avg, RefuelUi.economy(this, it)) }.orEmpty()
            else RefuelUi.day(runs[i].to.day(zone)) + "\n" + RefuelUi.stretch(this, runs[i]).replace("\n", ". ")
        }
        fun show() = if (spending) view.set(months.map { m -> RefuelChart.Bar(TripLogUi.month(m).take(3) + " " + m.year, s.byMonth[m]?.get(money)) }, null)
            else view.set(runs.map { r -> RefuelChart.Bar(r.to.day(zone).format(day), if (r.good) unit.economy(r.l100!!) else null) }, s.avgL100?.let(unit::economy))
        sec.addView(readout)
        sec.addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 200)))
        if (s.good.isEmpty()) spending = true else if (money == null) spending = false
        if (s.good.isNotEmpty() && money != null) {
            val chips = LinearLayout(this).apply { setPadding(pad, 0, pad, pad) }
            fun fill() {
                chips.removeAllViews()
                for (m in listOf(false, true)) chips.addView(PhoneUi.button(this, getString(if (m) R.string.refuel_chip_spend else R.string.fuel_garage_section), m == spending) {
                    spending = m; show(); fill()
                }.apply { textSize = 13f }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(this@RefuelActivity, 6) })
            }
            fill()
            sec.addView(chips)
        }
        PhoneUi.addSection(page, sec)
        show()
    }

    // ---- stima OBD ----

    private fun compare(s: RefuelSummary) {
        if (s.good.isEmpty()) return
        val c = Refuels.check(this, carId, s)
        Refuels.refreshFactor(this, carId, c)
        val sec = PhoneUi.section(this, getString(R.string.refuel_check_section))
        val error = c.error
        val need = getString(R.string.refuel_check_need, (RefuelCheck.MIN_COVERED * 100).toInt())
        if (error == null) PhoneUi.row(sec, R.drawable.ic_obd, PhoneUi.GREY, getString(R.string.refuel_check_none), need).subtitle.maxLines = 6
        else PhoneUi.row(sec, R.drawable.ic_obd, PhoneUi.BLUE,
            getString(R.string.refuel_check_values, RefuelUi.num(FuelPrefs.unit(this).economy(c.estimate), 1), RefuelUi.economy(this, c.real)),
            listOfNotNull(RefuelUi.error(this, error), resources.getQuantityString(R.plurals.refuel_check_used, c.used, c.used),
                if (c.skipped > 0) getString(R.string.refuel_check_skipped, c.skipped) else null).joinToString("\n")).subtitle.maxLines = 6
        val on = Refuels.fixOn(this, carId)
        val f = c.factor
        if (f != null || on) PhoneUi.switchRow(sec, R.drawable.ic_fuel, PhoneUi.GREEN, getString(R.string.refuel_fix_title), getString(R.string.refuel_fix_off), on,
            subtitleOn = if (f != null) getString(R.string.refuel_fix_on, RefuelUi.num(f, 2)) else getString(R.string.refuel_fix_waiting)) { Refuels.setFix(this, carId, it) }
        else PhoneUi.row(sec, R.drawable.ic_fuel, PhoneUi.GREY, getString(R.string.refuel_fix_title),
            if (c.used >= RefuelCheck.MIN_STRETCHES) getString(R.string.refuel_fix_far) else getString(R.string.refuel_fix_later, RefuelCheck.MIN_STRETCHES, c.used))
        PhoneUi.addSection(page, sec)
    }

    // ---- spesa ----

    private fun years(s: RefuelSummary) {
        if (s.byYear.isEmpty()) return
        val sec = PhoneUi.section(this, getString(R.string.refuel_chip_spend))
        for ((year, spent) in s.byYear.toSortedMap(compareByDescending { it })) {
            PhoneUi.row(sec, R.drawable.ic_event, PhoneUi.GREEN, year.toString(), listOfNotNull(RefuelUi.spent(spent),
                s.unpriced[year]?.let { getString(R.string.refuel_note_unpriced, it) }).joinToString("\n")) {
                val months = s.byMonth.filterKeys { it.year == year }.toSortedMap()
                AlertDialog.Builder(this).setTitle(year.toString() + " · " + RefuelUi.spent(spent))
                    .setItems(months.map { (m, v) -> TripLogUi.month(m, year = false) + ": " + RefuelUi.spent(v) }.toTypedArray(), null)
                    .setPositiveButton(R.string.triplog_close, null).show()
            }
        }
        PhoneUi.addSection(page, sec)
    }

    // ---- elenco ----

    private fun list(s: RefuelSummary) {
        val sec = PhoneUi.section(this, getString(R.string.refuel_title))
        val zone = ZoneId.systemDefault()
        val shown = s.refuels.asReversed().let { if (all) it else it.take(SHOWN) }
        for (r in shown) {
            val st = s.byEnd[r.id]
            val back = r.id in s.backward && st?.problem != Stretch.Problem.BACKWARD
            PhoneUi.row(sec, R.drawable.ic_fuel, if (back || st?.problem != null) PhoneUi.AMBER else if (r.full) PhoneUi.BLUE else PhoneUi.GREY,
                RefuelUi.day(r.day(zone)) + " · " + RefuelUi.volume(this, r.liters),
                listOfNotNull(
                    listOfNotNull(r.km?.let { (if (r.kmGuess) "≈ " else "") + CarKm.label(this, it) }, r.total?.let { TripLogUi.money(it, r.currency) }, RefuelUi.unitPrice(this, r))
                        .joinToString(" · ").ifEmpty { null },
                    listOfNotNull(if (r.full) null else getString(R.string.refuel_partial), RefuelUi.fuel(r.fuel)).joinToString(" · ").ifEmpty { null },
                    st?.let { RefuelUi.stretch(this, it) },
                    if (r.full && r.km == null) getString(R.string.refuel_no_km) else null,
                    if (back) getString(R.string.refuel_problem_backward) else null,
                ).joinToString("\n")) { form(r) }.subtitle.maxLines = 8
        }
        if (shown.size < s.refuels.size) PhoneUi.row(sec, R.drawable.ic_list, PhoneUi.GREY, getString(R.string.refuel_show_all, s.refuels.size)) { all = true; build() }
        PhoneUi.addSection(page, sec)
    }

    // ---- esportazione ----

    private fun export(uri: Uri) {
        val car = Garage.get(this, carId) ?: return
        Thread {
            val result = runCatching { RefuelUi.export(this, uri, car) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { n ->
                    AlertDialog.Builder(this).setTitle(R.string.refuel_export_done).setMessage(resources.getQuantityString(R.plurals.refuel_count, n, n))
                        .setPositiveButton(android.R.string.ok, null)
                        .setNeutralButton(R.string.backup_share) { _, _ -> share(uri) }
                        .show()
                }.onFailure {
                    Diag.error("esportazione dei rifornimenti", it)
                    Toast.makeText(this, getString(R.string.backup_err_write, it.message ?: it.javaClass.simpleName), Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun share(uri: Uri) {
        val send = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri) // il permesso di lettura passa anche alla scelta dell'app
        runCatching { startActivity(Intent.createChooser(send, getString(R.string.backup_share))) }.onFailure { Diag.error("condivisione dei rifornimenti", it) }
    }
}
