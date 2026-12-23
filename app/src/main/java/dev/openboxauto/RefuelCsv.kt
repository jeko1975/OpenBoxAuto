package dev.openboxauto

import dev.openboxauto.obd.FuelUnit
import java.text.DecimalFormatSymbols
import java.time.ZoneId
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Registro dei rifornimenti in CSV, con le stesse regole di [TripCsv] (Excel nella lingua del telefono, BOM, CRLF). Volumi,
 * chilometri e consumi nelle unita' dell'app; il consumo sta sulla riga del pieno che chiude il tratto, e se non si
 * calcola la nota dice perche'.
 */
object RefuelCsv {

    /** Testi gia' tradotti. */
    class Labels(val header: List<String>, val yes: String, val no: String, val fuel: (String) -> String, val problem: (Stretch.Problem) -> String,
                 val guess: String, val backward: String)

    fun build(s: RefuelSummary, car: String?, labels: Labels, locale: Locale, zone: ZoneId, unit: FuelUnit, miles: Boolean): String {
        val point = DecimalFormatSymbols.getInstance(locale).decimalSeparator
        val sep = if (point == ',') ';' else ','
        val pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(FormatStyle.SHORT, null, IsoChronology.INSTANCE, locale)
        val date = DateTimeFormatter.ofPattern(pattern.replace(Regex("[yu]+"), "yyyy"), locale)
        val perKm = if (miles) 1 / Trip.KM_PER_MILE.toDouble() else 1.0
        val volume = PumpValues.litersPerVolume(unit)

        fun num(v: Double?, decimals: Int) = v?.let { "%.${decimals}f".format(Locale.ROOT, it).replace('.', point) }.orEmpty()
        fun cell(t: String): String {
            val safe = if (t.isNotEmpty() && t[0] in "=+-@\t\r") "'$t" else t // Excel lo eseguirebbe
            return if (safe.any { it == sep || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
        }
        val out = StringBuilder("\uFEFF")
        fun line(cells: List<String>) { cells.joinTo(out, sep.toString()) { cell(it) }; out.append("\r\n") }
        line(labels.header)
        for (r in s.refuels) {
            val st = s.byEnd[r.id]
            val note = listOfNotNull(st?.problem?.let(labels.problem),
                labels.backward.takeIf { r.id in s.backward && st?.problem != Stretch.Problem.BACKWARD }, labels.guess.takeIf { r.kmGuess })
            line(listOf(date.format(r.day(zone)), car.orEmpty(), num(r.km?.times(perKm), 0), labels.fuel(r.fuel), num(r.liters / volume, 2),
                num(r.pricePerLiter?.times(volume), 3), num(r.total, 2), r.currency.takeIf { r.total != null }.orEmpty(),
                if (r.full) labels.yes else labels.no, if (r.missedBefore) labels.yes else labels.no,
                num(st?.km?.times(perKm)?.takeIf { st.l100 != null }, 0), num(st?.l100?.let { unit.economy(it) }, 1), note.joinToString(". ")))
        }
        return out.toString()
    }
}
