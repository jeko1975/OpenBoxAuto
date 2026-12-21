package dev.openboxauto

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle

/**
 * Solo build di debug: prove dell'avviso "Shizuku e' fermo" senza fermare il vero Shizuku
 * (lo usano anche le altre prove sul telefono).
 *
 * adb shell am start -n dev.openboxauto/.DebugShizukuActivity --ez down true --es check now
 *   --ez down true|false   finge Shizuku fermo (solo in questo processo, fino a "false")
 *   --es check now         controlla subito (notifica se "fermo", la toglie se attivo)
 *   --es check boot        come dopo l'accensione: lavoro programmato fra --ei delay secondi (5)
 *   --es check car         come al collegamento dell'auto (controllo dopo 6 s)
 *   --ez guide true        apre la guida
 *   --ez startview true    mostra la pagina d'attesa dell'auto (CarStartView) sul telefono, in orizzontale
 */
class DebugShizukuActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.hasExtra("down")) {
            ShizukuBridge.debugDown = intent.getBooleanExtra("down", false)
            Diag.log("Prova: Shizuku ${if (ShizukuBridge.debugDown) "finto fermo" else "di nuovo vero"}")
        }
        when (intent.getStringExtra("check")) {
            "now" -> ShizukuWatch.checkNow(this, "prova")
            "boot" -> ShizukuWatch.scheduleBootCheck(this, intent.getIntExtra("delay", 5) * 1000L)
            "car" -> ShizukuWatch.checkLater(this, "prova auto")
        }
        if (intent.getBooleanExtra("guide", false)) startActivity(Intent(this, ShizukuGuideActivity::class.java))
        if (intent.getBooleanExtra("startview", false)) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            setContentView(dev.openboxauto.car.CarStartView(this))
            return
        }
        finish()
    }
}
