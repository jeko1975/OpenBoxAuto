package dev.openboxauto

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.adb.PairingNotification
import dev.openboxauto.adb.ServiceStarter
import java.io.File

/**
 * Configurazione guidata, alla prima apertura dell'app sul telefono: un passo per schermata
 * (servizio, Android Auto, profilo delle schede, permessi, opzioni sviluppatore, fine), con la spunta verde dove
 * l'app puo' verificare da sola e un pulsante che porta all'impostazione giusta. Si salta in
 * ogni momento e si riapre dalla configurazione (Diagnosi → Configurazione guidata).
 * Le verifiche sono quelle di "Da sistemare" ([SetupChecks]).
 */
class SetupGuideActivity : ComponentActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var progress: LinearLayout
    private lateinit var stepLabel: TextView
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var backButton: TextView
    private lateinit var nextButton: TextView
    private var step = 0
    private var stateKey = ""
    private val profiles = SetupProfileUi(this) { refresh(force = true) }
    /** Primo passo: riprendere una configurazione salvata prima di reinstallare o cambiare telefono. */
    private val backup = BackupUi(this) { refresh(force = true) }

    /** Una voce di un passo: [ok] true = fatto, false = da fare, null = non verificabile. */
    private class Item(
        val icon: Int, val color: Int, val title: String, val sub: String?, val ok: Boolean?,
        val actionLabel: String? = null, val action: (() -> Unit)? = null,
    ) {
        /** Manca e va bene lo stesso: non conta nel riepilogo. */
        var optional = false
    }

    private class Step(
        val icon: Int, val title: String, val intro: String,
        val items: List<Item>, val howTo: List<String> = emptyList(),
        val howToAction: Pair<String, () -> Unit>? = null,
    )

    private val serviceListener: () -> Unit = { handler.post { refresh(force = false) } }

    private val ticker = object : Runnable {
        override fun run() {
            refresh(force = false)
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        step = savedInstanceState?.getInt(STATE_STEP) ?: 0
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(PhoneUi.BG)
        }
        root.addView(header())
        progress = LinearLayout(this).apply { setPadding(dp(context, 20), dp(context, 4), dp(context, 20), 0) }
        root.addView(progress)
        stepLabel = TextView(this).apply {
            setTextColor(PhoneUi.MUTED)
            textSize = 12f
            letterSpacing = 0.1f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(context, 24), dp(context, 10), dp(context, 24), 0)
        }
        root.addView(stepLabel)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 24))
        }
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(footer())
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (step > 0) go(step - 1) else close()
            }
        })
        Diag.log("Configurazione guidata aperta")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_STEP, step)
    }

    override fun onResume() {
        super.onResume()
        ServiceBridge.addListener(serviceListener)
        refresh(force = true)
        handler.postDelayed(ticker, 1000)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        ServiceBridge.removeListener(serviceListener)
        super.onPause()
    }

    // ---- struttura della pagina ----

    private fun header(): View = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(context, 20), dp(context, 14), dp(context, 8), dp(context, 10))
        addView(ImageView(context).apply { setImageResource(R.drawable.logo_mark) },
            LinearLayout.LayoutParams(dp(context, 34), dp(context, 34)))
        addView(TextView(context).apply {
            text = android.text.SpannableString("OpenBoxAuto").apply {
                setSpan(android.text.style.ForegroundColorSpan(PhoneUi.ACCENT), 7, 11,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            setTextColor(PhoneUi.TEXT)
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(context, 10), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(TextView(context).apply {
            text = getString(R.string.guide_skip)
            setTextColor(PhoneUi.MUTED)
            textSize = 15f
            setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 10))
            background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, null)
            setOnClickListener { close() }
        })
    }

    private fun footer(): View = LinearLayout(this).apply {
        setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 16))
        backButton = PhoneUi.button(context, getString(R.string.guide_back), primary = false) { go(step - 1) }
        nextButton = PhoneUi.button(context, getString(R.string.guide_next), primary = true) {
            if (step < STEPS - 1) go(step + 1) else close()
        }
        addView(backButton, LinearLayout.LayoutParams(0, dp(context, 50), 1f).apply { marginEnd = dp(context, 6) })
        addView(nextButton, LinearLayout.LayoutParams(0, dp(context, 50), 1.4f).apply { marginStart = dp(context, 6) })
    }

    private fun go(to: Int) {
        step = to.coerceIn(0, STEPS - 1)
        refresh(force = true)
        scroll.scrollTo(0, 0)
    }

    /** Fine o "Salta": la guida non si riapre da sola. */
    private fun close() {
        setDone(this, true)
        Diag.log("Configurazione guidata chiusa al passo ${step + 1} di $STEPS")
        finish()
    }

    // ---- passi ----

    private fun stepAt(i: Int): Step = when (i) {
        0 -> serviceStep()
        1 -> androidAutoStep()
        PROFILE_STEP -> Step(R.drawable.ic_widgets, getString(R.string.profile_title), getString(R.string.profile_intro), emptyList())
        3 -> permissionsStep()
        4 -> developerStep()
        else -> finalStep()
    }

    /**
     * Il servizio di OpenBoxAuto: Wi-Fi e opzioni sviluppatore, accoppiamento con il Debug
     * wireless (una volta), avvio. Su Android 10 niente Debug wireless: solo il comando dal PC.
     */
    private fun serviceStep(): Step {
        val ready = SetupChecks.serviceReady()
        val paired = SetupChecks.servicePaired(this)
        val guide = { startActivity(Intent(this, ServiceGuideActivity::class.java)) }
        val items = mutableListOf<Item>()
        if (ServiceStarter.supported) {
            items += Item(R.drawable.ic_wifi, PhoneUi.BLUE, getString(R.string.guide_service_wifi_title),
                getString(R.string.guide_service_wifi_sub), ready || SetupChecks.wifi(this),
                getString(R.string.guide_open)) { SetupChecks.open(this, Intent(Settings.ACTION_WIFI_SETTINGS)) }
        }
        items += Item(R.drawable.ic_settings, PhoneUi.GREY, getString(R.string.guide_dev_on_title),
            getString(R.string.guide_dev_on_sub), SetupChecks.developerOptions(this), getString(R.string.guide_open)) {
            openDeveloperSettings()
        }
        if (SetupChecks.isColorOs()) items += colorOsItem()
        if (ServiceStarter.supported) {
            items += Item(R.drawable.ic_link, PhoneUi.LAVENDER, getString(R.string.guide_service_pair_title),
                getString(R.string.guide_service_pair_sub), paired || ready, getString(R.string.adb_pair_button)) {
                if (SetupChecks.appNotifications(this)) PairingNotification.startPairing(this) else guide()
            }
            items += Item(R.drawable.ic_play, PhoneUi.GREEN, getString(R.string.guide_service_start_title),
                ServiceBridge.status(), ready, if (paired) getString(R.string.adb_start_button) else null) {
                ServiceStarter.startAsync(this, "dalla configurazione guidata")
            }
        } else {
            items += Item(R.drawable.ic_play, PhoneUi.GREEN, getString(R.string.guide_service_pc_title),
                if (ready) getString(R.string.setup_service_ready) else getString(R.string.guide_service_pc_sub),
                ready, getString(R.string.guide_how_to)) { guide() }
        }
        return Step(R.drawable.ic_link, getString(R.string.guide_service_title), getString(R.string.guide_service_intro), items)
    }

    private fun colorOsItem() = Item(R.drawable.ic_settings, PhoneUi.AMBER, getString(R.string.guide_coloros_title),
        getString(R.string.guide_coloros_sub), SetupChecks.colorOsMonitoringDisabled(),
        getString(R.string.guide_open)) { openDeveloperSettings() }

    private fun androidAutoStep(): Step {
        val installed = SetupChecks.installed(this, SetupChecks.ANDROID_AUTO_PACKAGE)
        val items = listOf(
            Item(R.drawable.ic_car, PhoneUi.BLUE, getString(R.string.guide_aa_installed_title),
                getString(R.string.guide_aa_installed_sub), installed,
                getString(R.string.guide_install)) { SetupChecks.open(this, *SetupChecks.playStore(SetupChecks.ANDROID_AUTO_PACKAGE)) },
            Item(R.drawable.ic_settings, PhoneUi.AMBER, getString(R.string.guide_aa_dev_title),
                getString(R.string.guide_aa_dev_sub), null),
            Item(R.drawable.ic_backup, PhoneUi.GREEN, getString(R.string.install_play_title), InstallSourceUi.subtitle(this),
                if (InstallSource.fromPlay(this)) true else null, getString(R.string.install_play_do)) { InstallSourceUi.ask(this) },
        )
        return Step(R.drawable.ic_car, getString(R.string.guide_aa_title), getString(R.string.guide_aa_intro), items,
            howTo = listOf(getString(R.string.guide_aa_how1), getString(R.string.guide_aa_how2),
                getString(R.string.guide_aa_how3), getString(R.string.guide_aa_how4)),
            howToAction = if (installed) getString(R.string.guide_open_aa) to {
                if (!SetupChecks.open(this, *SetupChecks.androidAutoSettings(this))) Diag.log("Impostazioni di Android Auto non trovate")
            } else null)
    }

    private fun permissionsStep(): Step {
        val items = listOfNotNull(
            permissionItem(R.drawable.ic_navigation, PhoneUi.GREEN, R.string.guide_perm_location_title,
                R.string.guide_perm_location_sub, SetupChecks.location(this),
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)),
            permissionItem(R.drawable.ic_mic, PhoneUi.BLUE, R.string.guide_perm_mic_title,
                R.string.guide_perm_mic_sub, SetupChecks.microphone(this), arrayOf(Manifest.permission.RECORD_AUDIO)),
            Item(R.drawable.ic_music, PhoneUi.PINK, getString(R.string.guide_perm_notif_title),
                getString(R.string.guide_perm_notif_sub), SetupChecks.notifications(this), getString(R.string.guide_open)) {
                SetupChecks.open(this, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            },
            Item(R.drawable.ic_link, PhoneUi.CORAL, getString(R.string.service_todo_notif_title),
                getString(R.string.service_todo_notif_why), SetupChecks.appNotifications(this), getString(R.string.guide_allow)) {
                if (android.os.Build.VERSION.SDK_INT >= 33 && !SetupChecks.granted(this, "android.permission.POST_NOTIFICATIONS"))
                    askPermission(arrayOf("android.permission.POST_NOTIFICATIONS"))
                else SetupChecks.open(this, ServiceWatch.notificationSettingsIntent(this))
            },
            // Solo con la scheda Agenda: i profili non la mostrano.
            if (SetupChecks.calendarCardOn(this)) permissionItem(R.drawable.ic_event, PhoneUi.AMBER, R.string.guide_perm_calendar_title,
                R.string.guide_perm_calendar_sub, SetupChecks.calendar(this), arrayOf(Manifest.permission.READ_CALENDAR)).apply { optional = true } else null,
        )
        return Step(R.drawable.ic_mic, getString(R.string.guide_perm_title), getString(R.string.guide_perm_intro), items)
    }

    private fun permissionItem(icon: Int, color: Int, title: Int, sub: Int, ok: Boolean, perms: Array<String>) =
        Item(icon, color, getString(title), getString(sub), ok, getString(R.string.guide_allow)) { askPermission(perms) }

    private fun developerStep(): Step {
        val devOn = SetupChecks.developerOptions(this)
        val ready = SetupChecks.serviceReady()
        // Con il servizio pronto le opzioni si accendono da qui; senza, si apre la pagina.
        // Il servizio lancia `settings put`: fuori dal thread principale.
        fun setting(key: String, value: String): () -> Unit = {
            Thread {
                val ok = runCatching { ServiceBridge.service?.putGlobalSetting(key, value) == true }.getOrDefault(false)
                Diag.log("Opzione sviluppatore $key=$value dalla guida: ${if (ok) "fatto" else "non riuscito"}")
                runOnUiThread {
                    if (!ok) openDeveloperSettings()
                    refresh(force = true)
                }
            }.start()
        }
        val items = mutableListOf(
            Item(R.drawable.ic_settings, PhoneUi.GREY, getString(R.string.guide_dev_on_title),
                getString(R.string.guide_dev_on_sub), devOn, getString(R.string.guide_open)) {
                SetupChecks.open(this, *SetupChecks.aboutPhone())
            },
            Item(R.drawable.ic_power, PhoneUi.GREEN, getString(R.string.guide_dev_awake_title),
                getString(R.string.guide_dev_awake_sub), SetupChecks.stayAwake(this),
                getString(if (ready) R.string.guide_turn_on else R.string.guide_open),
                if (ready) setting(SetupChecks.STAY_ON, SetupChecks.STAY_ON_ALL) else ({ openDeveloperSettings() })),
            Item(R.drawable.ic_split, PhoneUi.BLUE, getString(R.string.guide_dev_resize_title),
                getString(R.string.guide_dev_resize_sub), SetupChecks.forceResizable(this),
                getString(if (ready) R.string.guide_turn_on else R.string.guide_open),
                if (ready) setting(SetupChecks.FORCE_RESIZABLE, "1") else ({ openDeveloperSettings() })),
        )
        // Facoltativa: vale per tutte le chiavi adb del telefono, anche quelle dei computer. La sceglie l'utente.
        if (ServiceStarter.supported) items += Item(R.drawable.ic_link, PhoneUi.AMBER, getString(R.string.guide_dev_pair_title),
            getString(R.string.guide_dev_pair_sub), SetupChecks.pairingKept(this),
            getString(if (ready) R.string.guide_turn_on else R.string.guide_open),
            if (ready) setting(SetupChecks.ADB_KEY_TIME, "0") else ({ openDeveloperSettings() })).apply { optional = true }
        if (SetupChecks.isColorOs()) items += colorOsItem()
        return Step(R.drawable.ic_settings, getString(R.string.guide_dev_title), getString(R.string.guide_dev_intro), items)
    }

    private fun finalStep(): Step {
        val items = listOf(
            summaryItem(0, R.drawable.ic_link, PhoneUi.LAVENDER, getString(R.string.guide_service_title), complete(serviceStep())),
            // Android Auto non si verifica del tutto.
            summaryItem(1, R.drawable.ic_car, PhoneUi.BLUE, getString(R.string.guide_aa_title), if (complete(androidAutoStep())) null else false),
            Item(R.drawable.ic_widgets, PhoneUi.GREEN, getString(R.string.profile_title),
                getString(SetupProfiles.current(this)?.title ?: R.string.profile_custom), true),
            summaryItem(3, R.drawable.ic_mic, PhoneUi.BLUE, getString(R.string.guide_perm_title), complete(permissionsStep())),
            summaryItem(4, R.drawable.ic_settings, PhoneUi.GREY, getString(R.string.guide_dev_title), complete(developerStep())),
            Item(R.drawable.ic_play, PhoneUi.CORAL, getString(R.string.guide_end_restart_title),
                getString(R.string.guide_end_restart_sub), null),
        )
        return Step(R.drawable.ic_car, getString(R.string.guide_end_title), getString(R.string.guide_end_intro), items,
            howTo = listOf(getString(R.string.guide_end_how1), getString(R.string.guide_end_how2), getString(R.string.guide_end_how3)))
    }

    /** Tutte le voci verificabili e non facoltative sono fatte. */
    private fun complete(s: Step): Boolean = s.items.none { it.ok == false && !it.optional }

    private fun summaryItem(target: Int, icon: Int, color: Int, title: String, ok: Boolean?) = Item(
        icon, color, title,
        getString(when (ok) { true -> R.string.guide_end_ok; false -> R.string.guide_end_todo; null -> R.string.guide_end_check }),
        ok, if (ok == true) null else getString(R.string.guide_review)) { go(target) }

    // ---- azioni ----

    private fun openDeveloperSettings() {
        if (!SetupChecks.open(this, *SetupChecks.developerSettings())) Diag.log("Opzioni sviluppatore non trovate")
    }

    /**
     * Chiede il permesso; se Android non mostra piu' la richiesta (negato due volte) apre la
     * pagina dell'app nelle Impostazioni, dove si concede a mano.
     */
    private fun askPermission(perms: Array<String>) {
        val prefs = prefs(this)
        val main = perms.first()
        val askedBefore = prefs.getBoolean("asked_$main", false)
        if (askedBefore && !shouldShowRequestPermissionRationale(main)) {
            try {
                startActivity(SetupChecks.appDetails(packageName))
            } catch (_: ActivityNotFoundException) {
            }
            return
        }
        prefs.edit().putBoolean("asked_$main", true).apply()
        requestPermissions(perms, 10)
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh(force = true)
    }

    // ---- disegno ----

    private fun refresh(force: Boolean) {
        val s = stepAt(step)
        val key = "$step|" + (if (step == PROFILE_STEP) profiles.key() else "") + s.items.joinToString(",") { "${it.ok}:${it.actionLabel}:${it.sub}" } + "|" + s.howToAction?.first
        if (!force && key == stateKey) return
        stateKey = key
        drawProgress()
        stepLabel.text = getString(R.string.guide_step, step + 1, STEPS).uppercase()
        backButton.visibility = if (step == 0) View.INVISIBLE else View.VISIBLE
        nextButton.text = getString(if (step == STEPS - 1) R.string.guide_finish else R.string.guide_next)
        draw(s)
    }

    private fun drawProgress() {
        progress.removeAllViews()
        for (i in 0 until STEPS) {
            progress.addView(View(this).apply {
                background = PhoneUi.rounded(
                    when {
                        i == step -> PhoneUi.ACCENT
                        i < step -> 0xFF2E6FB8.toInt()
                        else -> PhoneUi.SURFACE_2
                    }, dp(context, 3).toFloat())
            }, LinearLayout.LayoutParams(0, dp(this, 5), 1f).apply {
                if (i > 0) marginStart = dp(this@SetupGuideActivity, 6)
            })
        }
    }

    private fun draw(s: Step) {
        content.removeAllViews()
        content.addView(heroCard(s))
        if (step == PROFILE_STEP) {
            content.addView(profiles.view())
            return
        }

        // "Tutto fatto" solo se ogni voce si e' potuta verificare (Android Auto non si verifica del tutto).
        if (step < STEPS - 1 && s.items.all { it.ok == true }) {
            content.addView(TextView(this).apply {
                text = getString(R.string.guide_all_done)
                setTextColor(0xFF7DF0C8.toInt())
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12))
                background = PhoneUi.rounded(0x1F3DDCB0, dp(context, 16).toFloat())
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(this@SetupGuideActivity, 14)
            })
        }

        if (s.howTo.isNotEmpty() && step < STEPS - 1) content.addView(howToCard(s))

        val card = PhoneUi.section(this, getString(if (step == STEPS - 1) R.string.guide_summary else R.string.guide_checklist))
        s.items.forEach { item ->
            val trailing: View? = when {
                item.ok == true -> checkMark()
                item.actionLabel != null && item.action != null -> PhoneUi.button(this, item.actionLabel, primary = true) { item.action.invoke() }.apply {
                    textSize = 13f
                    setPadding(dp(context, 14), dp(context, 8), dp(context, 14), dp(context, 8))
                }
                else -> null
            }
            val r = PhoneUi.row(card, item.icon, item.color, item.title, item.sub, trailing,
                if (item.ok != true && item.actionLabel != null) item.action else null)
            r.subtitle.maxLines = 8
        }
        PhoneUi.addSection(content, card)
        if (step == 0) backup.addRestoreSection(content)

        if (s.howTo.isNotEmpty() && step == STEPS - 1) content.addView(howToCard(s))
    }

    /** Riquadro colorato in testa al passo: icona, titolo e spiegazione. */
    private fun heroCard(s: Step): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(context, 20), dp(context, 20), dp(context, 20), dp(context, 20))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF1C3D7A.toInt(), 0xFF3A1F6E.toInt(), 0xFF6A2C70.toInt())).apply {
            cornerRadius = dp(context, 24).toFloat()
        }
        addView(FrameLayout(context).apply {
            background = PhoneUi.rounded(0x33FFFFFF, dp(context, 16).toFloat())
            addView(ImageView(context).apply { setImageResource(s.icon) },
                FrameLayout.LayoutParams(dp(context, 30), dp(context, 30), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(context, 52), dp(context, 52)))
        addView(TextView(context).apply {
            text = s.title
            setTextColor(PhoneUi.TEXT)
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(context, 14), 0, dp(context, 6))
        })
        addView(TextView(context).apply {
            text = s.intro
            setTextColor(0xE6FFFFFF.toInt())
            textSize = 15f
            setLineSpacing(0f, 1.15f)
        })
    }

    /** Passi numerati da seguire a mano, con il pulsante che porta all'impostazione. */
    private fun howToCard(s: Step): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val card = PhoneUi.section(this, getString(if (step == STEPS - 1) R.string.guide_in_car else R.string.guide_how))
        card.setPadding(dp(this, 16), dp(this, 14), dp(this, 16), dp(this, 14))
        s.howTo.forEachIndexed { i, text ->
            card.addView(LinearLayout(this).apply {
                setPadding(0, if (i == 0) 0 else dp(context, 10), 0, 0)
                addView(TextView(context).apply {
                    this.text = (i + 1).toString()
                    setTextColor(PhoneUi.BG)
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    background = PhoneUi.rounded(PhoneUi.ACCENT, dp(context, 12).toFloat())
                }, LinearLayout.LayoutParams(dp(context, 24), dp(context, 24)))
                addView(TextView(context).apply {
                    this.text = text
                    setTextColor(PhoneUi.TEXT)
                    textSize = 15f
                    setPadding(dp(context, 12), dp(context, 1), 0, 0)
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            })
        }
        s.howToAction?.let { (label, action) ->
            card.addView(PhoneUi.button(this, label, primary = true) { action() },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 46)).apply {
                    topMargin = dp(this@SetupGuideActivity, 16)
                })
        }
        PhoneUi.addSection(wrap, card)
        return wrap
    }

    /** Spunta verde: la voce e' fatta. */
    private fun checkMark(): View = FrameLayout(this).apply {
        background = PhoneUi.rounded(PhoneUi.GREEN, dp(context, 15).toFloat())
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_check)
            imageTintList = ColorStateList.valueOf(PhoneUi.BG)
        }, FrameLayout.LayoutParams(dp(context, 20), dp(context, 20), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(context, 30), dp(context, 30))
    }

    companion object {
        private const val STEPS = 6
        private const val PROFILE_STEP = 2
        private const val STATE_STEP = "step"
        private const val PREFS = "setup_guide"
        private const val KEY_DONE = "done"
        private const val KEY_FIRST = "first_run"

        internal fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        fun done(context: Context) = prefs(context).getBoolean(KEY_DONE, false)

        fun setDone(context: Context, done: Boolean) {
            prefs(context).edit().putBoolean(KEY_DONE, done).apply { if (done) remove(KEY_FIRST) else putBoolean(KEY_FIRST, true) }.apply()
        }

        /** Installazione nuova con la guida ancora da finire: i profili si applicano senza chiedere. */
        fun firstRun(context: Context) = prefs(context).getBoolean(KEY_FIRST, false)

        /**
         * true se la guida va aperta da sola: prima apertura dell'app. Chi aveva gia' usato
         * l'app prima della guida (altre impostazioni salvate) non la vede: si segna fatta.
         */
        fun shouldShow(context: Context): Boolean {
            if (done(context)) return false
            val others = File(context.applicationInfo.dataDir, "shared_prefs").list()
                ?.filter { it != "$PREFS.xml" }.orEmpty()
            if (others.isNotEmpty()) {
                setDone(context, true)
                return false
            }
            prefs(context).edit().putBoolean(KEY_FIRST, true).apply()
            return true
        }
    }
}
