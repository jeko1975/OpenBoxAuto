package dev.openboxauto.car

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.openboxauto.AiAssistants
import dev.openboxauto.Diag
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.ServiceBridge

/**
 * Launcher sullo schermo dell'auto, in tre sezioni: Preferiti, Recenti, Tutte le app.
 * Il servizio lo avvia sul display del riquadro; toccando un'app, la chiede al servizio,
 * che la avvia sullo stesso display (un'app normale non potrebbe avviarne altre li').
 *
 * Android Auto passa solo tocchi singoli (niente pressione prolungata), quindi i preferiti si
 * modificano con il pulsante «★ Preferiti» (in basso): finche' e' attivo, toccare un'app la
 * aggiunge o la toglie. Si possono scegliere anche dall'app sul telefono.
 */
open class CarLauncherActivity : Activity() {

    private class App(val component: String, val label: String, val icon: Drawable, val cat: AppCategories.Cat)

    /** Filtro scelto con le pastiglie in alto (Tutte = preferiti, recenti e tutte le app). */
    private var filter = AppCategories.Cat.ALL
    private lateinit var chips: LinearLayout

    private lateinit var apps: List<App>
    private lateinit var byComponent: Map<String, App>
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var editButton: TextView
    private var editing = false

    private val density get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    // Scorrendo verso destra si torna ai widget (solo se sono la schermata iniziale).
    private val swipe by lazy {
        PaneSwipe(dp(CarDashboardActivity.SWIPE_DP).toFloat(), onRight = {
            if (dev.openboxauto.WidgetPrefs.startWithWidgets(this)) {
                Diag.log("Scorrimento sulla griglia: widget")
                openWidgets()
            }
        })
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        swipe.onTouch(ev)
        return super.dispatchTouchEvent(ev)
    }

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        // Una volta sola anche se le chiavi cambiate sono tante (altra auto in uso, CarScreens).
        content.removeCallbacks(rebuildSoon)
        content.post(rebuildSoon)
    }
    private val rebuildSoon = Runnable { rebuild() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadApps()

        editButton = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(14), 0)
            setOnClickListener {
                editing = !editing
                rebuild()
            }
        }
        // Filtri per categoria, in una fila che scorre di lato.
        chips = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(4))
        }
        val chipsScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(4))
        }
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(content)
        }
        // Una sola barra, in basso: categorie (scorrono di lato) e «Modifica preferiti».
        // In alto la fascia non riceve tocchi per qualche secondo dopo ogni tocco, mentre
        // Android Auto mostra il suo pulsante; i widget si aprono da quel pulsante o dalla
        // linguetta, quindi qui non serve piu' «Widget».
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), dp(12), dp(8))
            addView(chipsScroll, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(editButton, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)).apply { marginStart = dp(4) })
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF101418.toInt())
            addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(bar)
        }
        setContentView(root)
        CarTheme.applyBackground(root)
        editing = intent.getBooleanExtra(EXTRA_EDIT, false)
        rebuild()
        Diag.log("Launcher auto sul display ${display?.displayId}: ${apps.size} app")
    }

    /** Gia' aperta (singleTask): "+" della scheda Preferiti la mette in modifica. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_EDIT, false)) {
            editing = true
            filter = AppCategories.Cat.ALL
            scroll.scrollTo(0, 0)
            rebuild()
        }
    }

    override fun onResume() {
        super.onResume()
        CarPaneState.set(CarPaneState.displayIdOf(this), CarPaneState.Shown.APPS)
        LauncherPrefs.prefs(this).registerOnSharedPreferenceChangeListener(prefsListener)
        rebuild()
    }

    override fun onPause() {
        CarPaneState.set(CarPaneState.displayIdOf(this), CarPaneState.Shown.OTHER)
        LauncherPrefs.prefs(this).unregisterOnSharedPreferenceChangeListener(prefsListener)
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Il display e' stato ridimensionato (barra spostata): si ricalcolano le colonne.
        rebuild()
    }

    private fun loadApps() {
        val pm = packageManager
        apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        )
            .filter { it.activityInfo.packageName != packageName }
            .map {
                App(
                    "${it.activityInfo.packageName}/${it.activityInfo.name}",
                    it.loadLabel(pm).toString(),
                    it.loadIcon(pm),
                    AppCategories.of(pm, it.activityInfo.packageName),
                )
            }
            .plus(App(CarMirrorActivity.COMPONENT, getString(R.string.mirror_app), getDrawable(R.drawable.ic_app_mirror)!!,
                AppCategories.Cat.VIDEO))
            .plus(App(CarRadioActivity.COMPONENT, getString(R.string.radio_name), getDrawable(R.drawable.ic_app_radio)!!,
                AppCategories.Cat.MUSIC))
            .sortedBy { it.label.lowercase() }
        byComponent = apps.associateBy { it.component }
    }

    // ---- costruzione delle sezioni ----

    private fun rebuild() {
        if (!::content.isInitialized) return
        editButton.text = getString(if (editing) R.string.car_launcher_done else R.string.car_launcher_favorites_button)
        editButton.background = GradientDrawable().apply {
            setColor(if (editing) 0xFF3D8BFF.toInt() else 0xFF2A2F36.toInt())
            cornerRadius = dp(18).toFloat()
        }

        val columns = (resources.configuration.screenWidthDp - 16) / CELL_DP
        val cols = columns.coerceAtLeast(2)
        // Si resta dove si era (toccando i preferiti la lista si ricostruisce).
        val keepY = scroll.scrollY
        scroll.post { scroll.scrollTo(0, keepY) }
        content.removeAllViews()
        panel = null
        buildChips()

        if (filter != AppCategories.Cat.ALL && !editing) {
            val list = apps.filter { it.cat == filter }
            section(filter.label, CAT_COLORS[filter] ?: DEFAULT_SECTION_COLOR)
            if (list.isEmpty()) hint(getString(R.string.car_launcher_empty_category)) else grid(list, cols)
            return
        }

        val favorites = LauncherPrefs.favorites(this).mapNotNull { byComponent[it] }
        val recents = LauncherPrefs.recents(this).mapNotNull { byComponent[it] }
            .filter { it !in favorites }.take(cols)

        section(getString(R.string.car_launcher_section_favorites), FAVORITES_COLOR)
        if (favorites.isEmpty()) {
            hint(getString(if (editing) R.string.car_launcher_hint_add else R.string.car_launcher_hint_none))
        } else {
            grid(favorites, cols)
            if (editing) hint(getString(R.string.car_launcher_hint_toggle))
        }

        if (recents.isNotEmpty() && !editing) {
            section(getString(R.string.car_launcher_section_recents), RECENTS_COLOR)
            grid(recents, cols)
        }

        section(getString(R.string.car_launcher_section_all), ALL_APPS_COLOR)
        grid(apps, cols)
    }

    /** Pastiglie delle categorie che hanno almeno un'app; quella scelta e' azzurra. */
    private fun buildChips() {
        chips.removeAllViews()
        val present = apps.map { it.cat }.toSet()
        AppCategories.Cat.values().filter { it == AppCategories.Cat.ALL || it in present }.forEach { cat ->
            val selected = cat == filter && !editing
            chips.addView(TextView(this).apply {
                text = if (cat == AppCategories.Cat.ALL) cat.label else "${cat.label} · ${apps.count { it.cat == cat }}"
                setTextColor(if (selected) 0xFF0B0E12.toInt() else Color.WHITE)
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(14), 0, dp(14), 0)
                background = GradientDrawable().apply {
                    setColor(if (selected) 0xFF4FA3FF.toInt() else 0xCC2A2F36.toInt())
                    cornerRadius = dp(16).toFloat()
                }
                setOnClickListener {
                    filter = cat
                    editing = false
                    scroll.scrollTo(0, 0)
                    rebuild()
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)).apply { marginEnd = dp(8) })
        }
    }

    /** Ombra scura sotto il testo: si legge anche sugli sfondi chiari e colorati. */
    private fun readable(t: TextView) = t.setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), 0xE6000000.toInt())

    /** Riquadro della sezione in corso: titolo, suggerimenti e griglia ci finiscono dentro. */
    private var panel: LinearLayout? = null

    /** Nuova sezione in un riquadro scuro arrotondato, titolo come quelli delle schede. */
    private fun section(title: String, color: Int) {
        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(8), dp(6), dp(6))
            background = GradientDrawable().apply { setColor(0xD9161B22.toInt()); cornerRadius = dp(18).toFloat() }
        }
        content.addView(p, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        panel = p
        p.addView(TextView(this).apply {
            text = title.uppercase()
            setTextColor(CarTheme.titleColor(context, color))
            textSize = 11f
            letterSpacing = 0.12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(8), 0, 0, dp(4))
        })
    }

    private fun target(): LinearLayout = panel ?: content

    private fun hint(text: String) {
        target().addView(TextView(this).apply {
            this.text = text
            setTextColor(0xFFB8C0CA.toInt())
            readable(this)
            textSize = 13f
            setPadding(dp(8), dp(2), dp(8), dp(6))
        })
    }

    private fun grid(list: List<App>, cols: Int) {
        list.chunked(cols).forEach { rowApps ->
            val row = LinearLayout(this)
            rowApps.forEach { row.addView(cell(it), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)) }
            repeat(cols - rowApps.size) {
                row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            }
            target().addView(row)
        }
    }

    private fun cell(app: App): View {
        val favorite = editing && LauncherPrefs.isFavorite(this, app.component)
        val iconBox = FrameLayout(this).apply {
            addView(ImageView(context).apply { setImageDrawable(app.icon) },
                FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER))
            if (favorite) {
                addView(TextView(context).apply {
                    text = "★"
                    setTextColor(0xFFFFC83D.toInt())
                    textSize = 18f
                }, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.END))
            }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(6), 0, dp(6))
            alpha = if (editing && !favorite) 0.75f else 1f
            // Riscontro del tocco: alone tondo chiaro.
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33FFFFFF), null,
                GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(16).toFloat() })
            addView(iconBox, LinearLayout.LayoutParams(dp(64), dp(56)))
            addView(TextView(context).apply {
                text = app.label
                setTextColor(Color.WHITE)
                readable(this)
                textSize = 13f
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            setOnClickListener { onApp(app) }
        }
    }

    private fun onApp(app: App) {
        if (editing) {
            val now = LauncherPrefs.toggleFavorite(this, app.component)
            Diag.log("${app.label} ${if (now) "aggiunta ai" else "tolta dai"} preferiti")
            return
        }
        open(app.component)
    }

    private fun open(component: String) {
        val service = ServiceBridge.service
        val displayId = display?.displayId ?: return
        if (service == null) {
            Diag.log("Servizio non pronto: non posso aprire $component")
            return
        }
        LauncherPrefs.addRecent(this, component)
        dev.openboxauto.AutoStartPrefs.recordLaunch(this, if (this is CarLauncherActivity2) 1 else 0, component)
        val target = CarMirrorActivity.forPane(component, if (this is CarLauncherActivity2) 1 else 0)
        Thread {
            val out = runCatching { service.launch(displayId, target) }
                .getOrElse { "errore: ${it.message}" }
            Diag.log("Apro $component su $displayId: $out")
        }.start()
    }

    /**
     * La griglia e' (o sostituisce) la schermata iniziale del riquadro: "Indietro" non deve
     * chiuderla, altrimenti l'auto resta con l'ultima immagine ferma. Se si parte dai widget,
     * Indietro torna ai widget; altrimenti non fa nulla, come sulla home del telefono.
     */
    @Deprecated("Activity.onBackPressed")
    override fun onBackPressed() {
        if (dev.openboxauto.WidgetPrefs.startWithWidgets(this)) openWidgets()
        else Diag.log("Indietro sulla griglia: resta sulla schermata iniziale")
    }

    /** Passa ai widget dello stesso riquadro (non entra nei recenti). */
    private fun openWidgets() {
        val service = ServiceBridge.service ?: return
        val displayId = display?.displayId ?: return
        val comp = CarDashboardActivity.component(if (this is CarLauncherActivity2) 1 else 0)
        Thread { runCatching { service.launch(displayId, comp) } }.start()
    }

    companion object {
        /** Larghezza di una cella della griglia, in dp. */
        private const val CELL_DP = 96

        /** Colori dei titoli delle sezioni (come le schede: Preferiti rosa, ecc.). Per sezione, non per testo. */
        private val FAVORITES_COLOR = 0xFFFF9BD2.toInt()
        private val RECENTS_COLOR = 0xFF7FB2FF.toInt()
        private val ALL_APPS_COLOR = 0xFF4FD6E0.toInt()
        private val DEFAULT_SECTION_COLOR = 0xFFDDE3EA.toInt()
        private val CAT_COLORS = mapOf(
            AppCategories.Cat.NAV to 0xFF7DF07D.toInt(), AppCategories.Cat.MUSIC to 0xFF5EE0A0.toInt(),
            AppCategories.Cat.VIDEO to 0xFFFF7A6B.toInt(), AppCategories.Cat.CHAT to 0xFF6FD3FF.toInt(),
            AppCategories.Cat.OTHER to 0xFFB59CFF.toInt(),
        )

        /** Extra booleano: aprire la griglia gia' in modifica dei preferiti. */
        const val EXTRA_EDIT = "edit_favorites"

        /** Un launcher per riquadro: task separati, cosi' ognuno resta sul proprio display. */
        fun component(pane: Int): String =
            if (pane == 0) "dev.openboxauto/.car.CarLauncherActivity"
            else "dev.openboxauto/.car.CarLauncherActivity2"

        /** Apre l'assistente AI scelto sul display indicato. */
        fun openAssistant(context: Context, displayId: Int) {
            val service = ServiceBridge.service
            if (service == null) {
                Diag.log("Servizio non pronto: non posso aprire l'assistente")
                return
            }
            val args = AiAssistants.amArgs(context)
            Thread {
                val out = runCatching { service.start(displayId, args) }
                    .getOrElse { "errore: ${it.message}" }
                Diag.log("Assistente su $displayId: $out")
            }.start()
        }
    }
}

/** Launcher del secondo riquadro: stesse sezioni, task e affinita' diversi. */
class CarLauncherActivity2 : CarLauncherActivity()
