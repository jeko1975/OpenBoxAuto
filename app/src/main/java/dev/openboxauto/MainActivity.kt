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
            text = "OpenBoxAuto · prototipo 2"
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
            addView(standby)
            addView(
                scroll,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            )
        }
        setContentView(root)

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
