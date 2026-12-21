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
import dev.openboxauto.Diag
import dev.openboxauto.ShizukuBridge

/**
 * Launcher sullo schermo dell'auto: la griglia delle app del telefono.
 * Il servizio Shizuku lo avvia sul display dell'auto; toccando un'app, la chiede al servizio,
 * che la avvia sullo stesso display (un'app normale non potrebbe avviarne altre li').
 */
class CarLauncherActivity : Activity() {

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
        setContentView(grid)
        Diag.log("Launcher auto sul display ${display?.displayId}: ${apps.size} app")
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
