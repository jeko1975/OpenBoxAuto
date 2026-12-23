package dev.openboxauto

import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.ZoneId
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Diario in CSV, come lo apre Excel nella lingua del telefono: in italiano punto e virgola fra le
 * colonne, virgola nei decimali e date gg/mm/aaaa. UTF-8 con BOM (senza, Excel sbaglia le accentate)
 * e righe CRLF. I tempi sono minuti interi, che si sommano. Un dato che manca e' una cella vuota, e la
 * colonna delle note dice perche'.
 */
object TripCsv {

    /** Testi gia' tradotti; [header] ha due voci in piu' in fondo per partenza e arrivo. */
    class Labels(
        val header: List<String>,
        val tag: (TripTag) -> String,
        val noFuel: String,
        val estimate: String,
        /** Riceve la strada coperta dai dati, gia' scritta con l'unita'. */
        val partial: (String) -> String,
        val noPrice: String,
    )

    fun build(trips: List<TripRecord>, labels: Labels, locale: Locale, zone: ZoneId, miles: Boolean, places: Boolean): String {
        val point = DecimalFormatSymbols.getInstance(locale).decimalSeparator
        val sep = if (point == ',') ';' else ','
        val pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(FormatStyle.SHORT, null, IsoChronology.INSTANCE, locale)
        val date = DateTimeFormatter.ofPattern(pattern.replace(Regex("[yu]+"), "yyyy"), locale)
        val time = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
        val perKm = if (miles) 1 / Trip.KM_PER_MILE.toDouble() else 1.0

        fun num(v: Double?, decimals: Int) = v?.let { "%.${decimals}f".format(Locale.ROOT, it).replace('.', point) }.orEmpty()
        fun cell(s: String): String {
            // Un nome che comincia come una formula Excel lo eseguirebbe.
            val safe = if (s.isNotEmpty() && s[0] in "=+-@\t\r") "'$s" else s
            return if (safe.any { it == sep || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
        }
        fun note(t: TripRecord): String = when {
            t.liters == null -> labels.noFuel
            else -> listOfNotNull(
                if (t.partialFuel) labels.partial(num(t.fuelMeters / 1000 * perKm, 1) + if (miles) " mi" else " km") else labels.estimate,
                labels.noPrice.takeIf { t.cost == null },
            ).joinToString(". ")
        }

        val out = StringBuilder("\uFEFF")
        fun line(cells: List<String>) { cells.joinTo(out, sep.toString()); out.append("\r\n") }
        val columns = labels.header.size - if (places) 0 else 2
        line(labels.header.take(columns).map(::cell))
        for (t in trips.sortedBy { it.start }) {
            val start = Instant.ofEpochMilli(t.start).atZone(zone)
            val end = Instant.ofEpochMilli(t.end).atZone(zone)
            line(listOf(
                date.format(start), time.format(start), time.format(end), cell(labels.tag(t.tag)), cell(t.carName.orEmpty()),
                num(t.meters / 1000 * perKm, 1), num(t.drivingMs / 60_000.0, 0), num(t.totalMs / 60_000.0, 0),
                num(t.avgKmh?.times(perKm), 0), num(t.maxKmh.takeIf { it > 0 }?.times(perKm), 0),
                num(t.liters, 2), num(t.l100, 1), num(t.pricePerLiter.takeIf { t.liters != null }, 3), num(t.cost, 2),
                t.currency.takeIf { t.cost != null }.orEmpty(), cell(note(t)),
                cell(t.from.orEmpty()), cell(t.to.orEmpty()),
            ).take(columns))
        }
        return out.toString()
    }
}
