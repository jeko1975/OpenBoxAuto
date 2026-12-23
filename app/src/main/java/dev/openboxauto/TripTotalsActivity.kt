package dev.openboxauto

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import dev.openboxauto.PhoneUi.dp
import java.time.LocalDate
import java.time.YearMonth

/**
 * Totali del diario per mese, anno o giorni scelti, divisi per etichetta e per auto, con la tariffa di ogni auto e
 * il rimborso ([TripSummary]). Da qui il PDF ([TripReportActivity]) e il CSV dello stesso periodo.
 */
class TripTotalsActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_MONTH = "month"

        fun open(context: Context, month: YearMonth) =
            context.startActivity(Intent(context, TripTotalsActivity::class.java).putExtra(EXTRA_MONTH, month.toString()))

        fun save(b: Bundle, p: TripPeriod) { b.putInt("kind", p.kind.ordinal); b.putLong("from", p.from.toEpochDay()); b.putLong("to", p.to.toEpochDay()) }

        fun load(b: Bundle?): TripPeriod? = b?.takeIf { it.containsKey("kind") }?.let {
            TripPeriod(TripPeriod.Kind.entries[it.getInt("kind")], LocalDate.ofEpochDay(it.getLong("from")), LocalDate.ofEpochDay(it.getLong("to")))
        }

        /** I viaggi del periodo, senza quello in corso: i suoi chilometri cambiano ancora. */
        fun trips(context: Context, p: TripPeriod): List<TripRecord> =
            TripLog.days(context, p.from, p.to).filter { it.id != TripLog.currentId }

        fun carName(context: Context, id: String): String? = Garage.get(context, id)?.let(TripLog::carName)
    }

    private lateinit var page: LinearLayout
    private var period = TripPeriod.month(YearMonth.now())

    private val createDoc = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> if (uri != null) export(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        period = load(savedInstanceState)
            ?: runCatching { TripPeriod.month(YearMonth.parse(intent.getStringExtra(EXTRA_MONTH))) }.getOrDefault(period)
        page = GarageUi.page(this)
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); save(outState, period) }

    override fun onResume() { super.onResume(); build() }

    private fun build() {
        page.removeAllViews()
        GarageUi.header(page, getString(R.string.tripwork_title), getString(R.string.tripwork_measured))
        page.addView(kinds())
        page.addView(if (period.kind == TripPeriod.Kind.DAYS) dates() else arrows())
        val miles = Trip.miles(this)
        val trips = trips(this, period)
        val s = TripSummary.of(trips, TripRates.all(this), miles)

        val pay = PhoneUi.section(this, getString(R.string.tripwork_amount))
        PhoneUi.row(pay, R.drawable.ic_trip, PhoneUi.BLUE,
            TripWorkUi.amounts(s) ?: getString(if (s.work.count == 0) R.string.tripwork_none_work else R.string.tripwork_no_rate),
            listOfNotNull(
                (TripWorkUi.trips(s.work.count) + " · " + TripWorkUi.distance(s.work, miles)).takeIf { s.work.count > 0 },
                s.workWithoutRate.takeIf { it.count > 0 && s.amounts.isNotEmpty() }?.let { getString(R.string.tripwork_without_rate, TripWorkUi.distance(it, miles)) },
            ).joinToString("\n")).title.apply { textSize = 22f; typeface = Typeface.DEFAULT_BOLD }
        PhoneUi.addSection(page, pay)

        val tags = PhoneUi.section(this, getString(R.string.tripwork_by_tag))
        for (t in listOf(TripTag.WORK, TripTag.PERSONAL, TripTag.NONE)) {
            val n = s.of(t)
            PhoneUi.row(tags, R.drawable.ic_trip, TripLogUi.color(t), getString(t.labelRes),
                listOf(TripWorkUi.trips(n.count), TripWorkUi.distance(n, miles), TripWorkUi.duration(n.drivingMs)).joinToString(" · ") +
                    if (t == TripTag.NONE && n.count > 0) "\n" + getString(R.string.tripwork_open, n.count) else "")
        }
        PhoneUi.addSection(page, tags)

        if (s.cars.isNotEmpty()) {
            val cars = PhoneUi.section(this, getString(R.string.tripwork_by_car))
            s.cars.forEach { c -> carRow(cars, c, miles) }
            PhoneUi.addSection(page, cars)
            GarageUi.hint(page, getString(R.string.tripwork_rate_hint))
        }

        val out = PhoneUi.section(this, getString(R.string.tripwork_export))
        PhoneUi.row(out, R.drawable.ic_list, PhoneUi.CORAL, getString(R.string.tripwork_pdf), getString(R.string.tripwork_pdf_sub)) {
            if (trips.isEmpty()) none() else TripReportActivity.open(this, period)
        }
        PhoneUi.row(out, R.drawable.ic_backup, PhoneUi.BLUE, getString(R.string.triplog_export_title), getString(R.string.tripwork_csv_sub)) {
            if (trips.isEmpty()) none()
            else runCatching { createDoc.launch(getString(R.string.triplog_export_file) + "-" + period.slug + ".csv") }.onFailure {
                Diag.error("selettore dei file", it)
                Toast.makeText(this, R.string.backup_err_no_picker, Toast.LENGTH_LONG).show()
            }
        }
        PhoneUi.addSection(page, out)
    }

    private fun none() = Toast.makeText(this, R.string.triplog_empty_month, Toast.LENGTH_LONG).show()

    // ---- periodo ----

    private fun set(p: TripPeriod) { period = p; build() }

    private fun kinds(): View = LinearLayout(this).apply {
        setPadding(0, dp(context, 16), 0, 0)
        fun add(label: Int, kind: TripPeriod.Kind, make: () -> TripPeriod) = addView(PhoneUi.button(context, getString(label), primary = period.kind == kind) {
            if (period.kind != kind) set(make())
        }.apply { textSize = 13f }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(context, 8) })
        // Si resta vicino a quello che si guardava, ma mai nel futuro.
        val at = minOf(period.to, LocalDate.now())
        add(R.string.tripwork_month, TripPeriod.Kind.MONTH) { TripPeriod.month(YearMonth.from(at)) }
        add(R.string.tripwork_year, TripPeriod.Kind.YEAR) { TripPeriod.year(at.year) }
        add(R.string.tripwork_days, TripPeriod.Kind.DAYS) { TripPeriod.days(period.from, at) }
    }

    private fun arrows(): View = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(context, 12), 0, 0)
        val size = { LinearLayout.LayoutParams(dp(context, 44), dp(context, 44)) }
        addView(PhoneUi.roundButton(context, "‹", true) { set(period.move(-1)) }.apply { contentDescription = getString(R.string.tripwork_before) }, size())
        addView(TextView(context).apply {
            text = period.label; textSize = 18f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setTextColor(PhoneUi.TEXT)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(PhoneUi.roundButton(context, "›", period.move(1).from <= LocalDate.now()) { set(period.move(1)) }
            .apply { contentDescription = getString(R.string.tripwork_after) }, size())
    }

    private fun dates(): View = LinearLayout(this).apply {
        setPadding(0, dp(context, 12), 0, 0)
        fun add(label: Int, d: LocalDate, make: (LocalDate) -> TripPeriod) = addView(PhoneUi.button(context, getString(label, TripPeriod.day(d)), primary = false) {
            DatePickerDialog(context, { _, y, m, day -> set(make(LocalDate.of(y, m + 1, day))) }, d.year, d.monthValue - 1, d.dayOfMonth).show()
        }.apply { textSize = 13f }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(context, 8) })
        // Una data oltre l'altra sposta anche l'altra: il periodo non si capovolge di nascosto.
        add(R.string.tripwork_from, period.from) { TripPeriod.days(it, maxOf(it, period.to)) }
        add(R.string.tripwork_to, period.to) { TripPeriod.days(minOf(it, period.from), it) }
    }

    // ---- auto e tariffe ----

    private fun carRow(card: LinearLayout, c: TripSummary.Car, miles: Boolean) {
        val name = c.id?.let { carName(this, it) } ?: c.name ?: getString(R.string.tripwork_no_car)
        val lines = listOf(
            listOf(TripTag.WORK, TripTag.PERSONAL, TripTag.NONE).mapNotNull { t -> c.byTag[t]?.let { getString(t.labelRes) + " " + TripWorkUi.distance(it, miles) } }.joinToString(" · "),
            when {
                c.rate != null -> getString(R.string.tripwork_rate) + " " + TripWorkUi.rate(c.rate) + (c.amount?.let { " = " + TripWorkUi.money(it, c.rate.currency) } ?: "")
                c.otherUnit -> getString(R.string.tripwork_rate_other, TripWorkUi.unit(!miles), TripWorkUi.unit(miles))
                else -> getString(R.string.tripwork_rate_set)
            })
        PhoneUi.row(card, R.drawable.ic_car, PhoneUi.GREEN, name, lines.joinToString("\n")) { askRate(c, name, miles) }
    }

    private fun askRate(c: TripSummary.Car, name: String, miles: Boolean) {
        val currency = c.rate?.currency ?: TripWorkUi.currency()
        val edit = EditText(this).apply {
            setText(c.rate?.perUnit?.toPlainString()?.replace('.', java.text.DecimalFormatSymbols.getInstance().decimalSeparator).orEmpty())
            setSelection(text.length)
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789.,")
            hint = getString(R.string.tripwork_rate_field, currency, TripWorkUi.unit(miles))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 20), dp(context, 8), dp(context, 20), 0)
            addView(TextView(context).apply { text = edit.hint; textSize = 14f; setTextColor(PhoneUi.MUTED) })
            addView(edit)
            GarageUi.hint(this, getString(R.string.tripwork_rate_dialog))
        }
        val dialog = AlertDialog.Builder(this).setTitle(name).setView(box)
            .setPositiveButton(R.string.dash_save, null)
            .setNegativeButton(R.string.setup_cancel, null)
            .apply { if (c.rate != null || c.otherUnit) setNeutralButton(R.string.tripwork_rate_remove) { _, _ -> TripRates.set(context, c.id, null); build() } }
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val v = TripRates.parse(edit.text.toString())
            if (v == null) { edit.error = getString(R.string.tripwork_rate_bad); return@setOnClickListener }
            TripRates.set(this, c.id, TripRate(v, currency, miles))
            dialog.dismiss()
            build()
        }
    }

    // ---- CSV ----

    private fun export(uri: Uri) {
        val trips = trips(this, period)
        Thread {
            val result = runCatching { TripLogUi.export(applicationContext, uri, trips, places = false) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { Toast.makeText(this, R.string.triplog_export_done, Toast.LENGTH_LONG).show() }.onFailure {
                    Diag.error("esportazione dei viaggi", it)
                    Toast.makeText(this, getString(R.string.backup_err_write, it.message ?: it.javaClass.simpleName), Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }
}
