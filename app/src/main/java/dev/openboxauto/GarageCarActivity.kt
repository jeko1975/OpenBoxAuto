package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.DialogInterface
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.obd.ObdPicker
import dev.openboxauto.obd.ObdVehicle
import dev.openboxauto.obd.Vin
import java.time.LocalDate
import java.util.Locale

/**
 * Un'auto del garage: nome, targa, marca, modello, anno, telaio, adattatore OBD e scadenze.
 * Marca e modello si scelgono da elenchi con ricerca ([ObdPicker]) o si scrivono a mano.
 */
class GarageCarActivity : Activity() {

    companion object {
        const val EXTRA_CAR = "car"
        private val VIN_RE = Regex("[A-HJ-NPR-Z0-9]{17}")
    }

    private lateinit var page: LinearLayout
    private lateinit var id: String

    private val car: Garage.Car? get() = Garage.get(this, id)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent.getStringExtra(EXTRA_CAR).orEmpty()
        page = GarageUi.page(this)
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun update(change: (Garage.Car) -> Garage.Car) {
        val c = car ?: return
        Garage.put(this, change(c))
        GarageReminder.check(this) // una scadenza vicina avvisa subito, una tolta sparisce
        build()
    }

    private fun build() {
        val c = car ?: return finish()
        page.removeAllViews()
        val inUse = Garage.current(this)?.id == c.id
        GarageUi.header(page, c.title(this), null)
        if (inUse) {
            page.addView(PhoneUi.pill(this, getString(R.string.garage_in_use), true).also { pad(it) })
        } else {
            page.addView(PhoneUi.button(this, getString(R.string.garage_use)) {
                Garage.switchTo(this, c.id)
                Toast.makeText(this, getString(R.string.garage_now_using, c.title(this)), Toast.LENGTH_SHORT).show()
                build()
            }.also { pad(it) })
        }

        // ---- auto ----
        val notSet = getString(R.string.garage_not_set)
        val decoded = Vin.decode(c.vin)
        val sec = PhoneUi.section(this, getString(R.string.obd_section_car))
        PhoneUi.row(sec, R.drawable.ic_edit, PhoneUi.BLUE, getString(R.string.garage_name), c.name.ifBlank { getString(R.string.garage_name_hint) }) {
            ask(getString(R.string.garage_name), c.name, getString(R.string.garage_name_hint), caps = false) { v ->
                update { it.copy(name = v) }
            }
        }
        PhoneUi.row(sec, R.drawable.ic_car, PhoneUi.BLUE, getString(R.string.garage_plate), c.plate.ifBlank { notSet }) {
            ask(getString(R.string.garage_plate), c.plate, null, caps = true) { v ->
                update { it.copy(plate = v.uppercase(Locale.ROOT).replace(" ", "")) }
            }
        }
        PhoneUi.row(sec, R.drawable.ic_car, PhoneUi.BLUE, getString(R.string.obd_make_title), when {
            c.make.isNotEmpty() -> c.make
            decoded?.make != null -> getString(R.string.obd_from_vin, decoded.make)
            else -> getString(R.string.obd_not_chosen)
        }) { chooseMake() }
        PhoneUi.row(sec, R.drawable.ic_edit, PhoneUi.BLUE, getString(R.string.obd_model_title),
            c.model.ifEmpty { getString(R.string.obd_not_chosen) }) { chooseModel() }
        PhoneUi.row(sec, R.drawable.ic_event, PhoneUi.BLUE, getString(R.string.obd_year_title), when {
            c.year > 0 -> c.year.toString()
            decoded?.year != null -> getString(R.string.obd_from_vin, decoded.year.toString())
            else -> getString(R.string.obd_not_chosen)
        }) { chooseYear() }
        PhoneUi.row(sec, R.drawable.ic_list, PhoneUi.GREY, getString(R.string.obd_vin_title),
            if (c.vin.isEmpty()) getString(R.string.garage_vin_hint)
            else listOfNotNull(c.vin, listOfNotNull(decoded?.make, decoded?.country, decoded?.year?.toString())
                .takeIf { it.isNotEmpty() }?.joinToString(" · ")).joinToString("\n")) { editVin() }
        CarKmUi.rows(this, sec, c.id) { GarageReminder.check(this); build() }
        PhoneUi.row(sec, R.drawable.ic_bluetooth, PhoneUi.GREY, getString(R.string.garage_obd),
            obdLabel(c)) {
            if (inUse) startActivity(Intent(this, ObdSettingsActivity::class.java))
            else Toast.makeText(this, getString(R.string.garage_obd_hint), Toast.LENGTH_LONG).show()
        }
        PhoneUi.row(sec, R.drawable.ic_battery, PhoneUi.GREEN, getString(R.string.bat_title), getString(R.string.bat_row)) {
            startActivity(Intent(this, BatteryHistoryActivity::class.java).putExtra(BatteryHistoryActivity.EXTRA_CAR, c.id))
        }
        PhoneUi.row(sec, R.drawable.ic_obd, PhoneUi.AMBER, getString(R.string.fh_title), getString(R.string.fh_row)) {
            FaultHistoryActivity.open(this, c.id)
        }
        PhoneUi.row(sec, R.drawable.ic_list, PhoneUi.BLUE, getString(R.string.rp_title), getString(R.string.rp_row)) {
            ReportActivity.open(this, c.id, sim = false)
        }
        PhoneUi.addSection(page, sec)

        // ---- consumi ----
        val fuel = PhoneUi.section(this, getString(R.string.fuel_garage_section))
        PhoneUi.row(fuel, R.drawable.ic_fuel, PhoneUi.GREY, getString(R.string.fuel_garage_type),
            dev.openboxauto.obd.DualFuel.of(c.fuel)?.let { getString(it.labelRes) } ?: dev.openboxauto.obd.FuelType.of(c.fuel)?.label ?: getString(if (Refuels.fits(c)) R.string.fuel_type_auto else R.string.refuel_electric)) { chooseFuel() }
        if (Refuels.fits(c)) { // un'auto elettrica non ha serbatoio ne' cilindrata
            PhoneUi.row(fuel, R.drawable.ic_fuel, PhoneUi.BLUE, getString(R.string.refuel_title), RefuelUi.subtitle(this, c.id)) {
                startActivity(RefuelActivity.intent(this, c.id))
            }
            // Con due serbatoi l'autonomia non si calcola: la capacita' non serve.
            if (dev.openboxauto.obd.DualFuel.of(c.fuel)?.twoTanks != true) PhoneUi.row(fuel, R.drawable.ic_fuel, PhoneUi.GREY, getString(R.string.fuel_garage_tank),
                if (c.tankL > 0) getString(R.string.fuel_garage_liters, c.tankL) else getString(R.string.fuel_garage_tank_hint)) {
                askNumber(getString(R.string.fuel_garage_tank), c.tankL, 5..300) { v -> update { it.copy(tankL = v) } }
            }
            PhoneUi.row(fuel, R.drawable.ic_obd, PhoneUi.GREY, getString(R.string.fuel_garage_cc),
                if (c.engineCc > 0) getString(R.string.fuel_garage_cc_value, c.engineCc) else getString(R.string.fuel_garage_cc_hint)) {
                askNumber(getString(R.string.fuel_garage_cc), c.engineCc, 50..10_000) { v -> update { it.copy(engineCc = v) } }
            }
        }
        PhoneUi.addSection(page, fuel)

        // ---- scadenze ----
        val dl = PhoneUi.section(this, getString(R.string.garage_section_deadlines))
        Garage.Deadline.entries.forEach { d ->
            val date = c.deadlines[d]
            PhoneUi.row(dl, R.drawable.ic_event, date?.let { GarageUi.color(it) } ?: PhoneUi.GREY, getString(d.labelRes),
                date?.let { GarageUi.dueText(this, it) } ?: notSet) { pickDate(d, date) }
        }
        PhoneUi.addSection(page, dl)
        GarageUi.hint(page, getString(R.string.garage_deadlines_hint))

        // ---- manutenzione a chilometri ----
        UpkeepUi.section(this, page, c) { GarageReminder.check(this); build() }

        // ---- togli ----
        val rm = PhoneUi.section(this, null)
        PhoneUi.row(rm, R.drawable.ic_power, PhoneUi.CORAL, getString(R.string.garage_remove), null) { confirmRemove(c) }
        page.addView(android.view.View(this), LinearLayout.LayoutParams(1, dp(this, 22)))
        PhoneUi.addSection(page, rm)
    }

    /** Adattatore dell'auto come nella configurazione OBD: nome e indirizzo, o "Simulatore". */
    private fun obdLabel(c: Garage.Car): String {
        if (c.obdSource.isBlank()) return getString(R.string.garage_obd_none)
        val s = dev.openboxauto.obd.ObdSource.parse(c.obdSource)
        return when (s.kind) {
            dev.openboxauto.obd.ObdSource.Kind.NONE -> getString(R.string.obd_device_none)
            dev.openboxauto.obd.ObdSource.Kind.USB -> "USB"
            dev.openboxauto.obd.ObdSource.Kind.SIMULATOR -> getString(R.string.obd_simulator)
            else -> c.obdName.ifBlank { s.address }
        }
    }

    private fun pad(v: android.view.View) {
        v.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(this@GarageCarActivity, 10) }
    }

    /** Casella di testo in una finestra; vuota = togli il valore. */
    private fun ask(title: String, value: String, hint: String?, caps: Boolean, onOk: (String) -> Unit) {
        val edit = EditText(this).apply {
            setText(value)
            setSelection(value.length)
            this.hint = hint
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or
                if (caps) InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS else InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(this@GarageCarActivity, 20), dp(this@GarageCarActivity, 8), dp(this@GarageCarActivity, 20), 0)
            addView(edit)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setPositiveButton(R.string.garage_save) { _, _ -> onOk(edit.text.toString().trim()) }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
        // Invio sulla tastiera = Salva.
        edit.setOnEditorActionListener { _, _, _ ->
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            true
        }
    }

    /** Carburante per la scheda Consumi: quello detto dall'auto, uno scelto o due insieme. */
    private fun chooseFuel() {
        val types = dev.openboxauto.obd.FuelType.choosable
        val duals = dev.openboxauto.obd.DualFuel.entries
        val keys = listOf("") + types.map { it.key } + Refuels.ELECTRIC + duals.map { it.key }
        val labels = listOf(getString(R.string.fuel_type_auto)) + types.map { it.label } + getString(R.string.refuel_electric) + duals.map { getString(it.labelRes) }
        AlertDialog.Builder(this)
            .setTitle(R.string.fuel_garage_type)
            .setSingleChoiceItems(labels.toTypedArray(), keys.indexOf(car?.fuel)) { d, which ->
                d.dismiss()
                update { it.copy(fuel = keys[which]) }
            }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }

    /** Numero intero in [range] (litri, cm³); vuoto = non detto (0). */
    private fun askNumber(title: String, value: Int, range: IntRange, onOk: (Int) -> Unit) {
        val edit = EditText(this).apply {
            if (value > 0) setText(value.toString())
            setSelection(text.length)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(this@GarageCarActivity, 20), dp(this@GarageCarActivity, 8), dp(this@GarageCarActivity, 20), 0)
            addView(edit)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setPositiveButton(R.string.garage_save, null)
            .setNegativeButton(R.string.obd_cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val t = edit.text.toString().trim()
                val v = t.toIntOrNull()
                if (t.isNotEmpty() && (v == null || v !in range)) {
                    edit.error = getString(R.string.fuel_garage_range, range.first, range.last)
                    return@setOnClickListener
                }
                dialog.dismiss()
                onOk(v ?: 0)
            }
        }
        dialog.show()
    }

    private fun chooseMake() {
        ObdPicker.show(this, getString(R.string.obd_make_title), ObdVehicle.MAKES, allowFree = true,
            none = getString(R.string.obd_make_none)) { make ->
            Diag.log("Garage: marca ${make ?: "dal telaio"}")
            // Cambiando marca il modello di prima non vale piu'.
            update { if (it.make.equals(make.orEmpty(), ignoreCase = true)) it else it.copy(make = make.orEmpty(), model = "") }
        }
    }

    /** Modelli noti subito; per le marche senza elenco si chiedono a vPIC e l'elenco si allunga. */
    private fun chooseModel() {
        val make = car?.effectiveMake.orEmpty()
        val title = getString(R.string.obd_model_title) + if (make.isNotEmpty()) " · $make" else ""
        val handle = ObdPicker.show(this, title, if (make.isEmpty()) emptyList() else ObdVehicle.knownModels(this, make),
            allowFree = true, none = getString(R.string.obd_model_none)) { model ->
            Diag.log("Garage: modello ${model ?: "nessuno"}")
            update { it.copy(model = model.orEmpty()) }
        }
        if (!ObdVehicle.shouldFetch(this, make)) return
        handle.setTitle(getString(R.string.obd_models_loading))
        Thread({
            val ok = runCatching { ObdVehicle.fetchModels(applicationContext, make) }
                .onFailure { Diag.log("Garage: modelli di $make non scaricati: ${it.message}") }.isSuccess
            runOnUiThread {
                if (!handle.isShowing()) return@runOnUiThread
                handle.setTitle(title)
                if (ok) handle.setItems(ObdVehicle.knownModels(this, make))
            }
        }, "Garage-modelli").apply { isDaemon = true }.start()
    }

    private fun chooseYear() {
        val years = ObdVehicle.years()
        val labels = listOf(getString(R.string.obd_year_unknown)) + years.map { it.toString() }
        val current = car?.year ?: 0
        AlertDialog.Builder(this)
            .setTitle(R.string.obd_year_title)
            .setSingleChoiceItems(labels.toTypedArray(), if (current > 0) years.indexOf(current) + 1 else 0) { d, which ->
                d.dismiss()
                update { it.copy(year = if (which == 0) 0 else years[which - 1]) }
            }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }

    /**
     * Telaio: lo scrive l'adattatore quando si collega, ma si puo' copiare dal libretto. Con un
     * telaio riconosciuto si possono prendere marca e anno da li'.
     */
    private fun editVin() {
        val c = car ?: return
        val d = Vin.decode(c.vin)
        val edit = EditText(this).apply {
            setText(c.vin)
            hint = getString(R.string.garage_vin_hint)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@GarageCarActivity, 20), dp(this@GarageCarActivity, 8), dp(this@GarageCarActivity, 20), 0)
            addView(edit)
        }
        val info = listOfNotNull(
            d?.let { getString(R.string.obd_vin_make, it.make ?: getString(R.string.obd_unknown_make)) },
            d?.country?.let { getString(R.string.obd_vin_country, it) },
            d?.year?.let { getString(R.string.obd_vin_year, it) },
        )
        val b = AlertDialog.Builder(this)
            .setTitle(R.string.obd_vin_title)
            .setView(box)
            .setPositiveButton(R.string.garage_save, null)
            .setNegativeButton(R.string.obd_cancel, null)
        if (info.isNotEmpty()) b.setMessage(info.joinToString("\n"))
        if (d?.make != null) b.setNeutralButton(R.string.obd_vin_use) { _, _ ->
            update { it.copy(make = d.make, year = d.year ?: it.year) }
        }
        val dialog = b.create()
        dialog.setOnShowListener {
            // Salva solo un telaio valido (o vuoto): la finestra resta aperta se non lo e'.
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val v = edit.text.toString().trim().uppercase(Locale.ROOT).replace(" ", "")
                if (v.isNotEmpty() && !VIN_RE.matches(v)) {
                    edit.error = getString(R.string.garage_vin_invalid)
                    return@setOnClickListener
                }
                dialog.dismiss()
                update { it.copy(vin = v) }
            }
        }
        dialog.show()
    }

    private fun pickDate(d: Garage.Deadline, current: LocalDate?) {
        val start = current ?: LocalDate.now()
        val dialog = DatePickerDialog(this, { _, y, m, day ->
            update { it.copy(deadlines = it.deadlines + (d to LocalDate.of(y, m + 1, day))) }
        }, start.year, start.monthValue - 1, start.dayOfMonth)
        dialog.setTitle(getString(d.labelRes))
        if (current != null) dialog.setButton(DialogInterface.BUTTON_NEUTRAL, getString(R.string.garage_clear)) { _, _ ->
            update { it.copy(deadlines = it.deadlines - d) }
        }
        dialog.show()
    }

    private fun confirmRemove(c: Garage.Car) {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.garage_remove_confirm, c.title(this)) + CarScreensUi.removeNote(this, c))
            .setPositiveButton(R.string.garage_remove) { _, _ ->
                Garage.remove(this, c.id)
                GarageReminder.check(this)
                finish()
            }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }
}
