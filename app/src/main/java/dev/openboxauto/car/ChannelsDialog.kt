package dev.openboxauto.car

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import dev.openboxauto.R
import dev.openboxauto.radio.Radio
import dev.openboxauto.radio.RadioHealth
import dev.openboxauto.radio.Station

/** I canali della stessa emittente. Resta aperta: si passa dall'uno all'altro ascoltando. */
internal object ChannelsDialog {
    /** [shift]: di quanti pixel spostarla dal centro, per la parte dello schermo che si vede. [large]: in auto, righe piu' alte. */
    fun show(a: Activity, all: List<Station>, shift: Int = 0, large: Boolean = false) {
        if (all.isEmpty()) return
        val d = a.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val accent = RadioStyle.tuner(a).accent
        class Row(val art: StationArt, val name: TextView, val sub: TextView)
        val list = ListView(a).apply { divider = null; setPadding(0, dp(8), 0, 0); clipToPadding = false }
        val rows = object : BaseAdapter() {
            override fun getCount() = all.size
            override fun getItem(i: Int) = all[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, old: View?, parent: ViewGroup?): View {
                val view = old ?: LinearLayout(a).apply {
                    val r = Row(StationArt(a), TextView(a).apply { RadioUi.line(this, if (large) 20f else 17f, Color.WHITE) }, TextView(a).apply { RadioUi.line(this, if (large) 16f else 13f, RadioUi.MUTED) })
                    tag = r
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(20), dp(if (large) 10 else 8), dp(20), dp(if (large) 10 else 8))
                    addView(r.art, dp(if (large) 60 else 46).let { LinearLayout.LayoutParams(it, it) })
                    addView(LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; addView(r.name); addView(r.sub) },
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
                }
                val s = all[i]
                val now = Radio.station?.id == s.id && Radio.state != Radio.State.OFF
                val mute = if (now) null else RadioHealth.mutedAt(s)
                (view.tag as Row).run {
                    art.set(s)
                    name.text = s.name
                    name.setTextColor(if (now) accent else Color.WHITE)
                    sub.text = if (now) RadioUi.status(a) else if (mute != null) a.getString(R.string.radio_mute_since, RadioHealth.day(a, mute)) else s.quality
                    for (v in listOf(art, name, sub)) v.alpha = if (mute == null) 1f else 0.45f
                }
                return view
            }
        }
        list.adapter = rows
        list.setOnItemClickListener { _, _, i, _ -> Radio.play(all[i], all) }
        val changed: () -> Unit = { rows.notifyDataSetChanged() }
        Radio.addListener(changed)
        AlertDialog.Builder(a).setTitle(a.getString(R.string.radio_channels, all.size)).setView(list).setPositiveButton(R.string.radio_close, null)
            .setOnDismissListener { Radio.removeListener(changed) }.show().window?.let { w -> if (shift != 0) w.attributes = w.attributes.apply { x = shift } }
        list.setSelection(all.indexOfFirst { it.id == Radio.station?.id }.coerceAtLeast(0))
    }
}
