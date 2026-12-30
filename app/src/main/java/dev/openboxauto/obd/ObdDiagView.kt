package dev.openboxauto.obd

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.Diag
import dev.openboxauto.R
import dev.openboxauto.tr
import dev.openboxauto.trn

/**
 * Pagina delle anomalie: spia, codici per tipo, dati salvati al momento del guasto, controlli
 * sulle emissioni e test interni. La stessa nel cruscotto OBD (auto e telefono) e nei dettagli
 * sul telefono; in marcia solo spia e codici. [scale] moltiplica misure e testi; [onCode] =
 * tocco su un codice (sul telefono lo cerca in rete); [onHistory] = apre lo storico dei guasti (solo sul telefono).
 */
class ObdDiagView(private val a: Activity, private val onHistory: (() -> Unit)? = null, private val onCode: ((String) -> Unit)? = null) {

    var scale = 1f
    /** L'auto si muove: con isteresi, per non cambiare pagina a ogni semaforo. */
    var moving = false
        private set
    /** Elenco intero dei test, non solo quelli fuori limite. */
    private var allTests = false
    /** Controllo rapido chiesto e non ancora finito, e quello che ha trovato. */
    private var asked = false
    private var checked: List<QuickCheck.Finding>? = null
    private var many = false
    private var psa = false
    private var make = ""
    private fun by(ecu: String) = if (many && ecu.isNotEmpty()) " · " + tr(R.string.obd_diag_ecu, ecu) else ""
    /** Cosa si vede: se non cambia non serve ricostruire. */
    fun key(s: Obd.State): String =
        listOf(s.status, s.mil, s.dtcs, s.dtcReading, s.dtcFailed, s.diag, s.diagReading, s.testsReading, s.scan, s.cells, moving, allTests, asked, checked,
            FaultText.briefKey(FaultHistory.live)).joinToString("|")

    /**
     * Da chiamare a ogni aggiornamento: tiene il conto del movimento e, con la pagina aperta e
     * l'auto ferma, chiede la diagnosi se non c'e' ancora.
     */
    fun track(s: Obd.State, visible: Boolean) {
        val speed = s.values[ObdPid.SPEED.pid]
        if (speed != null) { if (speed >= MOVING_KMH) moving = true else if (speed < 1) moving = false }
        val speedKnown = speed != null || s.supported?.contains(ObdPid.SPEED.pid) != true
        if (visible && speedKnown && !moving && s.status == Obd.Status.CONNECTED && !s.diagReading && s.diag?.pending == null) {
            Obd.requestDiagnosis()
        }
    }

    /** Rilegge i codici e, ad auto ferma, il resto della diagnosi (i test interni se gia' letti). */
    fun reread() {
        Obd.requestDtcs()
        if (moving) return
        Obd.requestDiagnosis()
        if (Obd.state.diag?.tests != null) Obd.requestDiagnosis(tests = true)
    }

    private fun px(v: Float) = (v * a.resources.displayMetrics.density * scale).toInt()

    private fun label(t: String, color: Int = Color.WHITE, size: Float = 14f, bold: Boolean = false) = TextView(a).apply {
        text = t
        setTextColor(color)
        textSize = size * scale
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun LinearLayout.line(t: String, color: Int = Color.WHITE, size: Float = 14f, bold: Boolean = false, top: Float = 0f) =
        addView(label(t, color, size, bold).apply { setPadding(0, px(top), 0, 0) })

    private fun LinearLayout.heading(t: String) = addView(label(t.uppercase(), ObdUi.ACCENT, 12f, true).apply {
        letterSpacing = 0.1f
        setPadding(0, px(14f), 0, px(4f))
    })

    private fun LinearLayout.row(name: String, value: String, color: Int = Color.WHITE) = addView(LinearLayout(a).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, px(2f), 0, px(2f))
        addView(label(name, ObdUi.OFF, 14f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(label(value, color, 15f).apply { gravity = Gravity.END; setPadding(px(8f), 0, 0, 0) })
    })

    private fun LinearLayout.button(t: String, onClick: () -> Unit) = addView(label(t, Color.WHITE, 15f).apply {
        setPadding(px(14f), px(10f), px(14f), px(10f))
        background = GradientDrawable().apply { setColor(0xFF2A3340.toInt()); cornerRadius = px(10f).toFloat() }
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = px(6f) }
    })

    /** [changed] = l'elenco dei test si e' aperto o chiuso: chi mostra la pagina la rifa'. */
    fun fill(box: LinearLayout, title: String, s: Obd.State, changed: () -> Unit) = with(box) {
        heading(title)
        s.mil?.let { row(tr(R.string.obd_mil), tr(if (it) R.string.obd_mil_on else R.string.obd_mil_off), if (it) ObdUi.WAIT else ObdUi.OK) }
        val connected = s.status == Obd.Status.CONNECTED
        val d = s.diag
        if (d?.stored == null) {
            when {
                !connected -> line(tr(R.string.obd_dtc_wait), ObdUi.OFF)
                s.dtcFailed -> line(tr(R.string.obd_dtc_failed), ObdUi.BAD)
                else -> line(tr(R.string.obd_dtc_reading), ObdUi.OFF)
            }
            return@with
        }
        if (!moving) quick(s, d)
        psa = ObdVehicle.isPsa(a, s)
        make = ObdVehicle.effectiveMake(a)
        // Chi ha risposto si scrive solo se sono in piu' d'uno.
        many = (listOfNotNull(d.stored, d.pending, d.permanent).flatMap { l -> l.codes.map { it.ecu } } +
            d.sinceClear?.ecus.orEmpty().map { it.ecu } + d.tests?.tests.orEmpty().map { it.ecu }).toSet().size > 1
        codes(R.string.obd_diag_stored, 0, d.stored, s.dtcReading, s.dtcFailed)
        // Solo quelli che non sono gia' scritti qui sopra.
        val above = d.stored.codes.map { it.code }.toSet()
        val maker = d.maker?.let { l -> l.copy(codes = l.codes.filter { it.code !in above }) }
        if (maker != null) codes(R.string.obd_diag_maker, R.string.obd_diag_maker_hint, maker, s.dtcReading)
        if (onHistory != null && !moving) button(tr(R.string.fh_title)) { onHistory.invoke() }
        if (moving) {
            line(tr(R.string.obd_diag_moving), ObdUi.OFF, 13f, top = 10f)
            return@with
        }
        codes(R.string.obd_diag_pending, R.string.obd_diag_pending_hint, d.pending, s.diagReading)
        codes(R.string.obd_diag_permanent, R.string.obd_diag_permanent_hint, d.permanent, s.diagReading)
        if (onCode != null && listOfNotNull(d.stored, maker, d.pending, d.permanent).any { it.codes.isNotEmpty() }) {
            line(tr(R.string.obd_dtc_tap), ObdUi.OFF, 12f, top = 4f)
        }
        freeze(d.freeze, s.diagReading)
        readiness(d.sinceClear, d.thisTrip, s.diagReading)
        tests(d.tests, connected, s.testsReading, changed)
        cells(s, connected)
        ecus(s.scan, connected)
    }

    /** Il controllo rapido: si rilegge tutto, poi una riga per ogni cosa, le peggiori per prime. */
    private fun LinearLayout.quick(s: Obd.State, d: Diagnosis) {
        heading(tr(R.string.qc_title))
        if (s.status != Obd.Status.CONNECTED) asked = false
        if (asked && !s.dtcReading && !s.diagReading && d.pending != null) {
            asked = false
            checked = QuickCheck.of(s.values, s.adapterVolts, s.mil, d)
        }
        if (asked) return line(tr(R.string.qc_running), ObdUi.OFF)
        val all = checked
        if (all == null) line(tr(R.string.qc_hint), ObdUi.OFF, 12f) else {
            val worst = QuickCheck.verdict(all)
            line(tr(when (worst) { QuickCheck.Level.OK -> R.string.qc_ok; QuickCheck.Level.WARN -> R.string.qc_warn; QuickCheck.Level.BAD -> R.string.qc_bad }), color(worst), 18f, bold = true)
            for (f in all) line((if (f.level == QuickCheck.Level.OK) "✓  " else "⚠  ") + text(f), if (f.level == QuickCheck.Level.OK) Color.WHITE else color(f.level), 14f, top = 3f)
            line(tr(R.string.qc_note), ObdUi.OFF, 12f, top = 4f)
        }
        if (s.status == Obd.Status.CONNECTED) button(tr(if (all == null) R.string.qc_start else R.string.qc_again)) { asked = true; reread() }
    }

    private fun color(l: QuickCheck.Level) = when (l) { QuickCheck.Level.OK -> ObdUi.OK; QuickCheck.Level.WARN -> ObdUi.WAIT; QuickCheck.Level.BAD -> ObdUi.BAD }

    /** Celle della batteria di trazione: solo dove la tabella della marca le ha. */
    private fun LinearLayout.cells(s: Obd.State, connected: Boolean) {
        if (s.supported?.any { it == ObdPid.EV_VOLTAGE.pid || it == ObdPid.EV_SOC.pid } != true || Ev.cellsOf(make).isEmpty()) return
        heading(tr(R.string.cells_title))
        val c = s.cells
        when {
            c == null -> line(tr(R.string.cells_hint), ObdUi.OFF, 12f)
            c.running -> return line(tr(R.string.cells_reading), ObdUi.OFF)
            c.volts.isEmpty() -> line(tr(R.string.cells_none), ObdUi.OFF)
            else -> {
                line(summary(c.volts), Color.WHITE, 14f)
                addView(CellsView(a, c.volts, scale).apply { contentDescription = summary(c.volts) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(6f) })
                line(tr(R.string.cells_axis, "%.3f".format(c.volts.values.average()), Math.round(CellsView.reach(c.volts) * 1000).toInt()), ObdUi.OFF, 12f)
                line(tr(R.string.cells_note), ObdUi.OFF, 12f)
            }
        }
        if (connected) button(tr(R.string.cells_read)) { Obd.requestCells() }
    }

    private fun LinearLayout.codes(title: Int, hint: Int, list: CodeList?, reading: Boolean, failed: Boolean = false) {
        if (list == null && !reading) return
        line(tr(title), Color.WHITE, 15f, bold = true, top = 8f)
        if (reading) return line(tr(R.string.obd_dtc_reading), ObdUi.OFF)
        if (failed) return line(tr(R.string.obd_dtc_failed), ObdUi.BAD)
        list ?: return
        ObdDiagInfo.problem(list.outcome)?.let { return line(it, problemColor(list.outcome)) }
        if (list.codes.isEmpty()) line(tr(if (list.partial) R.string.obd_diag_partial else R.string.obd_diag_no_codes), if (list.partial) ObdUi.BAD else ObdUi.OK)
        else {
            if (hint != 0) line(tr(hint), ObdUi.OFF, 12f)
            for (c in list.codes) addView(LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, px(5f), 0, px(2f))
                addView(label(c.code, ObdUi.WAIT, 19f).apply {
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                })
                ObdDtcInfo.describe(c.code, psa, make)?.let { addView(label(it, Color.WHITE, 14f)) }
                FaultHistory.live?.faults?.get(c.code)?.let { addView(label(FaultText.brief(it), ObdUi.OFF, 13f)) }
                if (many && c.ecu.isNotEmpty()) addView(label(tr(R.string.obd_diag_ecu, c.ecu), ObdUi.OFF, 12f))
                onCode?.let { tap -> isClickable = true; isFocusable = true; setOnClickListener { tap(c.code) } }
            })
            if (psa && list.codes.any { it.code in PsaDtc.TEXTS || it.code in DtcTable.psa }) line(tr(R.string.psa_dtc_note), ObdUi.OFF, 12f, top = 2f)
            if (list.partial) line(tr(R.string.obd_diag_partial), ObdUi.BAD, 13f)
        }
    }

    private fun problemColor(o: Outcome) = if (o == Outcome.FAILED) ObdUi.BAD else ObdUi.OFF

    private fun LinearLayout.freeze(f: FreezeFrames?, reading: Boolean) {
        if (f == null && !reading) return
        heading(tr(R.string.obd_diag_freeze))
        if (reading) return line(tr(R.string.obd_dtc_reading), ObdUi.OFF)
        f ?: return
        if (f.outcome == Outcome.NO_ANSWER) return line(tr(R.string.obd_diag_freeze_no_answer), ObdUi.OFF)
        ObdDiagInfo.problem(f.outcome)?.let { return line(it, problemColor(f.outcome)) }
        if (f.frames.isEmpty()) line(tr(R.string.obd_diag_freeze_none), ObdUi.OFF)
        for (frame in f.frames) {
            line(tr(R.string.obd_diag_freeze_code, frame.code) + by(frame.ecu), Color.WHITE, 15f, bold = true, top = 4f)
            for ((name, value) in FreezePid.rows(frame.values)) row(name, value)
        }
        if (f.partial) line(tr(R.string.obd_diag_partial), ObdUi.BAD, 13f)
    }

    private fun LinearLayout.readiness(clear: ReadinessList?, trip: ReadinessList?, reading: Boolean) {
        if (clear == null && !reading) return
        heading(tr(R.string.obd_diag_readiness))
        if (reading) return line(tr(R.string.obd_dtc_reading), ObdUi.OFF)
        clear ?: return
        ObdDiagInfo.problem(clear.outcome)?.let { return line(it, problemColor(clear.outcome)) }
        val ecus = clear.ecus.filter { it.done.isNotEmpty() }
        if (ecus.isEmpty()) return line(tr(R.string.obd_diag_readiness_none), ObdUi.OFF)
        // Senza sapere chi risponde, le due letture si abbinano solo con una centralina.
        val trips = trip?.ecus.orEmpty().filter { it.done.isNotEmpty() }
        ecus.forEachIndexed { i, e ->
            if (ecus.size > 1) line(tr(R.string.obd_diag_ecu, e.ecu.ifEmpty { "${i + 1}" }), Color.WHITE, 15f, bold = true, top = 6f)
            val left = e.done.count { !it.value }
            line(tr(if (e.diesel) R.string.obd_diag_diesel else R.string.obd_diag_spark) + " · " +
                if (left == 0) tr(R.string.obd_diag_all_done) else trn(R.plurals.obd_diag_left, left),
                if (left == 0) ObdUi.OK else ObdUi.WAIT, 14f)
            val t = trips.firstOrNull { it.ecu == e.ecu }?.takeIf { ecus.size == 1 || e.ecu.isNotEmpty() }
            tableRow(tr(R.string.obd_diag_check), tr(R.string.obd_diag_since_clear), t?.let { tr(R.string.obd_diag_this_trip) }, ObdUi.OFF, ObdUi.OFF, 12f)
            for ((m, done) in e.done) {
                val now = t?.done?.get(m)
                tableRow(ObdDiagInfo.monitor(m), doneText(done), t?.let { now?.let(::doneText) ?: "—" }, doneColor(done), doneColor(now), 14f)
            }
        }
        if (clear.partial || trip?.outcome == Outcome.FAILED) line(tr(R.string.obd_diag_partial), ObdUi.BAD, 13f)
        line(tr(R.string.obd_diag_readiness_note), ObdUi.OFF, 12f, top = 4f)
    }

    private fun doneText(done: Boolean) = tr(if (done) R.string.obd_diag_done else R.string.obd_diag_not_done)
    private fun doneColor(done: Boolean?) = when (done) { true -> ObdUi.OK; false -> ObdUi.WAIT; null -> ObdUi.OFF }

    private fun LinearLayout.tableRow(name: String, first: String, second: String?, c1: Int, c2: Int, size: Float) = addView(LinearLayout(a).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, px(3f), 0, px(3f))
        fun cell(t: String, color: Int, weight: Float, end: Boolean) = addView(label(t, color, size).apply {
            if (end) { gravity = Gravity.END; setPadding(px(6f), 0, 0, 0) }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight))
        cell(name, if (size < 13f) ObdUi.OFF else Color.WHITE, 1.7f, false)
        cell(first, c1, 1f, true)
        if (second != null) cell(second, c2, 1f, true)
    })

    private fun LinearLayout.tests(t: SelfTests?, connected: Boolean, reading: Boolean, changed: () -> Unit) {
        heading(tr(R.string.obd_diag_tests))
        if (reading) return line(tr(R.string.obd_diag_tests_reading), ObdUi.OFF)
        if (t == null) {
            line(tr(R.string.obd_diag_tests_hint), ObdUi.OFF, 12f)
            if (connected) button(tr(R.string.obd_diag_tests_read)) {
                Diag.log("OBD: lettura dei test interni richiesta")
                Obd.requestDiagnosis(tests = true)
            }
            return
        }
        ObdDiagInfo.problem(t.outcome)?.let { return line(it, problemColor(t.outcome)) }
        if (t.tests.isEmpty()) return line(tr(if (t.partial) R.string.obd_diag_partial else R.string.obd_diag_tests_none), ObdUi.OFF)
        val by = t.tests.groupBy { it.result }
        val bad = by[SelfTest.Result.FAILED].orEmpty()
        line(tr(R.string.obd_diag_tests_summary, by[SelfTest.Result.PASSED].orEmpty().size, bad.size, by[SelfTest.Result.NOT_RUN].orEmpty().size),
            if (bad.isEmpty()) ObdUi.OK else ObdUi.WAIT, 15f)
        for (x in if (allTests) bad + t.tests.filter { it !in bad } else bad) {
            val (result, color) = when (x.result) {
                SelfTest.Result.PASSED -> R.string.obd_test_ok to ObdUi.OK
                SelfTest.Result.FAILED -> R.string.obd_test_bad to ObdUi.BAD
                SelfTest.Result.NOT_RUN -> R.string.obd_test_not_run to ObdUi.OFF
            }
            row(ObdDiagInfo.mid(x.mid) + by(x.ecu), tr(result), color)
            line(ObdDiagInfo.tid(x.tid) + if (x.result == SelfTest.Result.NOT_RUN) "" else ": " + ObdDiagInfo.values(x), ObdUi.OFF, 12f)
        }
        if (t.partial) line(tr(R.string.obd_diag_partial), ObdUi.BAD, 13f)
        if (allTests || bad.isNotEmpty()) line(tr(R.string.obd_diag_tests_note), ObdUi.OFF, 12f, top = 4f)
        if (bad.size < t.tests.size) button(tr(if (allTests) R.string.obd_diag_tests_less else R.string.obd_diag_tests_all)) {
            allTests = !allTests
            changed()
        }
    }

    /** Tutte le centraline ([Ecus]): quelle con guasti per prime. */
    private fun LinearLayout.ecus(scan: EcuScan?, connected: Boolean) {
        heading(tr(R.string.ecus_title))
        if (scan == null) {
            line(tr(R.string.ecus_hint), ObdUi.OFF, 12f)
            if (connected) button(tr(R.string.ecus_scan)) { Obd.requestScan() }
            return
        }
        if (scan.running) line(tr(R.string.ecus_progress, scan.done, scan.total, scan.found.size), ObdUi.OFF)
        else if (scan.total == 0) return line(tr(R.string.ecus_unsupported), ObdUi.OFF)
        else {
            val bad = scan.found.count { it.faults.isNotEmpty() }
            if (scan.found.isEmpty()) line(tr(R.string.ecus_none), ObdUi.OFF)
            else line(tr(R.string.ecus_summary, scan.found.size, bad), if (bad == 0) ObdUi.OK else ObdUi.WAIT, 15f)
            if (scan.done < scan.total) line(tr(R.string.ecus_cut), ObdUi.WAIT, 13f)
        }
        for (e in scan.found.sortedByDescending { it.faults.isNotEmpty() }) {
            line("${ObdDiagInfo.ecu(e.kind)} · ${e.address.short}", Color.WHITE, 15f, bold = true, top = 8f)
            ObdDiagInfo.part(e)?.let { line(it, ObdUi.OFF, 12f) }
            when {
                e.outcome == Outcome.UNSUPPORTED -> line(tr(R.string.ecus_refused), ObdUi.OFF, 13f)
                e.outcome != Outcome.OK -> line(tr(R.string.obd_dtc_failed), ObdUi.BAD, 13f)
                e.faults.isEmpty() -> line(tr(if (e.partial) R.string.obd_diag_partial else R.string.obd_diag_no_codes), if (e.partial) ObdUi.BAD else ObdUi.OK, 13f)
                else -> {
                    for (f in e.faults) addView(LinearLayout(a).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(0, px(4f), 0, px(2f))
                        addView(label("%s-%02X".format(f.code, f.type), ObdUi.WAIT, 18f).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) })
                        ObdDtcInfo.describe(f.code, psa, make)?.let { addView(label(it, Color.WHITE, 14f)) }
                        addView(label(ObdDiagInfo.fault(f), if (f.state == UdsFault.State.PRESENT) ObdUi.BAD else ObdUi.OFF, 13f))
                        onCode?.let { tap -> isClickable = true; isFocusable = true; setOnClickListener { tap(f.code) } }
                    })
                    if (e.partial) line(tr(R.string.obd_diag_partial), ObdUi.BAD, 13f)
                }
            }
        }
        if (scan.running) button(tr(R.string.ecus_stop)) { Obd.requestScan(stop = true) }
        else if (connected) button(tr(R.string.ecus_again)) { Obd.requestScan() }
    }

    companion object {
        private const val MOVING_KMH = 5.0

        fun text(f: QuickCheck.Finding): String = tr(f.text, *f.args.map { if (it is ObdPid) it.label else if (it is QuickCheck.Shown) it.pid.text(it.value) else it }.toTypedArray())

        /** «96 celle · minima 3,710 V (n. 37)…» */
        fun summary(volts: Map<Int, Double>): String {
            val low = volts.minBy { it.value }
            val high = volts.maxBy { it.value }
            return tr(R.string.cells_summary, volts.size, "%.3f".format(low.value), low.key, "%.3f".format(high.value), high.key, Math.round((high.value - low.value) * 1000).toInt())
        }
    }
}
