package dev.openboxauto

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.car.app.connection.CarConnection

/**
 * Schermata del telefono. Nel prototipo 1 mostra lo stato del collegamento con l'auto
 * e il registro degli eventi della superficie di Android Auto, per capire cosa succede in auto.
 */
class MainActivity : ComponentActivity() {

    private lateinit var logView: TextView
    private lateinit var source: TextView
    private lateinit var shizuku: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            logView.text = Diag.text()
            shizuku.text = ShizukuBridge.status()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()

        val title = TextView(this).apply {
            text = "OpenBoxAuto · ${BuildConfig.VERSION_NAME}"
            textSize = 22f
        }
        val status = TextView(this).apply {
            textSize = 18f
            setPadding(0, pad / 2, 0, pad / 2)
        }
        val standby = Button(this).apply {
            text = "Standby (schermo nero)"
            setOnClickListener {
                startActivity(Intent(this@MainActivity, StandbyActivity::class.java))
            }
        }
        source = TextView(this).apply {
            textSize = 14f
            setPadding(0, pad / 2, 0, 0)
        }
        shizuku = TextView(this).apply {
            textSize = 16f
            setPadding(0, pad / 2, 0, 0)
        }
        val authorize = Button(this).apply {
            text = "Collega Shizuku"
            setOnClickListener { ShizukuBridge.requestPermission() }
        }
        // Assistente AI dell'icona microfono sull'auto
        val aiTitle = TextView(this).apply {
            text = "Assistente AI sull'auto"
            textSize = 16f
            setPadding(0, pad / 2, 0, 0)
        }
        val choices = AiAssistants.all
        val aiSpinner = android.widget.Spinner(this).apply {
            adapter = android.widget.ArrayAdapter(
                this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                choices.map { AiAssistants.describe(this@MainActivity, it) }
            )
            setSelection(choices.indexOf(AiAssistants.selected(this@MainActivity)))
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: android.widget.AdapterView<*>?, v: android.view.View?, pos: Int, id: Long) {
                    if (choices[pos] != AiAssistants.selected(this@MainActivity))
                        AiAssistants.select(this@MainActivity, choices[pos].id)
                }
                override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
            }
        }
        val favorites = Button(this).apply {
            text = "Preferiti del launcher dell'auto"
            setOnClickListener { chooseFavorites() }
        }
        // Pannello del telefono (serve il servizio Shizuku)
        val panelOff = Button(this).apply {
            text = "Spegni il pannello del telefono"
            setOnClickListener { PhonePanel.set(false) }
        }
        val panelAuto = android.widget.CheckBox(this).apply {
            text = "Spegni il pannello quando l'auto e' collegata"
            isChecked = PhonePanel.autoOff(this@MainActivity)
            setOnCheckedChangeListener { _, on -> PhonePanel.setAutoOff(this@MainActivity, on) }
        }
        val panelHint = TextView(this).apply {
            text = "Per riaccenderlo: tasto di accensione due volte, oppure scollega l'auto."
            textSize = 13f
        }
        logView = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply { addView(logView) }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(pad, pad, pad, pad)
            addView(title)
            addView(status)
            addView(source)
            addView(shizuku)
            addView(authorize)
            addView(aiTitle)
            addView(aiSpinner)
            addView(favorites)
            addView(panelOff)
            addView(panelAuto)
            addView(panelHint)
            addView(standby)
            addView(
                scroll,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            )
        }
        setContentView(root)

        // Comandi vocali dal microfono di OpenBoxAuto sull'auto.
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 1)
        }

        CarConnection(this).type.observe(this) { type ->
            val label = when (type) {
                CarConnection.CONNECTION_TYPE_PROJECTION -> "Collegato ad Android Auto"
                CarConnection.CONNECTION_TYPE_NATIVE -> "Android Automotive"
                else -> "Non collegato all'auto"
            }
            status.text = label
            Diag.log("Collegamento auto: $label")
        }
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
        android.app.AlertDialog.Builder(this)
            .setTitle("Preferiti sull'auto")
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
        source.text = InstallSource.describe(this)
        handler.post(refresh)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }
}
