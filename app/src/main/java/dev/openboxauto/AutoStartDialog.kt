package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView

/**
 * Finestra del telefono per l'avvio automatico in auto ([AutoStartPrefs]): modalita' e, per
 * "app scelte", le app dei due riquadri da un elenco con le icone.
 */
object AutoStartDialog {

    private class App(val component: String?, val label: String, val icon: Drawable?)

    /** [onSaved] dopo "Salva", per aggiornare il riepilogo sul pulsante. */
    fun show(activity: Activity, onSaved: () -> Unit) {
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        var mode = AutoStartPrefs.mode(activity)
        var left = AutoStartPrefs.chosenLeft(activity)
        var right = AutoStartPrefs.chosenRight(activity)
        val apps by lazy { loadApps(activity) }

        val modes = listOf(
            AutoStartPrefs.OFF to activity.getString(R.string.setup_autostart_mode_off),
            AutoStartPrefs.CHOSEN to activity.getString(R.string.setup_autostart_mode_chosen),
            AutoStartPrefs.LAST to activity.getString(R.string.setup_autostart_mode_last),
        )
        val group = RadioGroup(activity)
        val ids = modes.map { (value, text) ->
            val b = RadioButton(activity).apply {
                id = View.generateViewId()
                this.text = text
            }
            group.addView(b)
            b.id to value
        }.toMap()

        val leftButton = Button(activity)
        val rightButton = Button(activity)
        val chosenHint = TextView(activity).apply {
            text = activity.getString(R.string.setup_autostart_chosen_hint)
            textSize = 13f
        }
        val lastHint = TextView(activity).apply {
            text = AutoStartPrefs.describeLast(activity)
            textSize = 13f
        }

        fun refresh() {
            leftButton.text = activity.getString(R.string.setup_autostart_left_button, AutoStartPrefs.label(activity, left))
            rightButton.text = activity.getString(R.string.setup_autostart_right_button, AutoStartPrefs.label(activity, right))
            val chosen = mode == AutoStartPrefs.CHOSEN
            leftButton.visibility = if (chosen) View.VISIBLE else View.GONE
            rightButton.visibility = if (chosen) View.VISIBLE else View.GONE
            chosenHint.visibility = if (chosen) View.VISIBLE else View.GONE
            lastHint.visibility = if (mode == AutoStartPrefs.LAST) View.VISIBLE else View.GONE
        }

        group.check(ids.entries.first { it.value == mode }.key)
        group.setOnCheckedChangeListener { _, id ->
            mode = ids[id] ?: AutoStartPrefs.OFF
            refresh()
        }
        leftButton.setOnClickListener {
            pickApp(activity, activity.getString(R.string.setup_autostart_pick_left), apps) { left = it; refresh() }
        }
        rightButton.setOnClickListener {
            pickApp(activity, activity.getString(R.string.setup_autostart_pick_right), apps) { right = it; refresh() }
        }
        refresh()

        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(group)
            addView(leftButton)
            addView(rightButton)
            addView(chosenHint)
            addView(lastHint)
        }
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.setup_autostart_dialog_title))
            .setView(ScrollView(activity).apply { addView(content) })
            .setPositiveButton(activity.getString(R.string.setup_save)) { _, _ ->
                AutoStartPrefs.save(activity, mode, left, right)
                Diag.log("Avvio automatico in auto: ${AutoStartPrefs.describe(activity)}")
                onSaved()
            }
            .setNegativeButton(activity.getString(R.string.setup_cancel), null)
            .show()
    }

    /** Elenco delle app con l'icona; la prima voce e' "Nessuna" (schermata iniziale). */
    private fun pickApp(activity: Activity, title: String, apps: List<App>, onPick: (String?) -> Unit) {
        val items = listOf(App(null, activity.getString(R.string.setup_autostart_none_item), null)) + apps
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val adapter = object : BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(position: Int) = items[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val app = items[position]
                val ctx = parent.context
                return LinearLayout(ctx).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(20), dp(8), dp(20), dp(8))
                    addView(ImageView(ctx).apply { setImageDrawable(app.icon) },
                        LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(16) })
                    addView(TextView(ctx).apply {
                        text = app.label
                        textSize = 16f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                }
            }
        }
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setAdapter(adapter) { _, which -> onPick(items[which].component) }
            .setNegativeButton(activity.getString(R.string.setup_cancel), null)
            .show()
    }

    /** Le app del telefono, come nel launcher dell'auto. */
    private fun loadApps(activity: Activity): List<App> {
        val pm = activity.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != activity.packageName }
            .map {
                App(
                    "${it.activityInfo.packageName}/${it.activityInfo.name}",
                    it.loadLabel(pm).toString(),
                    it.loadIcon(pm),
                )
            }
            .sortedBy { it.label.lowercase() }
    }
}
