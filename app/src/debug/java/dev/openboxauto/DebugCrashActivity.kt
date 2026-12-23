package dev.openboxauto

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import java.io.IOException

/**
 * Solo build di debug: chiude davvero l'app o il servizio, per provare il registro delle chiusure (crash/CrashLog.kt).
 *
 * adb shell am start --display 0 -n dev.openboxauto/.DebugCrashActivity --es app main
 *   --es app main      errore nel thread principale, con dati personali inventati nei messaggi (non devono comparire)
 *   --es app thread    errore in un thread in sottofondo
 *   --es app stack     ricorsione infinita
 *   --es app memory    memoria dell'app finita
 *   --es app native    SIGSEGV, come un errore in una libreria di sistema (Android 11+)
 *   --es app kill      SIGKILL dopo 5 s, come una chiusura del sistema: conta se c'e' una schermata aperta (Android 11+)
 *   --es app anr       thread principale fermo 60 s: poi toccare lo schermo (`input tap`) e aspettare
 *   --ez service true  errore nel processo del servizio
 */
class DebugCrashActivity : Activity() {
    /** Non dalla finestra: la schermata si chiude subito e i suoi messaggi andrebbero persi. */
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra("service", false)) runCatching { ServiceBridge.service?.debugCrash() }
        when (intent.getStringExtra("app")) {
            "main" -> {
                Diag.log("Comando vocale: portami in Via Inventata 1")
                Diag.log("Navigazione Maps: «200 m» «Via Inventata» «12:00»")
                main.post {
                    throw IllegalStateException("Prova: AA:BB:CC:00:11:22, 45.1234567,9.7654321, https://example.com/?q=via, targa AA123BB, «titolo inventato»",
                        IOException("Via Inventata 1"))
                }
            }
            "thread" -> Thread({ throw IllegalArgumentException("Prova: errore in sottofondo") }, "prova").start()
            "stack" -> main.post { recurse(0) }
            "memory" -> main.post { val all = ArrayList<ByteArray>(); while (true) all.add(ByteArray(16 shl 20) { 1 }) }
            "native" -> main.postDelayed({ Process.sendSignal(Process.myPid(), 11) }, 2_000)
            "kill" -> main.postDelayed({ Process.sendSignal(Process.myPid(), 9) }, 5_000)
            "anr" -> { main.postDelayed({ Thread.sleep(60_000) }, 1_500); return }
        }
        finish()
    }

    private fun recurse(n: Int): Int = recurse(n + 1) + 1
}
