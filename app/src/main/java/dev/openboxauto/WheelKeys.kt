package dev.openboxauto

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import dev.openboxauto.car.SurfaceRenderer

/**
 * Tasti avanti e indietro del volante per i riquadri e le schede (interruttore sul telefono).
 *
 * Android Auto manda i tasti media dell'auto all'app che crede in riproduzione. Con la funzione
 * accesa e l'auto collegata quell'app siamo noi: la sessione di [MediaRelay] copia la musica che
 * suona (anche Spotify), le resta davanti e le gira tutti i comandi tranne avanti e indietro
 * del volante. I pulsanti sullo schermo di Android Auto comandano la musica come prima.
 * - avanti/indietro cambiano il riquadro attivo nello schermo diviso, e a schermo intero la
 *   pagina (o la schermata di righe) del cruscotto; sopra un'app vanno alla musica come prima;
 * - tenuti premuti aprono o chiudono lo schermo diviso;
 * - play e pausa restano alla musica.
 * Con OpenBoxAuto non in vista (un'altra app di Android Auto) i tasti vanno alla musica.
 */
object WheelKeys {

    private const val KEY = "wheel_panes"

    /** Oltre questo tempo il tasto tenuto premuto e' una pressione lunga. */
    private const val LONG_MS = 600L

    fun enabled(context: Context): Boolean = LauncherPrefs.prefs(context).getBoolean(KEY, false)

    fun setEnabled(context: Context, on: Boolean) {
        LauncherPrefs.prefs(context).edit().putBoolean(KEY, on).apply()
        Diag.log("Avanti/indietro del volante per riquadri e schede: ${if (on) "acceso" else "spento"}")
        MediaRelay.settingChanged(context)
    }

    /** Accesa, con l'auto collegata e l'accesso alle notifiche (serve per girare i comandi alla musica). */
    fun active(context: Context): Boolean =
        enabled(context) && SurfaceRenderer.current != null && MediaListener.isEnabled(context)

    /** Sessione dell'auto da comandare, se la funzione e' accesa e OpenBoxAuto e' sullo schermo. */
    private fun renderer(context: Context): SurfaceRenderer? =
        if (enabled(context)) SurfaceRenderer.current?.takeIf { it.onScreen } else null

    private val main = Handler(Looper.getMainLooper())
    private var heldCode = 0
    private var longDone = false
    private val longPress = Runnable { fireLong("tenuto ${LONG_MS} ms") }
    private var heldRenderer: SurfaceRenderer? = null

    /**
     * Tasto media grezzo (con abbassato e rilasciato): distingue la pressione breve da quella
     * lunga. True = usato qui, non va alla musica ([toMusic] se poi non c'era niente da sfogliare).
     */
    fun onKey(context: Context, key: KeyEvent, toMusic: (next: Boolean) -> Unit): Boolean {
        val code = key.keyCode
        if (code != KeyEvent.KEYCODE_MEDIA_NEXT && code != KeyEvent.KEYCODE_MEDIA_PREVIOUS) return false
        when (key.action) {
            KeyEvent.ACTION_DOWN -> {
                if (key.repeatCount == 0) {
                    val r = renderer(context) ?: return false
                    main.removeCallbacks(longPress)
                    heldCode = code
                    heldRenderer = r
                    longDone = false
                    main.postDelayed(longPress, LONG_MS)
                    return true
                }
                if (heldCode != code) return false
                // Ripetizioni del tasto tenuto: la prima col segno di pressione lunga basta.
                if ((key.flags and KeyEvent.FLAG_LONG_PRESS) != 0 || key.repeatCount > 0) {
                    main.removeCallbacks(longPress)
                    fireLong("ripetizione ${key.repeatCount}")
                }
                return true
            }
            KeyEvent.ACTION_UP -> {
                if (heldCode != code) return false
                main.removeCallbacks(longPress)
                val r = heldRenderer
                heldCode = 0
                heldRenderer = null
                if (longDone || r == null) return true
                val next = code == KeyEvent.KEYCODE_MEDIA_NEXT
                // Niente da sfogliare (un'app a schermo intero): il tasto torna alla musica.
                if (!r.wheelStep(next)) toMusic(next)
                return true
            }
        }
        return false
    }

    private fun fireLong(why: String) {
        if (longDone) return
        longDone = true
        val r = heldRenderer ?: return
        Diag.log("Volante: pressione lunga ($why): schermo diviso")
        r.toggleSplit()
    }
}
