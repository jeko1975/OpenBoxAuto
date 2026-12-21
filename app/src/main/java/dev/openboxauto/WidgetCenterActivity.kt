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
    private lateinit var music: Button

    /** Widget in corso di aggiunta (fra permesso e configurazione). */
    private var pendingId = -1

    private val density get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingId = savedInstanceState?.getInt(STATE_PENDING, -1) ?: -1
        val pad = dp(16)

        val title = TextView(this).apply {
            text = "Widget dell'auto"
            textSize = 22f
        }
        val hint = TextView(this).apply {
            text = "Casella = scheda visibile sull'auto. Le frecce cambiano l'ordine. " +
                "I widget Android si toccano sull'auto come sul telefono."
            textSize = 13f
            setPadding(0, pad / 4, 0, pad / 2)
        }
        val add = Button(this).apply {
            text = "Aggiungi widget Android"
            setOnClickListener { chooseProvider() }
        }
        // Leggere la musica in riproduzione richiede l'accesso alle notifiche, che si concede
        // solo dalle impostazioni di sistema.
        music = Button(this).apply {
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(title)
            addView(hint)
            addView(add)
            addView(music)
            addView(list)
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(root)
        })
        removeOrphans()
    }

    override fun onResume() {
        super.onResume()
        music.text = if (MediaListener.isEnabled(this)) "Musica: attivo" else "Attiva musica"
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_PENDING, pendingId)
    }

    // ---- elenco ----

    private fun refresh() {
        list.removeAllViews()
        val items = WidgetPrefs.layout(this)
        items.forEachIndexed { i, (key, on) -> list.addView(row(items, i, key, on)) }
    }

    private fun row(items: List<Pair<String, Boolean>>, index: Int, key: String, on: Boolean): View {
        val appWidgetId = WidgetPrefs.androidId(key)
        val info = appWidgetId?.let { CarWidgetHost.info(this, it) }
        val label = when {
            appWidgetId == null -> WidgetPrefs.all.firstOrNull { it.id == key }?.label ?: key
            info == null -> "Widget Android non disponibile"
            else -> CarWidgetHost.describe(this, info)
        }

        val line = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        if (info != null) {
            line.addView(ImageView(this).apply {
                setImageDrawable(runCatching { info.loadIcon(this@WidgetCenterActivity, resources.displayMetrics.densityDpi) }.getOrNull())
            }, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(6) })
        }
        line.addView(CheckBox(this).apply {
            text = label
            isChecked = on
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setOnCheckedChangeListener { _, checked ->
                WidgetPrefs.setLayout(this@WidgetCenterActivity,
                    items.mapIndexed { i, it -> if (i == index) it.first to checked else it })
                refresh()
            }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        line.addView(small("↑", index > 0) { move(items, index, -1) })
        line.addView(small("↓", index < items.size - 1) { move(items, index, 1) })

        if (appWidgetId == null) return line
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(4))
            addView(line)
        }
        val tools = LinearLayout(this).apply {
            gravity = Gravity.END
            if (info != null) {
                val size = WidgetPrefs.androidSize(this@WidgetCenterActivity, appWidgetId)
                addView(small("Misura: ${WidgetPrefs.sizeLabel(size)}", true) {
                    val next = WidgetPrefs.sizes[(WidgetPrefs.sizes.indexOf(size) + 1) % WidgetPrefs.sizes.size]
                    WidgetPrefs.setAndroidSize(this@WidgetCenterActivity, appWidgetId, next)
                    refresh()
                })
            }
            addView(small("Rimuovi", true) { remove(appWidgetId, label) })
        }
        box.addView(tools)
        return box
    }

    private fun small(text: String, enabled: Boolean, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isEnabled = enabled
        isAllCaps = false
        minWidth = dp(44)
        minimumWidth = dp(44)
        setOnClickListener { onClick() }
    }

    private fun move(items: List<Pair<String, Boolean>>, index: Int, delta: Int) {
        val to = index + delta
        if (to !in items.indices) return
        val copy = items.toMutableList()
        copy[index] = items[to]
        copy[to] = items[index]
        WidgetPrefs.setLayout(this, copy)
        refresh()
    }

    private fun remove(appWidgetId: Int, label: String) {
        AlertDialog.Builder(this)
            .setTitle("Rimuovere il widget?")
            .setMessage(label)
            .setPositiveButton("Rimuovi") { _, _ ->
                runCatching { CarWidgetHost.host(this).deleteAppWidgetId(appWidgetId) }
                WidgetPrefs.removeAndroid(this, appWidgetId)
                Diag.log("Widget Android rimosso: $label")
                refresh()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    /** Id dell'host rimasti senza voce (aggiunta interrotta a meta'): si liberano. */
    private fun removeOrphans() {
        val host = CarWidgetHost.host(this)
        val known = WidgetPrefs.androidIds(this).toSet()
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
            Toast.makeText(this, "Nessun widget installato sul telefono", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Scegli un widget")
            .setAdapter(ProviderAdapter(providers)) { _, which -> bind(providers[which].first) }
            .setNegativeButton("Annulla", null)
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
        WidgetPrefs.addAndroid(this, id)
        val info = CarWidgetHost.info(this, id)
        Diag.log("Widget Android aggiunto: ${info?.let { CarWidgetHost.describe(this, it) } ?: id}")
        refresh()
    }

    private fun discard(id: Int) {
        pendingId = -1
        runCatching { CarWidgetHost.host(this).deleteAppWidgetId(id) }
        Toast.makeText(this, "Widget non aggiunto", Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val REQ_BIND = 1
        private const val REQ_CONFIGURE = 2
        private const val STATE_PENDING = "pending_widget"
    }
}
