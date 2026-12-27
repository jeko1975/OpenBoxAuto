package dev.openboxauto

import android.app.Activity
import android.os.Bundle
import dev.openboxauto.smarthome.SmartAction
import dev.openboxauto.smarthome.SmartHome
import dev.openboxauto.smarthome.SmartIcon
import dev.openboxauto.smarthome.SmartRules

/**
 * Solo build di debug: pulsanti finti nella Domotica, per guardare la scheda senza dispositivi veri.
 *
 * adb shell am start -n dev.openboxauto/.DebugSmartActivity --ei fill 5
 *   i pulsanti di prova diventano 5 (0 li toglie); quelli dell'utente restano. «Luce scale» risponde (Inviato),
 *   «Presa garage» viene rifiutata, gli altri non partono; «Cancello» chiede la conferma.
 *   con --es names "'Stairs light|Garage socket'" si chiamano cosi', nello stesso ordine (video e schermate in un'altra lingua)
 */
class DebugSmartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mine = SmartHome.actions(this).filter { !it.id.startsWith(PREFIX) }
        val room = (SmartRules.MAX_ACTIONS - mine.size).coerceAtLeast(0)
        val names = intent.getStringExtra("names")?.split('|')
        val fake = NAMES.take(intent.getIntExtra("fill", 0).coerceIn(0, room)).mapIndexed { i, (name, icon) ->
            val url = when (i) { 0 -> "https://example.com/"; 1 -> "https://example.com/404"; else -> "https://example.invalid/$i" }
            SmartAction("$PREFIX$i", names?.getOrNull(i) ?: name, icon, url, false, icon == SmartIcon.GATE)
        }
        Diag.log("Prova domotica: ${fake.size} pulsanti finti, salvati ${SmartHome.save(this, mine + fake)}")
        finish()
    }

    private companion object {
        const val PREFIX = "prova-"
        val NAMES = listOf("Luce scale" to SmartIcon.LIGHT, "Presa garage" to SmartIcon.POWER, "Cancello" to SmartIcon.GATE,
            "Tapparelle soggiorno" to SmartIcon.SHUTTER, "Arrivo a casa" to SmartIcon.HOME, "Buonanotte" to SmartIcon.ROUTINE,
            "Luci giardino" to SmartIcon.LIGHT, "Irrigazione" to SmartIcon.POWER, "Portone" to SmartIcon.GATE,
            "Tende da sole terrazzo" to SmartIcon.SHUTTER, "Esco di casa" to SmartIcon.HOME, "Riscaldamento acceso" to SmartIcon.ROUTINE)
    }
}
