package dev.openboxauto

import android.content.Context
import android.net.Uri
import dev.openboxauto.obd.FuelPrefs
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale
import kotlin.math.roundToInt

/** Testi del diario dei viaggi, uguali sul telefono ([TripLogActivity]) e sulla scheda dell'auto. */
object TripLogUi {

    fun color(tag: TripTag) = when (tag) {
        TripTag.PERSONAL -> PhoneUi.GREEN
        TripTag.WORK -> PhoneUi.BLUE
        TripTag.NONE -> PhoneUi.GREY
    }

    fun at(ms: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())

    fun pattern(skeleton: String): DateTimeFormatter =
        DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton), Locale.getDefault())

    fun time(context: Context, ms: Long): String = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(ms))

    /** "Dicembre 2026". */
    fun month(m: YearMonth, year: Boolean = true): String =
        m.atDay(1).format(DateTimeFormatter.ofPattern(if (year) "LLLL yyyy" else "LLLL", Locale.getDefault()))
            .replaceFirstChar { it.titlecase(Locale.getDefault()) }

    fun distance(context: Context, meters: Double): String {
        val miles = Trip.miles(context)
        val v = if (miles) meters / 1609.344 else meters / 1000
        return String.format(Locale.getDefault(), if (v < 100) "%.1f" else "%.0f", v) + if (miles) " mi" else " km"
    }

    fun duration(context: Context, ms: Long): String {
        val min = (ms / 60_000L).toInt()
        return if (min < 60) context.getString(R.string.trip_min, min) else context.getString(R.string.trip_hm, min / 60, min % 60)
    }

    fun speed(context: Context, kmh: Double?): String? = kmh?.let {
        if (Trip.miles(context)) "${(it / Trip.KM_PER_MILE).roundToInt()} mph" else "${it.roundToInt()} km/h"
    }

    /** Litri (o galloni) stimati, col segno di circa. */
    fun volume(context: Context, liters: Double): String = FuelPrefs.unit(context).let {
        val v = it.volume(liters)
        "≈ " + String.format(Locale.getDefault(), if (v < 100) "%.1f" else "%.0f", v) + " " + it.volumeLabel
    }

    fun economy(context: Context, l100: Double): String = FuelPrefs.unit(context).let {
        "≈ " + String.format(Locale.getDefault(), "%.1f", it.economy(l100)) + " " + it.economyLabel
    }

    fun money(amount: Double, currency: String?): String = runCatching {
        NumberFormat.getCurrencyInstance().apply {
            if (!currency.isNullOrEmpty()) this.currency = Currency.getInstance(currency)
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }.format(amount)
    }.getOrDefault(String.format(Locale.getDefault(), "%.2f", amount))

    /** Costo stimato, una cifra per valuta; null se nessun viaggio ha un costo. */
    fun cost(t: TripTotals): String? =
        t.cost.entries.joinToString(" + ") { money(it.value, it.key) }.takeIf { it.isNotEmpty() }?.let { "≈ $it" }

    /** Riga della pagina principale. */
    fun mainSubtitle(context: Context): String {
        if (!TripLog.enabled(context)) return context.getString(R.string.triplog_row_off)
        val t = TripLog.currentMonth(context)
        if (t.count == 0) return context.getString(R.string.triplog_row_empty)
        return month(YearMonth.now(), year = false) + ": " +
            context.resources.getQuantityString(R.plurals.triplog_trips, t.count, t.count) + ", " + distance(context, t.meters)
    }

    /** Scrive il CSV nel file scelto dall'utente. Bloccante. */
    fun export(context: Context, uri: Uri, trips: List<TripRecord>, places: Boolean) {
        val miles = Trip.miles(context)
        val km = if (miles) "mi" else "km"
        val kmh = if (miles) "mph" else "km/h"
        fun s(id: Int, vararg a: Any) = context.getString(id, *a)
        val labels = TripCsv.Labels(
            header = listOf(s(R.string.triplog_csv_date), s(R.string.triplog_csv_start), s(R.string.triplog_csv_end), s(R.string.triplog_csv_tag),
                s(R.string.triplog_csv_car), s(R.string.triplog_csv_distance, km), s(R.string.triplog_csv_driving), s(R.string.triplog_csv_total),
                s(R.string.triplog_csv_avg, kmh), s(R.string.triplog_csv_max, kmh), s(R.string.triplog_csv_liters),
                s(R.string.triplog_csv_l100), s(R.string.triplog_csv_price), s(R.string.triplog_csv_cost),
                s(R.string.triplog_csv_currency), s(R.string.triplog_csv_note), s(R.string.triplog_csv_from), s(R.string.triplog_csv_to)),
            tag = { if (it == TripTag.NONE) "" else s(it.labelRes) },
            noFuel = s(R.string.triplog_no_fuel), estimate = s(R.string.triplog_csv_estimate),
            partial = { s(R.string.triplog_csv_partial, it) }, noPrice = s(R.string.triplog_no_price),
            extra = listOf(s(R.string.tripwork_note), s(R.string.tripwork_csv_rate, km), s(R.string.tripwork_amount), s(R.string.tripwork_csv_currency)))
        val text = TripCsv.build(trips, labels, Locale.getDefault(), ZoneId.systemDefault(), miles, places, TripRates.all(context))
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } ?: error("file non apribile")
        Diag.log("Diario dei viaggi: ${trips.size} viaggi esportati in CSV${if (places) ", con i luoghi" else ""}")
    }
}
