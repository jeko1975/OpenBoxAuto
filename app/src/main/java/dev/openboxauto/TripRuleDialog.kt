package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import dev.openboxauto.PhoneUi.dp
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/** La regola che propone «Lavoro» ([TripRule]): accesa o spenta, giorni, orario di partenza e auto. */
object TripRuleDialog {

    private val WEEKDAYS = DayOfWeek.entries.filter { it < DayOfWeek.SATURDAY }.toSet()

    fun show(a: Activity, onChanged: () -> Unit) {
        val saved = TripRule.get(a)
        var r = if (saved.days.isEmpty()) saved.copy(days = WEEKDAYS) else saved
        val cars = Garage.cars(a)
        if (r.carId != null && cars.none { it.id == r.carId }) r = r.copy(carId = null, on = false) // l'auto della regola non c'e' piu'
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(a, 20), dp(a, 12), dp(a, 20), 0) }
        fun label(text: Int) = box.addView(TextView(a).apply { setText(text); textSize = 13f; setTextColor(PhoneUi.MUTED); setPadding(0, dp(a, 14), 0, dp(a, 6)) })
        fun line() = LinearLayout(a).also { box.addView(it) }
        fun LinearLayout.cell(text: String, on: Boolean, click: (TextView) -> Unit) {
            lateinit var b: TextView
            b = PhoneUi.button(a, text, primary = on) { click(b) }.apply { textSize = 13f; gravity = Gravity.CENTER; setPadding(dp(a, 4), dp(a, 12), dp(a, 4), dp(a, 12)) }
            addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(a, 4) })
        }

        box.addView(Switch(a).apply {
            setText(R.string.tripwork_rule_on); textSize = 16f; minHeight = dp(a, 48); isChecked = r.on
            setOnCheckedChangeListener { _, on -> r = r.copy(on = on) }
        })
        GarageUi.hint(box, a.getString(R.string.tripwork_rule_hint))
        label(R.string.tripwork_rule_days)
        val days = line()
        fun drawDays() {
            days.removeAllViews()
            DayOfWeek.entries.forEach { d ->
                days.cell(d.getDisplayName(TextStyle.SHORT, Locale.getDefault()), d in r.days) { r = r.copy(days = if (d in r.days) r.days - d else r.days + d); drawDays() }
            }
        }
        drawDays()
        label(R.string.tripwork_rule_time)
        val hours = line()
        fun drawHours() {
            hours.removeAllViews()
            fun pick(now: Int, set: (Int) -> Unit) = TimePickerDialog(a, { _, h, m -> set(h * 60 + m); drawHours() }, now / 60, now % 60,
                android.text.format.DateFormat.is24HourFormat(a)).show()
            hours.cell(TripWorkUi.time(r.from), false) { pick(r.from) { r = r.copy(from = it) } }
            hours.cell(TripWorkUi.time(r.to), false) { pick(r.to) { r = r.copy(to = it) } }
        }
        drawHours()
        if (cars.isNotEmpty()) {
            label(R.string.triplog_car)
            val names = listOf<Pair<String?, String>>(null to a.getString(R.string.tripwork_rule_all_cars)) + cars.map { it.id to it.title(a) }
            val car = line()
            fun drawCar() {
                car.removeAllViews()
                car.cell(names.first { it.first == r.carId }.second, false) {
                    AlertDialog.Builder(a).setSingleChoiceItems(names.map { it.second }.toTypedArray(), names.indexOfFirst { it.first == r.carId }) { d, i ->
                        r = r.copy(carId = names[i].first); drawCar(); d.dismiss()
                    }.show()
                }
            }
            drawCar()
        }
        val dialog = AlertDialog.Builder(a).setTitle(R.string.tripwork_rule).setView(ScrollView(a).apply { addView(box) })
            .setPositiveButton(R.string.dash_save, null).setNegativeButton(R.string.setup_cancel, null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (r.on && r.days.isEmpty()) { Toast.makeText(a, R.string.tripwork_rule_no_days, Toast.LENGTH_LONG).show(); return@setOnClickListener }
            TripRule.set(a, r)
            Diag.log("Diario dei viaggi: regola del lavoro ${if (r.on) "accesa" else "spenta"}")
            dialog.dismiss()
            onChanged()
        }
    }
}
