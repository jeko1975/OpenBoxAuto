package dev.openboxauto

import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import dev.openboxauto.PhoneUi.dp
import java.time.YearMonth
import java.time.ZoneId

/**
 * Diario dei viaggi sul telefono ([TripLog]): un mese alla volta con i totali, filtro per
 * etichetta, dettaglio di un viaggio (etichetta ed eliminazione), esportazione in CSV e le scelte.
 */
class TripLogActivity : ComponentActivity() {

    private lateinit var page: LinearLayout
    private var month = YearMonth.now()
    /** Etichetta mostrata, null = tutti i viaggi. */
    private var filter: TripTag? = null

    /** Cosa va nel CSV: scelto prima del selettore di file, che puo' far ricreare la pagina. */
    private enum class Period { MONTH, YEAR, ALL }
    private var period = Period.MONTH
    private var csvPlaces = false

    private val createDoc = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) export(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.let { b ->
            runCatching { month = YearMonth.parse(b.getString("month")) }
            filter = b.getString("filter")?.let(TripTag::of)
            period = Period.entries[b.getInt("period")]
            csvPlaces = b.getBoolean("places")
        }
        page = GarageUi.page(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("month", month.toString())
        outState.putString("filter", filter?.key)
        outState.putInt("period", period.ordinal)
        outState.putBoolean("places", csvPlaces)
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun shown(trips: List<TripRecord>) = trips.filter { filter == null || it.tag == filter }

    private fun build() {
        page.removeAllViews()
        GarageUi.header(page, getString(R.string.triplog_title), getString(R.string.triplog_hint))
        val all = TripLog.store(this).trips()
        val zone = ZoneId.systemDefault()
        val months = all.map { it.month(zone) }.distinct()
        page.addView(monthBar(months))
        page.addView(filterBar())
        val trips = shown(all.filter { it.month(zone) == month })
        page.addView(totals(TripTotals.of(trips)))

        val list = PhoneUi.section(this, getString(R.string.triplog_section_trips))
        val day = TripLogUi.pattern("EEEdMMM")
        trips.forEach { t ->
            PhoneUi.row(list, R.drawable.ic_trip, color(t.tag),
                TripLogUi.at(t.start).format(day) + " · " + TripLogUi.time(this, t.start) + " – " +
                    if (t.id == TripLog.currentId) getString(R.string.triplog_running) else TripLogUi.time(this, t.end),
                listOfNotNull(
                    listOfNotNull(TripLogUi.distance(this, t.meters), TripLogUi.duration(this, t.drivingMs),
                        t.liters?.let { TripLogUi.volume(this, it) }, t.cost?.let { "≈ " + TripLogUi.money(it, t.currency) }).joinToString(" · "),
                    route(t),
                ).joinToString("\n")) { detail(t.id) }
        }
        if (trips.isEmpty()) list.addView(TextView(this).apply {
            text = getString(when {
                all.isNotEmpty() -> R.string.triplog_empty_month
                TripLog.enabled(context) -> R.string.triplog_empty
                else -> R.string.triplog_row_off
            })
            textSize = 14f
            setTextColor(PhoneUi.MUTED)
            setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16))
        })
        PhoneUi.addSection(page, list)

        val options = PhoneUi.section(this, getString(R.string.triplog_section_options))
        PhoneUi.row(options, R.drawable.ic_backup, PhoneUi.BLUE, getString(R.string.triplog_export_title), getString(R.string.triplog_export_sub)) {
            if (all.isEmpty()) Toast.makeText(this, R.string.triplog_empty, Toast.LENGTH_LONG).show() else askExport()
        }
        PhoneUi.switchRow(options, R.drawable.ic_trip, WidgetCenterActivity.TRIP_COLOR, getString(R.string.triplog_on_title),
            getString(R.string.triplog_on_off), TripLog.enabled(this), subtitleOn = getString(R.string.triplog_on_on)) { TripLog.setEnabled(this, it) }
        PhoneUi.switchRow(options, R.drawable.ic_gps, PhoneUi.GREY, getString(R.string.triplog_places_title),
            getString(R.string.triplog_places_off), TripLog.placesOn(this), subtitleOn = getString(R.string.triplog_places_on)) { on ->
            TripLog.setPlaces(this, on)
            if (!on && TripLog.store(this).hasPlaces()) askClearPlaces()
        }
        PhoneUi.addSection(page, options)
        GarageUi.hint(page, getString(R.string.triplog_rules,
            TripRules.SHORT_STOP_MS.toInt() / 60_000, TripLogUi.distance(this, TripRules.MIN_METERS)))
    }

    private fun color(tag: TripTag) = when (tag) {
        TripTag.PERSONAL -> PhoneUi.GREEN
        TripTag.WORK -> PhoneUi.BLUE
        TripTag.NONE -> PhoneUi.GREY
    }

    /** "Milano → Pavia", con quello che c'e'; null se non c'e' nessuno dei due. */
    private fun route(t: TripRecord): String? =
        if (t.from == null && t.to == null) null else (t.from ?: "?") + " → " + (t.to ?: "?")

    // ---- mese e filtro ----

    /** Le frecce saltano ai mesi che hanno viaggi (e a quello in corso). */
    private fun monthBar(months: List<YearMonth>): View = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(context, 16), 0, dp(context, 4))
        val known = (months + YearMonth.now()).distinct()
        val before = known.filter { it < month }.maxOrNull()
        val after = known.filter { it > month }.minOrNull()
        fun go(m: YearMonth?) { if (m != null) { month = m; build() } }
        addView(PhoneUi.roundButton(context, "‹", before != null) { go(before) }.apply { contentDescription = getString(R.string.triplog_month_before) },
            LinearLayout.LayoutParams(dp(context, 44), dp(context, 44)))
        addView(TextView(context).apply {
            text = TripLogUi.month(month)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(PhoneUi.TEXT)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(PhoneUi.roundButton(context, "›", after != null) { go(after) }.apply { contentDescription = getString(R.string.triplog_month_after) },
            LinearLayout.LayoutParams(dp(context, 44), dp(context, 44)))
    }

    private fun chip(text: String, on: Boolean, onClick: () -> Unit) = PhoneUi.button(this, text, primary = on, onClick).apply {
        textSize = 13f
        setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 10))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { marginEnd = dp(context, 8) }
    }

    private fun filterBar(): View = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        setPadding(0, dp(context, 8), 0, dp(context, 12))
        addView(LinearLayout(context).apply {
            fun add(label: Int, tag: TripTag?) = addView(chip(getString(label), filter == tag) { filter = tag; build() })
            add(R.string.triplog_filter_all, null)
            listOf(TripTag.PERSONAL, TripTag.WORK, TripTag.NONE).forEach { add(it.labelRes, it) }
        })
    }

    // ---- totali ----

    private fun totals(t: TripTotals): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = PhoneUi.rounded(PhoneUi.SURFACE, dp(context, 20).toFloat())
        setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
        fun tile(label: Int, value: String) = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply { text = getString(label); textSize = 12f; setTextColor(PhoneUi.MUTED) })
            addView(TextView(context).apply {
                text = value; setTextColor(PhoneUi.TEXT); typeface = Typeface.DEFAULT_BOLD; maxLines = 1
                setAutoSizeTextTypeUniformWithConfiguration(12, 22, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 32)))
        }
        fun pair(a: View, b: View) = addView(LinearLayout(context).apply {
            val lp = { LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }
            addView(a, lp()); addView(b, lp())
        })
        val none = getString(R.string.triplog_missing)
        pair(tile(R.string.trip_distance, TripLogUi.distance(context, t.meters)), tile(R.string.trip_driving, TripLogUi.duration(context, t.drivingMs)))
        pair(tile(R.string.triplog_fuel, if (t.withLiters > 0) TripLogUi.volume(context, t.liters) else none),
            tile(R.string.triplog_cost, TripLogUi.cost(t) ?: none))
        val notes = buildList {
            add(resources.getQuantityString(R.plurals.triplog_trips, t.count, t.count))
            if (t.count > t.withLiters) add(getString(R.string.triplog_total_no_fuel, t.count - t.withLiters))
            if (t.withLiters > t.withCost) add(getString(R.string.triplog_total_no_price, t.withLiters - t.withCost))
            if (t.partial > 0) add(getString(R.string.triplog_total_partial, t.partial))
            if (t.withLiters > 0) add(getString(R.string.triplog_estimates))
        }
        addView(TextView(context).apply {
            text = notes.joinToString("\n")
            textSize = 12f
            setTextColor(PhoneUi.MUTED)
            setPadding(0, dp(context, 8), 0, 0)
        })
    }

    // ---- dettaglio ----

    private fun detail(id: Long) {
        val t = TripLog.store(this).get(id) ?: return build()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 20), dp(context, 12), dp(context, 20), 0)
        }
        lateinit var dialog: AlertDialog
        box.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, 0, 0, dp(context, 10))
            addView(LinearLayout(context).apply {
                listOf(TripTag.PERSONAL, TripTag.WORK, TripTag.NONE).forEach { tag ->
                    addView(chip(getString(tag.labelRes), t.tag == tag) {
                        TripLog.setTag(context, id, tag)
                        dialog.dismiss()
                        build()
                    })
                }
            })
        })
        fun line(label: Int, value: String?) = box.addView(LinearLayout(this).apply {
            setPadding(0, dp(context, 5), 0, dp(context, 5))
            addView(TextView(context).apply { text = getString(label); textSize = 14f; setTextColor(PhoneUi.MUTED) },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(context).apply {
                text = value ?: getString(R.string.triplog_missing)
                textSize = 14f
                gravity = Gravity.END
                setTextColor(if (value == null) PhoneUi.MUTED else PhoneUi.TEXT)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f))
        })
        line(R.string.triplog_start, TripLogUi.time(this, t.start))
        line(R.string.triplog_end, if (id == TripLog.currentId) getString(R.string.triplog_running) else TripLogUi.time(this, t.end))
        if (t.from != null || t.to != null || TripLog.placesOn(this)) {
            line(R.string.triplog_from, t.from)
            line(R.string.triplog_to, t.to)
        }
        line(R.string.trip_distance, TripLogUi.distance(this, t.meters))
        line(R.string.trip_driving, TripLogUi.duration(this, t.drivingMs))
        line(R.string.trip_total, TripLogUi.duration(this, t.totalMs))
        line(R.string.trip_avg, TripLogUi.speed(this, t.avgKmh))
        line(R.string.trip_max, TripLogUi.speed(this, t.maxKmh.toDouble().takeIf { it > 0 }))
        line(R.string.triplog_car, t.carId?.let { Garage.get(this, it) }?.let(TripLog::carName) ?: t.carName)
        line(R.string.triplog_fuel, t.liters?.let { TripLogUi.volume(this, it) })
        line(R.string.triplog_consumption, t.l100?.let { TripLogUi.economy(this, it) })
        line(R.string.triplog_cost, t.cost?.let { "≈ " + TripLogUi.money(it, t.currency) })
        val note = when {
            t.liters == null -> getString(R.string.triplog_no_fuel)
            else -> listOfNotNull(
                if (t.partialFuel) getString(R.string.triplog_partial, TripLogUi.distance(this, t.fuelMeters), TripLogUi.distance(this, t.meters))
                else getString(R.string.triplog_estimates),
                getString(R.string.triplog_no_price).takeIf { t.cost == null }).joinToString(". ")
        }
        GarageUi.hint(box, note)
        dialog = AlertDialog.Builder(this)
            .setTitle(TripLogUi.at(t.start).format(TripLogUi.pattern("EEEEdMMMMyyyy")).replaceFirstChar { it.titlecase() })
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(R.string.triplog_close, null)
            .setNeutralButton(R.string.triplog_delete) { _, _ -> askDelete(t) }
            .show()
    }

    private fun askDelete(t: TripRecord) {
        AlertDialog.Builder(this)
            .setTitle(R.string.triplog_delete_title)
            .setMessage(getString(R.string.triplog_delete_msg, TripLogUi.at(t.start).format(TripLogUi.pattern("EEEEdMMMM")),
                TripLogUi.time(this, t.start), TripLogUi.distance(this, t.meters)))
            .setPositiveButton(R.string.triplog_delete) { _, _ -> TripLog.delete(this, t.id); build() }
            .setNegativeButton(R.string.setup_cancel, null)
            .show()
    }

    /** Spenti i luoghi: quelli gia' scritti restano finche' l'utente non dice di toglierli. */
    private fun askClearPlaces() {
        AlertDialog.Builder(this)
            .setMessage(R.string.triplog_places_clear_msg)
            .setPositiveButton(R.string.triplog_places_clear) { _, _ -> TripLog.clearPlaces(this); build() }
            .setNegativeButton(R.string.triplog_places_keep, null)
            .show()
    }

    // ---- esportazione ----

    private fun selection(): List<TripRecord> = shown(when (period) {
        Period.MONTH -> TripLog.month(this, month)
        Period.YEAR -> TripLog.year(this, month.year)
        Period.ALL -> TripLog.store(this).trips()
    })

    private fun askExport() {
        period = Period.MONTH
        csvPlaces = false
        val radios = RadioGroup(this)
        val names = listOf(TripLogUi.month(month), month.year.toString(), getString(R.string.triplog_export_all))
        Period.entries.forEachIndexed { i, _ ->
            radios.addView(RadioButton(this).apply { id = i + 1; text = names[i]; textSize = 16f; minHeight = dp(context, 48) },
                RadioGroup.LayoutParams(RadioGroup.LayoutParams.MATCH_PARENT, RadioGroup.LayoutParams.WRAP_CONTENT))
        }
        radios.check(1)
        val places = CheckBox(this).apply { text = getString(R.string.triplog_export_places); minHeight = dp(context, 48) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 20), dp(context, 8), dp(context, 20), 0)
            addView(radios)
            if (TripLog.store(context).hasPlaces()) addView(places)
            filter?.let { GarageUi.hint(this, getString(R.string.triplog_export_filter, getString(it.labelRes))) }
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.triplog_export_title)
            .setView(box)
            .setPositiveButton(R.string.backup_continue) { _, _ ->
                period = Period.entries[radios.checkedRadioButtonId - 1]
                csvPlaces = places.isChecked
                val suffix = when (period) { Period.MONTH -> "-$month"; Period.YEAR -> "-${month.year}"; Period.ALL -> "" }
                if (selection().isEmpty()) Toast.makeText(this, R.string.triplog_empty_month, Toast.LENGTH_LONG).show()
                else runCatching { createDoc.launch(getString(R.string.triplog_export_file) + suffix + ".csv") }.onFailure {
                    Diag.error("selettore dei file", it)
                    Toast.makeText(this, R.string.backup_err_no_picker, Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton(R.string.setup_cancel, null)
            .show()
    }

    private fun export(uri: Uri) {
        val trips = selection()
        val places = csvPlaces
        Thread {
            val result = runCatching { TripLogUi.export(applicationContext, uri, trips, places) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess {
                    AlertDialog.Builder(this)
                        .setTitle(R.string.triplog_export_done)
                        .setMessage(resources.getQuantityString(R.plurals.triplog_trips, trips.size, trips.size))
                        .setPositiveButton(android.R.string.ok, null)
                        .setNeutralButton(R.string.backup_share) { _, _ -> share(uri) }
                        .show()
                }.onFailure {
                    Diag.error("esportazione dei viaggi", it)
                    Toast.makeText(this, getString(R.string.backup_err_write, it.message ?: it.javaClass.simpleName), Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun share(uri: Uri) {
        val send = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri) // il permesso di lettura passa anche alla scelta dell'app
        runCatching { startActivity(Intent.createChooser(send, getString(R.string.backup_share))) }
            .onFailure { Diag.error("condivisione dei viaggi", it) }
    }
}
