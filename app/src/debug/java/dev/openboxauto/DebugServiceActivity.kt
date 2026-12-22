package dev.openboxauto

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle

/**
 * Solo build di debug: prove del servizio, dell'avviso "servizio fermo" e dell'accoppiamento
 * senza toccare la notifica (lo usano anche le altre prove sul telefono).
 *
 * adb shell am start -n dev.openboxauto/.DebugServiceActivity --ez down true --es check now
 *   --ez down true|false   finge il servizio fermo (solo in questo processo, fino a "false")
 *   --es pair "123456 37123"  accoppia con il Debug wireless come dalla notifica (porta facoltativa)
 *   --ez notify true       mostra la notifica di accoppiamento (senza aprire le Impostazioni)
 *   --ez start true        avvia il servizio con il Debug wireless
 *   --es check now         controlla subito (notifica se "fermo", la toglie se attivo)
 *   --es check boot        come dopo l'accensione: lavoro programmato fra --ei delay secondi (5)
 *   --es check car         come al collegamento dell'auto (controllo dopo 6 s)
 *   --ez guide true        apre la guida
 *   --ez startview true    mostra la pagina d'attesa dell'auto (CarStartView) sul telefono, in orizzontale
 */
class DebugServiceActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.hasExtra("down")) {
            ServiceBridge.debugDown = intent.getBooleanExtra("down", false)
            Diag.log("Prova: servizio ${if (ServiceBridge.debugDown) "finto fermo" else "di nuovo vero"}")
            ServiceBridge.notifyListeners()
        }
        intent.getStringExtra("pair")?.let { dev.openboxauto.adb.PairingNotification.pairAndStart(this, it) }
        if (intent.getBooleanExtra("notify", false))
            dev.openboxauto.adb.PairingNotification.show(this, getString(R.string.adb_pair_notif_text), input = true)
        if (intent.getBooleanExtra("start", false)) dev.openboxauto.adb.ServiceStarter.startAsync(this, "prova")
        // Lo stesso lavoro programmato all'accensione (BOOT_COMPLETED non si manda dalla shell).
        if (intent.getBooleanExtra("bootjob", false)) dev.openboxauto.adb.ServiceStarter.scheduleBootStart(this)
        when (intent.getStringExtra("check")) {
            "now" -> ServiceWatch.checkNow(this, "prova")
            "boot" -> ServiceWatch.scheduleBootCheck(this, intent.getIntExtra("delay", 5) * 1000L)
            "car" -> ServiceWatch.checkLater(this, "prova auto")
        }
        if (intent.getBooleanExtra("guide", false)) startActivity(Intent(this, ServiceGuideActivity::class.java))
        if (intent.getBooleanExtra("startview", false)) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            setContentView(dev.openboxauto.car.CarStartView(this))
            return
        }
        finish()
    }
}
