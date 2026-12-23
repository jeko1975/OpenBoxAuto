package dev.openboxauto

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import dev.openboxauto.car.CarTheme
import java.io.File

/**
 * Solo build di debug: imposta lo sfondo dell'auto da adb, per provare gli sfondi senza usare
 * lo schermo del telefono.
 *
 * adb shell am start -n dev.openboxauto/.DebugThemeActivity --es bg s:aurora
 * (valori: default, g:<sfumatura>, s:<scena>, img:<nome>)
 * --es import <file nell'app>   aggiunge un'immagine alla raccolta (come "Cartelle")
 * --ez wallpaper true           aggiunge lo sfondo del telefono
 * --es daynight car|sun|day|night  scelta Giorno/notte (come sul telefono)
 * --ez carnight true|false      finge il giorno/notte riferito dall'auto (come il tasto N del DHU)
 */
class DebugThemeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bg = intent.getStringExtra("bg")
        val import = intent.getStringExtra("import")
        val wallpaper = intent.getBooleanExtra("wallpaper", false)
        val dayNight = intent.getStringExtra("daynight")
        when {
            dayNight != null || intent.hasExtra("carnight") -> {
                if (intent.hasExtra("carnight")) CarTheme.setCarNight(this, intent.getBooleanExtra("carnight", false))
                if (dayNight != null) CarTheme.setDayNightMode(this, dayNight)
                Diag.log("Prova giorno/notte: scelta ${CarTheme.dayNightMode(this)}, auto ${if (CarTheme.carNight(this)) "notte" else "giorno"}, " +
                    "in vigore ${if (CarTheme.dimmed(this)) "notte" else "giorno"}")
            }
            bg != null -> CarTheme.setBackground(this, bg)
            import != null -> Thread {
                Diag.log("Prova importazione: ${CarTheme.saveImage(applicationContext, Uri.fromFile(File(import)))}; raccolta ${CarTheme.images(applicationContext)}")
            }.start()
            wallpaper -> Thread {
                Diag.log("Prova sfondo telefono: ${CarTheme.savePhoneWallpaper(applicationContext)}; raccolta ${CarTheme.images(applicationContext)}")
            }.start()
            else -> Diag.log("Sfondo di prova: manca --es bg / import / daynight / --ez wallpaper / carnight")
        }
        finish()
    }
}
