package dev.openboxauto

import android.app.Activity
import android.os.Bundle
import dev.openboxauto.car.CarTheme

/**
 * Solo build di debug: imposta lo sfondo dell'auto da adb, per provare gli sfondi senza usare
 * lo schermo del telefono.
 *
 * adb shell am start -n dev.openboxauto/.DebugThemeActivity --es bg s:aurora
 * (valori: default, g:<sfumatura>, s:<scena>, image)
 */
class DebugThemeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bg = intent.getStringExtra("bg")
        if (bg == null) Diag.log("Sfondo di prova: manca --es bg") else CarTheme.setBackground(this, bg)
        finish()
    }
}
