package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.widget.Toast

/** Pulsante «Provenienza dal Play Store» (Diagnosi, configurazione guidata, «Da sistemare») e il suo esito. */
object InstallSourceUi {

    @Volatile private var running = false

    fun subtitle(a: Activity): String = a.getString(if (InstallSource.fromPlay(a)) R.string.install_play_sub_ok else R.string.install_play_sub)

    fun ask(a: Activity) {
        if (InstallSource.reallyFromPlay(a)) { message(a, a.getString(R.string.install_play_sub_ok)); return }
        val text = buildString {
            append(a.getString(R.string.install_play_ask))
            if (InstallSource.fromPlay(a)) append("\n\n").append(a.getString(R.string.install_play_ask_already))
            else if (SetupChecks.isColorOs()) append("\n\n").append(a.getString(R.string.install_play_ask_coloros))
        }
        val b = AlertDialog.Builder(a).setTitle(R.string.install_play_title).setMessage(text)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.install_play_do) { _, _ -> start(a) }
        if (InstallSource.lost(a)) b.setNeutralButton(R.string.install_play_forget) { _, _ -> InstallSource.forget(a) }
        b.show()
    }

    private fun start(a: Activity) {
        val s = ServiceBridge.service
        when {
            running -> return
            s == null -> {
                Toast.makeText(a, R.string.install_play_no_service, Toast.LENGTH_LONG).show()
                a.startActivity(Intent(a, ServiceGuideActivity::class.java))
                return
            }
            // Viaggio aperto: OpenBoxAuto e' gia' sullo schermo dell'auto, e chiuderla lo spezzerebbe.
            Trip.running -> { message(a, a.getString(R.string.install_play_in_car)); return }
        }
        running = true
        Toast.makeText(a, R.string.install_play_doing, Toast.LENGTH_LONG).show()
        InstallSource.begin(a)
        Diag.log("Provenienza: reinstallazione chiesta (ora ${InstallSource.installer(a)})")
        val app = a.applicationContext
        Thread({
            // Se riesce Android chiude l'app prima della risposta.
            val error = runCatching { s!!.reinstallFromPlay() }.getOrElse { it.javaClass.simpleName }
            InstallSource.failed(app)
            running = false
            Diag.log("Provenienza: reinstallazione non riuscita ($error)")
            a.runOnUiThread { message(a, app.getString(R.string.install_play_failed, error.take(200))) }
        }, "reinstallazione").start()
    }

    /** All'apertura dopo la reinstallazione. */
    fun showOutcome(a: Activity) {
        val ok = InstallSource.takeOutcome(a) ?: return
        Diag.log("Provenienza dopo la reinstallazione: ${InstallSource.installer(a)}")
        message(a, if (ok) a.getString(R.string.install_play_done)
            else a.getString(R.string.install_play_refused, InstallSource.installer(a) ?: a.getString(R.string.install_play_unknown)))
    }

    private fun message(a: Activity, text: String) {
        if (a.isFinishing || a.isDestroyed) return
        AlertDialog.Builder(a).setTitle(R.string.install_play_title).setMessage(text).setPositiveButton(android.R.string.ok, null).show()
    }
}
