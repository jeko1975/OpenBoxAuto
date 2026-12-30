package dev.openboxauto.report

import android.content.Context
import dev.openboxauto.CarKm
import dev.openboxauto.Garage
import dev.openboxauto.R
import dev.openboxauto.obd.BatteryHistory
import dev.openboxauto.obd.BatteryText
import dev.openboxauto.obd.BatteryTrend
import dev.openboxauto.obd.FaultKind
import dev.openboxauto.obd.FaultLog
import dev.openboxauto.obd.FaultRecord
import dev.openboxauto.obd.FaultText
import dev.openboxauto.obd.FreezePid
import dev.openboxauto.obd.Ignition
import dev.openboxauto.obd.ObdDiagInfo
import dev.openboxauto.obd.ObdDiagView
import dev.openboxauto.obd.ObdDtcInfo
import dev.openboxauto.obd.ObdPid
import dev.openboxauto.obd.Odometer
import dev.openboxauto.obd.Outcome
import dev.openboxauto.obd.QuickCheck
import dev.openboxauto.obd.VoltSource
import dev.openboxauto.Units
import dev.openboxauto.tr
import dev.openboxauto.trn
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Quello che va nel rapporto. [car] null = simulatore. Targa e telaio entrano solo con [plate] e [vin]. */
class ReportData(
    val car: Garage.Car?,
    val sim: Boolean,
    val now: Long,
    val km: CarKm.Value?,
    val log: FaultLog,
    val psa: Boolean,
    val battery: List<Ignition>,
    val plate: Boolean = false,
    val vin: Boolean = false,
    /** Il controllo rapido di adesso; null ad auto scollegata: vale solo su valori appena letti. */
    val check: List<QuickCheck.Finding>? = null,
)

/**
 * Testo del rapporto per il meccanico: cosa si e' letto e quando, guasti con la loro storia, dati salvati al
 * guasto, batteria, controlli sulle emissioni. Quello che non si e' letto si dice, e non si da' mai una causa.
 */
object ReportContent {

    fun blocks(context: Context, d: ReportData): List<Block> = buildList {
        add(Block.Title(tr(R.string.rp_title), emptyList()))
        if (d.sim) add(Block.Paragraph(tr(R.string.rp_sim), TextStyle.STRONG, Ink.BAD))
        car(context, d)
        check(d)
        readings(d)
        faults(context, d)
        freeze(d)
        traction(context, d)
        battery(d)
        readiness(d)
        add(Block.Box(tr(R.string.rp_limit)))
    }

    // ---- auto ----

    private fun plain(s: String) = s.filter { it.isLetterOrDigit() }.uppercase()

    /** Il nome dato all'auto, se non contiene targa o telaio: quelli si scrivono solo se l'utente li spunta. */
    internal fun name(c: Garage.Car): String? =
        c.name.trim().takeIf { n -> n.isNotEmpty() && listOf(c.plate, c.vin).map(::plain).none { it.length >= 4 && it in plain(n) } }

    private fun MutableList<Block>.car(context: Context, d: ReportData) {
        d.car?.let { c ->
            val model = listOf(c.effectiveMake, c.model, c.effectiveYear.takeIf { it > 0 }?.toString().orEmpty()).filter { it.isNotBlank() }.joinToString(" ")
            val name = name(c)
            if (name != null || model.isEmpty()) add(Block.Field(tr(R.string.rp_car), name ?: tr(R.string.garage_unnamed)))
            if (model.isNotEmpty()) add(Block.Field(tr(R.string.rp_model), model))
            if (d.plate && c.plate.isNotBlank()) add(Block.Field(tr(R.string.garage_plate), c.plate))
            if (d.vin && c.vin.isNotBlank()) add(Block.Field(tr(R.string.rp_vin), c.vin))
        }
        add(Block.Field(tr(R.string.km_title), d.km?.let { v ->
            val km = CarKm.label(context, v.km)
            when (v.origin) {
                CarKm.Origin.CAR -> tr(R.string.km_from_car, km, FaultText.day(v.at))
                CarKm.Origin.MANUAL -> tr(R.string.km_by_hand, km, FaultText.day(v.at))
                CarKm.Origin.ESTIMATE -> tr(R.string.km_estimate, km, CarKm.label(context, v.base.km), FaultText.day(v.base.at))
            }
        } ?: tr(R.string.rp_km_unknown), if (d.km == null) Ink.MUTED else Ink.TEXT))
        add(Block.Field(tr(R.string.rp_date), FaultText.time(d.now)))
    }

    // ---- controllo rapido ----

    private fun ink(l: QuickCheck.Level) = when (l) { QuickCheck.Level.OK -> Ink.GOOD; QuickCheck.Level.WARN -> Ink.ACCENT; QuickCheck.Level.BAD -> Ink.BAD }

    private fun MutableList<Block>.check(d: ReportData) {
        val all = d.check ?: return
        add(Block.Heading(tr(R.string.qc_title)))
        val worst = QuickCheck.verdict(all)
        add(Block.Paragraph(tr(when (worst) { QuickCheck.Level.OK -> R.string.qc_ok; QuickCheck.Level.WARN -> R.string.qc_warn; QuickCheck.Level.BAD -> R.string.qc_bad }), TextStyle.STRONG, ink(worst)))
        for (f in all) add(Block.Paragraph((if (f.level == QuickCheck.Level.OK) "" else "! ") + ObdDiagView.text(f), color = if (f.level == QuickCheck.Level.OK) Ink.TEXT else ink(f.level)))
    }

    // ---- cosa si e' letto ----

    /** Esito dell'ultima lettura di [key]; [full] = quando e' riuscita per intero l'ultima volta. */
    private fun result(log: FaultLog, key: String, full: Long?, ok: () -> Cell): Cell {
        val t = log.tries[key] ?: return Cell(tr(R.string.rp_never), Ink.BAD)
        if (t.complete) return ok()
        val text = ObdDiagInfo.problem(t.outcome) ?: tr(R.string.obd_diag_partial)
        return Cell(if (full != null) text + "\n" + tr(R.string.rp_last_full, FaultText.time(full)) else text,
            if (t.outcome == Outcome.UNSUPPORTED) Ink.MUTED else Ink.BAD)
    }

    private fun MutableList<Block>.readings(d: ReportData) {
        val log = d.log
        fun row(name: String, key: String, full: Long?, ok: () -> Cell) =
            listOf(Cell(name), result(log, key, full, ok), Cell(log.tries[key]?.let { FaultText.time(it.at) } ?: "—", Ink.MUTED))
        fun codes(name: Int, kind: FaultKind) = row(tr(name), kind.key, log.readAt(kind)) {
            val n = log.faults.values.count { kind in it.present }
            if (n == 0) Cell(tr(R.string.obd_diag_no_codes), Ink.GOOD) else Cell(trn(R.plurals.rp_codes, n))
        }
        add(Block.Heading(tr(R.string.rp_readings)))
        add(Block.Table(listOf(tr(R.string.rp_col_reading), tr(R.string.rp_col_result), tr(R.string.rp_col_when)), listOfNotNull(
            row(tr(R.string.obd_mil), FaultLog.READINESS, log.readiness?.at) {
                val on = log.readiness?.sinceClear?.any { it.mil }
                when (on) { null -> Cell(tr(R.string.rp_never), Ink.BAD); true -> Cell(tr(R.string.obd_mil_on), Ink.BAD); false -> Cell(tr(R.string.obd_mil_off)) }
            },
            codes(R.string.rp_r_stored, FaultKind.STORED),
            if (d.psa) codes(R.string.obd_diag_maker, FaultKind.MAKER) else null,
            codes(R.string.rp_r_pending, FaultKind.PENDING),
            codes(R.string.rp_r_permanent, FaultKind.PERMANENT),
            row(tr(R.string.obd_diag_freeze), FaultLog.FREEZE, null) {
                Cell(tr(if (log.freeze.isEmpty()) R.string.obd_diag_freeze_none else R.string.rp_read))
            },
            row(tr(R.string.obd_diag_readiness), FaultLog.READINESS, log.readiness?.at) {
                Cell(tr(if (log.readiness?.sinceClear.orEmpty().none { it.done.isNotEmpty() }) R.string.obd_diag_readiness_none else R.string.rp_read))
            },
        ), listOf(1.25f, 1.5f, 0.95f)))
        add(Block.Paragraph(tr(R.string.rp_dates), TextStyle.SMALL, Ink.MUTED))
    }

    // ---- guasti ----

    private fun MutableList<Block>.faults(context: Context, d: ReportData) {
        val (on, off) = FaultText.sorted(d.log).partition { it.active }
        val read = d.log.readAt(FaultKind.STORED)
        add(Block.Heading(tr(R.string.fh_active)))
        if (on.isEmpty()) add(if (read == null) Block.Paragraph(tr(R.string.rp_unknown), color = Ink.BAD)
            else Block.Paragraph(tr(R.string.rp_none, FaultText.time(read)), color = Ink.GOOD))
        on.forEach { add(fault(context, it, d, Ink.BAD)) }
        if (off.isNotEmpty()) {
            add(Block.Heading(tr(R.string.fh_past)))
            off.forEach { add(fault(context, it, d, Ink.MUTED)) }
        }
    }

    private fun fault(context: Context, r: FaultRecord, d: ReportData, color: Int): Block.Fault {
        fun km(o: Odometer?) = o?.let { FaultText.km(context, it) }
        fun line(vararg parts: String?) = listOfNotNull(*parts).joinToString(" · ").takeIf { it.isNotEmpty() }
        val ecus = r.kinds.values.flatMap { it.ecus }.filter { it.isNotEmpty() }.distinct().sorted()
        return Block.Fault(r.code, FaultText.status(r), color, ObdDtcInfo.describe(r.code, d.psa, d.car?.effectiveMake.orEmpty()).orEmpty(), listOfNotNull(
            line(FaultText.first(r), km(r.firstKm)),
            r.before?.let { tr(R.string.fh_before, FaultText.time(it)) },
            line(tr(R.string.rp_last_seen, FaultText.time(r.last)), km(r.lastKm)),
            line(FaultText.returns(r), FaultText.clear(r)),
            if (ecus.isEmpty()) null else tr(R.string.obd_diag_ecu, ecus.joinToString(", ")),
        ))
    }

    // ---- dati salvati al guasto ----

    private fun MutableList<Block>.freeze(d: ReportData) {
        add(Block.Heading(tr(R.string.obd_diag_freeze)))
        val order = FaultText.sorted(d.log).map { it.code }
        val rows = d.log.freeze.values.sortedBy { f -> order.indexOf(f.frame.code).let { if (it < 0) order.size else it } }.mapNotNull { f ->
            FreezePid.rows(f.frame.values).takeIf { it.isNotEmpty() }?.let { f to it }
        }
        if (rows.isEmpty()) add(result(d.log, FaultLog.FREEZE, null) { Cell(tr(R.string.obd_diag_freeze_none)) }.let { Block.Paragraph(it.text, color = it.color) })
        for ((f, values) in rows) {
            add(Block.Values(tr(R.string.obd_diag_freeze_code, f.frame.code), tr(R.string.fh_freeze_read, FaultText.time(f.at)), values))
        }
    }

    // ---- batteria di trazione ----

    /** L'ultima lettura della batteria di un'elettrica o ibrida, per chi la compra o la vende; niente se l'auto non ne ha. */
    private fun MutableList<Block>.traction(context: Context, d: ReportData) {
        val e = d.log.ev.lastOrNull() ?: return
        fun v(p: ObdPid) = e.values[p.name]
        fun field(p: ObdPid, color: Int = Ink.TEXT) { v(p)?.let { add(Block.Field(p.label, p.text(it), color)) } }
        add(Block.Heading(tr(R.string.rp_ev)))
        v(ObdPid.EV_SOH)?.let { field(ObdPid.EV_SOH, if (it >= 80) Ink.GOOD else if (it >= 70) Ink.ACCENT else Ink.BAD) }
        // Il confronto ha senso solo fra letture lontane.
        d.log.ev.firstOrNull { ObdPid.EV_SOH.name in it.values }?.takeIf { e.at - it.at > EV_APART_MS && v(ObdPid.EV_SOH) != null }?.let {
            add(Block.Field(tr(R.string.rp_ev_before), listOfNotNull(ObdPid.EV_SOH.text(it.values.getValue(ObdPid.EV_SOH.name)), FaultText.day(it.at), it.km?.let { k -> FaultText.km(context, k) }).joinToString(" · ")))
        }
        for (p in listOf(ObdPid.EV_SOC, ObdPid.EV_RANGE, ObdPid.EV_VOLTAGE)) field(p)
        if (e.cells.isNotEmpty()) add(Block.Field(tr(R.string.cells_title), ObdDiagView.summary(e.cells)))
        else for (p in listOf(ObdPid.EV_CELL_MIN, ObdPid.EV_CELL_MAX, ObdPid.EV_CELL_DELTA)) field(p)
        for (p in listOf(ObdPid.EV_TEMP, ObdPid.EV_TEMP_MIN, ObdPid.EV_TEMP_MAX, ObdPid.EV_ENERGY_IN, ObdPid.EV_ENERGY_OUT)) field(p)
        val km = e.km?.km ?: 0
        // Da nuova: energia uscita su tutti i chilometri. Fuori da questi limiti uno dei due numeri non e' quello che sembra.
        v(ObdPid.EV_ENERGY_OUT)?.takeIf { km >= 1000 }?.let { it / km * 100 }?.takeIf { it in 5.0..60.0 }?.let { add(Block.Field(tr(R.string.rp_ev_life), Units.energyUse(it))) }
        add(Block.Paragraph(tr(R.string.fh_freeze_read, FaultText.time(e.at)), TextStyle.SMALL, Ink.MUTED))
        add(Block.Paragraph(tr(R.string.rp_ev_note), TextStyle.SMALL, Ink.MUTED))
    }

    private const val EV_APART_MS = 30 * 86_400_000L

    // ---- batteria ----

    private fun MutableList<Block>.battery(d: ReportData) {
        add(Block.Heading(tr(R.string.rp_battery)))
        val source = BatteryTrend.source(d.battery, BatteryHistory::dayOf)
        val days = BatteryTrend.days(d.battery, source, BatteryHistory::dayOf)
        if (days.isEmpty()) {
            add(Block.Paragraph(tr(if (d.battery.lastOrNull()?.offCharging == true) R.string.bat_hybrid else R.string.rp_bat_none), color = Ink.MUTED))
            return
        }
        fun last(value: Double?, day: Long?) = if (value == null || day == null) Cell(tr(R.string.rp_never), Ink.MUTED) else
            Cell(tr(R.string.rp_volts, BatteryText.volts(value), LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))))
        val rest = days.lastOrNull { it.rest != null }
        val charge = days.lastOrNull { it.charge != null }
        for ((label, c) in listOf(R.string.bat_rest to last(rest?.rest, rest?.day), R.string.bat_charge to last(charge?.charge, charge?.day)))
            add(Block.Field(tr(label), c.text, c.color))
        val (level, text) = BatteryText.trend(d.battery, days, source, BatteryHistory.dayOf(d.now))
        add(Block.Field(tr(R.string.bat_trend), text))
        val notes = listOfNotNull(if (level == BatteryText.Level.DROP) tr(R.string.bat_drop_note) else null,
            tr(if (source == VoltSource.ECU) R.string.bat_src_ecu else R.string.bat_src_adapter))
        notes.forEach { add(Block.Paragraph(it, TextStyle.SMALL, Ink.MUTED)) }
    }

    // ---- controlli sulle emissioni ----

    private fun MutableList<Block>.readiness(d: ReportData) {
        add(Block.Heading(tr(R.string.obd_diag_readiness)))
        val r = d.log.readiness
        val ecus = r?.sinceClear.orEmpty().filter { it.done.isNotEmpty() }
        if (r == null || ecus.isEmpty()) {
            add(result(d.log, FaultLog.READINESS, null) { Cell(tr(R.string.obd_diag_readiness_none)) }.let { Block.Paragraph(it.text, color = it.color) })
            return
        }
        val trips = r.thisTrip.filter { it.done.isNotEmpty() }
        ecus.forEachIndexed { i, e ->
            // Senza sapere chi risponde, le due letture si abbinano solo con una centralina.
            val t = trips.firstOrNull { it.ecu == e.ecu }?.takeIf { ecus.size == 1 || e.ecu.isNotEmpty() }
            val left = e.done.count { !it.value }
            add(Block.Sub(listOfNotNull(if (ecus.size > 1) tr(R.string.obd_diag_ecu, e.ecu.ifEmpty { "${i + 1}" }) else null,
                tr(if (e.diesel) R.string.obd_diag_diesel else R.string.obd_diag_spark),
                if (left == 0) tr(R.string.obd_diag_all_done) else trn(R.plurals.obd_diag_left, left)).joinToString(" · "),
                tr(R.string.fh_freeze_read, FaultText.time(r.at))))
            add(Block.Table(listOfNotNull(tr(R.string.obd_diag_check), tr(R.string.obd_diag_since_clear), t?.let { tr(R.string.obd_diag_this_trip) }),
                e.done.map { (m, done) -> listOfNotNull(Cell(ObdDiagInfo.monitor(m)), done(done), t?.let { x -> x.done[m]?.let(::done) ?: Cell("—", Ink.MUTED) }) },
                if (t != null) listOf(1.8f, 1f, 1f) else listOf(1.8f, 1f)))
        }
        add(Block.Paragraph(tr(R.string.obd_diag_readiness_note), TextStyle.SMALL, Ink.MUTED))
    }

    private fun done(done: Boolean) = if (done) Cell(tr(R.string.obd_diag_done), Ink.GOOD) else Cell(tr(R.string.obd_diag_not_done), Ink.ACCENT)
}
