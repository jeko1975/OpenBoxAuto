package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.Context
import android.content.DialogInterface
import android.text.InputType
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.openboxauto.PhoneUi.dp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs
import kotlin.math.roundToLong

/** Manutenzione a chilometri e a tempo ([Upkeep]): sezione della pagina dell'auto, finestre e testi. */
object UpkeepUi {

    private val KM_RANGE = 1L..500_000L
    private val MONTHS_RANGE = 1L..240L

    fun color(s: Upkeep.State) = when (s) {
        Upkeep.State.OVER -> PhoneUi.CORAL
        Upkeep.State.SOON -> PhoneUi.AMBER
        Upkeep.State.FAR -> PhoneUi.BLUE
        Upkeep.State.UNKNOWN -> PhoneUi.GREY
    }

    /** "fra circa 1.200 km · 3 gen 2027, fra 12 giorni"; se manca qualcosa per il conto dice cosa. */
    fun dueText(context: Context, i: Upkeep.Item): String {
        val u = i.upkeep
        // Voce mai cominciata: si dice una volta sola.
        if (u.lastKm == null && u.lastDate == null) return context.getString(R.string.upkeep_no_last)
        val km = when {
            u.everyKm <= 0 -> null
            u.lastKm == null -> context.getString(R.string.upkeep_no_last_km)
            i.due.kmLeft == null -> context.getString(R.string.upkeep_no_km)
            else -> kmText(context, i.due.kmLeft, i.km?.origin == CarKm.Origin.ESTIMATE)
        }
        val date = when {
            u.everyMonths <= 0 -> null
            i.due.date == null -> context.getString(R.string.upkeep_no_last_date)
            else -> GarageUi.dueText(context, i.due.date)
        }
        return listOfNotNull(km, date).joinToString(" · ")
    }

    fun sentence(s: String): String = s.replaceFirstChar { it.titlecase(java.util.Locale.getDefault()) }

    fun kmText(context: Context, left: Double, estimate: Boolean): String {
        val d = CarKm.label(context, abs(left))
        return context.getString(when {
            left.roundToLong() < 0 -> if (estimate) R.string.upkeep_km_over_about else R.string.upkeep_km_over
            left.roundToLong() == 0L -> R.string.upkeep_km_now
            else -> if (estimate) R.string.upkeep_km_in_about else R.string.upkeep_km_in
        }, d)
    }

    private fun months(context: Context, n: Int) = context.resources.getQuantityString(R.plurals.upkeep_months, n, n)

    /** "Ogni 15.000 km o 12 mesi, quello che arriva prima". */
    private fun everyText(context: Context, u: Upkeep): String {
        val km = CarKm.label(context, u.everyKm)
        return when {
            u.everyKm > 0 && u.everyMonths > 0 -> context.getString(R.string.upkeep_every_both, km, months(context, u.everyMonths))
            u.everyKm > 0 -> context.getString(R.string.upkeep_every, km)
            else -> context.getString(R.string.upkeep_every, months(context, u.everyMonths))
        }
    }

    private fun day(d: LocalDate) = d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

    private fun lastText(context: Context, u: Upkeep): String? =
        listOfNotNull(u.lastKm?.let { CarKm.label(context, it) }, u.lastDate?.let(::day)).joinToString(", ")
            .takeIf { it.isNotEmpty() }?.let { context.getString(R.string.upkeep_last, it) }

    // ---- sezione nella pagina dell'auto ----

    fun section(a: Activity, page: LinearLayout, car: Garage.Car, changed: () -> Unit) {
        val sec = PhoneUi.section(a, a.getString(R.string.upkeep_section))
        val items = Upkeep.of(a, car)
        val oil = CarKm.oilNext(a, car.id)
        fun oilRow() = oil?.let {
            PhoneUi.row(sec, R.drawable.ic_obd, PhoneUi.GREY, a.getString(R.string.upkeep_car_oil),
                a.getString(R.string.upkeep_car_oil_value, CarKm.label(a, it.km), CarKm.day(it.at)))
        }
        // Il dato dell'auto sta sotto il cambio olio dell'utente, se c'e'; non lo sostituisce.
        val oilAfter = items.lastOrNull { it.upkeep.kind == Upkeep.Kind.OIL }
        items.forEach { i ->
            PhoneUi.row(sec, R.drawable.ic_speed, color(i.due.state), i.upkeep.title(a),
                listOfNotNull(sentence(dueText(a, i)), everyText(a, i.upkeep), lastText(a, i.upkeep)).joinToString("\n")) { open(a, car.id, i, changed) }
                .subtitle.maxLines = 7
            if (i === oilAfter) oilRow()
        }
        if (oilAfter == null) oilRow()
        PhoneUi.row(sec, R.drawable.ic_edit, PhoneUi.BLUE, a.getString(R.string.upkeep_add),
            if (items.isEmpty()) a.getString(R.string.upkeep_add_sub) else null) { add(a, car, changed) }
        if (items.any { it.upkeep.everyKm > 0 }) {
            PhoneUi.row(sec, R.drawable.ic_event, PhoneUi.GREY, a.getString(R.string.upkeep_warn), a.getString(R.string.upkeep_warn_value,
                CarKm.label(a, Upkeep.warnKm(a)))) {
                val miles = Trip.miles(a)
                CarKmUi.askNumber(a, a.getString(R.string.upkeep_warn), a.getString(R.string.upkeep_warn_hint),
                    CarKm.shown(Upkeep.warnKm(a), miles), 1L..20_000L, if (miles) "mi" else "km") { n ->
                    if (n != null) { Upkeep.setWarnKm(a, CarKm.fromShown(n, miles)); changed() }
                }
            }
        }
        PhoneUi.addSection(page, sec)
        GarageUi.hint(page, a.getString(R.string.upkeep_hint))
    }

    /** Salva la voce [u] (null = togli [id]) nell'auto com'e' adesso. */
    private fun save(a: Activity, carId: String, id: String, u: Upkeep?) {
        val car = Garage.get(a, carId) ?: return
        val list = car.upkeep
        Garage.put(a, car.copy(upkeep = when {
            u == null -> list.filter { it.id != id }
            list.any { it.id == id } -> list.map { if (it.id == id) u else it }
            else -> list + u
        }))
    }

    private fun add(a: Activity, car: Garage.Car, changed: () -> Unit) {
        val kinds = Upkeep.Kind.entries.filter { k -> k == Upkeep.Kind.CUSTOM || car.upkeep.none { it.kind == k } }
        AlertDialog.Builder(a).setTitle(R.string.upkeep_add)
            .setItems(kinds.map { a.getString(it.labelRes) }.toTypedArray()) { _, n -> form(a, car.id, Upkeep(kind = kinds[n]), changed) }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }

    private fun open(a: Activity, carId: String, i: Upkeep.Item, changed: () -> Unit) {
        val u = i.upkeep
        AlertDialog.Builder(a).setTitle(u.title(a))
            .setItems(arrayOf(a.getString(R.string.upkeep_done), a.getString(R.string.upkeep_edit), a.getString(R.string.garage_clear))) { _, n ->
                when (n) {
                    0 -> done(a, carId, u, changed)
                    1 -> form(a, carId, u, changed)
                    else -> AlertDialog.Builder(a).setMessage(a.getString(R.string.upkeep_remove_confirm, u.title(a)))
                        .setPositiveButton(R.string.garage_clear) { _, _ -> save(a, carId, u.id, null); changed() }
                        .setNegativeButton(R.string.obd_cancel, null).show()
                }
            }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }

    // ---- finestre ----

    private class Fields(val a: Activity) {
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(a, 20), dp(a, 8), dp(a, 20), dp(a, 8))
        }
        private fun label(text: String) = box.addView(TextView(a).apply {
            this.text = text
            textSize = 13f
            setPadding(dp(a, 4), dp(a, 10), 0, 0)
        })
        fun text(label: String, value: String) = EditText(a).apply {
            setText(value); setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }.also { label(label); box.addView(it) }
        fun number(label: String, value: Long?, unit: String) = CarKmUi.numberField(a, value, unit).also { label(label); box.addView(it) }

        /** Data passata o di oggi; [optional] = si puo' togliere. */
        fun date(label: String, value: LocalDate?, optional: Boolean): () -> LocalDate? {
            var now = value
            label(label)
            val v = TextView(a).apply { textSize = 18f; setPadding(dp(a, 4), dp(a, 8), dp(a, 4), dp(a, 8)) }
            fun show() { v.text = now?.let(::day) ?: a.getString(R.string.upkeep_choose_date) }
            show()
            v.setOnClickListener {
                val s = now ?: LocalDate.now()
                DatePickerDialog(a, { _, y, m, d -> now = LocalDate.of(y, m + 1, d); show() }, s.year, s.monthValue - 1, s.dayOfMonth).apply {
                    datePicker.maxDate = LocalDate.now().atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    if (optional && now != null) setButton(DialogInterface.BUTTON_NEUTRAL, a.getString(R.string.garage_clear)) { _, _ -> now = null; show() }
                }.show()
            }
            box.addView(v)
            return { now }
        }

        /** [onOk] restituisce true se si puo' chiudere. */
        fun show(title: String, onOk: () -> Boolean) {
            val dialog = AlertDialog.Builder(a).setTitle(title).setView(ScrollView(a).apply { addView(box) })
                .setPositiveButton(R.string.garage_save, null)
                .setNegativeButton(R.string.obd_cancel, null).create()
            dialog.setOnShowListener { dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener { if (onOk()) dialog.dismiss() } }
            dialog.show()
        }
    }

    /** Il campo e' vuoto o ha un numero valido (se no l'errore si vede nella casella). */
    private fun fine(e: EditText, n: Long?) = n != null || e.text.isBlank()

    private fun form(a: Activity, carId: String, u: Upkeep, changed: () -> Unit) {
        val miles = Trip.miles(a)
        val unit = if (miles) "mi" else "km"
        val f = Fields(a)
        val name = if (u.kind == Upkeep.Kind.CUSTOM) f.text(a.getString(R.string.garage_name), u.name) else null
        val every = f.number(a.getString(R.string.upkeep_field_every_km, unit), u.everyKm.takeIf { it > 0 }?.let { CarKm.shown(it, miles) }, unit)
        val months = f.number(a.getString(R.string.upkeep_field_every_months), u.everyMonths.takeIf { it > 0 }?.toLong(), "")
        val lastKm = f.number(a.getString(R.string.upkeep_field_last_km, unit), u.lastKm?.let { CarKm.shown(it, miles) }, unit)
        val lastDate = f.date(a.getString(R.string.upkeep_field_last_date), u.lastDate, optional = true)
        f.show(u.title(a)) {
            val e = CarKmUi.number(every, KM_RANGE)
            val m = CarKmUi.number(months, MONTHS_RANGE)
            val l = CarKmUi.number(lastKm, 0L..CarKm.shown(CarKm.RANGE.endInclusive, miles))
            if (!fine(every, e) || !fine(months, m) || !fine(lastKm, l)) return@show false
            if (name != null && name.text.isBlank()) { name.error = a.getString(R.string.upkeep_need_name); return@show false }
            if (e == null && m == null) { every.error = a.getString(R.string.upkeep_need_every); every.requestFocus(); return@show false }
            val new = u.copy(name = name?.text?.toString()?.trim().orEmpty(), everyKm = keep(e, u.everyKm, miles) ?: 0.0, everyMonths = m?.toInt() ?: 0,
                lastKm = keep(l, u.lastKm, miles), lastDate = lastDate())
            save(a, carId, u.id, new)
            if (new.lastKm != null && new.lastDate != null) Upkeep.learnKm(a, carId, new.lastKm, new.lastDate)
            Diag.log("Garage: voce di manutenzione ${u.kind} salvata")
            changed()
            true
        }
    }

    /** Un numero non toccato resta quello di prima, senza passare dall'arrotondamento a video. */
    private fun keep(n: Long?, old: Double?, miles: Boolean): Double? =
        if (n != null && old != null && CarKm.shown(old, miles) == n) old else n?.let { CarKm.fromShown(it, miles) }

    /** Intervento fatto: chilometri e data nuovi, e il conto riparte. */
    private fun done(a: Activity, carId: String, u: Upkeep, changed: () -> Unit) {
        val miles = Trip.miles(a)
        val unit = if (miles) "mi" else "km"
        val f = Fields(a)
        val now = CarKm.of(a, carId)?.km
        val km = f.number(a.getString(R.string.upkeep_field_done_km, unit), now?.let { CarKm.shown(it, miles) }, unit)
        val date = f.date(a.getString(R.string.upkeep_field_done_date), LocalDate.now(), optional = false)
        // La data del tagliando scritta fra le scadenze e' quella dell'intervento appena fatto.
        val old = Garage.get(a, carId)?.deadlines?.get(Garage.Deadline.SERVICE)?.takeIf { u.kind == Upkeep.Kind.SERVICE }
        val clear = old?.let {
            CheckBox(a).apply { text = a.getString(R.string.upkeep_done_clear, day(it)); isChecked = true }.also { c -> f.box.addView(c as View) }
        }
        f.show(a.getString(R.string.upkeep_done_title, u.title(a))) {
            val n = CarKmUi.number(km, 0L..CarKm.shown(CarKm.RANGE.endInclusive, miles))
            if (n == null && (km.text.isNotBlank() || u.everyKm > 0)) {
                if (km.text.isBlank()) km.error = a.getString(R.string.upkeep_need_km)
                return@show false
            }
            val on = date() ?: LocalDate.now()
            val at = keep(n, now, miles)
            save(a, carId, u.id, u.copy(lastKm = at, lastDate = on))
            if (clear?.isChecked == true) Garage.get(a, carId)?.let { Garage.put(a, it.copy(deadlines = it.deadlines - Garage.Deadline.SERVICE)) }
            if (at != null) Upkeep.learnKm(a, carId, at, on)
            Diag.log("Garage: manutenzione ${u.kind} fatta")
            changed()
            true
        }
    }
}
