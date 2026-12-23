package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.openboxauto.ParkTimerPlan.MINUTE
import java.time.Instant
import java.time.ZoneId

/**
 * Imposta, prolunga e toglie la scadenza della sosta ([ParkTimer]): durate rapide in fila, sotto
 * l'ora precisa, l'anticipo dell'avviso e «Togli». Lo stesso dalla notifica, dalla scheda (telefono
 * e auto, [car]: pulsanti piu' alti e niente impostazioni di Android) e dalle impostazioni.
 */
class ParkTimerDialog(private val a: Activity, private val car: Boolean = false, private val onClosed: () -> Unit = {}) {

    private var main: AlertDialog? = null

    private fun dp(v: Int) = PhoneUi.dp(a, v)

    fun show() {
        val s = ParkTimer.get(a)
        val now = System.currentTimeMillis()
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        if (s != null) box.addView(text(
            if (now < s.end) a.getString(R.string.parkt_strip, ParkTimer.countdown(s, now), ParkTimer.clock(a, s.end))
            else a.getString(R.string.parkt_expired_at, ParkTimer.clock(a, s.end)), 17f, ParkTimer.color(a, s, now)))
        if (s != null) box.addView(text(a.getString(if (now < s.end) R.string.parkt_extend_by else R.string.parkt_extend_from_now), 13f, PhoneUi.MUTED))
        box.addView(LinearLayout(a).apply {
            for (min in QUICK) addView(button(ParkTimer.duration(min.toLong()).let { if (s != null) "+ $it" else it }, primary = true) {
                if (ParkTimer.get(a) != null) ParkTimer.extend(a, min * MINUTE)
                else ParkTimer.start(a, System.currentTimeMillis() + min * MINUTE)
                done()
            }, LinearLayout.LayoutParams(0, height(), 1f).apply { if (childCount > 0) marginStart = dp(8) })
        }, wide().apply { topMargin = dp(8) })
        box.addView(button(a.getString(if (s == null) R.string.parkt_exact_time else R.string.parkt_change_time)) { pickTime() }, line())
        box.addView(button(a.getString(R.string.parkt_lead_button, ParkTimer.duration(ParkTimer.lead(a).toLong()))) { chooseLead() }, line())
        if (s != null) box.addView(button(a.getString(R.string.parkt_remove)) { ParkTimer.stop(a, "tolta a mano"); main?.dismiss() }, line())
        warnings(box)
        s?.takeIf { it.end > now && ParkTimer.useWalk(a) }?.let { ParkTimer.walkText(a, it) }?.let { box.addView(text(it, 13f, PhoneUi.MUTED)) }
        box.addView(text(a.getString(R.string.parkt_reminder_only), 13f, PhoneUi.MUTED))
        main = AlertDialog.Builder(a)
            .setTitle(R.string.parkt_title)
            .setView(ScrollView(a).apply { addView(box) })
            .setNegativeButton(R.string.dash_cancel, null)
            .setOnDismissListener { onClosed() }
            .show()
    }

    /** Cio' che impedirebbe di sentire l'avviso; sul telefono un tocco porta a sistemarlo. */
    private fun warnings(box: LinearLayout) {
        fun add(what: Int, intent: Intent) = box.addView(text(a.getString(what) +
            (if (car) " " + a.getString(R.string.parkt_fix_on_phone) else ""), 14f, PhoneUi.AMBER).apply {
            if (car) return@apply
            background = PhoneUi.rounded(0x26FFB547, dp(12).toFloat())
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener { open(intent) }
        }, wide().apply { topMargin = dp(8) })
        if (!ParkTimer.notificationsAllowed(a)) add(R.string.parkt_warn_notifications, ServiceWatch.notificationSettingsIntent(a))
        if (!ParkTimer.exactAllowed(a)) add(R.string.parkt_warn_exact, exactIntent())
    }

    private fun exactIntent() = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${a.packageName}"))

    private fun open(intent: Intent) {
        runCatching { a.startActivity(intent) }.onFailure { Diag.error("impostazioni per la sosta", it) }
        main?.dismiss()
    }

    /** Scadenza impostata: conferma e, la prima volta, il permesso degli allarmi esatti se manca. */
    private fun done() {
        val s = ParkTimer.get(a)
        if (s != null) Toast.makeText(a, a.getString(R.string.parkt_set_toast, ParkTimer.clock(a, s.end),
            ParkTimer.clock(a, ParkTimer.warnAt(a, s))), Toast.LENGTH_LONG).show()
        if (car || ParkTimer.exactAllowed(a) || ParkTimer.exactAsked(a)) { main?.dismiss(); return }
        ParkTimer.setExactAsked(a)
        AlertDialog.Builder(a)
            .setTitle(R.string.parkt_exact_title)
            .setMessage(R.string.parkt_exact_text)
            .setPositiveButton(R.string.parkt_exact_open) { _, _ -> open(exactIntent()) }
            .setNegativeButton(R.string.parkt_exact_no, null)
            .setOnDismissListener { main?.dismiss() }
            .show()
    }

    /** Ora scritta sul tagliando: la prossima volta che l'orologio la segna (domani, se e' gia' passata). */
    private fun pickTime() {
        val zone = ZoneId.systemDefault()
        val from = Instant.ofEpochMilli(ParkTimer.get(a)?.end?.takeIf { it > System.currentTimeMillis() }
            ?: (System.currentTimeMillis() + 60 * MINUTE)).atZone(zone)
        TimePickerDialog(a, { _, h, m ->
            ParkTimer.start(a, ParkTimerPlan.endAt(h, m, System.currentTimeMillis(), zone))
            done()
        }, from.hour, from.minute, android.text.format.DateFormat.is24HourFormat(a)).show()
    }

    /** Quanto prima avvisare, e se anticipare quando l'auto e' lontana. */
    private fun chooseLead() {
        lateinit var dialog: AlertDialog
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)) }
        for (group in ParkTimer.leads.chunked(3)) box.addView(LinearLayout(a).apply {
            for (min in group) addView(button("$min min", primary = min == ParkTimer.lead(a)) {
                ParkTimer.setLead(a, min)
                dialog.dismiss()
                reopen()
            }, LinearLayout.LayoutParams(0, height(), 1f).apply { if (childCount > 0) marginStart = dp(8) })
        }, wide().apply { topMargin = dp(8) })
        box.addView(text(a.getString(R.string.parkt_lead_short), 13f, PhoneUi.MUTED))
        PhoneUi.switchRow(box, R.drawable.ic_pin, WidgetCenterActivity.PARK_COLOR, a.getString(R.string.parkt_walk_title),
            a.getString(R.string.parkt_walk_sub), ParkTimer.useWalk(a)) { ParkTimer.setUseWalk(a, it) }
        box.addView(text(a.getString(R.string.parkt_walk_note), 13f, PhoneUi.MUTED))
        dialog = AlertDialog.Builder(a)
            .setTitle(R.string.parkt_lead_title)
            .setView(ScrollView(a).apply { addView(box) })
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    /** Rifa' il dialogo principale con le scelte nuove, senza chiudere l'attivita' che lo ospita. */
    private fun reopen() {
        main?.setOnDismissListener(null)
        main?.dismiss()
        show()
    }

    // ---- pezzi ----

    private fun height() = dp(if (car) 60 else 48)
    private fun wide() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    private fun line() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, height()).apply { topMargin = dp(8) }

    private fun button(label: String, primary: Boolean = false, onClick: () -> Unit): View =
        PhoneUi.button(a, label, primary, onClick).apply {
            setPadding(dp(8), 0, dp(8), 0)
            gravity = Gravity.CENTER
            maxLines = 2
            textSize = if (car) 18f else 15f
        }

    private fun text(s: String, size: Float, color: Int) = TextView(a).apply {
        text = s
        textSize = if (car) size + 2 else size
        setTextColor(color)
        if (size > 16f) typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(8), 0, 0)
    }

    companion object {
        /** Durate rapide, in minuti. */
        val QUICK = listOf(30, 60, 120)
    }
}
