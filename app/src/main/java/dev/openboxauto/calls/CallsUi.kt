package dev.openboxauto.calls

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import dev.openboxauto.Diag
import dev.openboxauto.PhoneUi
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.R
import dev.openboxauto.ServiceBridge
import dev.openboxauto.car.CarDashboardActivity
import dev.openboxauto.car.PhoneDashboardActivity

/** Il tocco su un contatto, sull'auto e sul telefono: conferma e telefonata, o tastierino. */
object CallsUi {
    /** Verde cornetta. */
    const val ACCENT = 0xFF4CD97B.toInt()
    const val GREEN = 0xFF1F9D55.toInt()

    /** Una conferma dimenticata aperta si chiude da sola: un tocco piu' tardi non deve far partire una telefonata. */
    private const val CONFIRM_S = 8

    private var asking = false

    fun press(a: Activity, id: String) {
        val c = Calls.contacts(a).firstOrNull { it.id == id } ?: return
        Calls.refresh(a)
        when {
            !Calls.tracker.free -> toast(a, R.string.calls_busy)
            Calls.direct(a, c) -> confirm(a, c)
            else -> dial(a, c)
        }
    }

    private fun call(a: Activity, c: CallContact) = when (Calls.call(a, c.id)) {
        Calls.Start.CALLING, Calls.Start.MISSING -> {}
        Calls.Start.BUSY -> toast(a, R.string.calls_busy)
        Calls.Start.NO_SIM -> toast(a, R.string.calls_no_sim)
        // Permesso tolto nel frattempo o rifiuto di Android: resta la strada del tastierino.
        Calls.Start.FAILED -> dial(a, c)
    }

    /** Sull'auto il tastierino si apre nel riquadro: il telefono e' in tasca, e li' il tasto verde si puo' toccare. */
    private fun dial(a: Activity, c: CallContact) {
        val number = Calls.contacts(a).indexOfFirst { it.id == c.id } + 1
        if (c.trial) { Diag.log("Chiamate: avrei aperto il tastierino per il contatto di prova $number"); return }
        if (a !is CarDashboardActivity || a is PhoneDashboardActivity) {
            runCatching { a.startActivity(Calls.dialIntent(c)) }
                .onFailure { Diag.log("Chiamate: tastierino non aperto (${it.javaClass.simpleName})"); toast(a, R.string.calls_no_dialer) }
            return
        }
        val service = ServiceBridge.service
        val pane = a.display?.displayId
        if (service == null || pane == null) { toast(a, R.string.calls_no_dialer); return }
        Thread {
            // La risposta di `am` puo' contenere il numero: si guarda solo se e' andata.
            val ok = runCatching { !service.start(pane, Calls.dialArgs(c)).contains("Error") }.getOrDefault(false)
            Diag.log("Chiamate: contatto $number, tastierino ${if (ok) "aperto" else "non aperto"}")
            if (!ok) a.runOnUiThread { toast(a, R.string.calls_no_dialer) }
        }.start()
    }

    private fun confirm(a: Activity, c: CallContact) {
        if (asking || a.isFinishing || a.isDestroyed) return
        fun wide(h: Int) = LinearLayout.LayoutParams(0, dp(a, h), 1f)
        fun button(text: String, color: Int, icon: Int) = LinearLayout(a).apply {
            gravity = Gravity.CENTER
            background = PhoneUi.rounded(color, dp(a, 18).toFloat())
            foreground = a.getDrawable(android.R.drawable.list_selector_background)?.mutate()?.also { it.alpha = 90 }
            setPadding(dp(a, 8), 0, dp(a, 8), 0)
            addView(ImageView(a).apply { setImageResource(icon); setColorFilter(Color.WHITE) }, LinearLayout.LayoutParams(dp(a, 26), dp(a, 26)))
            addView(TextView(a).apply {
                this.text = text
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(a, 8), 0, 0, 0)
            })
        }
        val no = button(a.getString(R.string.dash_cancel), 0xFF3A424E.toInt(), R.drawable.ic_close)
        val yes = button(a.getString(R.string.calls_call), GREEN, R.drawable.ic_call)
        val left = TextView(a).apply { textSize = 13f; setTextColor(PhoneUi.MUTED); gravity = Gravity.CENTER; setPadding(0, dp(a, 10), 0, 0) }
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(a, 20), dp(a, 20), dp(a, 20), dp(a, 14))
            addView(TextView(a).apply {
                text = a.getString(R.string.calls_confirm, c.name)
                textSize = 26f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
            addView(LinearLayout(a).apply {
                addView(no, wide(76).apply { marginEnd = dp(a, 12) })
                addView(yes, wide(76))
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(a, 18) })
            addView(left)
        }
        val main = Handler(Looper.getMainLooper())
        val dialog = AlertDialog.Builder(a).setView(box).create()
        dialog.window?.setBackgroundDrawable(PhoneUi.rounded(0xFF1A1F27.toInt(), dp(a, 24).toFloat()))
        var seconds = CONFIRM_S
        val beat = object : Runnable {
            override fun run() {
                if (seconds == 0 || a.isDestroyed) {
                    asking = false // a schermata distrutta Android toglie la finestra senza avvisare
                    if (!a.isDestroyed) dialog.dismiss()
                    return
                }
                left.text = a.getString(R.string.calls_confirm_left, seconds--)
                main.postDelayed(this, 1000)
            }
        }
        no.setOnClickListener { dialog.dismiss() }
        yes.setOnClickListener { if (dialog.isShowing) { dialog.dismiss(); call(a, c) } }
        dialog.setOnDismissListener { main.removeCallbacks(beat); asking = false }
        dialog.show()
        asking = true
        dialog.window?.setLayout(dp(a, (a.resources.configuration.screenWidthDp * 0.92f).toInt().coerceAtMost(560)), ViewGroup.LayoutParams.WRAP_CONTENT)
        beat.run()
    }

    private fun toast(a: Activity, text: Int) = Toast.makeText(a, text, Toast.LENGTH_LONG).show()
}
