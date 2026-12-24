package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.openboxauto.PhoneUi.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Garage sul telefono: le auto dell'utente, quella in uso (si cambia con un tocco), le
 * scadenze vicine di tutte le auto. Ogni auto si apre in [GarageCarActivity].
 */
class GarageActivity : Activity() {

    private lateinit var page: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = GarageUi.page(this)
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        page.removeAllViews()
        GarageUi.header(page, getString(R.string.garage_title), getString(R.string.garage_hint))
        val cars = Garage.cars(this)
        val current = Garage.current(this)

        // ---- auto in uso: si cambia da qui ----
        if (current != null && cars.size > 1) {
            val cur = PhoneUi.section(this, getString(R.string.garage_section_current))
            PhoneUi.row(cur, R.drawable.ic_car, PhoneUi.GREEN, current.title(this),
                listOfNotNull(GarageUi.summary(this, current).takeIf { it.isNotEmpty() },
                    getString(R.string.garage_switch_sub)).joinToString("\n"),
            ) { chooseCurrent(cars, current) }
            PhoneUi.addSection(page, cur)
        }

        CarScreensUi.section(this, page, cars, current) { build() }

        // ---- scadenze vicine di tutte le auto ----
        val due = GarageUi.notices(this)
        if (due.isNotEmpty()) {
            val sec = PhoneUi.section(this, getString(R.string.garage_section_due))
            due.forEach { n ->
                PhoneUi.row(sec, R.drawable.ic_event, n.color, n.what + " · " + n.car.title(this), UpkeepUi.sentence(n.text)) { open(n.car.id) }
            }
            PhoneUi.addSection(page, sec)
        }

        // ---- tutte le auto ----
        val list = PhoneUi.section(this, getString(R.string.garage_section_cars))
        cars.forEach { car ->
            val inUse = car.id == current?.id
            PhoneUi.row(list, R.drawable.ic_car, if (inUse) PhoneUi.GREEN else PhoneUi.GREY, car.title(this),
                GarageUi.summary(this, car).ifEmpty { null },
                if (inUse) PhoneUi.pill(this, getString(R.string.garage_in_use), true) else null,
            ) { open(car.id) }
        }
        PhoneUi.row(list, R.drawable.ic_edit, PhoneUi.BLUE, getString(R.string.garage_add), null) {
            val car = Garage.Car()
            Garage.put(this, car)
            Diag.log("Garage: auto aggiunta, ora ${Garage.cars(this).size}")
            open(car.id)
        }
        PhoneUi.addSection(page, list)
    }

    private fun chooseCurrent(cars: List<Garage.Car>, current: Garage.Car) {
        AlertDialog.Builder(this)
            .setTitle(R.string.garage_section_current)
            .setSingleChoiceItems(cars.map { it.title(this) }.toTypedArray(), cars.indexOfFirst { it.id == current.id }) { d, which ->
                d.dismiss()
                val car = cars[which]
                if (car.id == current.id) return@setSingleChoiceItems
                Garage.switchTo(this, car.id)
                Toast.makeText(this, getString(R.string.garage_now_using, car.title(this)), Toast.LENGTH_SHORT).show()
                build()
            }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }

    private fun open(id: String) =
        startActivity(Intent(this, GarageCarActivity::class.java).putExtra(GarageCarActivity.EXTRA_CAR, id))
}

/** Pezzi comuni alle pagine del garage e alla riga nella pagina principale. */
object GarageUi {

    fun page(a: Activity): LinearLayout {
        val page = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(a, 16), dp(a, 16), dp(a, 16), dp(a, 32))
        }
        a.setContentView(ScrollView(a).apply {
            fitsSystemWindows = true
            isVerticalScrollBarEnabled = false
            setBackgroundColor(PhoneUi.BG)
            addView(page)
        })
        return page
    }

    fun header(page: LinearLayout, title: String, hint: String?) {
        val c = page.context
        page.addView(TextView(c).apply {
            text = title
            textSize = 24f
            setTextColor(PhoneUi.TEXT)
        })
        if (hint != null) page.addView(TextView(c).apply {
            text = hint
            textSize = 13f
            setTextColor(PhoneUi.MUTED)
            setPadding(0, dp(c, 4), 0, 0)
        })
    }

    fun hint(page: LinearLayout, text: String) {
        val c = page.context
        page.addView(TextView(c).apply {
            this.text = text
            textSize = 12f
            setTextColor(PhoneUi.MUTED)
            setPadding(dp(c, 4), dp(c, 6), dp(c, 4), 0)
        })
    }

    /** "3 gen 2027, fra 12 giorni" / "scaduta da 2 giorni" / "scade oggi". */
    fun dueText(context: Context, date: LocalDate): String {
        val d = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
        val left = Garage.daysLeft(date).toInt()
        return when {
            left == 0 -> context.getString(R.string.garage_due_today, d)
            left > 0 -> context.resources.getQuantityString(R.plurals.garage_due_in, left, d, left)
            else -> context.resources.getQuantityString(R.plurals.garage_overdue, -left, d, -left)
        }
    }

    /** Rosso se passata, ambra se entro [Garage.WARN_DAYS] giorni, blu se lontana. */
    fun color(date: LocalDate): Int {
        val left = Garage.daysLeft(date)
        return when {
            left < 0 -> PhoneUi.CORAL
            left <= Garage.WARN_DAYS -> PhoneUi.AMBER
            else -> PhoneUi.BLUE
        }
    }

    /** Una scadenza da segnalare, a data ([Garage.Deadline]) o a chilometri ([Upkeep]). */
    class Notice(val car: Garage.Car, val what: String, val text: String, val over: Boolean) {
        val color: Int get() = if (over) PhoneUi.CORAL else PhoneUi.AMBER
    }

    /** Scadenze passate o vicine di tutte le auto: prima le passate, poi le altre; a pari grado prima quelle a data. */
    fun notices(context: Context): List<Notice> = (
        Garage.upcoming(context).map { (car, d, date) ->
            Notice(car, context.getString(d.labelRes), dueText(context, date), Garage.daysLeft(date) < 0)
        } + Upkeep.upcoming(context).map {
            Notice(it.car, it.upkeep.title(context), UpkeepUi.dueText(context, it), it.due.state == Upkeep.State.OVER)
        }).sortedByDescending { it.over }

    /** Targa, marca/modello/anno se il nome e' un altro, prossima scadenza. */
    fun summary(context: Context, car: Garage.Car): String {
        val vehicle = listOf(car.effectiveMake, car.model, car.effectiveYear.takeIf { it > 0 }?.toString().orEmpty())
            .filter { it.isNotEmpty() }.joinToString(" ").takeIf { car.name.isNotBlank() }
        val next = car.deadlines.minByOrNull { it.value }?.let { (d, date) ->
            context.getString(d.labelRes) + ": " + dueText(context, date)
        }
        return listOfNotNull(
            listOfNotNull(car.plate.ifBlank { null }, vehicle?.ifEmpty { null }).joinToString(" · ").ifEmpty { null },
            next,
            Upkeep.of(context, car).filter { it.due.state >= Upkeep.State.SOON }.maxByOrNull { it.due.state }
                ?.let { it.upkeep.title(context) + ": " + UpkeepUi.dueText(context, it) },
        ).joinToString("\n")
    }

    /** Riga della pagina principale: auto in uso e scadenze vicine. */
    fun mainSubtitle(context: Context): String {
        val car = Garage.current(context) ?: return context.getString(R.string.garage_row_empty)
        val due = notices(context).firstOrNull()?.let { n ->
            n.what + (if (n.car.id != car.id) " (" + n.car.title(context) + ")" else "") + ": " + n.text
        }
        return listOfNotNull(
            context.getString(R.string.garage_in_use) + ": " + car.title(context) + (if (car.plate.isNotBlank()) " · " + car.plate else ""),
            due,
        ).joinToString("\n")
    }
}
