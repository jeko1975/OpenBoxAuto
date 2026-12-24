package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.widget.LinearLayout
import android.widget.Toast

/** Sezione «Schermata dell'auto» del garage: l'interruttore di [CarScreens] e la copia da un'auto a un'altra. */
object CarScreensUi {

    /** Con una sola auto non serve; ma se e' gia' accesa si deve poter spegnere. */
    fun section(a: Activity, page: LinearLayout, cars: List<Garage.Car>, current: Garage.Car?, rebuild: () -> Unit) {
        val on = CarScreens.on(a)
        if (current == null || (cars.size < 2 && !on)) return
        val sec = PhoneUi.section(a, a.getString(R.string.carscreens_section))
        PhoneUi.switchRow(sec, R.drawable.ic_widgets, PhoneUi.BLUE, a.getString(R.string.carscreens_title), a.getString(R.string.carscreens_off),
            on, a.getString(R.string.carscreens_on)) { if (it) turnOn(a, rebuild) else turnOff(a, current, rebuild) }
        if (on && cars.size > 1) PhoneUi.row(sec, R.drawable.ic_car, PhoneUi.GREY, a.getString(R.string.carscreens_copy), null) { chooseSource(a, cars, rebuild) }
        PhoneUi.addSection(page, sec)
        GarageUi.hint(page, a.getString(R.string.carscreens_hint))
    }

    private fun turnOn(a: Activity, rebuild: () -> Unit) {
        CarScreens.turnOn(a)
        rebuild()
    }

    /** Se un'altra auto ha una schermata diversa si dice di chi e' quella che si perde, e si chiede. */
    private fun turnOff(a: Activity, current: Garage.Car, rebuild: () -> Unit) {
        fun off() { CarScreens.turnOff(a); rebuild() }
        val lost = CarScreens.different(a)
        if (lost.isEmpty()) return off()
        AlertDialog.Builder(a)
            .setTitle(R.string.carscreens_off_title)
            .setMessage(a.getString(R.string.carscreens_off_confirm, current.title(a), lost.joinToString { it.title(a) }))
            .setPositiveButton(R.string.carscreens_off_do) { _, _ -> off() }
            .setNegativeButton(R.string.obd_cancel) { d, _ -> d.cancel() }
            .setOnCancelListener { rebuild() } // l'interruttore torna acceso
            .show()
    }

    private fun chooseSource(a: Activity, cars: List<Garage.Car>, rebuild: () -> Unit) = choose(a, R.string.carscreens_copy_from, cars) { from ->
        val others = cars.filter { it.id != from.id }
        if (others.size == 1) confirmCopy(a, from, others.single(), rebuild)
        else choose(a, R.string.carscreens_copy_to, others) { to -> confirmCopy(a, from, to, rebuild) }
    }

    private fun choose(a: Activity, title: Int, cars: List<Garage.Car>, onChosen: (Garage.Car) -> Unit) {
        AlertDialog.Builder(a)
            .setTitle(title)
            .setItems(cars.map { it.title(a) }.toTypedArray()) { _, which -> onChosen(cars[which]) }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }

    private fun confirmCopy(a: Activity, from: Garage.Car, to: Garage.Car, rebuild: () -> Unit) {
        AlertDialog.Builder(a)
            .setTitle(R.string.carscreens_copy)
            .setMessage(a.getString(R.string.carscreens_copy_confirm, from.title(a), to.title(a)))
            .setPositiveButton(R.string.carscreens_copy_do) { _, _ ->
                CarScreens.copy(a, from.id, to.id)
                Toast.makeText(a, a.getString(R.string.carscreens_copied, to.title(a)), Toast.LENGTH_SHORT).show()
                rebuild()
            }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }

    /** «Schermata di: …», per le pagine del telefono che la configurano; null se e' una per tutte. */
    fun whose(context: Context): String? =
        if (CarScreens.on(context)) Garage.current(context)?.let { context.getString(R.string.carscreens_whose, it.title(context)) } else null

    /** Avviso in piu' togliendo un'auto dal garage: sparisce anche la sua schermata. */
    fun removeNote(context: Context, car: Garage.Car): String =
        if (CarScreens.on(context) && Garage.cars(context).any { it.id != car.id }) " " + context.getString(R.string.carscreens_remove_note) else ""
}
