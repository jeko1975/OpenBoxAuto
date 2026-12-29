package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.KeyEvent
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.obd.AlertGate
import dev.openboxauto.obd.Elm327
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdPicker
import dev.openboxauto.obd.ObdPid
import dev.openboxauto.obd.Recent
import dev.openboxauto.obd.ValueAlerts

/** Pagine dell'OBD aperte dalle sue impostazioni: grafico dal vivo, limiti su qualunque valore, terminale. */
class ObdToolsActivity : Activity() {
    enum class Page { CHART, LIMITS, TERMINAL }

    private lateinit var page: LinearLayout
    private var what = Page.CHART
    /** Cosa rifare a ogni stato nuovo dell'OBD. */
    private var tick: (() -> Unit)? = null
    private val update: () -> Unit = { tick?.invoke() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = GarageUi.page(this)
        what = Page.valueOf(intent.getStringExtra(EXTRA_PAGE) ?: return finish())
        if (what == Page.CHART) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        build()
    }

    override fun onResume() {
        super.onResume()
        Obd.addListener(update)
        Obd.acquire(TAG, all = true, fast = what == Page.CHART)
        update()
    }

    override fun onPause() {
        Obd.removeListener(update)
        Obd.release(TAG)
        super.onPause()
    }

    private fun build() {
        page.removeAllViews()
        tick = null
        when (what) {
            Page.CHART -> chart()
            Page.LIMITS -> limits()
            Page.TERMINAL -> terminal()
        }
    }

    private fun button(t: String, primary: Boolean = true, onClick: () -> Unit) = PhoneUi.button(this, t, primary, onClick).also {
        page.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(this@ObdToolsActivity, 10) })
    }

    // ---- grafico dal vivo ----

    private fun chosen(): List<ObdPid> = LauncherPrefs.prefs(this).getString(KEY_CHART, null)?.split(",")
        ?.mapNotNull { n -> ObdPid.entries.firstOrNull { it.name == n } }?.ifEmpty { null } ?: listOf(ObdPid.SPEED, ObdPid.RPM, ObdPid.LOAD)

    private fun chart() {
        GarageUi.header(page, getString(R.string.chart_live), getString(R.string.chart_live_sub))
        val times = LinearLayout(this)
        page.addView(HorizontalScrollView(this).apply { addView(times); isHorizontalScrollBarEnabled = false },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(this@ObdToolsActivity, 8) })
        val sup = Obd.state.supported
        val all = ObdPid.entries.filter { if (sup != null) it.pid in sup else it in Recent.lines }.ifEmpty { chosen() }
        if (sup == null) GarageUi.hint(page, getString(R.string.obd_values_wait))
        val view = LiveChartView(this).apply {
            background = PhoneUi.rounded(PhoneUi.SURFACE, dp(context, 16).toFloat())
            pids = chosen().filter { it in all }.ifEmpty { all.take(3) }
        }
        page.addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(this@ObdToolsActivity, 12) })
        button(getString(R.string.chart_choose), primary = false) {
            val on = BooleanArray(all.size) { all[it] in view.pids }
            AlertDialog.Builder(this).setTitle(R.string.chart_choose).setMultiChoiceItems(all.map { it.label }.toTypedArray(), on) { d, i, yes ->
                on[i] = yes
                if (yes && on.count { it } > MAX) { on[i] = false; (d as AlertDialog).listView.setItemChecked(i, false) }
            }.setPositiveButton(R.string.obd_save) { _, _ ->
                val some = all.filterIndexed { i, _ -> on[i] }.ifEmpty { return@setPositiveButton }
                LauncherPrefs.prefs(this).edit().putString(KEY_CHART, some.joinToString(",") { it.name }).apply()
                view.pids = some
            }.setNegativeButton(R.string.obd_cancel, null).show()
        }
        fun pick(min: Int) {
            view.window = min * 60_000L
            times.removeAllViews()
            for (m in listOf(1, 2, 5, 10)) times.addView(PhoneUi.button(this, getString(R.string.chart_minutes, m), m == min) { pick(m) },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(this@ObdToolsActivity, 6) })
        }
        pick(2)
        tick = { if (sup == null && Obd.state.supported != null) build() else view.invalidate() }
    }

    // ---- limiti ----

    private fun limits() {
        GarageUi.header(page, getString(R.string.alerts_more), getString(R.string.alerts_more_hint))
        val limits = ValueAlerts.limits(this)
        if (limits.isNotEmpty()) {
            val s = PhoneUi.section(this, "")
            for ((p, l) in limits.toSortedMap()) PhoneUi.row(s, R.drawable.ic_obd, PhoneUi.AMBER, p.label,
                listOfNotNull(l.low?.let { getString(R.string.alerts_under, p.text(it)) }, l.high?.let { getString(R.string.alerts_over, p.text(it)) }).joinToString(" · ")) { edit(p) }
            PhoneUi.addSection(page, s)
        }
        button(getString(R.string.alerts_add)) {
            val sup = Obd.state.supported
            val free = ObdPid.entries.filter { ValueAlerts.allowed(it) && it !in limits && (sup == null || it.pid in sup) }
            ObdPicker.show(this, getString(R.string.alerts_add), free.map { it.label }, allowFree = false, none = null) { v -> free.firstOrNull { it.label == v }?.let(::edit) }
        }
    }

    private fun edit(p: ObdPid) {
        val l = ValueAlerts.limits(this)[p]
        val pad = dp(this, 20)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0) }
        fun field(name: Int, v: Double?): EditText {
            val label = "${getString(name)} (${p.unit})"
            box.addView(TextView(this).apply { text = label; textSize = 13f; setTextColor(PhoneUi.MUTED) })
            return EditText(this).apply {
                setText(v?.let { p.format(it) }.orEmpty())
                setSingleLine()
                contentDescription = label
                inputType = InputType.TYPE_CLASS_PHONE // cifre, virgola, punto e meno: la tastiera dei numeri spesso non ha la virgola
                box.addView(this, LinearLayout.LayoutParams(-1, -2))
            }
        }
        val low = field(R.string.alerts_min, l?.low)
        val high = field(R.string.alerts_max, l?.high)
        fun number(e: EditText) = e.text.toString().trim().replace(',', '.').toDoubleOrNull()?.let { p.stored(it) }
        AlertDialog.Builder(this).setTitle(p.label).setView(box)
            .setPositiveButton(R.string.obd_save) { _, _ -> ValueAlerts.set(this, p, AlertGate.Limits(number(low), number(high))); build() }
            .setNegativeButton(R.string.obd_cancel, null)
            .apply { if (l != null) setNeutralButton(R.string.hist_delete) { _, _ -> ValueAlerts.set(this@ObdToolsActivity, p, null); build() } }
            .show()
    }

    // ---- terminale: solo richieste che leggono ----

    private fun terminal() {
        GarageUi.header(page, getString(R.string.terminal_title), getString(R.string.terminal_hint))
        val log = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 14f
            setTextColor(PhoneUi.TEXT)
            setTextIsSelectable(true)
            val p = dp(context, 12)
            setPadding(p, p, p, p)
            background = PhoneUi.rounded(PhoneUi.SURFACE, p.toFloat())
            minLines = 8
            text = said
        }
        val field = EditText(this).apply {
            hint = "010C"
            setSingleLine()
            typeface = Typeface.MONOSPACE
            filters = arrayOf(InputFilter.AllCaps(), InputFilter.LengthFilter(12))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            imeOptions = EditorInfo.IME_ACTION_SEND
        }
        fun say(cmd: String, answer: String) {
            said = (said + "> $cmd\n$answer\n\n").takeLast(20_000)
            log.text = said
            field.post { field.requestRectangleOnScreen(android.graphics.Rect(0, 0, field.width, field.height)); field.requestFocus() }
        }
        fun send() {
            val cmd = field.text.toString().replace(" ", "").uppercase()
            if (cmd.isEmpty()) return
            field.selectAll()
            if (!Elm327.ReadOnly.typed(cmd)) return say(cmd, getString(R.string.terminal_refused))
            Obd.request(cmd) { lines -> say(cmd, lines?.joinToString("\n")?.ifEmpty { null } ?: getString(R.string.terminal_none)) }
        }
        // Una tastiera vera chiama due volte: quando si preme e quando si lascia.
        field.setOnEditorActionListener { _, _, e -> if (e == null || e.action == KeyEvent.ACTION_DOWN) send(); true }
        page.addView(log, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(this@ObdToolsActivity, 8) })
        page.addView(field, LinearLayout.LayoutParams(-1, -2))
        button(getString(R.string.terminal_send)) { send() }
    }

    companion object {
        private const val EXTRA_PAGE = "page"
        private const val TAG = "strumenti OBD"
        private const val KEY_CHART = "obd_chart"
        private const val MAX = 6
        private var said = ""

        fun open(context: Context, page: Page) =
            context.startActivity(Intent(context, ObdToolsActivity::class.java).putExtra(EXTRA_PAGE, page.name))
    }
}
