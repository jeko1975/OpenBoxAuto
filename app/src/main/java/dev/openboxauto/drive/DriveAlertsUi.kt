package dev.openboxauto.drive

import android.app.Activity
import android.app.AlertDialog
import android.widget.LinearLayout
import android.widget.Switch
import dev.openboxauto.PhoneUi
import dev.openboxauto.R
import dev.openboxauto.Temperature

/** Sezione «Avvisi di viaggio» della configurazione ([DriveAlerts]). */
class DriveAlertsUi(private val a: Activity) {

    private var iceRow: PhoneUi.Row? = null

    /** L'unita' delle temperature e' cambiata: la soglia si riscrive. */
    fun refresh() { iceRow?.subtitle?.text = iceLabel(DriveAlerts.iceLimit(a)) }

    private fun iceLabel(celsius: Double) = a.getString(R.string.obd_alert_below, Temperature.unit(a).limit(celsius))

    fun addSection(page: LinearLayout) {
        val card = PhoneUi.section(a, a.getString(R.string.drive_alert_section))
        val off = a.getString(R.string.obd_alert_off)
        PhoneUi.switchRow(card, R.drawable.ic_snow, PhoneUi.BLUE, a.getString(R.string.drive_alert_ice), off,
            DriveAlerts.iceOn(a), subtitleOn = a.getString(R.string.drive_alert_ice_on)) { DriveAlerts.setIce(a, it) }
        iceRow = choiceRow(card, R.drawable.ic_thermo, R.string.drive_alert_ice_limit, { DriveAlerts.iceChoices(a) }, DriveAlerts.ICE_DEFAULT,
            { DriveAlerts.iceLimit(a) }, ::iceLabel) {
            DriveAlerts.setIceLimit(a, it)
        }
        addRoute(card, off)
        PhoneUi.switchRow(card, R.drawable.ic_phone_hot, PhoneUi.CORAL, a.getString(R.string.drive_alert_heat), off,
            DriveAlerts.heatOn(a), subtitleOn = a.getString(R.string.drive_alert_heat_on)) { DriveAlerts.setHeat(a, it) }
        PhoneUi.switchRow(card, R.drawable.ic_break, PhoneUi.GREEN, a.getString(R.string.drive_alert_break_set), off,
            DriveAlerts.breakOn(a), subtitleOn = a.getString(R.string.drive_alert_break_on)) { DriveAlerts.setBreak(a, it) }
        choiceRow(card, R.drawable.ic_clock, R.string.drive_alert_break_after, { DriveAlerts.BREAK_CHOICES }, DriveAlerts.BREAK_DEFAULT,
            { DriveAlerts.breakMinutes(a) }, DriveAlerts::duration) { DriveAlerts.setBreakMinutes(a, it) }
        choiceRow(card, R.drawable.ic_music, R.string.drive_alert_how, { DriveAlerts.How.entries }, null,
            { DriveAlerts.how(a) }, { a.getString(it.label) }) { DriveAlerts.setHow(a, it) }
        PhoneUi.addSection(page, card)
    }

    /** Meteo lungo il percorso: si accende solo dopo aver detto che cosa esce dal telefono. */
    private fun addRoute(card: LinearLayout, off: String) {
        lateinit var sw: Switch
        sw = PhoneUi.switchRow(card, R.drawable.ic_rain, PhoneUi.BLUE, a.getString(R.string.route_set), off,
            DriveAlerts.routeOn(a), subtitleOn = a.getString(R.string.route_set_on)) { on ->
            if (!on) { if (DriveAlerts.routeOn(a)) DriveAlerts.setRoute(a, false) }
            else if (!DriveAlerts.routeOn(a)) {
                // Dopo questo giro: un cambio fatto qui dentro non aggiornerebbe il testo della riga.
                sw.post { sw.isChecked = false }
                AlertDialog.Builder(a)
                    .setTitle(R.string.route_set)
                    .setMessage(R.string.route_ask)
                    .setPositiveButton(R.string.route_turn_on) { _, _ ->
                        DriveAlerts.setRoute(a, true)
                        sw.isChecked = true
                    }
                    .setNegativeButton(R.string.obd_cancel, null)
                    .show()
            }
        }
    }

    /** Riga con un valore da scegliere fra [choices]; se quello salvato non c'e' (un altro backup) si aggiunge. */
    private fun <T : Comparable<T>> choiceRow(card: LinearLayout, icon: Int, title: Int, choices: () -> List<T>, default: T?,
                                              current: () -> T, label: (T) -> String, set: (T) -> Unit): PhoneUi.Row {
        lateinit var row: PhoneUi.Row
        row = PhoneUi.row(card, icon, PhoneUi.GREY, a.getString(title), label(current())) {
            val values = (choices() + current()).distinct().sorted()
            val items = values.map { label(it) + if (it == default) " · " + a.getString(R.string.obd_alert_default) else "" }
            AlertDialog.Builder(a)
                .setTitle(title)
                .setSingleChoiceItems(items.toTypedArray(), values.indexOf(current())) { d, which ->
                    d.dismiss()
                    set(values[which])
                    row.subtitle.text = label(values[which])
                }
                .setNegativeButton(R.string.obd_cancel, null)
                .show()
        }
        return row
    }
}
