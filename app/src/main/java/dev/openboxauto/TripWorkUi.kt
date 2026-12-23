package dev.openboxauto

import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Currency
import java.util.Locale

/** Mese, anno o giorni scelti dall'utente ([from] e [to] compresi). */
data class TripPeriod(val kind: Kind, val from: LocalDate, val to: LocalDate) {
    enum class Kind { MONTH, YEAR, DAYS }

    fun move(step: Long): TripPeriod = when (kind) {
        Kind.MONTH -> month(YearMonth.from(from).plusMonths(step))
        Kind.YEAR -> year(from.year + step.toInt())
        Kind.DAYS -> this
    }

    val label: String get() = when (kind) {
        Kind.MONTH -> TripLogUi.month(YearMonth.from(from))
        Kind.YEAR -> from.year.toString()
        Kind.DAYS -> if (from == to) day(from) else day(from) + " – " + day(to)
    }

    /** Per il nome di un file. */
    val slug: String get() = when (kind) {
        Kind.MONTH -> YearMonth.from(from).toString()
        Kind.YEAR -> from.year.toString()
        Kind.DAYS -> "${from}_$to"
    }

    companion object {
        fun month(m: YearMonth) = TripPeriod(Kind.MONTH, m.atDay(1), m.atEndOfMonth())
        fun year(y: Int) = TripPeriod(Kind.YEAR, LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31))
        fun days(a: LocalDate, b: LocalDate) = TripPeriod(Kind.DAYS, minOf(a, b), maxOf(a, b))
        fun day(d: LocalDate): String = d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault()))
    }
}

/** Numeri dei totali e del rimborso, uguali sullo schermo e nel PDF. */
object TripWorkUi {

    fun unit(miles: Boolean) = if (miles) "mi" else "km"

    fun distance(s: TripSum, miles: Boolean): String = NumberFormat.getNumberInstance(Locale.getDefault()).apply {
        minimumFractionDigits = 1; maximumFractionDigits = 1
    }.format(s.distance) + " " + unit(miles)

    fun duration(ms: Long): String = ((ms + 30_000L) / 60_000L).toInt().let {
        if (it < 60) tr(R.string.trip_min, it) else tr(R.string.trip_hm, it / 60, it % 60)
    }

    /** [amount] gia' arrotondato ([TripSummary.money]) si scrive com'e'; una tariffa con tutti i suoi decimali. */
    fun money(amount: BigDecimal, currency: String): String = NumberFormat.getCurrencyInstance(Locale.getDefault()).apply {
        runCatching { this.currency = Currency.getInstance(currency) }
        val least = runCatching { Currency.getInstance(currency).defaultFractionDigits }.getOrDefault(2).coerceAtLeast(0)
        maximumFractionDigits = maxOf(least, amount.stripTrailingZeros().scale())
        minimumFractionDigits = least
    }.format(amount)

    fun rate(r: TripRate): String = money(r.perUnit, r.currency) + "/" + unit(r.miles)

    /** "135,00 €", una cifra per valuta; null senza rimborso. */
    fun amounts(s: TripSummary): String? = s.amounts.entries.joinToString(" + ") { money(it.value, it.key) }.ifEmpty { null }

    fun trips(n: Int): String = trn(R.plurals.triplog_trips, n)

    /** La valuta di una tariffa nuova: quella del paese del telefono, come per i costi del diario. */
    fun currency(): String = runCatching { Currency.getInstance(Locale.getDefault()).currencyCode }.getOrNull() ?: "EUR"

    fun time(minutes: Int): String = LocalTime.of(minutes / 60, minutes % 60).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault()))

    /** "lun, mar, mer · 08:00 – 18:00 · Tutte le auto". */
    fun rule(r: TripRule, car: String?): String = listOf(
        if (r.days.size == 7) tr(R.string.tripwork_rule_all_days)
        else r.days.sorted().joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) },
        if (r.from == r.to) tr(R.string.tripwork_rule_all_day) else time(r.from) + " – " + time(r.to),
        car ?: tr(R.string.tripwork_rule_all_cars),
    ).joinToString(" · ")
}
