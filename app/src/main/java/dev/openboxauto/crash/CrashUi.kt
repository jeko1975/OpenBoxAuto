package dev.openboxauto.crash

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.LinearLayout
import dev.openboxauto.CrashLogActivity
import dev.openboxauto.PhoneUi
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.R
import dev.openboxauto.car.CarPaneState
import dev.openboxauto.crash.CrashStore.Proc
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Testi e pezzi delle schermate del registro delle chiusure. */
internal object CrashUi {

    fun title(c: Context, e: CrashStore.Entry): String = c.getString(when {
        e.proc == Proc.SERVICE && e.kind == CrashKind.JAVA -> R.string.crash_kind_service_error
        e.proc == Proc.SERVICE -> R.string.crash_kind_service_killed
        else -> when (e.kind) {
            CrashKind.JAVA -> R.string.crash_kind_java
            CrashKind.ANR -> R.string.crash_kind_anr
            CrashKind.NATIVE -> R.string.crash_kind_native
            CrashKind.MEMORY -> R.string.crash_kind_memory
            CrashKind.RESOURCES -> R.string.crash_kind_resources
            CrashKind.SYSTEM -> R.string.crash_kind_system
        }
    })

    fun color(e: CrashStore.Entry) = when (e.kind) {
        CrashKind.JAVA, CrashKind.ANR, CrashKind.NATIVE -> PhoneUi.CORAL
        else -> PhoneUi.AMBER
    }

    fun date(ms: Long): String = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    /** Riga in Diagnosi. */
    fun row(a: Activity, card: LinearLayout): PhoneUi.Row =
        PhoneUi.row(card, R.drawable.ic_list, PhoneUi.CORAL, a.getString(R.string.crash_title), a.getString(R.string.crash_none)) {
            a.startActivity(Intent(a, CrashLogActivity::class.java))
        }

    fun updateRow(a: Activity, row: PhoneUi.Row) = CrashLog.load { l ->
        a.runOnUiThread {
            if (!a.isDestroyed) row.subtitle.text = if (l.isEmpty()) a.getString(R.string.crash_none)
                else a.resources.getQuantityString(R.plurals.crash_count, l.size, l.size, date(l[0].at))
        }
    }
}

/**
 * Avviso in cima alla schermata principale alla riapertura dopo una chiusura improvvisa: niente finestre ne'
 * notifiche. Solo sullo schermo del telefono, mai se la schermata e' aperta su quello dell'auto.
 */
internal class CrashNotice(private val a: Activity) {
    val view = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private var shown: String? = null

    fun refresh() {
        val e = CrashLog.news?.takeIf { CarPaneState.displayIdOf(a) == 0 }
        if (e?.name == shown) return
        shown = e?.name
        view.removeAllViews()
        if (e == null) return
        val card = PhoneUi.section(a, null)
        PhoneUi.row(card, R.drawable.ic_list, CrashUi.color(e),
            a.getString(if (e.proc == Proc.APP) R.string.crash_notice_app else R.string.crash_notice_service),
            a.getString(R.string.crash_notice_sub, CrashUi.date(e.at)),
            PhoneUi.roundButton(a, "✕", true) { CrashLog.markSeen(); refresh() }.apply { contentDescription = a.getString(R.string.crash_notice_hide) }) {
            CrashLogActivity.open(a, e.name)
        }
        view.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(a, 14) })
        view.visibility = View.VISIBLE
    }
}
