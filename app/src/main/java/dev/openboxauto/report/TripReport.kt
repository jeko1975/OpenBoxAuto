package dev.openboxauto.report

import dev.openboxauto.R
import dev.openboxauto.TripPeriod
import dev.openboxauto.TripRecord
import dev.openboxauto.TripSummary
import dev.openboxauto.TripTag
import dev.openboxauto.TripWorkUi
import dev.openboxauto.tr
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Quello che va nel riepilogo. Luoghi e totali dei viaggi non di lavoro entrano solo con [places] e [others]. */
class TripReportData(
    val period: TripPeriod,
    val trips: List<TripRecord>,
    val summary: TripSummary,
    val miles: Boolean,
    val today: LocalDate,
    val zone: ZoneId,
    val places: Boolean = false,
    val others: Boolean = false,
    /** Nome di adesso di un'auto del garage, null se non c'e' piu'. */
    val carName: (String) -> String? = { null },
)

/**
 * Riepilogo stampabile dei viaggi di lavoro col rimborso: di solito lo si da' al datore di lavoro, quindi dei viaggi
 * personali non c'e' niente se l'utente non li chiede. I viaggi non segnati si dicono sempre: il conto non e' completo.
 */
object TripReport {

    fun blocks(d: TripReportData): List<Block> = buildList {
        val s = d.summary
        add(Block.Title(tr(R.string.tripwork_pdf_title), listOf(d.period.label, tr(R.string.tripwork_pdf_made, TripPeriod.day(d.today)))))
        add(Block.Heading(tr(R.string.tripwork_pdf_work)))
        if (s.work.count == 0) add(Block.Paragraph(tr(R.string.tripwork_none_work)))
        else {
            add(Block.Field(tr(R.string.tripwork_col_trips), s.work.count.toString()))
            add(Block.Field(tr(R.string.trip_distance), TripWorkUi.distance(s.work, d.miles)))
            add(Block.Field(tr(R.string.tripwork_col_driving), TripWorkUi.duration(s.work.drivingMs)))
            add(Block.Field(tr(R.string.tripwork_amount), TripWorkUi.amounts(s) ?: tr(R.string.tripwork_no_rate)))
        }
        val open = s.of(TripTag.NONE).count
        if (open > 0) add(Block.Paragraph(tr(R.string.tripwork_open, open), TextStyle.STRONG, Ink.ACCENT))
        if (s.work.count > 0) {
            cars(d)
            list(d)
        }
        if (d.others) {
            add(Block.Heading(tr(R.string.tripwork_pdf_all)))
            add(Block.Table(listOf(tr(R.string.triplog_csv_tag), tr(R.string.tripwork_col_trips), tr(R.string.trip_distance), tr(R.string.tripwork_col_driving)),
                listOf(TripTag.WORK, TripTag.PERSONAL, TripTag.NONE).map { t -> s.of(t).let { listOf(Cell(tr(t.labelRes)), Cell("${it.count}"), Cell(TripWorkUi.distance(it, d.miles)), Cell(TripWorkUi.duration(it.drivingMs))) } },
                listOf(2f, 1f, 1.4f, 1.4f), right = setOf(1, 2, 3)))
        }
        add(Block.Box(tr(R.string.tripwork_measured) + " " + tr(R.string.tripwork_pdf_rate_note)))
    }

    private fun name(d: TripReportData, c: TripSummary.Car) = c.id?.let(d.carName) ?: c.name ?: tr(R.string.tripwork_no_car)

    private fun MutableList<Block>.cars(d: TripReportData) {
        val cars = d.summary.cars.filter { it.work.count > 0 }
        add(Block.Heading(tr(R.string.tripwork_by_car)))
        val rows = cars.map { c ->
            listOf(Cell(name(d, c)), Cell("${c.work.count}"), Cell(TripWorkUi.distance(c.work, d.miles)), Cell(c.rate?.let(TripWorkUi::rate) ?: tr(R.string.tripwork_no_rate)),
                Cell(c.amount?.let { TripWorkUi.money(it, c.rate!!.currency) } ?: "—"))
        }
        val total = listOf(tr(R.string.tripwork_total), "${d.summary.work.count}", TripWorkUi.distance(d.summary.work, d.miles), "", TripWorkUi.amounts(d.summary) ?: "—").map { Cell(it, strong = true) }
        add(Block.Table(listOf(R.string.triplog_car, R.string.tripwork_col_trips, R.string.trip_distance, R.string.tripwork_rate, R.string.tripwork_amount).map { tr(it) },
            if (rows.size > 1) rows + listOf(total) else rows, listOf(2.2f, 0.9f, 1.4f, 1.5f, 1.4f), right = setOf(1, 2, 3, 4)))
        val without = d.summary.workWithoutRate
        if (without.count > 0 && d.summary.amounts.isNotEmpty())
            add(Block.Paragraph(tr(R.string.tripwork_without_rate, TripWorkUi.distance(without, d.miles)), TextStyle.STRONG, Ink.ACCENT))
    }

    private fun MutableList<Block>.list(d: TripReportData) {
        val trips = d.trips.filter { it.tag == TripTag.WORK }.sortedBy { it.start }
        val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(Locale.getDefault())
        val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault())
        val names = d.summary.cars.associate { it.id to name(d, it) }
        class Column(val head: Int, val weight: Float, val text: (TripRecord) -> String)
        fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(d.zone)
        val columns = listOfNotNull(
            Column(R.string.triplog_csv_date, 1.35f) { date.format(at(it.start)) },
            Column(R.string.tripwork_col_time, 1.6f) { time.format(at(it.start)) + " – " + time.format(at(it.end)) },
            Column(R.string.triplog_car, 1.6f) { names[it.carId].orEmpty() }.takeIf { trips.map { t -> t.carId }.distinct().size > 1 },
            Column(R.string.tripwork_col_route, 2.2f) { if (it.from == null && it.to == null) "—" else (it.from ?: "?") + " → " + (it.to ?: "?") }.takeIf { d.places },
            Column(R.string.tripwork_note, 2.2f) { it.note.orEmpty() }.takeIf { trips.any { t -> t.note != null } },
            Column(R.string.trip_distance, 1.35f) { TripWorkUi.distance(TripSummary.of(listOf(it), emptyMap(), d.miles).work, d.miles) },
        )
        add(Block.Heading(tr(R.string.tripwork_pdf_list)))
        add(Block.Table(columns.map { tr(it.head) }, trips.map { t -> columns.map { Cell(it.text(t)) } }, columns.map { it.weight },
            right = setOf(columns.lastIndex), repeatHead = true))
    }
}
