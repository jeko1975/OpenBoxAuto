package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.openboxauto.car.CarWidgetHost

/**
 * Centro widget sul telefono (come il "Desktop Widget Center" di Ottocast P3): quali schede
 * mostrare sull'auto e in che ordine, nostre e widget veri di Android. Sull'auto non si puo'
 * (Android Auto non passa la pressione prolungata), quindi tutto si sceglie qui.
 *
 * Aggiunta di un widget Android: id allocato dall'host di CarWidgetHost, permesso di
 * collegamento (bindAppWidgetIdIfAllowed, altrimenti la finestra di sistema ACTION_APPWIDGET_BIND),
 * poi l'attivita' di configurazione del provider, se ne ha una. Se si annulla, l'id si libera.
 * Ogni modifica si salva subito e il cruscotto dell'auto si ridisegna da solo.
 */
class WidgetCenterActivity : Activity() {

    private lateinit var list: LinearLayout
    private lateinit var music: TextView
    /** Disposizione delle schede sull'auto (modalita', righe, colonne): solo per l'auto. */
    private var arrangement: LinearLayout? = null

    /** Widget in corso di aggiunta (fra permesso e configurazione). */
    private var pendingId = -1

    /** true: dashboard del telefono; false: schermo dell'auto. */
    private val phone by lazy { intent.getBooleanExtra(EXTRA_PHONE, false) }

    private val density get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    /** Il Bluetooth con cui riparte la radio, scelto dalle sue impostazioni. */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        dev.openboxauto.car.SettingsUi.allowed(this, requestCode, grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingId = savedInstanceState?.getInt(STATE_PENDING, -1) ?: -1
        val pad = dp(16)

        val title = TextView(this).apply {
            text = getString(if (phone) R.string.dash_wc_title_phone else R.string.dash_wc_title_car)
            textSize = 24f
            setTextColor(PhoneUi.TEXT)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val hint = TextView(this).apply {
            text = getString(if (phone) R.string.dash_wc_hint_phone else R.string.dash_wc_hint_car)
            carHint = this
            textSize = 13f
            setTextColor(PhoneUi.MUTED)
            setPadding(0, pad / 4, 0, pad)
        }
        val add = PhoneUi.button(this, getString(R.string.dash_wc_add_android)) { chooseProvider() }
        // Leggere la musica in riproduzione richiede l'accesso alle notifiche, che si concede
        // solo dalle impostazioni di sistema.
        music = PhoneUi.button(this, "", primary = false) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        val actions = LinearLayout(this).apply {
            addView(add, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
            addView(music, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
        }
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = PhoneUi.rounded(PhoneUi.SURFACE, dp(20).toFloat())
            setPadding(0, dp(4), 0, dp(4))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(title)
            addView(hint)
            addView(actions)
            if (!phone) addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = PhoneUi.rounded(PhoneUi.SURFACE, dp(20).toFloat())
                setPadding(dp(14), dp(12), dp(14), dp(14))
            }.also { arrangement = it }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
            addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(16)
            })
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(root)
        })
        removeOrphans()
    }

    override fun onResume() {
        super.onResume()
        music.text = getString(if (MediaListener.isEnabled(this)) R.string.dash_wc_music_on else R.string.dash_wc_music_off)
        refreshCar()
        LauncherPrefs.prefs(this).registerOnSharedPreferenceChangeListener(carListener)
    }

    override fun onPause() {
        LauncherPrefs.prefs(this).unregisterOnSharedPreferenceChangeListener(carListener)
        super.onPause()
    }

    // ---- schermata diversa per ogni auto ([CarScreens]) ----

    private var carHint: TextView? = null

    /** Altra auto in uso con la pagina aperta (la cambia l'OBD da solo): senza, un tocco scriverebbe le schede di prima. */
    private val carListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == Garage.KEY_CURRENT && CarScreens.on(this)) refreshCar()
    }

    private fun refreshCar() {
        if (!phone) carHint?.text = listOfNotNull(CarScreensUi.whose(this), getString(R.string.dash_wc_hint_car)).joinToString("\n")
        refresh()
        fillArrangement()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_PENDING, pendingId)
    }

    // ---- disposizione sull'auto ----

    /**
     * Modalita' (colonna che scorre o pagine da sfogliare) e quante righe e colonne di schede si
     * vedono senza scorrere. Si salva al tocco: il cruscotto dell'auto si ridisegna da solo.
     */
    private fun fillArrangement() {
        val box = arrangement ?: return
        box.removeAllViews()
        box.addView(TextView(this).apply {
            text = getString(R.string.dash_wc_arrangement)
            textSize = 16f
            setTextColor(PhoneUi.TEXT)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        val mode = WidgetPrefs.carMode(this)
        box.addView(choices(listOf(WidgetPrefs.MODE_SCROLL to getString(R.string.dash_wc_mode_scroll), WidgetPrefs.MODE_PAGES to getString(R.string.dash_wc_mode_pages)),
            mode) { m ->
            WidgetPrefs.setCarMode(this, m)
            Diag.log("Cruscotto dell'auto: modalita' ${if (m == WidgetPrefs.MODE_PAGES) "a pagine" else "a scorrimento"}")
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })
        val counts = listOf(0 to getString(R.string.dash_wc_auto)) + (1..WidgetPrefs.MAX_CELLS).map { it to "$it" }
        fun line(label: String, value: Int, onPick: (Int) -> Unit) {
            box.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(context).apply {
                    text = label
                    textSize = 14f
                    setTextColor(PhoneUi.MUTED)
                }, LinearLayout.LayoutParams(dp(72), ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(choices(counts, value, compact = true, onPick = onPick),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            })
        }
        line(getString(R.string.dash_wc_rows), WidgetPrefs.carRows(this)) { n ->
            WidgetPrefs.setCarRows(this, n)
            Diag.log("Cruscotto dell'auto: righe ${if (n == 0) "automatiche" else n}")
        }
        line(getString(R.string.dash_wc_cols), WidgetPrefs.carCols(this)) { n ->
            WidgetPrefs.setCarCols(this, n)
            Diag.log("Cruscotto dell'auto: colonne ${if (n == 0) "automatiche" else n}")
        }
        box.addView(TextView(this).apply {
            text = getString(if (mode == WidgetPrefs.MODE_PAGES) R.string.dash_wc_pages_hint else R.string.dash_wc_scroll_hint)
            textSize = 12f
            setTextColor(PhoneUi.MUTED)
            setPadding(0, dp(10), 0, 0)
        })
        box.addView(TextView(this).apply {
            text = getString(R.string.dash_wc_auto_hint)
            textSize = 12f
            setTextColor(PhoneUi.MUTED)
            setPadding(0, dp(4), 0, 0)
        })
    }

    /** Pulsanti affiancati, uno solo acceso: [onPick] salva, poi la sezione si ridisegna. */
    private fun <T> choices(items: List<Pair<T, String>>, selected: T, compact: Boolean = false, onPick: (T) -> Unit) =
        LinearLayout(this).apply {
            items.forEachIndexed { i, (value, label) ->
                addView(PhoneUi.button(context, label, primary = value == selected) {
                    if (value != selected) { onPick(value); fillArrangement() }
                }.apply {
                    textSize = if (compact) 14f else 13f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(6), dp(10), dp(6), dp(10))
                    // «Auto» accanto alle cifre: un po' piu' largo, se no esce «Au…».
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, if (label.length > 1 && compact) 1.6f else 1f).apply {
                    if (i > 0) marginStart = dp(6)
                })
            }
        }

    // ---- elenco ----

    private fun refresh() {
        list.removeAllViews()
        val items = WidgetPrefs.layout(this, phone)
        items.forEachIndexed { i, (key, on) -> list.addView(row(items, i, key, on)) }
    }

    private fun row(items: List<Pair<String, Boolean>>, index: Int, key: String, on: Boolean): View {
        val appWidgetId = WidgetPrefs.androidId(key)
        val info = appWidgetId?.let { CarWidgetHost.info(this, it) }
        val label = when {
            appWidgetId == null -> WidgetPrefs.all.firstOrNull { it.id == key }?.label ?: key
            info == null -> getString(R.string.dash_wc_unavailable)
            else -> CarWidgetHost.describe(this, info)
        }

        val line = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(12), dp(8))
            minimumHeight = dp(60)
        }
        val iconView: View = if (info != null) ImageView(this).apply {
            setImageDrawable(runCatching { info.loadIcon(this@WidgetCenterActivity, resources.displayMetrics.densityDpi) }.getOrNull())
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
        } else PhoneUi.icon(this, icon(key), color(key))
        line.addView(iconView)
        val check = CheckBox(this).apply {
            text = label
            isChecked = on
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(if (on) PhoneUi.TEXT else PhoneUi.MUTED)
            textSize = 15f
            setOnCheckedChangeListener { _, checked ->
                WidgetPrefs.setLayout(this@WidgetCenterActivity,
                    items.mapIndexed { i, it -> if (i == index) it.first to checked else it }, phone)
                refresh()
            }
        }
        line.addView(check, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
        // ⚙ se la scheda ha impostazioni (per l'auto e' l'unico modo: niente pressione prolungata).
        if (CardSettings.settingsLabel(this, key) != null) {
            line.addView(PhoneUi.roundButton(this, "⚙", true) { CardSettings.open(this, key) { refresh() } })
        }
        line.addView(PhoneUi.roundButton(this, "↑", index > 0) { move(items, index, -1) })
        line.addView(PhoneUi.roundButton(this, "↓", index < items.size - 1) { move(items, index, 1) })
        if (index > 0) list.addView(View(this).apply { setBackgroundColor(PhoneUi.DIVIDER) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { marginStart = dp(66) })

        if (appWidgetId == null) return line
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(4))
            addView(line)
        }
        val tools = LinearLayout(this).apply {
            gravity = Gravity.END
            setPadding(0, 0, dp(12), dp(6))
            if (info != null) {
                val size = WidgetPrefs.androidSize(this@WidgetCenterActivity, appWidgetId)
                addView(small(getString(R.string.dash_wc_size, WidgetPrefs.sizeLabel(size)), true) {
                    val next = WidgetPrefs.sizes[(WidgetPrefs.sizes.indexOf(size) + 1) % WidgetPrefs.sizes.size]
                    WidgetPrefs.setAndroidSize(this@WidgetCenterActivity, appWidgetId, next)
                    refresh()
                })
            }
            addView(small(getString(R.string.dash_wc_remove), true) { remove(appWidgetId, label) })
        }
        box.addView(tools)
        return box
    }

    private fun small(text: String, enabled: Boolean, onClick: () -> Unit) =
        PhoneUi.button(this, text, primary = false) { if (enabled) onClick() }.apply {
            textSize = 13f
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8)
            }
        }

    private fun move(items: List<Pair<String, Boolean>>, index: Int, delta: Int) {
        val to = index + delta
        if (to !in items.indices) return
        val copy = items.toMutableList()
        copy[index] = items[to]
        copy[to] = items[index]
        WidgetPrefs.setLayout(this, copy, phone)
        refresh()
    }

    private fun remove(appWidgetId: Int, label: String) {
        AlertDialog.Builder(this)
            .setTitle(R.string.dash_wc_remove_title)
            .setMessage(label)
            .setPositiveButton(R.string.dash_wc_remove) { _, _ ->
                WidgetPrefs.removeAndroid(this, appWidgetId, phone)
                // La schermata di un'altra auto puo' avere lo stesso widget: allora il suo id resta.
                if (appWidgetId !in WidgetPrefs.allAndroidIds(this)) runCatching { CarWidgetHost.host(this).deleteAppWidgetId(appWidgetId) }
                Diag.log("Widget Android rimosso: $label")
                refresh()
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    /** Id dell'host rimasti senza voce (aggiunta interrotta a meta'): si liberano. */
    private fun removeOrphans() {
        val host = CarWidgetHost.host(this)
        val known = WidgetPrefs.allAndroidIds(this) // anche quelli dell'altra dashboard
        val ids = runCatching { host.appWidgetIds }.getOrNull() ?: return
        ids.filter { it !in known && it != pendingId }.forEach {
            runCatching { host.deleteAppWidgetId(it) }
        }
    }

    // ---- aggiunta di un widget Android ----

    private fun chooseProvider() {
        val manager = CarWidgetHost.manager(this)
        val providers = runCatching { manager.installedProviders }.getOrNull().orEmpty()
            .map { it to CarWidgetHost.describe(this, it) }
            .sortedBy { it.second.substringAfter(" · ").lowercase() + " " + it.second.lowercase() }
        if (providers.isEmpty()) {
            Toast.makeText(this, getString(R.string.dash_wc_no_widgets), Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.dash_wc_choose)
            .setAdapter(ProviderAdapter(providers)) { _, which -> bind(providers[which].first) }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    /** Elenco dei provider con l'anteprima (o l'icona), il nome e la misura sulla home. */
    private inner class ProviderAdapter(
        private val items: List<Pair<AppWidgetProviderInfo, String>>,
    ) : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val (info, label) = items[position]
            val ctx = this@WidgetCenterActivity
            val dpi = resources.displayMetrics.densityDpi
            val preview = runCatching { info.loadPreviewImage(ctx, dpi) }.getOrNull()
                ?: runCatching { info.loadIcon(ctx, dpi) }.getOrNull()
            val (w, h) = CarWidgetHost.minSizeDp(info)
            return LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(8), dp(16), dp(8))
                addView(ImageView(ctx).apply {
                    setImageDrawable(preview)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }, LinearLayout.LayoutParams(dp(96), dp(64)))
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), 0, 0, 0)
                    addView(TextView(ctx).apply {
                        text = label.substringBefore(" · ")
                        textSize = 16f
                        typeface = Typeface.DEFAULT_BOLD
                    })
                    addView(TextView(ctx).apply {
                        text = listOf(label.substringAfter(" · ", ""), "${w}×${h} dp")
                            .filter { it.isNotEmpty() }.joinToString(" · ")
                        textSize = 13f
                    })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        }
    }

    private fun bind(info: AppWidgetProviderInfo) {
        val host = CarWidgetHost.host(this)
        val id = runCatching { host.allocateAppWidgetId() }
            .onFailure { Diag.error("allocazione del widget", it) }.getOrNull() ?: return
        pendingId = id
        val allowed = runCatching {
            CarWidgetHost.manager(this).bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null)
        }.getOrDefault(false)
        if (allowed) {
            configure(id)
            return
        }
        // Prima volta: Android chiede all'utente il permesso di creare widget ("Consenti sempre").
        val ask = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
        runCatching { startActivityForResult(ask, REQ_BIND) }.onFailure {
            Diag.error("permesso dei widget", it)
            discard(id)
        }
    }

    private fun configure(id: Int) {
        val info = CarWidgetHost.info(this, id)
        if (info?.configure == null) {
            added(id)
            return
        }
        runCatching {
            CarWidgetHost.host(this).startAppWidgetConfigureActivityForResult(this, id, 0, REQ_CONFIGURE, null)
        }.onFailure {
            // Configurazione non avviabile (attivita' non esportata...): il widget si tiene lo stesso.
            Diag.error("configurazione del widget", it)
            added(id)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == CardSettings.REQ_RECONFIGURE) { refresh(); return } // widget gia' presente
        if (requestCode != REQ_BIND && requestCode != REQ_CONFIGURE) return
        val id = pendingId.takeIf { it != -1 }
            ?: data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)?.takeIf { it != -1 }
            ?: return
        when {
            resultCode != RESULT_OK -> discard(id)
            requestCode == REQ_BIND -> configure(id)
            else -> added(id)
        }
    }

    private fun added(id: Int) {
        pendingId = -1
        WidgetPrefs.addAndroid(this, id, phone)
        val info = CarWidgetHost.info(this, id)
        Diag.log("Widget Android aggiunto: ${info?.let { CarWidgetHost.describe(this, it) } ?: id}")
        refresh()
    }

    private fun discard(id: Int) {
        pendingId = -1
        runCatching { CarWidgetHost.host(this).deleteAppWidgetId(id) }
        Toast.makeText(this, getString(R.string.dash_wc_not_added), Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val REQ_BIND = 1
        private const val REQ_CONFIGURE = 2
        private const val STATE_PENDING = "pending_widget"
        const val EXTRA_PHONE = "phone"
        const val CAL_COLOR = 0xFF6FD3FF.toInt()
        const val NAV_COLOR = 0xFF7DF07D.toInt()
        /** Scheda «Navigazione» (manovra di Maps): verde acqua, distinta dalle Destinazioni. */
        const val NAVINFO_COLOR = 0xFF3DDBB4.toInt()
        /** Scheda «Parcheggio»: arancio. */
        const val PARK_COLOR = 0xFFFFA94D.toInt()
        /** Scheda «Viaggio»: verde lime. */
        const val TRIP_COLOR = 0xFFD4E157.toInt()

        fun icon(id: String) = ICONS[id] ?: R.drawable.ic_widgets
        fun color(id: String) = COLORS[id] ?: PhoneUi.GREY

        /** Icone e colori delle nostre schede, come i titoli sull'auto. */
        private val ICONS = mapOf(
            "clock" to R.drawable.ic_clock, "weather" to R.drawable.ic_cloud, "media" to R.drawable.ic_music,
            "speed" to R.drawable.ic_speed, "trip" to R.drawable.ic_trip, "favorites" to R.drawable.ic_star, "phone" to R.drawable.ic_battery,
            "calendar" to R.drawable.ic_event, "nav" to R.drawable.ic_navigation,
            "navinfo" to R.drawable.ic_turn, "parking" to R.drawable.ic_parking,
            "obd" to R.drawable.ic_obd,
            "fuel" to R.drawable.ic_fuel,
            "stations" to R.drawable.ic_station,
            "radio" to R.drawable.ic_radio,
            WidgetPrefs.SMART_HOME to R.drawable.ic_smart_home,
            WidgetPrefs.CALLS to R.drawable.ic_call,
            "status" to R.drawable.ic_list,
        )
        private val COLORS = mapOf(
            "clock" to 0xFF7FB2FF.toInt(), "weather" to 0xFFFFC857.toInt(), "media" to 0xFF5EE0A0.toInt(),
            "speed" to 0xFFFF7A6B.toInt(), "trip" to TRIP_COLOR, "favorites" to 0xFFFF9BD2.toInt(), "phone" to 0xFFB59CFF.toInt(),
            "calendar" to CAL_COLOR, "nav" to NAV_COLOR,
            "navinfo" to NAVINFO_COLOR, "parking" to PARK_COLOR,
            "obd" to dev.openboxauto.obd.ObdUi.ACCENT,
            "fuel" to dev.openboxauto.car.FuelStyle.ACCENT,
            "stations" to dev.openboxauto.car.FuelStopsCard.ACCENT,
            "radio" to dev.openboxauto.car.RadioCard.ACCENT,
            WidgetPrefs.SMART_HOME to dev.openboxauto.smarthome.SmartHomeUi.ACCENT,
            WidgetPrefs.CALLS to dev.openboxauto.calls.CallsUi.ACCENT,
            "status" to 0xFF4FA3FF.toInt(),
        )
    }
}
