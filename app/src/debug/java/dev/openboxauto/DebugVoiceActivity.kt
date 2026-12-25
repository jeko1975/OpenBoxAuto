package dev.openboxauto

import android.app.Activity
import android.os.Bundle
import dev.openboxauto.car.SurfaceRenderer

/**
 * Solo build di debug: passa un comando vocale gia' trascritto alla sessione dell'auto,
 * per provare l'interpretazione senza parlare.
 *
 * adb shell am start -n dev.openboxauto/.DebugVoiceActivity --es text "'apri youtube a destra'"
 *
 * Piu' ipotesi, come le da' il riconoscimento, si separano con «|»: `--es text "'metti radio zetta|metti radio zeta'"`.
 *
 * Con `--ez edit true` (senza text) preme «Modifica» della linguetta: accende o spegne la
 * modifica del cruscotto nel riquadro attivo, che dal PC non si raggiunge con i tocchi.
 *
 * Con `--es keys "perché 👍"` scrive nel campo attivo, come la tastiera dell'auto (che dev'essere aperta)
 * ([dev.openboxauto.car.CarKeyboard]): accenti ed emoji dal DHU non si digitano.
 */
class DebugVoiceActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getStringExtra("text")
        val renderer = SurfaceRenderer.current
        when {
            intent.getBooleanExtra("edit", false) && renderer != null -> {
                Diag.log("Comando di prova: Modifica della linguetta")
                renderer.toggleEdit()
            }
            intent.hasExtra("keys") && renderer != null ->
                renderer.keyboard.write(intent.getStringExtra("keys")!!)
            text == null -> Diag.log("Comando di prova: manca --es text")
            renderer == null -> Diag.log("Comando di prova: nessuna sessione dell'auto")
            else -> {
                Diag.log("Comando di prova")
                renderer.handleText(text)
            }
        }
        finish()
    }
}
