package dev.openboxauto

import android.app.Activity
import android.os.Bundle
import dev.openboxauto.car.SurfaceRenderer

/**
 * Solo build di debug: passa un comando vocale gia' trascritto alla sessione dell'auto,
 * per provare l'interpretazione senza parlare.
 *
 * adb shell am start -n dev.openboxauto/.DebugVoiceActivity --es text "'apri youtube a destra'"
 */
class DebugVoiceActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getStringExtra("text")
        val renderer = SurfaceRenderer.current
        when {
            text == null -> Diag.log("Comando di prova: manca --es text")
            renderer == null -> Diag.log("Comando di prova: nessuna sessione dell'auto")
            else -> {
                Diag.log("Comando di prova: $text")
                renderer.handleText(text)
            }
        }
        finish()
    }
}
