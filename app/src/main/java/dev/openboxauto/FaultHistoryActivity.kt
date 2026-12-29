package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import dev.openboxauto.obd.FaultEventType
import dev.openboxauto.obd.FaultHistory
import dev.openboxauto.obd.FaultKind
import dev.openboxauto.obd.FaultLog
import dev.openboxauto.obd.FaultRecord
import dev.openboxauto.obd.FaultText
import dev.openboxauto.obd.FreezePid
import dev.openboxauto.obd.ObdDtcInfo
import dev.openboxauto.obd.ObdHistory
import dev.openboxauto.obd.ObdUi
import dev.openboxauto.obd.Odometer

/**
 * Storico dei guasti di un'auto ([FaultHistory]): elenco dei codici e, con [EXTRA_CODE], il dettaglio di
 * uno. Si apre dalla pagina delle anomalie, dal garage e dalle impostazioni OBD.
 */
class FaultHistoryActivity : Activity() {

    companion object {
        /** Id dell'auto nel garage; senza, quella in uso (o il simulatore, se e' la sorgente scelta). */
        const val EXTRA_CAR = "car"
        const val EXTRA_SIM = "sim"
        const val EXTRA_CODE = "code"

        fun open(a: Activity, car: String? = null) = a.startActivity(Intent(a, FaultHistoryActivity::class.java).putExtra(EXTRA_CAR, car))
    }

    private lateinit var page: LinearLayout
    private lateinit var car: String
    private var sim = false
    private var code: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = GarageUi.page(this)
        val id = intent.getStringExtra(EXTRA_CAR)
        sim = intent.getBooleanExtra(EXTRA_SIM, id == null && ObdHistory.simulated(this))
        car = id ?: ObdHistory.carKey(this, sim)
        code = intent.getStringExtra(EXTRA_CODE)
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() = FaultHistory.load(this, car, sim) { l ->
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            page.removeAllViews()
            val r = code?.let { l.faults[it] }
            if (code != null && r == null) finish() else if (r != null) detail(l, r) else list(l)
        }
    }

    private val carName get() = if (sim) getString(R.string.hist_sim) else Garage.get(this, car)?.title(this)

    private fun PhoneUi.Row.tall() = apply { subtitle.maxLines = 12 }

    private fun list(l: FaultLog) {
        GarageUi.header(page, getString(R.string.fh_title), carName)
        val psa = FaultText.psa(this, car, sim, l)
        val make = FaultText.make(this, car, sim)
        val (on, off) = FaultText.sorted(l).partition { it.active }
        val read = l.readAt(FaultKind.STORED)
        if (l.faults.isEmpty()) GarageUi.hint(page, if (read == null) getString(R.string.fh_empty) else getString(R.string.fh_none_seen, FaultText.time(read)))
        for ((title, faults) in listOf(R.string.fh_active to on, R.string.fh_past to off)) {
            if (faults.isEmpty()) continue
            val sec = PhoneUi.section(this, getString(title))
            for (r in faults) {
                val color = if (!r.active) PhoneUi.GREY else if (r.returns > 0 || r.afterClear != null) PhoneUi.CORAL else PhoneUi.AMBER
                PhoneUi.row(sec, R.drawable.ic_obd, color, r.code, listOfNotNull(ObdDtcInfo.describe(r.code, psa, make),
                    FaultText.brief(r), FaultText.status(r)).joinToString("\n")) {
                    startActivity(Intent(this, FaultHistoryActivity::class.java).putExtra(EXTRA_CAR, car).putExtra(EXTRA_SIM, sim).putExtra(EXTRA_CODE, r.code))
                }.tall()
            }
            PhoneUi.addSection(page, sec)
        }
        if (l.faults.isNotEmpty() && read != null) GarageUi.hint(page, getString(R.string.fh_read_at, FaultText.time(read)))

        val report = PhoneUi.section(this, "")
        PhoneUi.row(report, R.drawable.ic_list, PhoneUi.BLUE, getString(R.string.rp_title), getString(R.string.rp_row)) { ReportActivity.open(this, car, sim) }
        PhoneUi.addSection(page, report)

        val how = PhoneUi.section(this, getString(R.string.fh_how))
        PhoneUi.switchRow(how, R.drawable.ic_obd, PhoneUi.AMBER, getString(R.string.bat_keep), getString(R.string.fh_keep_off),
            FaultHistory.enabled(this), subtitleOn = getString(R.string.fh_keep_on)) { FaultHistory.setEnabled(this, it) }
        PhoneUi.addSection(page, how)
        GarageUi.hint(page, getString(R.string.fh_how_text))
        if (l != FaultLog()) {
            val rm = PhoneUi.section(this, "")
            PhoneUi.row(rm, R.drawable.ic_power, PhoneUi.CORAL, getString(R.string.bat_clear)) { confirmClear() }
            PhoneUi.addSection(page, rm)
        }
    }

    private fun detail(l: FaultLog, r: FaultRecord) {
        GarageUi.header(page, r.code, listOfNotNull(ObdDtcInfo.describe(r.code, FaultText.psa(this, car, sim, l), FaultText.make(this, car, sim)), carName).joinToString("\n"))

        // ---- com'e' adesso ----
        val now = PhoneUi.section(this, getString(R.string.fh_status))
        for (k in FaultKind.entries) r.kinds[k]?.let { t ->
            val here = k in r.present
            PhoneUi.row(now, R.drawable.ic_obd, if (here) PhoneUi.AMBER else PhoneUi.GREY, FaultText.kind(k),
                getString(R.string.fh_state_at, FaultText.presence(t.presence), FaultText.time(t.at)))
        }
        PhoneUi.addSection(page, now)

        // ---- nel tempo, dal piu' recente ----
        val time = PhoneUi.section(this, getString(R.string.fh_timeline))
        if (r.active) PhoneUi.row(time, R.drawable.ic_clock, PhoneUi.AMBER, getString(R.string.fh_last), stamp(r.last, r.lastKm))
        for (e in r.events.asReversed()) {
            val color = when (e.type) {
                FaultEventType.GONE -> PhoneUi.GREEN
                FaultEventType.CLEARED -> PhoneUi.BLUE
                FaultEventType.STILL, FaultEventType.BACK -> PhoneUi.CORAL
                else -> PhoneUi.AMBER
            }
            val note = when (e.type) {
                FaultEventType.NEW -> r.before?.let { getString(R.string.fh_before, FaultText.time(it)) }
                FaultEventType.SEEN -> getString(R.string.fh_seen_note)
                FaultEventType.STILL -> getString(R.string.fh_still_note)
                else -> null
            }
            PhoneUi.row(time, R.drawable.ic_event, color, FaultText.event(e.type), listOfNotNull(stamp(e.at, e.km), note).joinToString("\n")).tall()
        }
        PhoneUi.addSection(page, time)
        FaultText.returns(r)?.let { GarageUi.hint(page, it) }

        // ---- valori salvati col guasto ----
        l.freeze[r.code]?.let { f ->
            val rows = FreezePid.ALL.mapNotNull { p -> f.frame.values[p.pid]?.let { p.text(it) }?.let { "${p.label}: $it" } }
            if (rows.isEmpty()) return@let
            val sec = PhoneUi.section(this, getString(R.string.obd_diag_freeze))
            PhoneUi.row(sec, R.drawable.ic_list, PhoneUi.BLUE, getString(R.string.fh_freeze_read, FaultText.time(f.at)), rows.joinToString("\n"))
                .also { it.subtitle.maxLines = 40 }
            PhoneUi.addSection(page, sec)
        }

        val more = PhoneUi.section(this, "")
        PhoneUi.row(more, R.drawable.ic_link, PhoneUi.BLUE, getString(R.string.fh_search)) {
            ObdUi.searchCode(this, r.code, if (sim) null else Garage.get(this, car))
        }
        PhoneUi.addSection(page, more)
    }

    private fun stamp(at: Long, km: Odometer?) = listOfNotNull(FaultText.time(at), km?.let { FaultText.km(this, it) }).joinToString(" · ")

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setMessage(R.string.fh_clear_ask)
            .setPositiveButton(R.string.hist_delete) { _, _ -> FaultHistory.clear(this, car, sim) { runOnUiThread { if (!isDestroyed) load() } } }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }
}
