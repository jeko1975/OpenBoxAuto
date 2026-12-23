package dev.openboxauto.car

import android.view.Display
import android.view.View

/**
 * Dice se l'auto sta mostrando OpenBoxAuto. I display dei riquadri restano accesi anche quando
 * Android Auto mostra un'altra app (le app aperte non devono chiudersi), quindi per Android le
 * nostre viste sono sempre visibili: senza questo segnale le animazioni lavorerebbero a vuoto.
 *
 * Si ferma solo il disegno: dati, posizione, OBD e musica continuano. Si usa dal thread
 * principale; lo aggiorna [SurfaceRenderer] quando la superficie arriva e quando se ne va.
 */
object CarScreen {
    private val listeners = LinkedHashSet<() -> Unit>()

    var shown = true
        set(v) {
            if (field == v) return
            field = v
            listeners.toList().forEach { it() } // copia: chi ascolta puo' togliersi
        }

    /** La vista e' su un display dell'auto che adesso non si vede. Sul telefono mai. */
    fun hides(view: View?): Boolean {
        if (shown) return false
        val display = view?.display ?: return false
        return display.displayId != Display.DEFAULT_DISPLAY
    }

    /** Da togliere con [unlisten] quando la vista si stacca. */
    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }
}
