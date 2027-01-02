package dev.openboxauto.car

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.widget.ArrayAdapter
import dev.openboxauto.R
import dev.openboxauto.radio.RadioCast

/** La scelta di cassa o televisore: si cerca finche' la finestra e' aperta. */
internal object CastUi {
    private const val NONE_MS = 12_000L

    fun choose(a: Activity) {
        val main = Handler(Looper.getMainLooper())
        var found = emptyList<RadioCast.Device>()
        val builder = Skin.dialog(a)
        val rows = ArrayAdapter<String>(builder.context, android.R.layout.simple_list_item_1)
        val now = RadioCast.device
        fun fill(message: Int?) {
            rows.clear()
            if (now != null) rows.add(a.getString(R.string.radio_cast_here))
            rows.addAll(found.filter { it.id != now?.id }.map { if (it.model.isEmpty()) it.name else "${it.name}\n${it.model}" })
            if (message != null && found.none { it.id != now?.id }) rows.add(a.getString(message))
        }
        fill(R.string.radio_cast_looking)
        val none = Runnable { fill(R.string.radio_cast_none) }
        builder.setTitle(if (now == null) a.getString(R.string.radio_cast) else a.getString(R.string.radio_cast_on, now.name))
            .setAdapter(rows) { _, i ->
                val to = found.filter { it.id != now?.id }.getOrNull(if (now == null) i else i - 1)
                if (now != null && i == 0) RadioCast.leave() else if (to != null) RadioCast.open(to)
            }
            .setNegativeButton(R.string.radio_close, null)
            .setOnDismissListener { RadioCast.quiet(); main.removeCallbacks(none) }
            .open(a)
        main.postDelayed(none, NONE_MS)
        RadioCast.look { found = it; if (!a.isDestroyed) fill(null) }
    }
}
