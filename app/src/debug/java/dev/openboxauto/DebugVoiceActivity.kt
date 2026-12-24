package dev.openboxauto

import android.app.Activity
import android.os.Bundle
import dev.openboxauto.car.SurfaceRenderer
import dev.openboxauto.car.TextField

/**
 * Solo build di debug: passa un comando vocale gia' trascritto alla sessione dell'auto,
 * per provare l'interpretazione senza parlare.
 *
 * adb shell am start -n dev.openboxauto/.DebugVoiceActivity --es text "'apri youtube a destra'"
 *
 * Con `--ez edit true` (senza text) preme «Modifica» della linguetta: accende o spegne la
 * modifica del cruscotto nel riquadro attivo, che dal PC non si raggiunge con i tocchi.
 *
 * Con `--es keys "perché 👍" --ei display N` scrive nel campo attivo del display, come la tastiera dell'auto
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
                renderer.keyboard.type(intent.getIntExtra("display", -1), TextField(1, 0, ""), intent.getStringExtra("keys")!!)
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
