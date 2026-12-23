package dev.openboxauto

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.PhoneUi.dp

/** Impostazioni di «Leggere e rispondere a voce» ([dev.openboxauto.car.MessageVoice]), con cosa succede e cosa no. */
class MessageVoiceActivity : Activity() {

    private lateinit var page: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = GarageUi.page(this)
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) = build()

    private fun build() {
        page.removeAllViews()
        GarageUi.header(page, getString(R.string.msgv_title), null)
        val card = PhoneUi.section(this, null)
        PhoneUi.switchRow(card, R.drawable.ic_message, PhoneUi.BLUE, getString(R.string.msgv_set_on),
            getString(R.string.msgv_set_on_sub), MessageVoicePrefs.on(this)) { MessageVoicePrefs.setOn(this, it) }
        PhoneUi.switchRow(card, R.drawable.ic_volume, PhoneUi.BLUE, getString(R.string.msgv_set_auto),
            getString(R.string.msgv_set_auto_off), MessageVoicePrefs.autoChosen(this),
            subtitleOn = getString(R.string.msgv_set_auto_on)) { MessageVoicePrefs.setAuto(this, it) }
        PhoneUi.switchRow(card, R.drawable.ic_car, PhoneUi.BLUE, getString(R.string.msgv_set_name),
            getString(R.string.msgv_set_name_sub), MessageVoicePrefs.onlyName(this)) { MessageVoicePrefs.setOnlyName(this, it) }
        lateinit var quick: PhoneUi.Row
        quick = PhoneUi.row(card, R.drawable.ic_reply, PhoneUi.GREEN, getString(R.string.msgv_set_quick), quickLabel()) {
            editQuick { quick.subtitle.text = quickLabel() }
        }
        if (!SetupChecks.microphone(this)) PhoneUi.row(card, R.drawable.ic_mic, PhoneUi.AMBER, getString(R.string.msgv_set_mic),
            getString(R.string.msgv_set_mic_missing)) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) }
        page.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(this@MessageVoiceActivity, 16) })

        val info = PhoneUi.section(this, getString(R.string.msgv_set_sounds))
        info.addView(TextView(this).apply {
            text = listOf(R.string.msgv_info_send, R.string.msgv_info_aa, R.string.msgv_info_net, R.string.msgv_info_privacy)
                .joinToString("\n\n") { getString(it) }
            textSize = 14f
            setTextColor(0xFFC8D0DA.toInt())
            setLineSpacing(0f, 1.15f)
            val p = dp(context, 16)
            setPadding(p, p, p, p)
        })
        PhoneUi.addSection(page, info)
    }

    private fun quickLabel() = MessageVoicePrefs.quick(this).joinToString(" · ").ifEmpty { getString(R.string.msgv_set_quick_none) }

    private fun editQuick(done: () -> Unit) {
        val p = dp(this, 20)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p, dp(context, 8), p, 0)
            addView(TextView(context).apply { text = getString(R.string.msgv_set_quick_hint); textSize = 13f })
        }
        val fields = MessageVoicePrefs.quickFields(this).map { t ->
            EditText(this).apply {
                setText(t)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                filters = arrayOf(InputFilter.LengthFilter(MessageVoicePrefs.MAX_QUICK))
            }.also { box.addView(it) }
        }
        AlertDialog.Builder(this).setTitle(R.string.msgv_set_quick).setView(box)
            .setPositiveButton(R.string.setup_save) { _, _ -> MessageVoicePrefs.setQuick(this, fields.map { it.text.toString() }); done() }
            .setNeutralButton(R.string.msgv_set_quick_reset) { _, _ -> MessageVoicePrefs.setQuick(this, null); done() }
            .setNegativeButton(R.string.setup_cancel, null)
            .show()
    }
}
