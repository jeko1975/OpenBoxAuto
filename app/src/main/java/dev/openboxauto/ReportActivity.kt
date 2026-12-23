package dev.openboxauto

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.obd.BatteryHistory
import dev.openboxauto.obd.FaultHistory
import dev.openboxauto.obd.FaultKind
import dev.openboxauto.obd.FaultLog
import dev.openboxauto.obd.FaultText
import dev.openboxauto.obd.Ignition
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdHistory
import dev.openboxauto.obd.ObdPid
import dev.openboxauto.report.ReportContent
import dev.openboxauto.report.ReportData
import dev.openboxauto.report.ReportPdf
import java.io.File
import java.time.LocalDate
import java.util.concurrent.Executors

/**
 * Rapporto per il meccanico: anteprima del PDF, poi condivisione o stampa. I dati sono quelli dello storico
 * ([FaultHistory], [BatteryHistory]), quindi c'e' anche ad auto scollegata; se l'auto e' collegata si rilegge
 * all'apertura (sola lettura) e l'anteprima si rifa'. Targa e telaio partono spenti ogni volta.
 */
class ReportActivity : Activity() {

    companion object {
        const val EXTRA_CAR = "car"
        const val EXTRA_SIM = "sim"
        private const val TAG = "rapporto"
        private const val PREFIX = "openboxauto-report"
        private const val MOVING_KMH = 5.0

        fun open(a: Activity, car: String, sim: Boolean) =
            a.startActivity(Intent(a, ReportActivity::class.java).putExtra(EXTRA_CAR, car).putExtra(EXTRA_SIM, sim))
    }

    private lateinit var car: String
    private var sim = false
    private var plate = false
    private var vin = false

    private lateinit var status: TextView
    private lateinit var reread: TextView
    private lateinit var preview: LinearLayout
    private lateinit var share: TextView
    private lateinit var print: TextView

    /** Un PDF alla volta; vale solo l'ultimo chiesto ([wanted]). */
    private val worker = Executors.newSingleThreadExecutor()
    private var wanted = 0
    private var pdf: File? = null
    private var pages = 0

    /** Le letture dell'auto chieste da qui: cosa manca. */
    private enum class Read { NO, CODES, ALL, DONE }
    private var read = Read.NO
    private var codesShown = false
    private var readAt = 0L
    private val update: () -> Unit = { track() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(EXTRA_CAR)
        sim = intent.getBooleanExtra(EXTRA_SIM, id == null && ObdHistory.simulated(this))
        car = id ?: ObdHistory.carKey(this, sim)
        plate = savedInstanceState?.getBoolean("plate") ?: false
        vin = savedInstanceState?.getBoolean("vin") ?: false
        build()
        make()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("plate", plate)
        outState.putBoolean("vin", vin)
    }

    /** L'auto collegata e' quella del rapporto? Le altre hanno solo lo storico. */
    private val live get() = Obd.configured(this) && sim == ObdHistory.simulated(this) && car == ObdHistory.carKey(this, sim)

    override fun onResume() {
        super.onResume()
        if (live) {
            Obd.addListener(update)
            Obd.acquire(TAG, pids = setOf(ObdPid.SPEED))
        }
        track()
    }

    override fun onPause() {
        Obd.removeListener(update)
        Obd.release(TAG)
        super.onPause()
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    // ---- lettura dell'auto ----

    private fun moving(s: Obd.State) = (s.values[ObdPid.SPEED.pid] ?: 0.0) >= MOVING_KMH

    /** Codici appena c'e' il collegamento; il resto della diagnosi solo quando si sa che l'auto e' ferma. */
    private fun track() {
        if (isDestroyed) return
        val s = Obd.state
        val connected = live && s.status == Obd.Status.CONNECTED
        if (!connected) read = Read.NO // al prossimo collegamento si rilegge
        else {
            val known = s.values[ObdPid.SPEED.pid] != null || s.supported?.contains(ObdPid.SPEED.pid) != true
            if (read == Read.NO) { read = Read.CODES; codesShown = false; Obd.requestDtcs() }
            else if (read == Read.CODES && !s.dtcReading) {
                if (known && !moving(s)) { read = Read.ALL; Obd.requestDiagnosis() }
                else if (!codesShown) { codesShown = true; make() } // in marcia almeno i codici
            } else if (read == Read.ALL && !s.diagReading) { read = Read.DONE; readAt = System.currentTimeMillis(); make() }
        }
        show(s, connected)
    }

    private fun show(s: Obd.State, connected: Boolean) {
        val waiting = live && s.status in setOf(Obd.Status.CONNECTING, Obd.Status.SEARCHING, Obd.Status.IDLE)
        status.text = if (connected && read == Read.DONE) getString(R.string.rp_st_done, FaultText.time(readAt)) else getString(when {
            connected && read == Read.CODES && !s.dtcReading && moving(s) -> R.string.rp_st_moving
            connected -> R.string.rp_st_reading
            waiting -> R.string.rp_st_connecting
            else -> R.string.rp_st_offline
        })
        reread.visibility = if (connected && read == Read.DONE) TextView.VISIBLE else TextView.GONE
    }

    // ---- pagina ----

    private fun build() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 24))
        }
        val c = if (sim) null else Garage.get(this, car)
        GarageUi.header(page, getString(R.string.rp_title), if (sim) getString(R.string.hist_sim) else c?.title(this))
        status = TextView(this).apply { textSize = 14f; setTextColor(PhoneUi.TEXT); setPadding(dp(context, 4), dp(context, 14), 0, dp(context, 8)) }
        page.addView(status)
        reread = PhoneUi.button(this, getString(R.string.rp_reread), primary = false) { read = Read.NO; track() }
        page.addView(reread)

        // Solo quello che c'e' nel garage; ogni volta si riparte da spento.
        if (c != null && (c.plate.isNotBlank() || c.vin.isNotBlank())) {
            val sec = PhoneUi.section(this, getString(R.string.rp_private))
            fun option(name: Int, on: Boolean, set: (Boolean) -> Unit) = PhoneUi.switchRow(sec, R.drawable.ic_list, PhoneUi.GREY, getString(name),
                getString(R.string.rp_private_off), on, subtitleOn = getString(R.string.rp_private_on)) { set(it); make() }
            if (c.plate.isNotBlank()) option(R.string.garage_plate, plate) { plate = it }
            if (c.vin.isNotBlank()) option(R.string.rp_vin, vin) { vin = it }
            PhoneUi.addSection(page, sec)
        }

        val head = PhoneUi.section(this, getString(R.string.rp_preview))
        PhoneUi.addSection(page, head)
        preview = head
        GarageUi.hint(page, getString(R.string.rp_preview_hint))

        share = PhoneUi.button(this, getString(R.string.rp_share)) { share() }
        print = PhoneUi.button(this, getString(R.string.rp_print), primary = false) { print() }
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
        ready(false)
    }

    private fun ready(on: Boolean) {
        for (b in listOf(share, print)) { b.isEnabled = on; b.alpha = if (on) 1f else 0.4f }
    }

    // ---- PDF ----

    /** Rifa' PDF e anteprima. Finche' non e' pronto non si condivide: quello di prima puo' avere la targa. */
    private fun make() {
        val mine = ++wanted
        ready(false)
        FaultHistory.load(this, car, sim) { log ->
            BatteryHistory.load(this, car, sim) { battery ->
                runOnUiThread { if (!isDestroyed && mine == wanted) worker.execute { make(mine, withNow(log), battery) } }
            }
        }
    }

    private fun make(mine: Int, log: FaultLog, battery: List<Ignition>) {
        val result = runCatching {
            val data = ReportData(if (sim) null else Garage.get(this, car), sim, System.currentTimeMillis(), CarKm.of(this, if (sim) CarKm.SIM else car),
                log, FaultText.psa(this, car, sim, log), battery, plate, vin)
            val dir = File(cacheDir, "share").apply { mkdirs() }
            val out = File(dir, "$PREFIX-${LocalDate.now()}.pdf")
            dir.listFiles().orEmpty().filter { it.name.startsWith(PREFIX) && it != out }.forEach { it.delete() }
            val n = ReportPdf.write(ReportContent.blocks(this, data), getString(R.string.rp_footer), { a, b -> getString(R.string.rp_page, a, b) }, out)
            Triple(out, n, render(out))
        }
        result.onFailure { Diag.error("rapporto per il meccanico", it) }
        runOnUiThread {
            if (isDestroyed || mine != wanted) return@runOnUiThread
            preview.removeAllViews()
            val (file, n, images) = result.getOrElse {
                pdf = null
                preview.addView(TextView(this).apply { setText(R.string.rp_failed); setTextColor(PhoneUi.TEXT); setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14)) })
                return@runOnUiThread
            }
            pdf = file
            pages = n
            images.forEachIndexed { i, b ->
                preview.addView(ImageView(this).apply {
                    setImageBitmap(b)
                    adjustViewBounds = true
                    contentDescription = getString(R.string.rp_page, i + 1, n)
                    setOnClickListener { view() }
                }, LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(this@ReportActivity, 8) })
            }
            Diag.log("Rapporto per il meccanico: $n pagine, ${log.faults.size} codici")
            ready(true)
        }
    }

    /** Con lo storico spento le letture di adesso non ci finiscono: si aggiungono solo per questo rapporto. */
    private fun withNow(log: FaultLog): FaultLog {
        val s = Obd.state
        val d = s.diag
        if (FaultHistory.enabled(this) || d == null || !live || s.status != Obd.Status.CONNECTED) return log
        val now = System.currentTimeMillis()
        val lists = mapOf(FaultKind.STORED to d.stored, FaultKind.MAKER to d.maker, FaultKind.PENDING to d.pending, FaultKind.PERMANENT to d.permanent)
            .mapNotNull { (k, l) -> l?.let { k to it } }.toMap()
        return log.onRead(lists, now, declared = s.dtcCount).let { l -> d.freeze?.let { l.onFreeze(it, now) } ?: l }.onReadiness(d.sinceClear, d.thisTrip, now)
    }

    private fun render(f: File): List<Bitmap> = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        PdfRenderer(fd).use { r ->
            val w = resources.displayMetrics.widthPixels.coerceIn(480, 1080)
            (0 until r.pageCount).map { i ->
                r.openPage(i).use { p ->
                    Bitmap.createBitmap(w, w * p.height / p.width, Bitmap.Config.ARGB_8888).also {
                        it.eraseColor(Color.WHITE)
                        p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    }
                }
            }
        }
    }

    // ---- fuori dall'app ----

    private fun send(make: (Uri) -> Intent) {
        val f = pdf ?: return
        runCatching {
            val uri = FileProvider.getUriForFile(this, "$packageName.share", f)
            startActivity(make(uri))
        }.onFailure {
            Diag.error("rapporto per il meccanico", it)
            Toast.makeText(this, R.string.rp_no_app, Toast.LENGTH_LONG).show()
        }
    }

    private fun share() = send { uri ->
        val i = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.rp_title)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri(null, uri) // il permesso di lettura passa anche alla scelta dell'app
        Intent.createChooser(i, getString(R.string.rp_title))
    }

    private fun view() = send { uri -> Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }

    private fun print() {
        val f = pdf ?: return
        val bytes = runCatching { f.readBytes() }.getOrNull() ?: return // quello dell'anteprima, anche se nel frattempo si rifa'
        val n = pages
        val name = f.name
        runCatching {
            (getSystemService(Context.PRINT_SERVICE) as PrintManager).print(getString(R.string.rp_title), object : PrintDocumentAdapter() {
                override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?, cb: LayoutResultCallback, extras: Bundle?) {
                    if (cancel?.isCanceled == true) return cb.onLayoutCancelled()
                    cb.onLayoutFinished(PrintDocumentInfo.Builder(name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(n).build(), old != new)
                }

                override fun onWrite(ranges: Array<out PageRange>?, to: ParcelFileDescriptor, cancel: CancellationSignal?, cb: WriteResultCallback) {
                    runCatching { ParcelFileDescriptor.AutoCloseOutputStream(to).use { it.write(bytes) } }
                        .onSuccess { cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES)) }.onFailure { cb.onWriteFailed(it.message) }
                }
            }, PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
        }.onFailure {
            Diag.error("stampa del rapporto", it)
            Toast.makeText(this, R.string.rp_no_app, Toast.LENGTH_LONG).show()
        }
    }
}
