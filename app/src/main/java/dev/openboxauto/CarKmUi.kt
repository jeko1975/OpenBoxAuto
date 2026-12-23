package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.content.DialogInterface
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.openboxauto.PhoneUi.dp

/** Chilometri dell'auto nella sua pagina del garage: si vedono con la provenienza e si scrivono a mano. */
object CarKmUi {

    fun rows(a: Activity, card: LinearLayout, carId: String, changed: () -> Unit) {
        val v = CarKm.of(a, carId)
        PhoneUi.row(card, R.drawable.ic_speed, PhoneUi.BLUE, a.getString(R.string.km_title),
            v?.let { CarKm.text(a, it) } ?: a.getString(R.string.km_unknown)) { edit(a, carId, changed) }
        CarKm.odd(a, carId)?.let { odd ->
            PhoneUi.row(card, R.drawable.ic_speed, PhoneUi.AMBER, a.getString(R.string.km_odd_title, CarKm.label(a, odd.km)),
                a.getString(R.string.km_odd_sub)) {
                AlertDialog.Builder(a)
                    .setTitle(a.getString(R.string.km_odd_title, CarKm.label(a, odd.km)))
                    .setMessage(a.getString(R.string.km_odd_ask, CarKm.label(a, odd.km), CarKm.day(odd.at),
                        CarKm.reading(a, carId)?.let { CarKm.label(a, it.km) } ?: "--"))
                    .setPositiveButton(R.string.km_odd_use) { _, _ -> CarKm.acceptOdd(a, carId); changed() }
                    .setNeutralButton(R.string.km_write) { _, _ -> edit(a, carId, changed) }
                    .setNegativeButton(R.string.obd_cancel, null)
                    .show()
            }
        }
    }

    private fun edit(a: Activity, carId: String, changed: () -> Unit) {
        val miles = Trip.miles(a)
        askNumber(a, a.getString(R.string.km_title), a.getString(R.string.km_edit_hint), CarKm.of(a, carId)?.let { CarKm.shown(it.km, miles) },
            1L..CarKm.shown(CarKm.RANGE.endInclusive, miles), if (miles) "mi" else "km") { n ->
            if (n != null) { CarKm.setByHand(a, carId, CarKm.fromShown(n, miles)); changed() }
        }
    }

    /** Numero intero in [range], o niente (null). [unit] accanto alla casella. */
    fun askNumber(a: Activity, title: String, message: String?, value: Long?, range: LongRange, unit: String, onOk: (Long?) -> Unit) {
        val edit = numberField(a, value, unit)
        val box = FrameLayout(a).apply {
            setPadding(dp(a, 20), dp(a, 8), dp(a, 20), 0)
            addView(edit)
        }
        val dialog = AlertDialog.Builder(a).setTitle(title).setMessage(message).setView(box)
            .setPositiveButton(R.string.garage_save, null)
            .setNegativeButton(R.string.obd_cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val n = number(edit, range) ?: if (edit.text.isBlank()) null else return@setOnClickListener
                dialog.dismiss()
                onOk(n)
            }
        }
        dialog.show()
    }

    fun numberField(a: Activity, value: Long?, hint: String) = EditText(a).apply {
        this.hint = hint
        if (value != null) setText(value.toString())
        setSelection(text.length)
        setSingleLine()
        inputType = InputType.TYPE_CLASS_NUMBER
    }

    /** Il numero scritto; null se manca o se e' fuori da [range] (e allora la casella lo dice). */
    fun number(edit: EditText, range: LongRange): Long? {
        val t = edit.text.toString().trim()
        val n = t.toLongOrNull()?.takeIf { it in range }
        if (n == null && t.isNotEmpty()) edit.error = edit.context.getString(R.string.km_range, range.first, range.last)
        return n
    }
}
