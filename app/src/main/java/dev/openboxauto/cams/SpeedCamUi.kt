package dev.openboxauto.cams

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.Toast
import dev.openboxauto.PhoneUi
import dev.openboxauto.R
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Sezione «Autovelox» della configurazione ([SpeedCams]). Per accendere gli avvisi si passa sempre dal
 * testo che dice cosa sono i dati e che in alcuni paesi gli avvisi sono vietati.
 */
class SpeedCamUi(private val a: Activity) {

    private lateinit var countryRow: PhoneUi.Row
    private lateinit var switch: Switch

    fun addSection(page: LinearLayout) {
        val card = PhoneUi.section(a, a.getString(R.string.cam_section))
        // L'interruttore cambia anche da solo (annullato): quel cambio non e' una scelta.
        var own = false
        switch = PhoneUi.switchRow(card, R.drawable.ic_speedcam, PhoneUi.AMBER, a.getString(R.string.cam_title),
            a.getString(R.string.cam_off), SpeedCams.enabled(a), subtitleOn = a.getString(R.string.cam_on)) { on ->
            when {
                own -> Unit
                !on -> SpeedCams.setEnabled(a, false)
                else -> confirm { ok ->
                    if (ok) turnOn() else { own = true; switch.isChecked = false; own = false }
                }
            }
        }
        countryRow = PhoneUi.row(card, R.drawable.ic_gps, PhoneUi.AMBER, a.getString(R.string.cam_country), countryLabel()) { chooseCountry() }
        PhoneUi.switchRow(card, R.drawable.ic_music, PhoneUi.AMBER, a.getString(R.string.cam_sound),
            a.getString(R.string.cam_sound_off), SpeedCams.soundOn(a), subtitleOn = a.getString(R.string.cam_sound_on)) { SpeedCams.setSound(a, it) }
        PhoneUi.row(card, R.drawable.ic_list, PhoneUi.GREY, a.getString(R.string.cam_info), a.getString(R.string.cam_credit)) { info() }
        PhoneUi.addSection(page, card)
        SpeedCams.refreshIfDue(a)
    }

    private fun alive() = !a.isFinishing && !a.isDestroyed

    private fun turnOn() {
        SpeedCams.setEnabled(a, true)
        if (a.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            a.requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 0)
        if (SpeedCams.dataDay(a) == null) download()
        countryRow.subtitle.text = countryLabel()
    }

    private fun download() {
        countryRow.subtitle.text = a.getString(R.string.cam_downloading)
        SpeedCams.download(a) { ok ->
            if (!alive()) return@download
            countryRow.subtitle.text = countryLabel()
            if (!ok) Toast.makeText(a, R.string.cam_download_failed, Toast.LENGTH_LONG).show()
        }
    }

    /** "Italia · dati del 23 dic 2026", o perche' gli avvisi adesso tacciono. */
    private fun countryLabel(): String {
        val name = SpeedCamCountries.name(SpeedCams.country(a))
        val day = SpeedCams.dataDay(a)
        val data = if (day == null) a.getString(R.string.cam_no_data)
        else a.getString(R.string.cam_data_day, DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(day.atZone(ZoneId.systemDefault())))
        val here = SpeedCams.suspendedIn(a)
        return "$name · $data" + if (here != null) "\n" + a.getString(R.string.cam_suspended, SpeedCamCountries.name(here)) else ""
    }

    private fun chooseCountry() {
        val list = SpeedCamCountries.AVAILABLE.sortedBy { SpeedCamCountries.name(it) }
        AlertDialog.Builder(a)
            .setTitle(R.string.cam_country)
            .setSingleChoiceItems(list.map { SpeedCamCountries.name(it) }.toTypedArray(), list.indexOf(SpeedCams.country(a))) { d, i ->
                d.dismiss()
                SpeedCams.setCountry(a, list[i])
                if (SpeedCams.dataDay(a) == null) download() else countryRow.subtitle.text = countryLabel()
            }
            .setNeutralButton(R.string.cam_update_now) { _, _ -> download() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun text() = a.getString(R.string.cam_warning) + "\n\n" +
        a.getString(R.string.cam_warning_law, SpeedCamCountries.BANNED.map { SpeedCamCountries.name(it) }.sorted().joinToString(", "))

    private fun confirm(done: (Boolean) -> Unit) {
        var ok = false
        AlertDialog.Builder(a)
            .setTitle(R.string.cam_title)
            .setMessage(text())
            .setPositiveButton(R.string.cam_accept) { _, _ -> ok = true }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { done(ok) }
            .show()
    }

    private fun info() {
        AlertDialog.Builder(a)
            .setTitle(R.string.cam_info)
            .setMessage(text() + "\n\n" + a.getString(R.string.cam_info_data) + "\n\n" + a.getString(R.string.cam_credit))
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton("openstreetmap.org/copyright") { _, _ ->
                runCatching { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/copyright"))) }
            }
            .show()
    }
}
