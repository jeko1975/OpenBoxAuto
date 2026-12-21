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
 */
class DebugThemeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bg = intent.getStringExtra("bg")
        val import = intent.getStringExtra("import")
        val wallpaper = intent.getBooleanExtra("wallpaper", false)
        when {
            bg != null -> CarTheme.setBackground(this, bg)
            import != null -> Thread {
                Diag.log("Prova importazione: ${CarTheme.saveImage(applicationContext, Uri.fromFile(File(import)))}; raccolta ${CarTheme.images(applicationContext)}")
            }.start()
            wallpaper -> Thread {
                Diag.log("Prova sfondo telefono: ${CarTheme.savePhoneWallpaper(applicationContext)}; raccolta ${CarTheme.images(applicationContext)}")
            }.start()
            else -> Diag.log("Sfondo di prova: manca --es bg / import / --ez wallpaper")
        }
        finish()
    }
}
