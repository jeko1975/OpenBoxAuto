package dev.openboxauto

import android.app.Activity
import android.os.Bundle
import dev.openboxauto.calls.CallContact
import dev.openboxauto.calls.CallRules
import dev.openboxauto.calls.Calls
import dev.openboxauto.calls.Line

/**
 * Solo build di debug: la scheda «Chiamate» senza chiamare nessuno.
 *
 * adb shell am start -n dev.openboxauto/.DebugCallsActivity --ei fill 5
 *   i contatti di prova diventano 5 (0 li toglie); quelli dell'utente restano. Sono **senza numero**: toccarli fa tutto il percorso, ma al posto
 *   della telefonata il registro scrive «avrei chiamato» (o «avrei aperto il tastierino», senza permesso).
 *   con --es names "'Anna|Garage'" si chiamano cosi' (video e schermate in un'altra lingua)
 * --ez permission true   i soli contatti di prova si comportano come col permesso di telefonare: conferma e «avrei chiamato». Android non concede
 *   niente e per i contatti veri conta sempre il permesso vero. Vale finche' l'app resta aperta; --ez permission false lo toglie
 * --es line free|ringing|busy   linea finta, finche' l'app resta aperta; --es line real la toglie
 */
class DebugCallsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.hasExtra("fill")) {
            val names = intent.getStringExtra("names")?.split('|') ?: NAMES
            var list = Calls.contacts(this).filterNot { it.trial }
            repeat(intent.getIntExtra("fill", 0).coerceIn(0, CallRules.MAX_CONTACTS - list.size)) { i ->
                list = list + CallContact("prova-$i", names.getOrElse(i) { NAMES[it] }, "", CallRules.freeColor(list))
            }
            Diag.log("Prova chiamate: ${list.count { it.trial }} contatti finti, salvati ${Calls.save(this, list)}")
        }
        if (intent.hasExtra("permission")) {
            Calls.fakePermission = intent.getBooleanExtra("permission", false)
            Diag.log("Prova chiamate: permesso finto ${Calls.fakePermission}")
        }
        intent.getStringExtra("line")?.let { l ->
            Calls.fakeLine = Line.entries.firstOrNull { it.name.equals(l, true) }
            Diag.log("Prova chiamate: linea ${Calls.fakeLine ?: "vera"}")
        }
        finish()
    }

    private companion object {
        val NAMES = listOf("Anna", "Officina Bellosguardo", "Leo", "Zia Pina", "Marco B.", "Sofia")
    }
}
