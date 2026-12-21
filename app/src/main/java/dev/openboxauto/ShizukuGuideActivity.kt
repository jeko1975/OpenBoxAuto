package dev.openboxauto

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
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

/**
 * Guida per rimettere in moto Shizuku, che senza root si ferma a ogni riavvio del telefono.
 * Si apre dalla notifica di [ShizukuWatch] e da "Da sistemare". In alto lo stato, aggiornato
 * ogni secondo: appena Shizuku risponde la pagina lo dice (e la notifica sparisce da sola).
 */
class ShizukuGuideActivity : ComponentActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var pill: TextView
    private lateinit var stateTitle: TextView
    private lateinit var stateText: TextView
    private lateinit var connect: TextView

    private val refresh = object : Runnable {
        override fun run() {
            updateState()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.shizuku_guide_title)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@ShizukuGuideActivity, 16), dp(this@ShizukuGuideActivity, 12),
                dp(this@ShizukuGuideActivity, 16), dp(this@ShizukuGuideActivity, 32))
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
        connect = PhoneUi.button(this, getString(R.string.setup_todo_shizuku_title)) { ShizukuBridge.requestPermission() }
        box.addView(connect, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(this@ShizukuGuideActivity, 14)
        })
        state.addView(box)
        PhoneUi.addSection(page, state)

        // ---- cosa preparare ----
        val prep = PhoneUi.section(this, getString(R.string.shizuku_guide_prepare))
        PhoneUi.row(prep, R.drawable.ic_signal, PhoneUi.BLUE, getString(R.string.shizuku_guide_wifi_title),
            getString(R.string.shizuku_guide_wifi_text)) { open(Intent(Settings.ACTION_WIFI_SETTINGS)) }
        PhoneUi.row(prep, R.drawable.ic_settings, PhoneUi.GREY, getString(R.string.shizuku_guide_dev_title),
            getString(R.string.shizuku_guide_dev_text)) { openDeveloperOptions() }
        PhoneUi.addSection(page, prep)

        // ---- dal telefono ----
        val phone = PhoneUi.section(this, getString(R.string.shizuku_guide_phone))
        steps(phone, listOf(
            getString(R.string.shizuku_guide_phone_1),
            getString(R.string.shizuku_guide_phone_2),
            getString(R.string.shizuku_guide_phone_3),
        ))
        phone.addView(buttons(
            PhoneUi.button(this, getString(R.string.shizuku_open_app)) { openShizuku() },
            PhoneUi.button(this, getString(R.string.shizuku_guide_dev_button), primary = false) { openDeveloperOptions() },
        ))
        PhoneUi.addSection(page, phone)

        // ---- dal PC ----
        val pc = PhoneUi.section(this, getString(R.string.shizuku_guide_pc))
        steps(pc, listOf(getString(R.string.shizuku_guide_pc_1)))
        val cmd = startCommand(this)
        pc.addView(TextView(this).apply {
            text = cmd
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setTextColor(0xFFDDE3EA.toInt())
            setTextIsSelectable(true)
            background = PhoneUi.rounded(PhoneUi.SURFACE_2, dp(context, 10).toFloat())
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(this@ShizukuGuideActivity, 14), 0, dp(this@ShizukuGuideActivity, 14), 0)
        })
        pc.addView(buttons(PhoneUi.button(this, getString(R.string.shizuku_guide_copy), primary = false) {
            getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("adb", cmd))
            Toast.makeText(this, getString(R.string.shizuku_guide_copied), Toast.LENGTH_SHORT).show()
        }))
        PhoneUi.addSection(page, pc)

        // ---- avvio automatico ----
        val auto = PhoneUi.section(this, getString(R.string.shizuku_guide_auto))
        steps(auto, listOf(getString(
            if (Build.VERSION.SDK_INT >= 33) R.string.shizuku_guide_auto_13 else R.string.shizuku_guide_auto_11)))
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

    private fun updateState() {
        val running = ShizukuBridge.isRunning()
        val ready = ShizukuBridge.service != null && running
        PhoneUi.setPill(pill, ShizukuBridge.status(), running)
        stateTitle.text = getString(when {
            ready -> R.string.shizuku_guide_state_ready
            running -> R.string.shizuku_guide_state_permission
            else -> R.string.shizuku_guide_state_down
        })
        stateText.text = getString(when {
            ready -> R.string.shizuku_guide_state_ready_text
            running -> R.string.shizuku_guide_state_permission_text
            else -> R.string.shizuku_guide_state_down_text
        })
        connect.visibility = if (running && !ShizukuBridge.hasPermission()) View.VISIBLE else View.GONE
    }

    private fun open(i: Intent) {
        runCatching { startActivity(i) }.onFailure { Diag.error("apertura di ${i.action ?: i.component}", it) }
    }

    private fun openDeveloperOptions() = open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))

    private fun openShizuku() {
        val launch = shizukuLaunchIntent(this)
        if (launch != null) open(launch)
        else open(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresh)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

        fun shizukuLaunchIntent(context: Context): Intent? =
            context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)

        /**
         * Comando per avviare Shizuku dal PC. Da Shizuku 13.6 si lancia libshizuku.so dalla
         * cartella delle librerie dell'APK installato (cambia a ogni aggiornamento di Shizuku):
         * lo leggiamo da PackageManager. Senza Shizuku installato, il comando delle versioni vecchie.
         */
        fun startCommand(context: Context): String = runCatching {
            val dir = context.packageManager.getApplicationInfo(SHIZUKU_PACKAGE, 0).nativeLibraryDir
            "adb shell $dir/libshizuku.so"
        }.getOrDefault("adb shell sh /sdcard/Android/data/$SHIZUKU_PACKAGE/start.sh")
    }
}
