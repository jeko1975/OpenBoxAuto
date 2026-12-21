package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdBluetooth
import dev.openboxauto.obd.ObdPrefs
import dev.openboxauto.obd.ObdSource
import dev.openboxauto.obd.ObdUi

/**
 * Configurazione della scheda OBD sul telefono: adattatore (fra i dispositivi Bluetooth
 * accoppiati), valori della scheda, stato del collegamento e dettagli. Finche' e' aperta
 * l'adattatore si collega, cosi' si vede subito se risponde.
 */
class ObdSettingsActivity : Activity() {

    private lateinit var page: LinearLayout
    private var deviceRow: PhoneUi.Row? = null
    private var valuesRow: PhoneUi.Row? = null
    private var statusRow: PhoneUi.Row? = null
    private val update: () -> Unit = { showStatus() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@ObdSettingsActivity, 16), dp(this@ObdSettingsActivity, 16),
                dp(this@ObdSettingsActivity, 16), dp(this@ObdSettingsActivity, 32))
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            isVerticalScrollBarEnabled = false
            setBackgroundColor(PhoneUi.BG)
            addView(page)
        })
        build()
    }

    private fun build() {
        page.removeAllViews()
        page.addView(TextView(this).apply {
            text = getString(R.string.obd_settings_title)
            textSize = 24f
            setTextColor(PhoneUi.TEXT)
        })
        page.addView(TextView(this).apply {
            text = getString(R.string.obd_settings_hint)
            textSize = 13f
            setTextColor(PhoneUi.MUTED)
            setPadding(0, dp(this@ObdSettingsActivity, 4), 0, 0)
        })

        // ---- adattatore ----
        val adapter = PhoneUi.section(this, getString(R.string.obd_section_adapter))
        deviceRow = PhoneUi.row(adapter, R.drawable.ic_bluetooth, ObdUi.ACCENT, getString(R.string.obd_device_title),
            deviceLabel()) { chooseDevice() }
        PhoneUi.row(adapter, R.drawable.ic_link, PhoneUi.GREY, getString(R.string.obd_type_title),
            getString(R.string.obd_type_value))
        PhoneUi.row(adapter, R.drawable.ic_settings, PhoneUi.GREY, getString(R.string.obd_pair_title),
            getString(R.string.obd_pair_sub)) { openBluetoothSettings() }
        PhoneUi.addSection(page, adapter)

        // ---- scheda ----
        val card = PhoneUi.section(this, getString(R.string.obd_section_card))
        PhoneUi.switchRow(card, R.drawable.ic_dashboard, PhoneUi.GREEN, getString(R.string.obd_show_card),
            getString(R.string.obd_show_card_off), "obd" in WidgetPrefs.enabledIds(this),
            subtitleOn = getString(R.string.obd_show_card_on)) { on -> showOnCar(on) }
        valuesRow = PhoneUi.row(card, R.drawable.ic_obd, ObdUi.ACCENT, getString(R.string.obd_values_title),
            ObdUi.valuesLabel(this)) {
            ObdUi.chooseValues(this) { valuesRow?.subtitle?.text = ObdUi.valuesLabel(this) }
        }
        PhoneUi.addSection(page, card)

        // ---- stato ----
        val state = PhoneUi.section(this, getString(R.string.obd_section_status))
        statusRow = PhoneUi.row(state, R.drawable.ic_signal, ObdUi.OFF, "", null)
        PhoneUi.row(state, R.drawable.ic_list, PhoneUi.BLUE, getString(R.string.obd_details_open),
            getString(R.string.obd_read_only)) { ObdUi.showDetails(this) }
        PhoneUi.addSection(page, state)
        showStatus()
    }

    override fun onResume() {
        super.onResume()
        deviceRow?.subtitle?.text = deviceLabel()
        Obd.addListener(update)
        Obd.acquire(TAG)
        showStatus()
    }

    override fun onPause() {
        Obd.removeListener(update)
        Obd.release(TAG)
        super.onPause()
    }

    private fun deviceLabel(): String {
        val source = ObdPrefs.source(this)
        return when (source.kind) {
            ObdSource.Kind.NONE -> getString(R.string.obd_device_none)
            ObdSource.Kind.SIMULATOR -> getString(R.string.obd_simulator)
            ObdSource.Kind.BLUETOOTH -> "${ObdPrefs.sourceName(this).ifEmpty { source.address }} · ${source.address}"
        }
    }

    private fun showStatus() {
        val row = statusRow ?: return
        val s = Obd.state
        val (text, color) = ObdUi.status(s)
        row.title.text = text
        (row.view.getChildAt(0)?.background as? android.graphics.drawable.GradientDrawable)?.setColor(color)
        val values = ObdUi.cardValues(this, s).joinToString(" · ") { "${it.label} ${ObdUi.valueText(s, it)} ${it.unit}" }
        val sub = listOfNotNull(
            s.adapter.takeIf { it.isNotEmpty() },
            values.takeIf { s.status == Obd.Status.CONNECTED },
        ).joinToString("\n")
        row.subtitle.text = sub
        row.subtitle.visibility = if (sub.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
    }

    /** Accende o spegne la scheda OBD sul cruscotto dell'auto (in fondo, se nuova). */
    private fun showOnCar(on: Boolean) {
        val items = WidgetPrefs.layout(this)
        WidgetPrefs.setLayout(this, if (on) items.filter { it.first != "obd" } + ("obd" to true)
            else items.map { if (it.first == "obd") it.first to false else it })
        Diag.log("Scheda OBD sull'auto: ${if (on) "accesa" else "spenta"}")
    }

    // ---- scelta dell'adattatore ----

    private fun chooseDevice() {
        if (!ObdBluetooth.hasPermission(this)) {
            requestPermissions(arrayOf(ObdBluetooth.runtimePermission!!), REQ_BT)
            return
        }
        val bonded = ObdBluetooth.bonded(this).sortedWith(
            compareByDescending<Pair<String, String>> { ObdBluetooth.looksLikeObd(it.second) }.thenBy { it.second.lowercase() })
        if (bonded.isEmpty()) Toast.makeText(this, getString(
            if (ObdBluetooth.isEnabled(this)) R.string.obd_no_bonded else R.string.obd_status_bt_off), Toast.LENGTH_LONG).show()
        val choices = mutableListOf<Triple<ObdSource, String, String>>() // fonte, nome, riga
        bonded.forEach { (addr, name) -> choices += Triple(ObdSource(ObdSource.Kind.BLUETOOTH, addr), name, "$name\n$addr") }
        // Il simulatore solo nelle build di prova: con un'auto vera confonderebbe.
        if (BuildConfig.DEBUG) choices += Triple(ObdSource(ObdSource.Kind.SIMULATOR), "", getString(R.string.obd_simulator_choice))
        choices += Triple(ObdSource.NONE, "", getString(R.string.obd_device_none))
        val current = ObdPrefs.source(this).key
        AlertDialog.Builder(this)
            .setTitle(R.string.obd_device_choose)
            .setSingleChoiceItems(choices.map { it.third }.toTypedArray(),
                choices.indexOfFirst { it.first.key == current }) { d, which ->
                val (source, name) = choices[which]
                ObdPrefs.setSource(this, source, name)
                Diag.log("OBD: adattatore scelto ${source.key.ifEmpty { "nessuno" }} $name")
                deviceRow?.subtitle?.text = deviceLabel()
                d.dismiss()
            }
            .setNeutralButton(R.string.obd_pair_title) { _, _ -> openBluetoothSettings() }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }

    private fun openBluetoothSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            .onFailure { Diag.error("impostazioni Bluetooth", it) }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_BT) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            Obd.sourceChanged()
            chooseDevice()
        } else Toast.makeText(this, getString(R.string.obd_status_no_permission), Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val TAG = "configurazione"
        private const val REQ_BT = 0x0BD
    }
}
