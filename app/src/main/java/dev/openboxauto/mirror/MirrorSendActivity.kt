package dev.openboxauto.mirror

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.Diag
import dev.openboxauto.GarageUi
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.PhoneUi
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.R

/** Sul telefono da mostrare: scelta dell'auto, codice della prima volta e stato della trasmissione. */
class MirrorSendActivity : Activity() {

    private lateinit var page: LinearLayout
    private var finder: MirrorNet.Finder? = null
    private var cars: List<MirrorCar> = emptyList()
    private var chosen: MirrorCar? = null
    private var codeDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = GarageUi.page(this)
        savedInstanceState?.getString("host")?.let { chosen = MirrorCar(it, savedInstanceState.getInt("port"), savedInstanceState.getString("name")) }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        chosen?.let { out.putString("host", it.host); out.putInt("port", it.port); out.putString("name", it.name) }
    }

    override fun onStart() {
        super.onStart()
        MirrorSender.listener = { update() }
        update()
    }

    override fun onStop() {
        MirrorSender.listener = null
        search(false)
        codeDialog?.dismiss()
        codeDialog = null
        super.onStop()
    }

    private fun search(on: Boolean) {
        if (on == (finder != null)) return
        if (on) finder = MirrorNet.Finder(this) { cars = it; build() } else { finder?.close(); finder = null; cars = emptyList() }
    }

    private fun update() {
        search(MirrorSender.phase == MirrorSender.Phase.OFF)
        build()
        if (MirrorSender.phase == MirrorSender.Phase.CODE) askCode() else { codeDialog?.dismiss(); codeDialog = null }
    }

    private fun build() {
        page.removeAllViews()
        GarageUi.header(page, getString(R.string.mirror_send_title), getString(R.string.mirror_send_sub))
        val phase = MirrorSender.phase
        val name = MirrorSender.car ?: getString(R.string.mirror_car_unnamed)
        MirrorSender.problem?.takeIf { phase == MirrorSender.Phase.OFF }?.let {
            page.addView(TextView(this).apply {
                text = getString(it)
                textSize = 14f
                setTextColor(PhoneUi.AMBER)
                setPadding(dp(context, 8), dp(context, 14), dp(context, 8), 0)
            })
        }
        if (phase != MirrorSender.Phase.OFF) {
            val card = PhoneUi.section(this, getString(R.string.mirror_send_state))
            PhoneUi.row(card, R.drawable.ic_car, if (phase == MirrorSender.Phase.LIVE) PhoneUi.GREEN else PhoneUi.AMBER, name, when (phase) {
                MirrorSender.Phase.LIVE -> getString(R.string.mirror_send_live, name)
                MirrorSender.Phase.WAITING -> getString(R.string.mirror_send_waiting, name)
                MirrorSender.Phase.CODE -> getString(R.string.mirror_send_code_hint)
                else -> getString(R.string.mirror_send_connecting)
            })
            PhoneUi.addSection(page, card)
            page.addView(PhoneUi.button(this, getString(R.string.mirror_send_stop)) { MirrorSender.stop(this) }, margin())
        } else {
            val card = PhoneUi.section(this, getString(R.string.mirror_send_cars))
            cars.forEach { c ->
                PhoneUi.row(card, R.drawable.ic_car, PhoneUi.GREEN, c.name ?: getString(R.string.mirror_car_unnamed), c.host) { choose(c) }
            }
            if (cars.isEmpty()) PhoneUi.row(card, R.drawable.ic_wifi, PhoneUi.GREY, getString(R.string.mirror_send_searching),
                getString(R.string.mirror_send_searching_sub))
            PhoneUi.row(card, R.drawable.ic_edit, PhoneUi.BLUE, getString(R.string.mirror_send_manual), getString(R.string.mirror_send_manual_sub)) { manual() }
            PhoneUi.addSection(page, card)
            val options = PhoneUi.section(this, null)
            PhoneUi.switchRow(options, R.drawable.ic_volume, PhoneUi.LAVENDER, getString(R.string.mirror_send_audio),
                getString(R.string.mirror_send_audio_off), audio(), subtitleOn = getString(R.string.mirror_send_audio_on)) {
                LauncherPrefs.prefs(this).edit().putBoolean(KEY_AUDIO, it).apply()
            }
            val peers = MirrorPeers.get(this)
            if (peers.count() > 0) PhoneUi.row(options, R.drawable.ic_link, PhoneUi.GREY, getString(R.string.mirror_forget),
                getString(R.string.mirror_forget_sub)) {
                AlertDialog.Builder(this).setTitle(R.string.mirror_forget).setMessage(R.string.mirror_forget_sub)
                    .setPositiveButton(R.string.mirror_forget_yes) { _, _ -> peers.clear(); build() }
                    .setNegativeButton(R.string.setup_cancel, null).show()
            }
            page.addView(options, margin())
        }
        GarageUi.hint(page, getString(R.string.mirror_send_info))
    }

    private fun margin() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = dp(this@MirrorSendActivity, 16) }

    private fun audio() = LauncherPrefs.prefs(this).getBoolean(KEY_AUDIO, true)

    private fun choose(car: MirrorCar) {
        chosen = car
        val need = buildList {
            if (audio()) add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS) // il tasto Ferma
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (need.isEmpty()) consent() else requestPermissions(need.toTypedArray(), 1)
    }

    /** Negati: si trasmette lo stesso, senza audio o senza notifica. */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (permissions.isNotEmpty() && chosen != null) consent()
    }

    /** La richiesta di Android, a ogni trasmissione. */
    private fun consent() {
        @Suppress("DEPRECATION")
        runCatching { startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(), 2) }
            .onFailure { Diag.error("richiesta di cattura dello schermo", it) }
    }

    @Deprecated("Activity.onActivityResult")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val car = chosen ?: return
        if (requestCode != 2 || resultCode != RESULT_OK || data == null) return
        MirrorSender.start(this, resultCode, data, car, audio())
        update()
    }

    private fun field(hint: String, max: Int, type: Int) = EditText(this).apply {
        this.hint = hint
        inputType = type
        filters = arrayOf(InputFilter.LengthFilter(max))
        textSize = 22f
        gravity = Gravity.CENTER
    }

    private fun boxed(e: EditText) = FrameLayout(this).apply {
        setPadding(dp(context, 24), dp(context, 8), dp(context, 24), 0)
        addView(e)
    }

    private fun askCode() {
        if (codeDialog != null) return
        val e = field("000000", 6, InputType.TYPE_CLASS_NUMBER)
        val message = listOfNotNull(MirrorSender.problem?.let { getString(it) }, getString(R.string.mirror_send_code_hint)).joinToString("\n\n")
        codeDialog = AlertDialog.Builder(this).setTitle(R.string.mirror_send_code_title).setMessage(message).setView(boxed(e)).setCancelable(false)
            .setPositiveButton(R.string.mirror_send_connect) { _, _ -> codeDialog = null; MirrorSender.answer(e.text.toString().ifEmpty { "-" }) }
            .setNegativeButton(R.string.setup_cancel) { _, _ -> codeDialog = null; MirrorSender.answer("") }
            .show()
        e.requestFocus()
    }

    private fun manual() {
        val e = field("192.168.1.20", 21, InputType.TYPE_CLASS_PHONE)
        AlertDialog.Builder(this).setTitle(R.string.mirror_send_manual).setMessage(R.string.mirror_send_manual_sub).setView(boxed(e))
            .setPositiveButton(R.string.mirror_send_connect) { _, _ ->
                val a = MirrorSize.parse(e.text.toString(), MirrorNet.PORT)
                if (a != null) choose(MirrorCar(a.first, a.second, null))
                else AlertDialog.Builder(this).setMessage(R.string.mirror_err_address).setPositiveButton(android.R.string.ok, null).show()
            }
            .setNegativeButton(R.string.setup_cancel, null).show()
    }

    private companion object {
        const val KEY_AUDIO = "mirror_audio"
    }
}
