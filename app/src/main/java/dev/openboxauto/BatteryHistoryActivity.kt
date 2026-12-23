package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.obd.BatteryDay
import dev.openboxauto.obd.BatteryHistory
import dev.openboxauto.obd.BatteryTrend
import dev.openboxauto.obd.Ignition
import dev.openboxauto.obd.ObdHistory
import dev.openboxauto.obd.VoltSource
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Batteria di un'auto nel tempo: tendenza, grafico giorno per giorno, accensioni e come si misura. */
class BatteryHistoryActivity : Activity() {

    companion object {
        /** Id dell'auto nel garage; senza, quella in uso (o il simulatore, se e' la sorgente scelta). */
        const val EXTRA_CAR = "car"
        private const val MAX_STARTS = 20
        private val PERIODS = listOf(30, 90, 0)
    }

    private lateinit var page: LinearLayout
    private lateinit var car: String
    private var sim = false
    private var period = 90

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = GarageUi.page(this)
        val id = intent.getStringExtra(EXTRA_CAR)
        sim = id == null && ObdHistory.simulated(this)
        car = id ?: ObdHistory.carKey(this, sim)
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() = BatteryHistory.load(this, car, sim) { list -> runOnUiThread { if (!isDestroyed) build(list) } }

    private fun volts(v: Double) = "%.2f".format(Locale.getDefault(), v)

    private fun build(all: List<Ignition>) {
        page.removeAllViews()
        GarageUi.header(page, getString(R.string.bat_title),
            if (sim) getString(R.string.hist_sim) else Garage.get(this, car)?.title(this))
        val source = BatteryTrend.source(all, BatteryHistory::dayOf)
        val days = BatteryTrend.days(all, source, BatteryHistory::dayOf)
        if (days.isEmpty()) {
            val hybrid = all.lastOrNull()?.offCharging == true
            GarageUi.hint(page, getString(if (hybrid) R.string.bat_hybrid else R.string.bat_empty))
        } else {
            trend(all, days, source)
            chart(days, source)
        }
        if (all.isNotEmpty()) starts(all, source)

        val how = PhoneUi.section(this, getString(R.string.bat_how))
        PhoneUi.switchRow(how, R.drawable.ic_battery, PhoneUi.GREEN, getString(R.string.bat_keep), getString(R.string.bat_keep_off),
            BatteryHistory.enabled(this), subtitleOn = getString(R.string.bat_keep_on)) { BatteryHistory.setEnabled(this, it) }
        PhoneUi.addSection(page, how)
        GarageUi.hint(page, getString(R.string.bat_how_text))
        if (all.isNotEmpty()) {
            val rm = PhoneUi.section(this, "")
            PhoneUi.row(rm, R.drawable.ic_power, PhoneUi.CORAL, getString(R.string.bat_clear)) { confirmClear() }
            PhoneUi.addSection(page, rm)
        }
    }

    private fun trend(all: List<Ignition>, days: List<BatteryDay>, source: VoltSource) {
        val today = LocalDate.now().toEpochDay()
        val drop = BatteryTrend.drop(days, today, BatteryTrend.minDrop(source))
        val rest = days.filter { it.rest != null && it.day > today - BatteryTrend.WINDOW_DAYS }
        val sec = PhoneUi.section(this, getString(R.string.bat_trend))
        val (color, text) = when {
            drop != null -> PhoneUi.AMBER to getString(R.string.bat_drop, drop.days, volts(drop.volts), drop.readings)
            rest.isEmpty() && all.last().offCharging -> PhoneUi.GREY to getString(R.string.bat_hybrid)
            rest.isNotEmpty() && today - rest.last().day > BatteryTrend.FRESH_DAYS -> PhoneUi.GREY to getString(R.string.bat_old, BatteryTrend.FRESH_DAYS)
            rest.size < BatteryTrend.MIN_READINGS || rest.last().day - rest.first().day < BatteryTrend.MIN_SPAN_DAYS ->
                PhoneUi.GREY to getString(R.string.bat_few, BatteryTrend.MIN_READINGS, rest.size)
            else -> PhoneUi.GREEN to getString(R.string.bat_stable, BatteryTrend.WINDOW_DAYS)
        }
        PhoneUi.row(sec, R.drawable.ic_battery, color, text, if (drop != null) getString(R.string.bat_drop_note) else null)
            .also { it.title.textSize = 15f; it.subtitle.maxLines = 8 }
        PhoneUi.addSection(page, sec)
    }

    private fun chart(days: List<BatteryDay>, source: VoltSource) {
        val sec = PhoneUi.section(this, getString(R.string.rec_chart))
        val pad = dp(this, 14)
        val readout = TextView(this).apply {
            textSize = 14f
            setTextColor(PhoneUi.TEXT)
            setPadding(pad, pad, pad, 0)
            minLines = 2
        }
        val chart = BatteryChartView(this) { d -> readout.text = readout(d) }
        val today = LocalDate.now().toEpochDay()
        fun show() {
            val from = if (period == 0) minOf(days.first().day, today - 7) else today - period + 1
            chart.set(days, from, today)
        }
        sec.addView(readout)
        sec.addView(chart, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 220)))
        val chips = LinearLayout(this).apply { setPadding(pad, 0, pad, pad) }
        fun fill() {
            chips.removeAllViews()
            for (p in PERIODS) chips.addView(PhoneUi.button(this, if (p == 0) getString(R.string.hist_all) else getString(R.string.hist_days, p), p == period) {
                period = p
                show(); fill()
            }.apply { textSize = 13f }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(this@BatteryHistoryActivity, 6) })
        }
        fill()
        sec.addView(chips)
        PhoneUi.addSection(page, sec)
        GarageUi.hint(page, getString(if (source == VoltSource.ECU) R.string.bat_src_ecu else R.string.bat_src_adapter))
        show()
    }

    /** Legenda e, col dito sul grafico, i valori di quel giorno. */
    private fun readout(d: BatteryDay?): CharSequence = SpannableStringBuilder().apply {
        fun item(color: Int, label: Int, v: Double?) {
            append("●", ForegroundColorSpan(color), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append(" " + getString(label))
            if (d != null) append(" " + (v?.let { volts(it) + " V" } ?: "–"))
        }
        if (d != null) append(LocalDate.ofEpochDay(d.day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) + "\n")
        item(ChartColors.SERIES[0], R.string.bat_rest, d?.rest)
        append("     ")
        item(ChartColors.SERIES[1], R.string.bat_charge, d?.charge)
    }

    private fun starts(all: List<Ignition>, source: VoltSource) {
        val sec = PhoneUi.section(this, getString(R.string.bat_starts))
        val fmt = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        for (i in all.asReversed().take(MAX_STARTS)) {
            val v = i.volts[source]
            val pause = i.pauseMin
            val rest = v?.rest?.let(::volts)
            val lines = listOfNotNull(
                when {
                    rest == null -> getString(if (i.offCharging) R.string.bat_rest_charging else R.string.bat_rest_missing)
                    pause == null -> getString(R.string.bat_rest_unknown, rest)
                    !i.rested -> getString(R.string.bat_rest_short, rest, HistoryUi.duration(this, pause.toLong()))
                    else -> getString(R.string.bat_rest_v, rest, HistoryUi.duration(this, pause.toLong()))
                },
                v?.low?.let { getString(R.string.bat_low_v, volts(it)) },
                v?.charge?.let { getString(R.string.bat_charge_v, volts(it)) } ?: getString(R.string.bat_charge_missing),
            )
            PhoneUi.row(sec, R.drawable.ic_power, if (i.rested && rest != null) PhoneUi.BLUE else PhoneUi.GREY,
                fmt.format(Instant.ofEpochMilli(i.start).atZone(ZoneId.systemDefault())), lines.joinToString("\n"))
                .also { it.subtitle.maxLines = 6 }
        }
        PhoneUi.addSection(page, sec)
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setMessage(R.string.bat_clear_ask)
            .setPositiveButton(R.string.hist_delete) { _, _ -> BatteryHistory.clear(this, car, sim) { runOnUiThread { if (!isDestroyed) load() } } }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }
}

/** Pezzi comuni alle schermate dello storico OBD. */
object HistoryUi {
    /** "12 min", "3 h 05 min", "2 g 4 h". */
    fun duration(a: Activity, minutes: Long): String = when {
        minutes < 60 -> a.getString(R.string.hist_dur_min, minutes)
        minutes < 48 * 60 -> a.getString(R.string.hist_dur_h, minutes / 60, minutes % 60)
        else -> a.getString(R.string.hist_dur_d, minutes / 1440, minutes % 1440 / 60)
    }

    fun size(a: Activity, bytes: Long): String = android.text.format.Formatter.formatShortFileSize(a, bytes)

    fun label(a: Activity, text: String, size: Float = 14f, color: Int = PhoneUi.TEXT, bold: Boolean = false) = TextView(a).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }
}
