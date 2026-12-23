package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.FileProvider
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.crash.CrashLog
import dev.openboxauto.crash.CrashStore
import dev.openboxauto.crash.CrashUi

/** Chiusure improvvise ([CrashLog]): elenco e, con [EXTRA_NAME], una da leggere, condividere o cancellare. */
class CrashLogActivity : Activity() {

    companion object {
        private const val EXTRA_NAME = "name"

        fun open(a: Activity, name: String) = a.startActivity(Intent(a, CrashLogActivity::class.java).putExtra(EXTRA_NAME, name))
    }

    private lateinit var page: LinearLayout
    private var name: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = GarageUi.page(this)
        name = intent.getStringExtra(EXTRA_NAME)
        CrashLog.markSeen()
    }

    override fun onResume() {
        super.onResume()
        val n = name
        if (n == null) CrashLog.load { l -> ui { list(l) } }
        else CrashLog.read(n) { e, text -> ui { if (e == null) finish() else detail(e, text) } }
    }

    private fun ui(block: () -> Unit) = runOnUiThread { if (!isDestroyed) block() }

    private fun list(l: List<CrashStore.Entry>) {
        page.removeAllViews()
        GarageUi.header(page, getString(R.string.crash_title), getString(R.string.crash_hint))
        if (Build.VERSION.SDK_INT < 30) GarageUi.hint(page, getString(R.string.crash_old_android))
        if (l.isEmpty()) return GarageUi.hint(page, getString(R.string.crash_none))
        val sec = PhoneUi.section(this, "")
        for (e in l) PhoneUi.row(sec, R.drawable.ic_list, CrashUi.color(e), CrashUi.title(this, e), CrashUi.date(e.at)) { open(this, e.name) }
        PhoneUi.addSection(page, sec)
        val all = PhoneUi.section(this, "")
        PhoneUi.row(all, R.drawable.ic_power, PhoneUi.CORAL, getString(R.string.crash_delete_all)) { delete(R.string.crash_delete_all_ask, null) }
        PhoneUi.addSection(page, all)
    }

    private fun detail(e: CrashStore.Entry, text: String) {
        page.removeAllViews()
        GarageUi.header(page, CrashUi.title(this, e), CrashUi.date(e.at))
        val act = PhoneUi.section(this, "")
        PhoneUi.row(act, R.drawable.ic_backup, PhoneUi.BLUE, getString(R.string.crash_share), getString(R.string.crash_share_sub)) { share(text) }
        PhoneUi.row(act, R.drawable.ic_power, PhoneUi.CORAL, getString(R.string.crash_delete)) { delete(R.string.crash_delete_ask, e.name) }
        PhoneUi.addSection(page, act)
        val body = PhoneUi.section(this, getString(R.string.crash_text))
        body.addView(TextView(this).apply {
            this.text = text
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(0xFFB8C0CA.toInt())
            setTextIsSelectable(true)
            val pad = dp(context, 14)
            setPadding(pad, pad, pad, pad)
        })
        PhoneUi.addSection(page, body)
    }

    private fun delete(question: Int, name: String?) {
        AlertDialog.Builder(this).setMessage(question)
            .setPositiveButton(R.string.hist_delete) { _, _ -> CrashLog.delete(name) { ui { finish() } } }
            .setNegativeButton(R.string.obd_cancel, null).show()
    }

    /** Prima cosa c'e' dentro, poi l'app a cui mandarlo. */
    private fun share(text: String) {
        AlertDialog.Builder(this)
            .setTitle(R.string.crash_share)
            .setMessage(R.string.crash_share_message)
            .setPositiveButton(R.string.obd_log_share) { _, _ -> send(text) }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }

    private fun send(text: String) {
        runCatching {
            val file = CrashLog.shareFile(this).apply { writeText(text) }
            val uri = FileProvider.getUriForFile(this, "$packageName.share", file)
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri(null, uri) // il permesso di lettura passa anche alla scelta dell'app
            startActivity(Intent.createChooser(send, getString(R.string.crash_share)))
        }.onFailure { Diag.error("condivisione di una chiusura", it) }
    }
}
