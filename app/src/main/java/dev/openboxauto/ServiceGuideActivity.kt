package dev.openboxauto

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.adb.PairingNotification
import dev.openboxauto.adb.ServiceStarter

/**
 * Guida del servizio di OpenBoxAuto: accoppiamento con il Debug wireless (una volta sola),
 * avvio, comando dal PC e cosa succede dopo un riavvio. Si apre dalla notifica di
 * [ServiceWatch], da "Da sistemare" e dalla configurazione guidata. In alto lo stato,
 * aggiornato ogni secondo.
 */
class ServiceGuideActivity : ComponentActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var pill: TextView
    private lateinit var stateTitle: TextView
    private lateinit var stateText: TextView
    private lateinit var action: TextView
    private lateinit var restartText: TextView

    private val refresh = object : Runnable {
        override fun run() {
            updateState()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.service_guide_title)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@ServiceGuideActivity, 16), dp(this@ServiceGuideActivity, 12),
                dp(this@ServiceGuideActivity, 16), dp(this@ServiceGuideActivity, 32))
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            isVerticalScrollBarEnabled = false
            setBackgroundColor(PhoneUi.BG)
            addView(page)
        })

        // ---- stato ----
        val state = PhoneUi.section(this, null)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 18), dp(context, 18), dp(context, 18), dp(context, 18))
        }
        pill = PhoneUi.pill(this, "", false)
        box.addView(pill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        stateTitle = TextView(this).apply {
            setTextColor(PhoneUi.TEXT)
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(context, 12), 0, dp(context, 4))
        }
        box.addView(stateTitle)
        stateText = TextView(this).apply { setTextColor(PhoneUi.MUTED); textSize = 14f }
        box.addView(stateText)
        action = PhoneUi.button(this, "") { primaryAction() }
        box.addView(action, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(this@ServiceGuideActivity, 14)
        })
        state.addView(box)
        PhoneUi.addSection(page, state)

        // ---- cosa preparare ----
        val prep = PhoneUi.section(this, getString(R.string.service_guide_prepare))
        PhoneUi.row(prep, R.drawable.ic_wifi, PhoneUi.BLUE, getString(R.string.service_guide_wifi_title),
            getString(R.string.service_guide_wifi_text)) { open(Intent(Settings.ACTION_WIFI_SETTINGS)) }
        PhoneUi.row(prep, R.drawable.ic_settings, PhoneUi.GREY, getString(R.string.service_guide_dev_title),
            getString(R.string.service_guide_dev_text)) { open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
        PhoneUi.addSection(page, prep)

        // ---- accoppiamento ----
        if (ServiceStarter.supported) {
            val phone = PhoneUi.section(this, getString(R.string.service_guide_phone))
            steps(phone, listOf(
                getString(R.string.service_guide_phone_1),
                getString(R.string.service_guide_phone_2),
                getString(R.string.service_guide_phone_3),
            ))
            phone.addView(buttons(
                PhoneUi.button(this, getString(R.string.adb_pair_button)) { pair() },
                PhoneUi.button(this, getString(R.string.service_guide_dev_button), primary = false) {
                    PairingNotification.openWirelessDebugging(this)
                },
            ))
            PhoneUi.addSection(page, phone)
        }

        // ---- dal PC ----
        val pc = PhoneUi.section(this, getString(R.string.service_guide_pc))
        steps(pc, listOf(getString(R.string.service_guide_pc_1)))
        val cmd = ServiceStarter.pcCommand(this)
        pc.addView(TextView(this).apply {
            text = cmd
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setTextColor(0xFFDDE3EA.toInt())
            setTextIsSelectable(true)
            background = PhoneUi.rounded(PhoneUi.SURFACE_2, dp(context, 10).toFloat())
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(this@ServiceGuideActivity, 14), 0, dp(this@ServiceGuideActivity, 14), 0)
        })
        pc.addView(buttons(PhoneUi.button(this, getString(R.string.service_guide_copy), primary = false) {
            getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("adb", cmd))
            Toast.makeText(this, getString(R.string.service_guide_copied), Toast.LENGTH_SHORT).show()
        }))
        PhoneUi.addSection(page, pc)

        // ---- dopo un riavvio ----
        val auto = PhoneUi.section(this, getString(R.string.service_guide_auto))
        restartText = TextView(this).apply {
            setTextColor(PhoneUi.TEXT)
            textSize = 15f
            setLineSpacing(0f, 1.15f)
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
        }
        auto.addView(restartText)
        PhoneUi.addSection(page, auto)
    }

    /** Paragrafi numerati (o uno solo, senza numero) dentro una scheda. */
    private fun steps(card: LinearLayout, items: List<String>) {
        items.forEachIndexed { i, s ->
            card.addView(TextView(this).apply {
                text = if (items.size > 1) "${i + 1}.  $s" else s
                setTextColor(PhoneUi.TEXT)
                textSize = 15f
                setLineSpacing(0f, 1.15f)
                setPadding(dp(context, 16), dp(context, if (i == 0) 14 else 6), dp(context, 16), dp(context, 8))
            })
        }
    }

    private fun buttons(vararg b: TextView): View = LinearLayout(this).apply {
        setPadding(dp(context, 14), dp(context, 8), dp(context, 14), dp(context, 14))
        b.forEachIndexed { i, v ->
            addView(v, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = dp(context, 10)
            })
        }
    }

    private fun pair() {
        if (!ServiceWatch.notificationsAllowed(this)) {
            Toast.makeText(this, getString(R.string.adb_pair_need_notifications), Toast.LENGTH_LONG).show()
            open(ServiceWatch.notificationSettingsIntent(this))
            return
        }
        PairingNotification.startPairing(this)
    }

    private fun primaryAction() {
        when {
            ServiceBridge.isRunning() -> Unit
            ServiceStarter.supported && !ServiceStarter.paired(this) -> pair()
            ServiceStarter.supported -> ServiceStarter.startAsync(this, "dalla guida")
        }
    }

    private fun updateState() {
        val ready = ServiceBridge.isRunning()
        val paired = ServiceStarter.paired(this)
        val busy = ServiceStarter.state == ServiceStarter.State.STARTING ||
            ServiceStarter.state == ServiceStarter.State.PAIRING ||
            ServiceStarter.state == ServiceStarter.State.CONFIRM
        PhoneUi.setPill(pill, ServiceBridge.status(), ready)
        stateTitle.text = getString(when {
            ready -> R.string.service_guide_state_ready
            !ServiceStarter.supported || !paired -> R.string.service_guide_state_unpaired
            else -> R.string.service_guide_state_down
        })
        stateText.text = getString(when {
            ready -> R.string.service_guide_state_ready_text
            !ServiceStarter.supported -> R.string.service_guide_state_pc_text
            !paired -> R.string.service_guide_state_unpaired_text
            else -> R.string.service_guide_state_down_text
        })
        action.text = getString(if (paired) R.string.adb_start_button else R.string.adb_pair_button)
        action.visibility = if (ready || busy || !ServiceStarter.supported) View.GONE else View.VISIBLE
        restartText.text = getString(when {
            !ServiceStarter.supported -> R.string.service_guide_auto_pc
            ServiceStarter.canWriteSecureSettings(this) -> R.string.service_guide_auto_on
            else -> R.string.service_guide_auto_pending
        })
    }

    private fun open(i: Intent) {
        runCatching { startActivity(i) }.onFailure { Diag.error("apertura di ${i.action ?: i.component}", it) }
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresh)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }
}
