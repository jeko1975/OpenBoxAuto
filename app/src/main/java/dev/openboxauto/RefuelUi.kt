package dev.openboxauto

import android.content.Context
import dev.openboxauto.obd.FuelPrefs
import dev.openboxauto.obd.FuelType
import dev.openboxauto.obd.FuelUnit
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Testi del registro dei rifornimenti ([RefuelActivity], [RefuelForm]) nelle unita' dell'app. */
object RefuelUi {

    fun num(v: Double, decimals: Int): String = String.format(Locale.getDefault(), "%.${decimals}f", v)

    fun volumeLabel(u: FuelUnit): String = tr(if (u == FuelUnit.MPG_US) R.string.fuel_unit_gal else R.string.fuel_unit_l)

    fun volume(context: Context, liters: Double): String =
        FuelPrefs.unit(context).let { num(liters / PumpValues.litersPerVolume(it), 2) + " " + volumeLabel(it) }

    fun economy(context: Context, l100: Double): String = FuelPrefs.unit(context).let { num(it.economy(l100), 1) + " " + it.economyLabel }

    /** Prezzi e costi piccoli con tre decimali. */
    fun money3(amount: Double, currency: String?): String = runCatching {
        NumberFormat.getCurrencyInstance().apply {
            if (!currency.isNullOrEmpty()) this.currency = Currency.getInstance(currency)
            minimumFractionDigits = 3
            maximumFractionDigits = 3
        }.format(amount)
    }.getOrDefault(num(amount, 3))

    fun unitPrice(context: Context, r: Refuel): String? = r.pricePerLiter?.let { p ->
        FuelPrefs.unit(context).let { money3(p * PumpValues.litersPerVolume(it), r.currency) + "/" + volumeLabel(it) }
    }

    fun perKm(context: Context, p: Pair<Double, String>): String =
        if (Trip.miles(context)) money3(p.first * Trip.KM_PER_MILE, p.second) + "/mi" else money3(p.first, p.second) + "/km"

    /** Una cifra per valuta. */
    fun spent(m: Map<String, Double>?): String? = m?.entries?.joinToString(" + ") { TripLogUi.money(it.value, it.key) }?.takeIf { it.isNotEmpty() }

    fun day(d: LocalDate): String = d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

    fun fuel(key: String): String? = FuelType.of(key)?.label

    fun problem(context: Context, p: Stretch.Problem): String = context.getString(when (p) {
        Stretch.Problem.MISSED -> R.string.refuel_problem_missed
        Stretch.Problem.BACKWARD -> R.string.refuel_problem_backward
        Stretch.Problem.MIXED -> R.string.refuel_problem_mixed
        Stretch.Problem.ABSURD -> R.string.refuel_problem_absurd
    })

    /** Il consumo del tratto che finisce con questo pieno, o perche' non c'e'. */
    fun stretch(context: Context, s: Stretch): String = listOfNotNull(
        s.l100?.let { context.getString(if (s.guess) R.string.refuel_stretch_guess else R.string.refuel_stretch, economy(context, it), CarKm.label(context, s.km)) },
        s.problem?.let { problem(context, it) },
    ).joinToString("\n")

    /** Cosa manca per avere un consumo; null se c'e'. */
    fun missing(context: Context, s: RefuelSummary): String? = when {
        s.avgL100 != null -> null
        s.stretches.isNotEmpty() -> context.getString(R.string.refuel_missing_good)
        s.refuels.none { it.full && it.km != null } -> context.getString(R.string.refuel_missing_first)
        else -> context.getString(R.string.refuel_missing_second)
    }

    /** Riga del garage. */
    fun subtitle(context: Context, carId: String): String {
        val s = Refuels.summary(context, carId)
        if (s.refuels.isEmpty()) return context.getString(R.string.refuel_row_empty)
        val month = YearMonth.now()
        return listOfNotNull(s.avgL100?.let { context.getString(R.string.refuel_row_avg, economy(context, it)) },
            spent(s.byMonth[month])?.let { TripLogUi.month(month, year = false) + ": " + it }).joinToString(" · ")
            .ifEmpty { missing(context, s) ?: context.resources.getQuantityString(R.plurals.refuel_count, s.refuels.size, s.refuels.size) }
    }

    /** Riga della pagina principale: l'auto in uso. */
    fun mainSubtitle(context: Context): String {
        val car = Garage.current(context) ?: return context.getString(R.string.refuel_row_no_car)
        if (!Refuels.fits(car)) return context.getString(R.string.refuel_row_electric)
        return subtitle(context, car.id)
    }

    /** "La stima dice il 52 % in piu' del vero". */
    fun error(context: Context, error: Double): String = (abs(error) * 100).roundToInt().let { p ->
        if (p == 0) context.getString(R.string.refuel_check_same)
        else context.getString(if (error > 0) R.string.refuel_check_more else R.string.refuel_check_less, p)
    }

    /** Scrive il CSV nel file scelto dall'utente. Bloccante. */
    fun export(context: Context, uri: android.net.Uri, car: Garage.Car): Int {
        val s = Refuels.summary(context, car.id)
        val unit = FuelPrefs.unit(context)
        val miles = Trip.miles(context)
        val road = if (miles) "mi" else "km"
        fun t(id: Int, vararg a: Any) = context.getString(id, *a)
        val labels = RefuelCsv.Labels(
            header = listOf(t(R.string.triplog_csv_date), t(R.string.triplog_csv_car), t(R.string.refuel_csv_km, road), t(R.string.fuel_garage_type),
                t(R.string.refuel_csv_volume, volumeLabel(unit)), t(R.string.refuel_csv_price, volumeLabel(unit)), t(R.string.refuel_field_total),
                t(R.string.triplog_csv_currency), t(R.string.refuel_field_full), t(R.string.refuel_csv_missed), t(R.string.refuel_csv_stretch, road),
                t(R.string.refuel_csv_economy, unit.economyLabel), t(R.string.refuel_csv_note)),
            yes = t(R.string.refuel_csv_yes), no = t(R.string.refuel_csv_no), fuel = { fuel(it).orEmpty() }, problem = { problem(context, it) },
            guess = t(R.string.refuel_km_guess), backward = t(R.string.refuel_problem_backward))
        val text = RefuelCsv.build(s, TripLog.carName(car), labels, Locale.getDefault(), ZoneId.systemDefault(), unit, miles)
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } ?: error("file non apribile")
        Diag.log("Rifornimenti: ${s.refuels.size} esportati in CSV")
        return s.refuels.size
    }
}
