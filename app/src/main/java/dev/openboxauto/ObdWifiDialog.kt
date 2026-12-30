package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.provider.Settings
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdPrefs
import dev.openboxauto.obd.ObdUi
import dev.openboxauto.obd.ObdWifi

/**
 * Adattatore OBD Wi-Fi nella configurazione: indirizzo e porta ([ask]) e prova del collegamento
 * ([test]). La prova guarda il collegamento vero di [Obd], che la configurazione tiene acceso:
 * un secondo collegamento solo per provare farebbe a gara con lui, e molti adattatori ne
 * accettano uno solo.
 */
object ObdWifiDialog {

    fun ask(a: Activity, onOk: (ObdWifi.Address) -> Unit) {
        val last = ObdWifi.proposed(a)
        fun field(hintRes: Int, value: String, type: Int) = EditText(a).apply {
            hint = a.getString(hintRes)
            inputType = type
            setSingleLine()
            setText(value)
        }
        val host = field(R.string.obd_wifi_host, last.host, InputType.TYPE_CLASS_PHONE) // cifre e punti, anche due
        val port = field(R.string.obd_wifi_port, last.port.toString(), InputType.TYPE_CLASS_NUMBER)
        fun label(res: Int) = TextView(a).apply { setText(res); textSize = 13f; setPadding(0, dp(a, 12), 0, 0) }
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(a, 24), dp(a, 8), dp(a, 24), 0)
            addView(TextView(a).apply { setText(R.string.obd_wifi_ask); textSize = 14f })
            addView(label(R.string.obd_wifi_host)); addView(host)
            addView(label(R.string.obd_wifi_port)); addView(port)
            addView(label(R.string.obd_wifi_places))
            for ((address, who) in ObdWifi.PLACES) addView(TextView(a).apply {
                text = "$address · $who"
                textSize = 15f
                minHeight = dp(a, 48)
                gravity = android.view.Gravity.CENTER_VERTICAL
                val out = android.util.TypedValue()
                a.theme.resolveAttribute(android.R.attr.selectableItemBackground, out, true)
                setBackgroundResource(out.resourceId)
                setOnClickListener { ObdWifi.parse(address)?.let { host.setText(it.host); port.setText(it.port.toString()) } }
            })
        }
        val dialog = AlertDialog.Builder(a)
            .setTitle(R.string.obd_wifi_name)
            .setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton(R.string.obd_wifi_save, null)
            .setNeutralButton(R.string.obd_wifi_settings) { _, _ -> openSettings(a) }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
        // Qui e non nel costruttore: con un valore sbagliato la finestra deve restare aperta.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val h = ObdWifi.host(host.text.toString())
            val p = ObdWifi.port(port.text.toString())
            if (h == null) host.error = a.getString(R.string.obd_wifi_bad_host)
            if (p == null) port.error = a.getString(R.string.obd_wifi_bad_port)
            if (h == null || p == null) return@setOnClickListener
            dialog.dismiss()
            val address = ObdWifi.Address(h, p)
            ObdWifi.setLastAddress(a, address)
            onOk(address)
        }
    }

    enum class Mark { WAIT, OK, FAIL }

    /** Rete, adattatore, auto: a che punto e' il collegamento con lo stato [s]. */
    internal fun marks(s: Obd.Status): List<Mark> = when (s) {
        Obd.Status.WIFI_OFF -> listOf(Mark.FAIL, Mark.WAIT, Mark.WAIT)
        Obd.Status.ERROR -> listOf(Mark.OK, Mark.FAIL, Mark.WAIT)
        Obd.Status.SEARCHING -> listOf(Mark.OK, Mark.OK, Mark.WAIT)
        Obd.Status.NO_CAR -> listOf(Mark.OK, Mark.OK, Mark.FAIL)
        Obd.Status.CONNECTED -> listOf(Mark.OK, Mark.OK, Mark.OK)
        else -> listOf(Mark.WAIT, Mark.WAIT, Mark.WAIT)
    }

    fun test(a: Activity) {
        val address = ObdPrefs.source(a).address
        val steps = listOf(R.string.obd_wifi_step_net, R.string.obd_wifi_step_elm, R.string.obd_wifi_step_car)
        val lines = steps.map { TextView(a).apply { textSize = 16f; setPadding(0, dp(a, 6), 0, dp(a, 6)) } }
        val help = TextView(a).apply { textSize = 14f; setPadding(0, dp(a, 10), 0, 0); minLines = 3 }
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(a, 24), dp(a, 12), dp(a, 24), 0)
            lines.forEach { addView(it) }
            addView(help)
        }
        val dialog = AlertDialog.Builder(a)
            .setTitle(R.string.obd_wifi_test)
            .setView(box)
            .setPositiveButton(R.string.obd_wifi_close, null)
            .setNeutralButton(R.string.obd_wifi_settings, null)
            .setNegativeButton(R.string.obd_wifi_retry, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { openSettings(a) }
        val retry = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
        retry.setOnClickListener { Obd.retry() }
        val update = {
            val s = Obd.state
            val marks = marks(s.status)
            lines.forEachIndexed { i, v ->
                val detail = if (i == 1 && s.adapter.isNotEmpty()) " · ${s.adapter}" else ""
                v.text = when (marks[i]) { Mark.OK -> "✓  "; Mark.FAIL -> "✗  "; Mark.WAIT -> "…  " } + a.getString(steps[i]) + detail
                v.setTextColor(when (marks[i]) { Mark.OK -> ObdUi.OK; Mark.FAIL -> ObdUi.BAD; Mark.WAIT -> ObdUi.OFF })
            }
            // Mentre riprova resta il consiglio di prima: se no lampeggerebbe a ogni tentativo.
            when (s.status) {
                Obd.Status.WIFI_OFF -> help.setText(R.string.obd_wifi_help_net)
                Obd.Status.ERROR -> help.text = a.getString(R.string.obd_wifi_help_elm, address)
                Obd.Status.NO_CAR -> help.setText(R.string.obd_wifi_help_car)
                Obd.Status.CONNECTED -> help.setText(R.string.obd_wifi_help_ok)
                else -> {}
            }
            retry.isEnabled = Mark.FAIL in marks
        }
        Obd.addListener(update)
        dialog.setOnDismissListener { Obd.removeListener(update) }
        update()
    }

    private fun openSettings(a: Activity) {
        runCatching { a.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }.onFailure { Diag.error("impostazioni Wi-Fi", it) }
    }
}
