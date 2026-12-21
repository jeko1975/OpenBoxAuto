package dev.openboxauto.car

import android.app.Activity
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.BaseAdapter
import dev.openboxauto.AiAssistants
import dev.openboxauto.Diag
import dev.openboxauto.ShizukuBridge

/**
 * Launcher sullo schermo dell'auto: la griglia delle app del telefono.
 * Il servizio Shizuku lo avvia sul display dell'auto; toccando un'app, la chiede al servizio,
 * che la avvia sullo stesso display (un'app normale non potrebbe avviarne altre li').
 */
open class CarLauncherActivity : Activity() {

    private lateinit var apps: List<ResolveInfo>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pm = packageManager
        apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        )
            .filter { it.activityInfo.packageName != packageName }
            .sortedBy { it.loadLabel(pm).toString().lowercase() }

        val density = resources.displayMetrics.density
        val cell = (110 * density).toInt()
        val grid = GridView(this).apply {
            setBackgroundColor(0xFF101418.toInt())
            numColumns = GridView.AUTO_FIT
            columnWidth = cell
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            verticalSpacing = (8 * density).toInt()
            setPadding((12 * density).toInt(), (12 * density).toInt(), (12 * density).toInt(), 0)
            adapter = AppAdapter()
            setOnItemClickListener { _, _, pos, _ -> open(apps[pos]) }
        }
        assistantLabel = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
            setCompoundDrawablesRelativeWithIntrinsicBounds(dev.openboxauto.R.drawable.ic_mic, 0, 0, 0)
            compoundDrawablePadding = (8 * density).toInt()
            setPadding((16 * density).toInt(), 0, (20 * density).toInt(), 0)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF2A5BD7.toInt())
                cornerRadius = 24 * density
            }
            setOnClickListener { openAssistant(this@CarLauncherActivity) }
        }
        // Barra in basso: l'assistente AI vocale.
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(0xFF101418.toInt())
            setPadding(0, (6 * density).toInt(), 0, (6 * density).toInt())
            addView(assistantLabel, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, (44 * density).toInt()))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(grid, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(bar, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        setContentView(root)
        Diag.log("Launcher auto sul display ${display?.displayId}: ${apps.size} app")
    }

    private lateinit var assistantLabel: TextView

    override fun onResume() {
        super.onResume()
        // La scelta si fa sul telefono: la si rilegge ogni volta che il launcher torna davanti.
        assistantLabel.text = AiAssistants.selected(this).label
    }

    companion object {
        /** Un launcher per riquadro: task separati, cosi' ognuno resta sul proprio display. */
        fun component(pane: Int): String =
            if (pane == 0) "dev.openboxauto/.car.CarLauncherActivity"
            else "dev.openboxauto/.car.CarLauncherActivity2"

        /** Apre l'assistente AI scelto sullo stesso display dell'activity. */
        fun openAssistant(activity: Activity) {
            val displayId = activity.display?.displayId ?: return
            openAssistant(activity, displayId)
        }

        fun openAssistant(context: android.content.Context, displayId: Int) {
            val service = ShizukuBridge.service
            if (service == null) {
                Diag.log("Servizio Shizuku non pronto: non posso aprire l'assistente")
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

    private fun open(info: ResolveInfo) {
        val component = "${info.activityInfo.packageName}/${info.activityInfo.name}"
        val service = ShizukuBridge.service
        val displayId = display?.displayId ?: return
        if (service == null) {
            Diag.log("Servizio Shizuku non pronto: non posso aprire $component")
            return
        }
        Thread {
            val out = runCatching { service.launch(displayId, component) }
                .getOrElse { "errore: ${it.message}" }
            Diag.log("Apro $component su $displayId: $out")
        }.start()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // Il display e' stato ridimensionato (barra spostata): la griglia ricalcola le colonne.
        window.decorView.requestLayout()
    }

    private inner class AppAdapter : BaseAdapter() {
        override fun getCount() = apps.size
        override fun getItem(position: Int) = apps[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val density = resources.displayMetrics.density
            val item = (convertView as? LinearLayout) ?: LinearLayout(this@CarLauncherActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
                addView(ImageView(context), LinearLayout.LayoutParams(
                    (56 * density).toInt(), (56 * density).toInt()))
                addView(TextView(context).apply {
                    setTextColor(Color.WHITE)
                    textSize = 14f
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
            }
            val info = apps[position]
            (item.getChildAt(0) as ImageView).setImageDrawable(info.loadIcon(packageManager))
            (item.getChildAt(1) as TextView).text = info.loadLabel(packageManager)
            return item
        }
    }
}

/** Launcher del secondo riquadro: stessa griglia, task e affinita' diversi. */
class CarLauncherActivity2 : CarLauncherActivity()
