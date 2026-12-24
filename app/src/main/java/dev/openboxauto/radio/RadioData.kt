package dev.openboxauto.radio

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.text.format.Formatter
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import dev.openboxauto.Diag
import dev.openboxauto.OpenBoxApp
import dev.openboxauto.R
import org.json.JSONObject
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream

/** Byte di oggi e del mese, e quanti coi dati mobili. Senza Android (test: RadioNetTest). [day] e' "2026-12-24". */
internal class DataCount(json: String? = null) {
    private var day = ""
    private var today = 0L
    private var todayMobile = 0L
    private var month = 0L
    private var monthMobile = 0L

    init {
        runCatching {
            val o = JSONObject(json ?: "{}")
            day = o.optString("d")
            today = o.optLong("t"); todayMobile = o.optLong("tm")
            month = o.optLong("m"); monthMobile = o.optLong("mm")
        }
    }

    /** Giorno nuovo: oggi riparte da zero, e il mese se e' cambiato anche lui. */
    private fun turn(now: String) {
        if (now == day) return
        today = 0; todayMobile = 0
        if (now.take(7) != day.take(7)) { month = 0; monthMobile = 0 }
        day = now
    }

    fun add(bytes: Long, mobile: Boolean, now: String) {
        turn(now)
        today += bytes; month += bytes
        if (mobile) { todayMobile += bytes; monthMobile += bytes }
    }

    /** Oggi, oggi mobili, mese, mese mobili. */
    fun read(now: String): List<Long> { turn(now); return listOf(today, todayMobile, month, monthMobile) }

    fun write(): String = JSONObject().put("d", day).put("t", today).put("tm", todayMobile).put("m", month).put("mm", monthMobile).toString()
}

/**
 * Quanti dati consuma la radio: i byte arrivati davvero dalla rete per suonare, per provare le stazioni, per gli elenchi e
 * per i loghi. Restano fuori le intestazioni delle connessioni (qualche per mille). Solo sul telefono.
 */
@OptIn(UnstableApi::class)
object RadioData {
    private const val SAVE_MS = 30_000L
    private val main = Handler(Looper.getMainLooper())
    private val file get() = File(OpenBoxApp.instance.filesDir, "radio_data.json")
    private val count by lazy { DataCount(file.takeIf { it.exists() }?.readText()) }
    private val fresh = AtomicLong()
    private val save = Runnable { flush() }

    /** Da qualunque thread. */
    internal fun add(bytes: Long) {
        if (bytes > 0 && fresh.getAndAdd(bytes) == 0L) main.postDelayed(save, SAVE_MS)
    }

    private fun today() = java.time.LocalDate.now().toString()

    private fun flush() {
        main.removeCallbacks(save)
        val n = fresh.getAndSet(0)
        if (n == 0L) return
        val cm = OpenBoxApp.instance.getSystemService(ConnectivityManager::class.java)
        count.add(n, cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true, today())
        runCatching { file.writeText(count.write()) }.onFailure { Diag.error("dati della radio", it) }
    }

    /** "Dati: oggi 45 MB, questo mese 1,2 GB". Dal thread principale. */
    fun label(context: Context): String {
        flush()
        val (t, _, m, _) = count.read(today())
        return context.getString(R.string.radio_data, size(context, t), size(context, m))
    }

    /** Il dettaglio, coi dati mobili a parte. */
    fun detail(context: Context): String {
        flush()
        val (t, tm, m, mm) = count.read(today())
        return context.getString(R.string.radio_data_text, size(context, t), size(context, tm), size(context, m), size(context, mm))
    }

    private fun size(context: Context, n: Long) = Formatter.formatShortFileSize(context, n)

    /** Conta cio' che scarica il lettore. */
    internal val listener = object : TransferListener {
        override fun onTransferInitializing(source: DataSource, spec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferStart(source: DataSource, spec: DataSpec, isNetwork: Boolean) = Unit
        override fun onBytesTransferred(source: DataSource, spec: DataSpec, isNetwork: Boolean, bytes: Int) { if (isNetwork) add(bytes.toLong()) }
        override fun onTransferEnd(source: DataSource, spec: DataSpec, isNetwork: Boolean) = Unit
    }

    /** La risposta di [c], contata com'e' passata in rete (chiesta compressa: vedi [ask]). */
    internal fun body(c: HttpURLConnection): InputStream {
        val raw = object : FilterInputStream(c.inputStream) {
            override fun read(): Int = super.read().also { if (it >= 0) add(1) }
            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { add(it.toLong()) }
        }
        return if (c.contentEncoding.equals("gzip", true)) GZIPInputStream(raw) else raw
    }

    /** Chiedendo da se' la compressione, Android non la scioglie di nascosto e i byte si contano. */
    internal fun ask(c: HttpURLConnection) = c.setRequestProperty("Accept-Encoding", "gzip")
}
