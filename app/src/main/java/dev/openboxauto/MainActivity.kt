package dev.openboxauto

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.car.app.connection.CarConnection
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.car.PhoneDashboardActivity

/**
 * Schermata principale sul telefono: stato del collegamento, scorciatoie (dashboard del
 * telefono, sfondo e tema) e la configurazione raggruppata per argomento. Il registro degli
 * eventi, che serve per capire cosa succede in auto, sta in fondo e si apre a richiesta.
 */
class MainActivity : ComponentActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var page: LinearLayout
    private lateinit var carPill: TextView
    private lateinit var shizukuPill: TextView
    private lateinit var shizukuButton: TextView
    private lateinit var logView: TextView
    private var dockRow: PhoneUi.Row? = null
    private var shizukuRow: PhoneUi.Row? = null
    private var autoStartRow: PhoneUi.Row? = null
    private var carConnected = false

    /** Scheda "Da sistemare": solo cio' che manca; sparisce quando e' tutto pronto. */
    private val todo by lazy { LinearLayout(this).apply { orientation = LinearLayout.VERTICAL } }
    private var todoKey = ""

    private class Todo(val key: String, val icon: Int, val title: String, val why: String, val fix: () -> Unit)

    private fun missing(): List<Todo> {
        val out = mutableListOf<Todo>()
        fun granted(p: String) = checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (ShizukuBridge.service == null) out += Todo("shizuku", R.drawable.ic_link, "Collega Shizuku",
            "Serve per mostrare le app vere sull'auto") { ShizukuBridge.requestPermission() }
        if (!granted(android.Manifest.permission.ACCESS_FINE_LOCATION)) out += Todo("pos", R.drawable.ic_car,
            "Consenti la posizione", "Meteo, velocita' e video in movimento") {
            requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION,
                android.Manifest.permission.ACCESS_COARSE_LOCATION), 2)
        }
        if (!granted(android.Manifest.permission.RECORD_AUDIO)) out += Todo("mic", R.drawable.ic_mic,
            "Consenti il microfono", "Comandi vocali dall'auto") {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 3)
        }
        val calendarOn = WidgetPrefs.enabledIds(this, false).contains("calendar") ||
            WidgetPrefs.enabledIds(this, true).contains("calendar")
        if (calendarOn && !granted(android.Manifest.permission.READ_CALENDAR)) out += Todo("cal", R.drawable.ic_event,
            "Consenti il calendario", "Prossimi impegni nella scheda Agenda") {
            requestPermissions(arrayOf(android.Manifest.permission.READ_CALENDAR), 4)
        }
        if (!MediaListener.isEnabled(this)) out += Todo("music", R.drawable.ic_music,
            "Attiva la musica", "Titolo e comandi nella scheda Musica (accesso alle notifiche)") {
            startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        // Solo build di debug: `am start ... --ez debug_todo true` mostra la scheda anche se e' tutto a posto.
        if (BuildConfig.DEBUG && out.isEmpty() && intent.getBooleanExtra("debug_todo", false)) {
            out += Todo("d1", R.drawable.ic_link, "Collega Shizuku", "Serve per mostrare le app vere sull'auto") {}
            out += Todo("d2", R.drawable.ic_music, "Attiva la musica", "Titolo e comandi nella scheda Musica (accesso alle notifiche)") {}
        }
        return out
    }

    private fun refreshTodo() {
        val items = missing()
        val key = items.joinToString(",") { it.key }
        if (key == todoKey && todo.childCount > 0 == items.isNotEmpty()) return
        todoKey = key
        todo.removeAllViews()
        if (items.isEmpty()) return
        val card = PhoneUi.section(this, "Da sistemare · ${items.size}")
        items.forEach { t ->
            PhoneUi.row(card, t.icon, PhoneUi.AMBER, t.title, t.why,
                PhoneUi.button(this, "Sistema", primary = true) { t.fix() }.apply {
                    textSize = 13f
                    setPadding(dp(this@MainActivity, 14), dp(this@MainActivity, 8), dp(this@MainActivity, 14), dp(this@MainActivity, 8))
                }) { t.fix() }
        }
        PhoneUi.addSection(todo, card)
    }

    private val refresh = object : Runnable {
        override fun run() {
            val ready = ShizukuBridge.service != null
            PhoneUi.setPill(shizukuPill, if (ready) "Shizuku pronto" else "Shizuku spento", ready)
            shizukuButton.visibility = View.GONE // ci pensa la scheda "Da sistemare"
            shizukuRow?.subtitle?.text = ShizukuBridge.status()
            dockRow?.subtitle?.text = dockLabel()
            if (logView.visibility == View.VISIBLE) logView.text = Diag.text()
            refreshTodo()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        debugExtras(intent)
        askFavoritesIfRequested(intent)
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 16), dp(this@MainActivity, 12), dp(this@MainActivity, 16), dp(this@MainActivity, 32))
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            isVerticalScrollBarEnabled = false
            setBackgroundColor(PhoneUi.BG)
            addView(page)
        })
        build()

        // Microfono: comandi vocali. Posizione: meteo, velocita' e movimento.
        val missing = listOf(
            android.Manifest.permission.RECORD_AUDIO,
            android.Manifest.permission.ACCESS_FINE_LOCATION,
            android.Manifest.permission.ACCESS_COARSE_LOCATION,
        ).filter { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)

        CarConnection(this).type.observe(this) { type ->
            val label = when (type) {
                CarConnection.CONNECTION_TYPE_PROJECTION -> "Auto collegata"
                CarConnection.CONNECTION_TYPE_NATIVE -> "Automotive"
                else -> "Auto non collegata"
            }
            carConnected = type == CarConnection.CONNECTION_TYPE_PROJECTION || type == CarConnection.CONNECTION_TYPE_NATIVE
            PhoneUi.setPill(carPill, label, carConnected)
            Diag.log("Collegamento auto: $label")
        }
    }

    private fun build() {
        page.removeAllViews()
        page.addView(hero())
        page.addView(todo)
        page.addView(tiles(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 116)).apply {
            topMargin = dp(this@MainActivity, 14)
        })

        // ---- auto ----
        val car = PhoneUi.section(this, "Schermo dell'auto")
        PhoneUi.row(car, R.drawable.ic_widgets, PhoneUi.BLUE, "Widget dell'auto",
            "Schede e widget Android, ordine e misure") {
            startActivity(Intent(this, WidgetCenterActivity::class.java))
        }
        lateinit var clockRow: PhoneUi.Row
        clockRow = PhoneUi.row(car, R.drawable.ic_clock, PhoneUi.BLUE, "Orologio",
            dev.openboxauto.car.ClockStyle.label(this)) { chooseClock(clockRow) }
        PhoneUi.switchRow(car, R.drawable.ic_dashboard, PhoneUi.GREEN, "Parti dai widget",
            "In auto si parte dalla griglia delle app", WidgetPrefs.startWithWidgets(this),
            subtitleOn = "In auto si parte dalle schede; la griglia e' a un tocco (App)") {
            WidgetPrefs.setStartWithWidgets(this, it)
        }
        PhoneUi.row(car, R.drawable.ic_star, PhoneUi.AMBER, "App preferite",
            "In cima alla griglia delle app e nella scheda Preferiti") { chooseFavorites() }
        autoStartRow = PhoneUi.row(car, R.drawable.ic_play, PhoneUi.CORAL, "Avvio automatico",
            AutoStartPrefs.describe(this)) {
            AutoStartDialog.show(this) { autoStartRow?.subtitle?.text = AutoStartPrefs.describe(this) }
        }
        val zoomRow = PhoneUi.row(car, R.drawable.ic_zoom, PhoneUi.LAVENDER, "Zoom delle app",
            ZoomPrefs.label(ZoomPrefs.percent(this)))
        zoomRow.view.isClickable = true
        zoomRow.view.setOnClickListener { chooseZoom(zoomRow) }
        dockRow = PhoneUi.row(car, R.drawable.ic_pin, PhoneUi.PINK, "Menu di destra", dockLabel()) { chooseDock() }
        if (DrivingPrefs.SWITCH_AVAILABLE) {
            PhoneUi.switchRow(car, R.drawable.ic_movie, PhoneUi.CORAL, "Mostra video in movimento",
                "In movimento (GPS sopra 10 km/h) le app video vengono coperte; l'audio continua",
                DrivingPrefs.videoInMotion(this),
                subtitleOn = "Le app video restano visibili anche in movimento") { DrivingPrefs.setVideoInMotion(this, it) }
        }
        PhoneUi.addSection(page, car)

        // ---- telefono ----
        val phone = PhoneUi.section(this, "Dashboard del telefono")
        PhoneUi.row(phone, R.drawable.ic_dashboard, PhoneUi.GREEN, "Apri la dashboard",
            "Le schede dell'auto anche sul telefono; ha la sua icona \"OpenBox Dashboard\"") { openDashboard() }
        PhoneUi.row(phone, R.drawable.ic_widgets, PhoneUi.BLUE, "Widget del telefono",
            "Elenco separato da quello dell'auto") {
            startActivity(Intent(this, WidgetCenterActivity::class.java).putExtra(WidgetCenterActivity.EXTRA_PHONE, true))
        }
        PhoneUi.addSection(page, phone)

        // ---- destinazioni rapide ----
        val dest = PhoneUi.section(this, "Destinazioni rapide")
        Destinations.all(this).forEach { p ->
            val icon = when (p.id) { "home" -> R.drawable.ic_home; "work" -> R.drawable.ic_car; else -> R.drawable.ic_star }
            lateinit var r: PhoneUi.Row
            r = PhoneUi.row(dest, icon, PhoneUi.GREEN, p.label, p.address.ifBlank { "Tocca per scrivere l'indirizzo" }) {
                editDestination(p.id, r)
            }
        }
        PhoneUi.addSection(page, dest)

        // ---- assistente ----
        val ai = PhoneUi.section(this, "Voce")
        val aiRow = PhoneUi.row(ai, R.drawable.ic_mic, PhoneUi.BLUE, "Assistente AI sull'auto",
            AiAssistants.describe(this, AiAssistants.selected(this)))
        aiRow.view.isClickable = true
        aiRow.view.setOnClickListener { chooseAssistant(aiRow) }
        PhoneUi.addSection(page, ai)

        // ---- telefono in auto ----
        val panel = PhoneUi.section(this, "Telefono in auto")
        PhoneUi.row(panel, R.drawable.ic_power, PhoneUi.GREY, "Spegni lo schermo del telefono",
            "Si riaccende col tasto di accensione due volte o scollegando l'auto") { PhonePanel.set(false) }
        PhoneUi.switchRow(panel, R.drawable.ic_phone, PhoneUi.GREY, "Spegnilo quando l'auto e' collegata",
            null, PhonePanel.autoOff(this)) { PhonePanel.setAutoOff(this, it) }
        PhoneUi.row(panel, R.drawable.ic_moon, PhoneUi.GREY, "Standby", "Schermo nero, app sempre attive") {
            startActivity(Intent(this, StandbyActivity::class.java))
        }
        PhoneUi.addSection(page, panel)

        // ---- diagnosi ----
        val diag = PhoneUi.section(this, "Diagnosi")
        shizukuRow = PhoneUi.row(diag, R.drawable.ic_link, PhoneUi.GREEN, "Shizuku", ShizukuBridge.status()) {
            ShizukuBridge.requestPermission()
        }
        PhoneUi.row(diag, R.drawable.ic_settings, PhoneUi.GREY, "Installazione", InstallSource.describe(this))
        logView = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(0xFFB8C0CA.toInt())
            setTextIsSelectable(true)
            setPadding(dp(this@MainActivity, 14), 0, dp(this@MainActivity, 14), dp(this@MainActivity, 14))
            visibility = View.GONE
        }
        val logRow = PhoneUi.row(diag, R.drawable.ic_list, PhoneUi.GREY, "Registro eventi", "Tocca per aprirlo")
        logRow.view.isClickable = true
        logRow.view.setOnClickListener {
            val open = logView.visibility != View.VISIBLE
            logView.visibility = if (open) View.VISIBLE else View.GONE
            logRow.subtitle.text = if (open) "Tocca per chiuderlo" else "Tocca per aprirlo"
            if (open) logView.text = Diag.text()
        }
        diag.addView(logView)
        PhoneUi.addSection(page, diag)
    }

    /** Intestazione: nome, versione, stato dell'auto e di Shizuku. */
    private fun hero(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(context, 20), dp(context, 20), dp(context, 20), dp(context, 18))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF1C3D7A.toInt(), 0xFF3A1F6E.toInt(), 0xFF6A2C70.toInt())).apply {
            cornerRadius = dp(context, 24).toFloat()
        }
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(PhoneUi.icon(context, R.drawable.ic_car, 0x33FFFFFF, 46))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(context, 14), 0, 0, 0)
                addView(TextView(context).apply {
                    text = "OpenBoxAuto"
                    setTextColor(PhoneUi.TEXT)
                    textSize = 24f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                })
                addView(TextView(context).apply {
                    text = "Versione ${BuildConfig.VERSION_NAME}"
                    setTextColor(0xCCFFFFFF.toInt())
                    textSize = 13f
                })
            })
        })
        carPill = PhoneUi.pill(context, "Auto non collegata", false)
        shizukuPill = PhoneUi.pill(context, "Shizuku…", false)
        addView(LinearLayout(context).apply {
            setPadding(0, dp(context, 16), 0, 0)
            addView(carPill)
            addView(shizukuPill, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(context, 8)
            })
        })
        shizukuButton = TextView(context).apply {
            text = "Collega Shizuku"
            setTextColor(0xFF1A1F27.toInt())
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = PhoneUi.rounded(PhoneUi.TEXT, dp(context, 22).toFloat())
            setOnClickListener { ShizukuBridge.requestPermission() }
            visibility = View.GONE
        }
        addView(shizukuButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 44)).apply {
            topMargin = dp(context, 14)
        })
    }

    /** Due riquadri grandi: dashboard del telefono e sfondo dell'auto. */
    private fun tiles(): View = LinearLayout(this).apply {
        fun tile(title: String, sub: String, icon: Int, colors: IntArray, onClick: () -> Unit) = FrameLayout(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
                cornerRadius = dp(context, 22).toFloat()
            }
            foreground = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33FFFFFF), null, PhoneUi.rounded(0xFFFFFFFF.toInt(), dp(context, 22).toFloat()))
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
            addView(ImageView(context).apply { setImageResource(icon); alpha = 0.95f },
                FrameLayout.LayoutParams(dp(context, 30), dp(context, 30), Gravity.TOP or Gravity.START))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply {
                    text = title; setTextColor(PhoneUi.TEXT); textSize = 16f; typeface = Typeface.DEFAULT_BOLD
                })
                addView(TextView(context).apply { text = sub; setTextColor(0xDDFFFFFF.toInt()); textSize = 12f })
            }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START))
            setOnClickListener { onClick() }
        }
        addView(tile("Dashboard", "sul telefono", R.drawable.ic_dashboard,
            intArrayOf(0xFF0F9B8E.toInt(), 0xFF2CB1FF.toInt())) { openDashboard() },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(context, 7) })
        addView(tile("Sfondo e tema", "dell'auto", R.drawable.ic_palette,
            intArrayOf(0xFFE84393.toInt(), 0xFFFF8A3D.toInt())) {
            startActivity(Intent(context, CarThemeActivity::class.java))
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = dp(context, 7) })
    }

    private fun openDashboard() = startActivity(Intent(this, PhoneDashboardActivity::class.java))

    private fun dockLabel() = if (DockPrefs.enabled(this)) "Sempre in vista: le app si stringono per fargli posto"
    else "A scomparsa: una linguetta che si apre col tocco"

    // ---- scelte ----

    private fun chooseDock() {
        val labels = arrayOf("A scomparsa (linguetta)", "Sempre in vista (dock)")
        AlertDialog.Builder(this)
            .setTitle("Menu di destra sull'auto")
            .setSingleChoiceItems(labels, if (DockPrefs.enabled(this)) 1 else 0) { d, which ->
                DockPrefs.set(this, which == 1)
                dockRow?.subtitle?.text = dockLabel()
                d.dismiss()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        debugExtras(intent)
        askFavoritesIfRequested(intent)
    }

    /** Dal "+" della scheda Preferiti sulla dashboard del telefono: apre subito la scelta. */
    private fun askFavoritesIfRequested(i: Intent?) {
        if (i?.getBooleanExtra(EXTRA_CHOOSE_FAVORITES, false) == true) {
            i.removeExtra(EXTRA_CHOOSE_FAVORITES)
            window.decorView.post { chooseFavorites() }
        }
    }

    companion object {
        const val EXTRA_CHOOSE_FAVORITES = "choose_favorites"
    }

    /**
     * Solo build di debug, per le prove da adb:
     *   --es debug_dest "home=Piazza del Duomo, Milano"   (vuoto dopo "=" la toglie)
     *   --es debug_widgets "calendar,nav"                 (le aggiunge ad auto e telefono)
     */
    private fun debugExtras(i: Intent?) {
        if (!BuildConfig.DEBUG || i == null) return
        i.getStringExtra("debug_dest")?.split("=", limit = 2)?.takeIf { it.size == 2 }
            ?.let { (id, addr) -> Destinations.save(this, id, null, addr) }
        i.getStringExtra("debug_clock")?.let { dev.openboxauto.car.ClockStyle.set(this, it) }
        i.getStringExtra("debug_widgets")?.split(",")?.let { add ->
            for (ph in listOf(false, true)) {
                WidgetPrefs.setEnabled(this, (WidgetPrefs.enabledIds(this, ph) + add).distinct(), ph)
            }
        }
    }

    /** Nome (solo per "Preferito") e indirizzo di una destinazione rapida; vuoto = tolta. */
    private fun editDestination(id: String, row: PhoneUi.Row) {
        val current = Destinations.all(this).first { it.id == id }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 20), dp(this@MainActivity, 8), dp(this@MainActivity, 20), 0)
        }
        val name = android.widget.EditText(this).apply {
            hint = "Nome (es. Palestra)"
            setText(current.label)
            setSingleLine()
        }
        if (id == "fav") box.addView(name)
        val address = android.widget.EditText(this).apply {
            hint = "Indirizzo, come lo cercheresti su Maps"
            setText(current.address)
            setSingleLine()
        }
        box.addView(address)
        android.app.AlertDialog.Builder(this)
            .setTitle(current.label)
            .setView(box)
            .setPositiveButton("Salva") { _, _ ->
                Destinations.save(this, id, if (id == "fav") name.text.toString() else null, address.text.toString())
                val saved = Destinations.all(this).first { it.id == id }
                row.title.text = saved.label
                row.subtitle.text = saved.address.ifBlank { "Tocca per scrivere l'indirizzo" }
                Diag.log("Destinazione ${saved.label}: ${if (saved.address.isBlank()) "tolta" else "salvata"}")
            }
            .setNeutralButton("Togli") { _, _ ->
                Destinations.save(this, id, null, "")
                row.subtitle.text = "Tocca per scrivere l'indirizzo"
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    /** Stile della scheda Ora, per l'auto e per la dashboard del telefono. */
    private fun chooseClock(row: PhoneUi.Row) {
        val styles = dev.openboxauto.car.ClockStyle.all
        val current = dev.openboxauto.car.ClockStyle.get(this)
        AlertDialog.Builder(this)
            .setTitle("Stile dell'orologio")
            .setSingleChoiceItems(styles.map { s ->
                // Nome in chiaro, spiegazione sotto piu' piccola e grigia.
                android.text.SpannableString("${s.label}\n${s.hint}").apply {
                    val from = s.label.length + 1
                    setSpan(android.text.style.ForegroundColorSpan(PhoneUi.MUTED), from, length, 0)
                    setSpan(android.text.style.RelativeSizeSpan(0.8f), from, length, 0)
                }
            }.toTypedArray<CharSequence>(),
                styles.indexOfFirst { it.id == current }.coerceAtLeast(0)) { d, which ->
                dev.openboxauto.car.ClockStyle.set(this, styles[which].id)
                Diag.log("Orologio: ${styles[which].label}")
                row.subtitle.text = styles[which].label
                d.dismiss()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun chooseZoom(row: PhoneUi.Row) {
        val choices = ZoomPrefs.choices
        AlertDialog.Builder(this)
            .setTitle("Zoom delle app sull'auto")
            .setSingleChoiceItems(choices.map { ZoomPrefs.label(it) }.toTypedArray(),
                choices.indexOf(ZoomPrefs.percent(this)).coerceAtLeast(0)) { d, which ->
                ZoomPrefs.set(this, choices[which])
                Diag.log("Zoom delle app sull'auto: ${choices[which]}%")
                row.subtitle.text = ZoomPrefs.label(choices[which])
                d.dismiss()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun chooseAssistant(row: PhoneUi.Row) {
        val choices = AiAssistants.all
        AlertDialog.Builder(this)
            .setTitle("Assistente AI sull'auto")
            .setSingleChoiceItems(choices.map { AiAssistants.describe(this, it) }.toTypedArray(),
                choices.indexOf(AiAssistants.selected(this))) { d, which ->
                AiAssistants.select(this, choices[which].id)
                row.subtitle.text = AiAssistants.describe(this, choices[which])
                d.dismiss()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    /** Scelta dei preferiti dal telefono: elenco delle app con le caselle. */
    private fun chooseFavorites() {
        val pm = packageManager
        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        )
            .filter { it.activityInfo.packageName != packageName }
            .map { "${it.activityInfo.packageName}/${it.activityInfo.name}" to it.loadLabel(pm).toString() }
            .sortedBy { it.second.lowercase() }
        val current = LauncherPrefs.favorites(this)
        val checked = BooleanArray(apps.size) { apps[it].first in current }
        AlertDialog.Builder(this)
            .setTitle("App preferite")
            .setMultiChoiceItems(apps.map { it.second }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("Salva") { _, _ ->
                // Si tiene l'ordine dei preferiti gia' scelti, i nuovi vanno in fondo.
                val chosen = apps.indices.filter { checked[it] }.map { apps[it].first }
                val ordered = current.filter { it in chosen } + chosen.filter { it !in current }
                LauncherPrefs.setFavorites(this, ordered)
                Diag.log("Preferiti dell'auto: ${ordered.size}")
            }
            .setNeutralButton("Svuota recenti") { _, _ ->
                LauncherPrefs.clearRecents(this)
                Diag.log("Recenti dell'auto svuotati")
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        autoStartRow?.subtitle?.text = AutoStartPrefs.describe(this)
        handler.post(refresh)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }
}
