package dev.openboxauto

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.location.Geocoder
import android.location.LocationManager
import android.widget.LinearLayout
import android.widget.Toast
import dev.openboxauto.smarthome.HomeNear
import dev.openboxauto.smarthome.HomeRule
import dev.openboxauto.smarthome.SmartHome
import dev.openboxauto.smarthome.SmartNear
import java.util.Locale
import kotlin.math.roundToInt

/**
 * «Vicino a casa» nelle impostazioni della Domotica: quale pulsante compare arrivando, dov'e' casa e da che distanza.
 * L'interruttore si accende solo quando c'e' tutto: cio' che manca lo chiede lui. Il punto salvato non si mostra mai.
 */
class SmartNearUi(private val a: Activity, private val refresh: () -> Unit) {

    private val near get() = HomeNear.settings(a)
    private var locating: ProgressDialog? = null

    fun section(page: LinearLayout) {
        val s = near
        val actions = SmartHome.actions(a)
        val chosen = actions.firstOrNull { it.id == s.actionId }
        val card = PhoneUi.section(a, a.getString(R.string.smart_near_section))
        PhoneUi.switchRow(card, R.drawable.ic_smart_home, PhoneUi.GREEN, a.getString(R.string.smart_near_switch),
            a.getString(R.string.smart_near_switch_sub), s.on && chosen != null) { on -> if (on) turnOn() else save(near.with(on = false)) }
        PhoneUi.row(card, chosen?.icon?.res ?: R.drawable.ic_smart_gate, PhoneUi.GREEN, a.getString(R.string.smart_near_button),
            chosen?.name ?: a.getString(R.string.smart_near_missing)) { pickButton() }
        PhoneUi.row(card, R.drawable.ic_pin, PhoneUi.CORAL, a.getString(R.string.smart_near_place),
            a.getString(if (s.hasPlace) R.string.smart_near_place_set else R.string.smart_near_missing)) { pickPlace() }
        PhoneUi.row(card, R.drawable.ic_navigation, PhoneUi.BLUE, a.getString(R.string.smart_near_radius),
            a.getString(R.string.smart_near_radius_sub, distance(s.radius), distance(HomeRule(s.radius).awayM))) { pickRadius() }
        PhoneUi.addSection(page, card)
    }

    fun release() {
        locating?.dismiss()
        locating = null
    }

    private fun save(s: SmartNear): Boolean {
        val ok = HomeNear.save(a, s)
        if (!ok) toast(R.string.smart_save_failed)
        refresh()
        return ok
    }

    /** Un passo alla volta: il pulsante, poi il punto. Chi si ferma a meta' resta con l'interruttore spento. */
    private fun turnOn() {
        val s = near
        when {
            SmartHome.actions(a).none { it.id == s.actionId } -> { refresh(); pickButton(then = ::turnOn) }
            !s.hasPlace -> { refresh(); pickPlace(turnOn = true) }
            else -> save(s.with(on = true))
        }
    }

    private fun pickButton(then: () -> Unit = {}) {
        val actions = SmartHome.actions(a)
        if (actions.isEmpty()) return toast(R.string.smart_near_no_buttons)
        AlertDialog.Builder(a).setTitle(R.string.smart_near_button)
            .setSingleChoiceItems(actions.map { it.name }.toTypedArray(), actions.indexOfFirst { it.id == near.actionId }) { d, i ->
                d.dismiss()
                if (save(near.with(actionId = actions[i].id))) then()
            }
            .setNegativeButton(R.string.dash_cancel, null).show()
    }

    private fun pickRadius() {
        val list = SmartNear.RADII
        AlertDialog.Builder(a).setTitle(R.string.smart_near_radius)
            .setSingleChoiceItems(list.map(::distance).toTypedArray(), list.indexOf(near.radius)) { d, i ->
                d.dismiss()
                save(near.with(radius = list[i]))
            }
            .setNegativeButton(R.string.dash_cancel, null).show()
    }

    // ---- il punto di casa ----

    private fun pickPlace(turnOn: Boolean = false) {
        val items = listOfNotNull(
            a.getString(R.string.smart_near_here) to { here(turnOn) },
            a.getString(R.string.smart_near_address) to { address(turnOn) },
            (a.getString(R.string.smart_near_forget) to { save(near.at(null, null)); Unit }).takeIf { near.hasPlace },
        )
        AlertDialog.Builder(a).setTitle(R.string.smart_near_place)
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
            .setNegativeButton(R.string.dash_cancel, null).show()
    }

    private fun place(lat: Double, lng: Double, turnOn: Boolean): Boolean {
        val s = near.at(lat, lng)
        return save(if (turnOn) s.with(on = true) else s)
    }

    /** «Sono a casa adesso»: una ricerca sola, con questa pagina aperta. Una posizione imprecisa si rifiuta. */
    private fun here(turnOn: Boolean) {
        if (a.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 0)
            return toast(R.string.smart_near_permission)
        }
        if (a.getSystemService(LocationManager::class.java)?.isLocationEnabled != true) return toast(R.string.smart_near_gps_off)
        val wait = wait(R.string.smart_near_locating)
        Parking.locate(a, LOCATE_MS, GOOD_M) { l ->
            if (!wait.isShowing) return@locate // annullata, o pagina chiusa
            release()
            when {
                l == null || !l.hasAccuracy() || l.accuracy > MAX_M -> message(a.getString(R.string.smart_near_not_found))
                place(l.latitude, l.longitude, turnOn) ->
                    message(a.getString(R.string.smart_near_saved, l.accuracy.roundToInt().coerceAtLeast(1)))
            }
        }
    }

    /** L'indirizzo Casa delle Destinazioni, cercato col servizio di Android: prima si dice a chi va, poi si fa vedere cosa ha trovato. */
    private fun address(turnOn: Boolean) {
        val text = Destinations.all(a).firstOrNull { it.id == "home" }?.address.orEmpty()
        if (text.isBlank()) return message(a.getString(R.string.smart_near_no_address))
        AlertDialog.Builder(a).setTitle(R.string.smart_near_address)
            .setMessage(a.getString(R.string.smart_near_address_ask, text))
            .setPositiveButton(R.string.smart_near_address_go) { _, _ -> lookUp(text, turnOn) }
            .setNegativeButton(R.string.dash_cancel, null).show()
    }

    private fun lookUp(text: String, turnOn: Boolean) {
        val wait = wait(R.string.smart_near_searching)
        val app = a.applicationContext
        Thread({
            // Niente registro: l'errore puo' ripetere l'indirizzo.
            val found = runCatching {
                @Suppress("DEPRECATION")
                Geocoder(app, Locale.getDefault()).getFromLocationName(text, 1)?.firstOrNull { it.hasLatitude() && it.hasLongitude() }
            }.getOrNull()
            a.runOnUiThread {
                if (!wait.isShowing) return@runOnUiThread
                release()
                if (found == null) return@runOnUiThread message(a.getString(R.string.smart_near_address_none))
                AlertDialog.Builder(a).setTitle(R.string.smart_near_address_found)
                    .setMessage(a.getString(R.string.smart_near_address_check, found.getAddressLine(0) ?: text))
                    .setPositiveButton(R.string.smart_near_address_yes) { _, _ -> place(found.latitude, found.longitude, turnOn) }
                    .setNegativeButton(R.string.dash_cancel, null).show()
            }
        }, "casa").start()
    }

    private fun wait(text: Int): ProgressDialog {
        release()
        @Suppress("DEPRECATION")
        return ProgressDialog(a).apply {
            setMessage(a.getString(text))
            setButton(AlertDialog.BUTTON_NEGATIVE, a.getString(R.string.dash_cancel)) { d, _ -> d.dismiss() }
            show()
        }.also { locating = it }
    }

    private fun distance(m: Int): String = if (Trip.miles(a)) "${(m / 9.144).roundToInt() * 10} yd" else "$m m"

    private fun message(text: String) {
        AlertDialog.Builder(a).setMessage(text).setPositiveButton(R.string.dash_ok, null).show()
    }

    private fun toast(text: Int) = Toast.makeText(a, text, Toast.LENGTH_LONG).show()

    private companion object {
        const val LOCATE_MS = 20_000L
        /** Cosi' preciso basta e non si cerca oltre; peggio di [MAX_M] il punto non vale. */
        const val GOOD_M = 20f
        const val MAX_M = 50f
    }
}
