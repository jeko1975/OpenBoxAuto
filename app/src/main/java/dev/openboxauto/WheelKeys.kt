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
    private val press = WheelPress()
    private val longPress = Runnable { fireLong("tenuto ${LONG_MS} ms") }
    private var heldRenderer: SurfaceRenderer? = null

    /**
     * Tasto media grezzo (con abbassato e rilasciato): distingue la pressione breve da quella
     * lunga. True = usato qui, non va alla musica ([toMusic] se poi non c'era niente da sfogliare).
     */
    fun onKey(context: Context, key: KeyEvent, toMusic: (next: Boolean) -> Unit): Boolean {
        val r = renderer(context)
        val act = press.key(key.keyCode, key.action, key.repeatCount, ours = r != null)
        if (act != WheelPress.Act.MUSIC) main.removeCallbacks(longPress)
        when (act) {
            WheelPress.Act.MUSIC -> return false
            WheelPress.Act.HOLD -> {
                heldRenderer = r
                main.postDelayed(longPress, LONG_MS)
            }
            WheelPress.Act.REPEAT -> fireLong("ripetizione ${key.repeatCount}")
            WheelPress.Act.RELEASED -> heldRenderer = null
            WheelPress.Act.SHORT -> {
                val held = heldRenderer
                heldRenderer = null
                val next = key.keyCode == KeyEvent.KEYCODE_MEDIA_NEXT
                // Niente da sfogliare (un'app a schermo intero): il tasto torna alla musica.
                if (held != null && !held.wheelStep(next)) toMusic(next)
            }
        }
        return true
    }

    private fun fireLong(why: String) {
        if (!press.long()) return
        val r = heldRenderer ?: return
        Diag.log("Volante: pressione lunga ($why): schermo diviso")
        r.toggleSplit()
    }
}

/**
 * Pressione breve o lunga dei tasti avanti e indietro, senza Android (test: WheelKeysTest).
 * Decide solo di chi e' il tasto: lo schermo e il tempo li tiene [WheelKeys].
 */
internal class WheelPress {
    enum class Act {
        /** Non e' per i riquadri: va alla musica. */
        MUSIC,
        /** Appena premuto: parte il tempo della pressione lunga. */
        HOLD,
        /** Ripetizione del tasto tenuto: e' una pressione lunga. */
        REPEAT,
        /** Rilasciato dopo una pressione lunga: gia' fatto tutto. */
        RELEASED,
        /** Rilasciato in tempo: pressione breve. */
        SHORT,
    }

    private var held = 0
    private var longDone = false

    /** [ours] = la funzione e' accesa e OpenBoxAuto e' sullo schermo: conta solo quando si preme. */
    fun key(code: Int, action: Int, repeat: Int, ours: Boolean): Act {
        if (code != KeyEvent.KEYCODE_MEDIA_NEXT && code != KeyEvent.KEYCODE_MEDIA_PREVIOUS) return Act.MUSIC
        return when (action) {
            KeyEvent.ACTION_DOWN -> when {
                repeat > 0 -> if (held == code) Act.REPEAT else Act.MUSIC
                !ours -> Act.MUSIC
                else -> { held = code; longDone = false; Act.HOLD }
            }
            KeyEvent.ACTION_UP -> when {
                held != code -> Act.MUSIC
                else -> { held = 0; if (longDone) Act.RELEASED else Act.SHORT }
            }
            else -> Act.MUSIC
        }
    }

    /** Pressione lunga (tempo scaduto o ripetizione): true una volta sola per pressione. */
    fun long(): Boolean {
        if (longDone) return false
        longDone = true
        return true
    }
}
