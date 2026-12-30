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
import dev.openboxauto.car.KittPanel
import dev.openboxauto.car.KittSfx
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdAlerts
import dev.openboxauto.obd.ObdBleScan
import dev.openboxauto.obd.ObdBluetooth
import dev.openboxauto.obd.ObdLog
import dev.openboxauto.obd.ObdPrefs
import dev.openboxauto.obd.ObdSource
import dev.openboxauto.obd.ObdUi
import dev.openboxauto.obd.ObdUsb
import dev.openboxauto.obd.ObdVehicle

/**
 * Configurazione della scheda OBD sul telefono: adattatore (fra i dispositivi Bluetooth
 * accoppiati o, per quelli Bluetooth LE, dalla ricerca dei dispositivi vicini; per quelli Wi-Fi
 * l'indirizzo, [ObdWifiDialog]), valori della scheda, stato del collegamento e dettagli. Finche' e' aperta
 * l'adattatore si collega, cosi' si vede subito se risponde.
 */
class ObdSettingsActivity : Activity() {

    private lateinit var page: LinearLayout
    private var deviceRow: PhoneUi.Row? = null
    private var valuesRow: PhoneUi.Row? = null
    private var statusRow: PhoneUi.Row? = null
    private var carRow: PhoneUi.Row? = null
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
            getString(R.string.obd_type_value) + "\n\n" + getString(R.string.obd_adapter_notes))
        PhoneUi.row(adapter, R.drawable.ic_wifi, PhoneUi.GREY, getString(R.string.obd_wifi_title),
            getString(R.string.obd_wifi_sub)) { chooseWifi() }
        PhoneUi.row(adapter, R.drawable.ic_settings, PhoneUi.GREY, getString(R.string.obd_pair_title),
            getString(R.string.obd_pair_sub)) { openBluetoothSettings() }
        PhoneUi.addSection(page, adapter)
        page.addView(TextView(this).apply {
            text = getString(R.string.obd_wifi_limits)
            textSize = 12f
            setTextColor(PhoneUi.MUTED)
            setPadding(dp(this@ObdSettingsActivity, 4), dp(this@ObdSettingsActivity, 6), dp(this@ObdSettingsActivity, 4), 0)
        })

        // ---- scheda ----
        val card = PhoneUi.section(this, getString(R.string.obd_section_card))
        PhoneUi.switchRow(card, R.drawable.ic_dashboard, PhoneUi.GREEN, getString(R.string.obd_show_card),
            getString(R.string.obd_show_card_off), "obd" in WidgetPrefs.enabledIds(this),
            subtitleOn = getString(R.string.obd_show_card_on)) { on -> showOnCar(on) }
        valuesRow = PhoneUi.row(card, R.drawable.ic_obd, ObdUi.ACCENT, getString(R.string.obd_values_title),
            ObdUi.valuesLabel(this)) {
            ObdUi.chooseValues(this) { valuesRow?.subtitle?.text = ObdUi.valuesLabel(this) }
        }
        var cardStyleRow: PhoneUi.Row? = null
        cardStyleRow = PhoneUi.row(card, R.drawable.ic_obd, ObdUi.ACCENT, getString(R.string.dash_set_obd_style),
            dev.openboxauto.car.ObdCardStyle.label(this)) {
            CardSettings.chooseObdCardStyle(this) { st -> cardStyleRow?.subtitle?.text = st.label }
        }
        var styleRow: PhoneUi.Row? = null
        styleRow = PhoneUi.row(card, R.drawable.ic_speed, PhoneUi.BLUE, getString(R.string.obd_dash_style_title),
            dev.openboxauto.obd.ObdDashStyle.style(this).label) {
            ObdUi.chooseDashStyle(this) { st -> styleRow?.subtitle?.text = st.label }
        }
        PhoneUi.row(card, R.drawable.ic_thermo, PhoneUi.CORAL, getString(R.string.temp_unit_title), Temperature.label(this)) {
            Temperature.choose(this) { build() } // cambiano anche le soglie degli avvisi
        }
        PhoneUi.row(card, R.drawable.ic_speed, PhoneUi.GREEN, getString(R.string.units_title), Units.label(this)) {
            Units.choose(this) { build() }
        }
        PhoneUi.row(card, R.drawable.ic_car, PhoneUi.LAVENDER, getString(R.string.hud_title), getString(R.string.hud_sub)) {
            startActivity(Intent(this, dev.openboxauto.car.PhoneObdActivity::class.java).putExtra(dev.openboxauto.car.PhoneObdActivity.EXTRA_HUD, true))
        }
        PhoneUi.addSection(page, card)

        // ---- storico: batteria, guasti e registrazioni ----
        val history = PhoneUi.section(this, getString(R.string.hist_section))
        PhoneUi.row(history, R.drawable.ic_battery, PhoneUi.GREEN, getString(R.string.bat_title), getString(R.string.bat_row)) {
            startActivity(Intent(this, BatteryHistoryActivity::class.java))
        }
        PhoneUi.row(history, R.drawable.ic_obd, PhoneUi.AMBER, getString(R.string.fh_title), getString(R.string.fh_row)) {
            FaultHistoryActivity.open(this)
        }
        PhoneUi.row(history, R.drawable.ic_list, PhoneUi.CORAL, getString(R.string.rec_title), getString(R.string.rec_row)) {
            startActivity(Intent(this, ObdRecordingsActivity::class.java))
        }
        PhoneUi.row(history, R.drawable.ic_trip, PhoneUi.BLUE, getString(R.string.chart_live), getString(R.string.chart_live_sub)) {
            ObdToolsActivity.open(this, ObdToolsActivity.Page.CHART)
        }
        PhoneUi.addSection(page, history)

        // ---- avvisi alla guida ----
        val alerts = PhoneUi.section(this, getString(R.string.obd_alert_section))
        for (s in ObdAlerts.Setting.entries) {
            var row: PhoneUi.Row? = null
            val icon = when (s) {
                ObdAlerts.Setting.COOLANT -> R.drawable.ic_thermo
                ObdAlerts.Setting.FUEL -> R.drawable.ic_fuel
                else -> R.drawable.ic_battery
            }
            row = PhoneUi.row(alerts, icon, if (s == ObdAlerts.Setting.FUEL) PhoneUi.AMBER else PhoneUi.CORAL,
                getString(s.label), alertLabel(s)) { chooseAlert(s) { row?.subtitle?.text = alertLabel(s) } }
        }
        limitsRow = PhoneUi.row(alerts, R.drawable.ic_obd, PhoneUi.AMBER, getString(R.string.alerts_more), limitsLabel()) {
            ObdToolsActivity.open(this, ObdToolsActivity.Page.LIMITS)
        }
        PhoneUi.switchRow(alerts, R.drawable.ic_obd, PhoneUi.AMBER, getString(R.string.obd_alert_set_faults),
            getString(R.string.obd_alert_off), ObdAlerts.faultsOn(this),
            subtitleOn = getString(R.string.obd_alert_set_faults_on)) { ObdAlerts.setFaults(this, it) }
        PhoneUi.switchRow(alerts, R.drawable.ic_music, PhoneUi.GREY, getString(R.string.obd_alert_set_sound),
            getString(R.string.obd_alert_off), ObdAlerts.soundOn(this),
            subtitleOn = getString(R.string.obd_alert_set_sound_on)) { ObdAlerts.setSound(this, it) }
        PhoneUi.addSection(page, alerts)
        page.addView(TextView(this).apply {
            text = getString(R.string.obd_alert_hint)
            textSize = 12f
            setTextColor(PhoneUi.MUTED)
            setPadding(dp(this@ObdSettingsActivity, 4), dp(this@ObdSettingsActivity, 6), dp(this@ObdSettingsActivity, 4), 0)
        })

        // ---- tasti dello stile K.I.T.T.: solo P1 si sceglie ----
        val keys = PhoneUi.section(this, getString(R.string.kitt_p1_section))
        var p1: PhoneUi.Row? = null
        p1 = PhoneUi.row(keys, R.drawable.ic_apps, PhoneUi.CORAL, getString(R.string.kitt_p1_app), p1Label()) {
            AutoStartDialog.pickApp(this, getString(R.string.kitt_p1_app), AutoStartDialog.loadApps(this), R.string.dash_music_app_none) {
                KittPanel.setP1App(this, it)
                p1?.subtitle?.text = p1Label()
            }
        }
        PhoneUi.addSection(page, keys)
        page.addView(TextView(this).apply {
            text = getString(R.string.kitt_p1_hint)
            textSize = 12f
            setTextColor(PhoneUi.MUTED)
            setPadding(dp(this@ObdSettingsActivity, 4), dp(this@ObdSettingsActivity, 6), dp(this@ObdSettingsActivity, 4), 0)
        })

        // ---- suoni dello stile K.I.T.T.: file dell'utente, solo su questo telefono ----
        val sounds = PhoneUi.section(this, getString(R.string.kitt_sounds_section))
        soundRows.clear()
        for (slot in KittSfx.Slot.entries) {
            soundRows[slot] = PhoneUi.row(sounds, R.drawable.ic_music, PhoneUi.GREY, getString(slot.label),
                soundLabel(slot)) { chooseSound(slot) }
        }
        PhoneUi.addSection(page, sounds)
        page.addView(TextView(this).apply {
            text = getString(R.string.kitt_sounds_hint)
            textSize = 12f
            setTextColor(PhoneUi.MUTED)
            setPadding(dp(this@ObdSettingsActivity, 4), dp(this@ObdSettingsActivity, 6), dp(this@ObdSettingsActivity, 4), 0)
        })

        // ---- auto: per i codici di errore del costruttore ----
        val car = PhoneUi.section(this, getString(R.string.obd_section_car))
        carRow = PhoneUi.row(car, R.drawable.ic_car, PhoneUi.GREEN, getString(R.string.garage_section_current), "") {
            startActivity(Intent(this, GarageActivity::class.java))
        }
        PhoneUi.addSection(page, car)
        page.addView(TextView(this).apply {
            text = getString(R.string.obd_car_hint)
            textSize = 12f
            setTextColor(PhoneUi.MUTED)
            setPadding(dp(this@ObdSettingsActivity, 4), dp(this@ObdSettingsActivity, 6), dp(this@ObdSettingsActivity, 4), 0)
        })
        showCar()

        // ---- stato ----
        val state = PhoneUi.section(this, getString(R.string.obd_section_status))
        statusRow = PhoneUi.row(state, R.drawable.ic_signal, ObdUi.OFF, "", null)
        PhoneUi.row(state, R.drawable.ic_list, PhoneUi.BLUE, getString(R.string.obd_details_open),
            getString(R.string.obd_read_only)) { ObdUi.showDetails(this) }
        PhoneUi.row(state, R.drawable.ic_backup, PhoneUi.GREY, getString(R.string.obd_log_title),
            getString(R.string.obd_log_sub)) { shareLog() }
        PhoneUi.row(state, R.drawable.ic_list, PhoneUi.GREY, getString(R.string.terminal_title), getString(R.string.terminal_sub)) {
            ObdToolsActivity.open(this, ObdToolsActivity.Page.TERMINAL)
        }
        PhoneUi.addSection(page, state)
        showStatus()
    }

    override fun onResume() {
        super.onResume()
        deviceRow?.subtitle?.text = deviceLabel()
        limitsRow?.subtitle?.text = limitsLabel()
        showCar()
        Obd.addListener(update)
        Obd.acquire(TAG)
        showStatus()
    }

    override fun onPause() {
        Obd.removeListener(update)
        Obd.release(TAG)
        super.onPause()
    }

    /** Prima cosa c'e' dentro, con la possibilita' di leggerlo; poi l'app a cui mandarlo. */
    private fun shareLog() = ObdLog.report(this) { text ->
        runOnUiThread {
            if (isDestroyed) return@runOnUiThread
            if (text.isEmpty()) {
                Toast.makeText(this, R.string.obd_log_empty, Toast.LENGTH_LONG).show()
                return@runOnUiThread
            }
            AlertDialog.Builder(this)
                .setTitle(R.string.obd_log_title)
                .setMessage(getString(R.string.obd_log_message, HistoryUi.size(this, text.toByteArray().size.toLong())))
                .setPositiveButton(R.string.obd_log_share) { _, _ -> sendLog(text) }
                .setNeutralButton(R.string.obd_log_read) { _, _ -> readLog(text) }
                .setNegativeButton(R.string.obd_cancel, null)
                .show()
        }
    }

    private fun readLog(text: String) {
        val view = TextView(this).apply {
            // Le righe piu' recenti: un testo intero da mezzo MB blocca la finestra.
            this.text = text.takeLast(LOG_SHOWN)
            textSize = 11f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
            val pad = dp(this@ObdSettingsActivity, 16)
            setPadding(pad, pad, pad, pad)
        }
        AlertDialog.Builder(this)
            .setView(ScrollView(this).apply { addView(view) })
            .setPositiveButton(R.string.obd_log_share) { _, _ -> sendLog(text) }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }

    private fun sendLog(text: String) {
        runCatching {
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.share", ObdLog.shareFile(this, text))
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = android.content.ClipData.newRawUri(null, uri) // il permesso di lettura passa anche alla scelta dell'app
            startActivity(Intent.createChooser(send, getString(R.string.obd_log_title)))
        }.onFailure { Diag.error("condivisione del registro OBD", it) }
    }

    private var limitsRow: PhoneUi.Row? = null

    /** I valori con un limite scelto, o a cosa serve. */
    private fun limitsLabel(): String =
        dev.openboxauto.obd.ValueAlerts.limits(this).keys.joinToString(", ") { it.label }.ifEmpty { getString(R.string.alerts_more_sub) }

    /** "Da 110 °C in su", o spento. */
    private fun alertLabel(s: ObdAlerts.Setting): String =
        if (ObdAlerts.on(this, s)) alertChoice(s, ObdAlerts.limit(this, s)) else getString(R.string.obd_alert_off)

    private fun alertChoice(s: ObdAlerts.Setting, v: Double) =
        getString(s.summary, if (s.pid.temperature) Temperature.unit(this).limit(v) else s.pid.text(v))

    /** Soglia di un avviso, o spento. */
    private fun chooseAlert(s: ObdAlerts.Setting, done: () -> Unit) {
        val values = ObdAlerts.choices(this, s)
        val items = listOf(getString(R.string.obd_alert_off)) + values.map { v ->
            alertChoice(s, v) + if (v == s.default) " · " + getString(R.string.obd_alert_default) else ""
        }
        val checked = if (ObdAlerts.on(this, s)) values.indexOf(ObdAlerts.limit(this, s)) + 1 else 0
        AlertDialog.Builder(this)
            .setTitle(getString(s.label))
            .setSingleChoiceItems(items.toTypedArray(), checked) { d, which ->
                d.dismiss()
                ObdAlerts.set(this, s, if (which == 0) null else values[which - 1])
                done()
            }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }

    private fun p1Label() = AutoStartPrefs.label(this, KittPanel.p1App(this))

    private val soundRows = HashMap<KittSfx.Slot, PhoneUi.Row>()
    private var pickingSound: KittSfx.Slot? = null

    private fun soundLabel(slot: KittSfx.Slot): String {
        if (!KittSfx.soundFile(this, slot).exists()) return getString(R.string.kitt_sound_synth)
        val name = LauncherPrefs.prefs(this).getString("kitt_sound_name_${slot.key}", null) ?: "?"
        return getString(R.string.kitt_sound_custom, name)
    }

    /** Scelta di un suono: un file audio del telefono o di nuovo quello sintetico. */
    private fun chooseSound(slot: KittSfx.Slot) {
        val custom = KittSfx.soundFile(this, slot).exists()
        val items = listOfNotNull(getString(R.string.kitt_sound_pick), getString(R.string.kitt_sound_reset).takeIf { custom })
        AlertDialog.Builder(this)
            .setTitle(getString(slot.label))
            .setItems(items.toTypedArray()) { _, which ->
                if (which == 0) {
                    pickingSound = slot
                    runCatching {
                        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "audio/*"
                        }, REQ_SOUND)
                    }.onFailure { Diag.error("scelta del suono", it) }
                } else {
                    KittSfx.soundFile(this, slot).delete()
                    LauncherPrefs.prefs(this).edit().remove("kitt_sound_name_${slot.key}").apply()
                    soundRows[slot]?.subtitle?.text = soundLabel(slot)
                }
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    @Deprecated("Activity.onActivityResult")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_SOUND) return
        val slot = pickingSound ?: return
        pickingSound = null
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        // Copia nella memoria privata dell'app: l'auto lo suona anche se il file originale sparisce.
        val ok = runCatching {
            contentResolver.openInputStream(uri)!!.use { input ->
                KittSfx.soundFile(this, slot).outputStream().use { input.copyTo(it) }
            }
            val name = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: uri.lastPathSegment ?: "?"
            LauncherPrefs.prefs(this).edit().putString("kitt_sound_name_${slot.key}", name).apply()
            Diag.log("Suono K.I.T.T. ${slot.key}: file scelto")
        }.onFailure { Diag.error("copia del suono", it) }.isSuccess
        if (!ok) Toast.makeText(this, R.string.kitt_sound_error, Toast.LENGTH_SHORT).show()
        soundRows[slot]?.subtitle?.text = soundLabel(slot)
    }

    private fun deviceLabel(): String {
        val source = ObdPrefs.source(this)
        return when (source.kind) {
            ObdSource.Kind.NONE -> getString(R.string.obd_device_none)
            ObdSource.Kind.SIMULATOR -> getString(R.string.obd_simulator)
            ObdSource.Kind.BLUETOOTH -> "${ObdPrefs.sourceName(this).ifEmpty { source.address }} · ${source.address}"
            ObdSource.Kind.BLE -> "${ObdPrefs.sourceName(this).ifEmpty { source.address }} · BLE · ${source.address}"
            ObdSource.Kind.WIFI -> "Wi-Fi · ${source.address}"
            ObdSource.Kind.USB -> "${ObdPrefs.sourceName(this)} · USB"
        }
    }

    private fun showStatus() {
        showCar() // il telaio arriva col collegamento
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

    // ---- auto ----

    /** Auto in uso del garage: da li' marca e modello per la ricerca dei codici. */
    private fun showCar() {
        val row = carRow ?: return
        val car = Garage.current(this)
        row.title.text = car?.title(this) ?: getString(R.string.garage_section_current)
        val sub = if (car == null) getString(R.string.obd_car_none)
            else listOfNotNull(ObdVehicle.describe(this).takeIf { it.isNotEmpty() && it != car.title(this) },
                car.plate.ifBlank { null }, car.vin.ifBlank { null }).joinToString(" · ").ifEmpty { getString(R.string.garage_open) }
        row.subtitle.text = sub
        row.subtitle.visibility = android.view.View.VISIBLE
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
        val usb = ObdUsb.list(this)
        val bluetooth = ObdBluetooth.hasPermission(this)
        if (!bluetooth && usb.isEmpty()) {
            requestPermissions(arrayOf(ObdBluetooth.runtimePermission!!), REQ_BT)
            return
        }
        if (usb.isEmpty() && !ObdBluetooth.isEnabled(this)) Toast.makeText(this, getString(R.string.obd_status_bt_off), Toast.LENGTH_LONG).show()
        val bonded = (if (bluetooth) ObdBluetooth.bonded(this) else emptyList()).sortedWith(
            compareByDescending<ObdBluetooth.Device> { ObdBluetooth.looksLikeObd(it.name) }.thenBy { it.name.lowercase() })
        // fonte (null = cerca gli adattatori Bluetooth LE), nome, riga
        val choices = mutableListOf<Triple<ObdSource?, String, String>>()
        usb.forEach { choices += Triple(ObdSource(ObdSource.Kind.USB, it.address), it.name, "${it.name}\nUSB") }
        choices += Triple(null, "", getString(R.string.obd_ble_scan))
        bonded.forEach { d ->
            val kind = if (d.le) ObdSource.Kind.BLE else ObdSource.Kind.BLUETOOTH
            choices += Triple(ObdSource(kind, d.address), d.name, "${d.name}\n${d.address}${if (d.le) " · BLE" else ""}")
        }
        // Il simulatore solo nelle build di prova: con un'auto vera confonderebbe.
        if (BuildConfig.DEBUG) choices += Triple(ObdSource(ObdSource.Kind.SIMULATOR), "", getString(R.string.obd_simulator_choice))
        choices += Triple(ObdSource.NONE, "", getString(R.string.obd_device_none))
        val current = ObdPrefs.source(this).key
        AlertDialog.Builder(this)
            .setTitle(R.string.obd_device_choose)
            .setSingleChoiceItems(choices.map { it.third }.toTypedArray(),
                choices.indexOfFirst { it.first?.key == current }) { d, which ->
                d.dismiss()
                val (source, name) = choices[which]
                when {
                    source == null -> scanBle()
                    source.kind == ObdSource.Kind.USB -> ObdUsb.ask(this, source.address) { ok ->
                        if (ok) choose(source, name) else Toast.makeText(this, R.string.usb_denied, Toast.LENGTH_LONG).show()
                    }
                    else -> choose(source, name)
                }
            }
            .setNeutralButton(R.string.obd_pair_title) { _, _ -> openBluetoothSettings() }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }

    /** Indirizzo dell'adattatore Wi-Fi; salvato, si vede subito passo per passo se risponde. */
    private fun chooseWifi() = ObdWifiDialog.ask(this) { a ->
        choose(ObdSource(ObdSource.Kind.WIFI, a.toString()), getString(R.string.obd_wifi_name))
        ObdWifiDialog.test(this)
    }

    private fun choose(source: ObdSource, name: String) {
        ObdPrefs.setSource(this, source, name)
        Garage.onObdSourceChosen(this, source, name)
        Diag.log("OBD: adattatore scelto ${source.key.ifEmpty { "nessuno" }} $name")
        deviceRow?.subtitle?.text = deviceLabel()
    }

    /**
     * Ricerca degli adattatori Bluetooth LE (Veepeak OBDCheck BLE+, Vgate iCar Pro BLE...): non
     * si accoppiano nelle impostazioni di Android, si scelgono da qui. Dieci secondi, gli
     * adattatori con un nome da OBD in cima; il tocco sceglie e ferma la ricerca.
     */
    private fun scanBle() {
        if (!ObdBleScan.hasPermission(this)) {
            requestPermissions(ObdBleScan.permissions, REQ_SCAN)
            return
        }
        if (!ObdBluetooth.isEnabled(this)) {
            Toast.makeText(this, getString(R.string.obd_status_bt_off), Toast.LENGTH_LONG).show()
            return
        }
        if (ObdBleScan.needsLocationOn(this)) {
            Toast.makeText(this, getString(R.string.obd_ble_location_off), Toast.LENGTH_LONG).show()
            return
        }
        val found = mutableListOf<Pair<String, String>>() // indirizzo, nome
        val list = android.widget.ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, mutableListOf())
        var stop: () -> Unit = {}
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.obd_ble_scanning)
            .setAdapter(list) { _, which ->
                stop()
                val (addr, name) = found[which]
                choose(ObdSource(ObdSource.Kind.BLE, addr), name)
            }
            .setNegativeButton(R.string.obd_cancel, null)
            .setOnDismissListener { stop() }
            .show()
        Diag.log("OBD: ricerca degli adattatori Bluetooth LE")
        stop = ObdBleScan.scan(this, 10_000, onFound = { addr, name ->
            val pos = if (ObdBluetooth.looksLikeObd(name)) found.count { ObdBluetooth.looksLikeObd(it.second) } else found.size
            found.add(pos, addr to name)
            list.insert("$name\n$addr", pos)
        }, onDone = {
            if (!dialog.isShowing) return@scan
            dialog.setTitle(if (found.isEmpty()) R.string.obd_ble_none_found else R.string.obd_ble_found)
            if (found.isEmpty()) Toast.makeText(this, getString(R.string.obd_ble_none_hint), Toast.LENGTH_LONG).show()
            Diag.log("OBD: ricerca Bluetooth LE finita, ${found.size} dispositivi con nome")
        })
    }

    private fun openBluetoothSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            .onFailure { Diag.error("impostazioni Bluetooth", it) }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        when (requestCode) {
            REQ_BT -> if (granted) {
                Obd.sourceChanged()
                chooseDevice()
            } else Toast.makeText(this, getString(R.string.obd_status_no_permission), Toast.LENGTH_SHORT).show()
            REQ_SCAN -> if (granted) {
                Obd.sourceChanged()
                scanBle()
            } else Toast.makeText(this, getString(R.string.obd_ble_scan_permission), Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val TAG = "configurazione"
        /** Caratteri del registro mostrati sullo schermo. */
        private const val LOG_SHOWN = 60_000
        private const val REQ_BT = 0x0BD
        private const val REQ_SCAN = 0x0BE
        private const val REQ_SOUND = 0x0BF
    }
}
