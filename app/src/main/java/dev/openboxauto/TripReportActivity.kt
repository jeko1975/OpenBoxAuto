package dev.openboxauto

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.report.PdfOut
import dev.openboxauto.report.ReportPdf
import dev.openboxauto.report.TripReport
import dev.openboxauto.report.TripReportData
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors

/**
 * Riepilogo dei viaggi di lavoro in PDF ([TripReport]): anteprima, poi condivisione o stampa. Luoghi e totali degli
 * altri viaggi partono spenti ogni volta.
 */
class TripReportActivity : Activity() {

    companion object {
        private const val PREFIX = "openboxauto-trips"
        /** Un anno di viaggi sono molte pagine: tutte insieme come immagini non starebbero in memoria. */
        private const val PREVIEW_PAGES = 6

        fun open(context: Context, p: TripPeriod) =
            context.startActivity(Intent(context, TripReportActivity::class.java).putExtras(Bundle().also { TripTotalsActivity.save(it, p) }))

        fun data(context: Context, p: TripPeriod, places: Boolean, others: Boolean): TripReportData {
            val trips = TripTotalsActivity.trips(context, p)
            val miles = Trip.miles(context)
            return TripReportData(p, trips, TripSummary.of(trips, TripRates.all(context), miles), miles, LocalDate.now(), ZoneId.systemDefault(),
                places, others) { TripTotalsActivity.carName(context, it) }
        }

        /** Scrive il PDF e dice quante pagine sono. Bloccante. */
        fun write(context: Context, d: TripReportData, out: File): Int =
            ReportPdf.write(TripReport.blocks(d), context.getString(R.string.tripwork_pdf_footer), { a, b -> context.getString(R.string.rp_page, a, b) }, out)
    }

    private lateinit var period: TripPeriod
    private var places = false
    private var others = false
    private lateinit var preview: LinearLayout
    private lateinit var share: TextView
    private lateinit var print: TextView

    private val worker = Executors.newSingleThreadExecutor()
    private var wanted = 0
    private var pdf: File? = null
    private var pages = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        period = TripTotalsActivity.load(intent.extras) ?: return finish()
        places = savedInstanceState?.getBoolean("places") ?: false
        others = savedInstanceState?.getBoolean("others") ?: false
        build()
        make()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("places", places)
        outState.putBoolean("others", others)
    }

    override fun onDestroy() { worker.shutdown(); super.onDestroy() }

    private fun build() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 24))
        }
        GarageUi.header(page, getString(R.string.tripwork_pdf_title), period.label)
        val sec = PhoneUi.section(this, getString(R.string.tripwork_pdf_options))
        PhoneUi.switchRow(sec, R.drawable.ic_trip, PhoneUi.GREEN, getString(R.string.tripwork_pdf_others), getString(R.string.tripwork_pdf_others_sub), others) { others = it; make() }
        if (TripTotalsActivity.trips(this, period).any { it.tag == TripTag.WORK && (it.from != null || it.to != null) })
            PhoneUi.switchRow(sec, R.drawable.ic_gps, PhoneUi.GREY, getString(R.string.tripwork_pdf_places), getString(R.string.tripwork_pdf_places_sub), places) { places = it; make() }
        PhoneUi.addSection(page, sec)
        preview = PhoneUi.section(this, getString(R.string.rp_preview))
        PhoneUi.addSection(page, preview)
        GarageUi.hint(page, getString(R.string.rp_preview_hint))

        share = PhoneUi.button(this, getString(R.string.rp_share)) { pdf?.let { PdfOut.share(this, it, getString(R.string.tripwork_pdf_title)) } }
        print = PhoneUi.button(this, getString(R.string.rp_print), primary = false) { pdf?.let { PdfOut.print(this, it, pages, getString(R.string.tripwork_pdf_title)) } }
        val bar = LinearLayout(this).apply {
            setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 10))
            setBackgroundColor(PhoneUi.SURFACE)
            addView(print, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(context, 10) })
            addView(share, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(PhoneUi.BG)
            addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(page) }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(bar)
        })
    }

    private fun ready(on: Boolean) { for (b in listOf(share, print)) { b.isEnabled = on; b.alpha = if (on) 1f else 0.4f } }

    /** Rifa' PDF e anteprima; finche' non e' pronto non si condivide: quello di prima puo' avere i luoghi. */
    private fun make() {
        val mine = ++wanted
        val (p, o) = places to others
        ready(false)
        worker.execute {
            val result = runCatching {
                val dir = File(cacheDir, "share").apply { mkdirs() }
                val out = File(dir, "$PREFIX-${period.slug}.pdf")
                dir.listFiles().orEmpty().filter { it.name.startsWith(PREFIX) && it != out }.forEach { it.delete() }
                val n = write(this, data(this, period, p, o), out)
                Triple(out, n, PdfOut.render(this, out, PREVIEW_PAGES))
            }
            result.onFailure { Diag.error("riepilogo dei viaggi", it) }
            runOnUiThread { if (!isDestroyed && mine == wanted) show(result.getOrNull()) }
        }
    }

    private fun show(r: Triple<File, Int, List<android.graphics.Bitmap>>?) {
        preview.removeAllViews()
        pdf = r?.first
        pages = r?.second ?: 0
        fun note(text: String) = preview.addView(TextView(this).apply {
            this.text = text
            setTextColor(PhoneUi.TEXT)
            setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14))
        })
        if (r == null) return note(getString(R.string.rp_failed))
        r.third.forEachIndexed { i, b ->
            preview.addView(ImageView(this).apply {
                setImageBitmap(b)
                adjustViewBounds = true
                contentDescription = getString(R.string.rp_page, i + 1, pages)
                setOnClickListener { pdf?.let { PdfOut.view(this@TripReportActivity, it) } }
            }, LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(this@TripReportActivity, 8) })
        }
        if (pages > r.third.size) note(getString(R.string.tripwork_pdf_more, r.third.size, pages))
        Diag.log("Riepilogo dei viaggi: $pages pagine")
        ready(true)
    }
}
