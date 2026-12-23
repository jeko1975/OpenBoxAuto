package dev.openboxauto

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent

/**
 * Solo build di debug: tasti avanti/indietro del volante per riquadri e schede ([WheelKeys]) da adb.
 *
 * adb shell am start -n dev.openboxauto/.DebugWheelActivity --ez on true
 *   accende (o spegne) la funzione, come l'interruttore del telefono
 * --ez relay false   accende o spegne la sorgente «OpenBoxAuto» ([MediaRelay])
 * --es key next --ei hold 900   tasto next/prev alla nostra sessione, tenuto [hold] ms (0 = breve),
 *   con la stessa chiamata di Android Auto: la console del DHU non ha la pressione lunga
 * --es layout pages   cruscotto dell'auto «pages» o «scroll»
 */
class DebugWheelActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.hasExtra("relay")) MediaRelay.setEnabled(this, intent.getBooleanExtra("relay", false))
        if (intent.hasExtra("on")) WheelKeys.setEnabled(this, intent.getBooleanExtra("on", false))
        intent.getStringExtra("layout")?.let {
            LauncherPrefs.prefs(this).edit().putString("car_layout_mode", it).apply()
        }
        if (intent.hasExtra("rows")) {
            LauncherPrefs.prefs(this).edit().putInt("car_layout_rows", intent.getIntExtra("rows", 0)).apply()
        }
        intent.getStringExtra("key")?.let { k ->
            val code = if (k == "prev") KeyEvent.KEYCODE_MEDIA_PREVIOUS else KeyEvent.KEYCODE_MEDIA_NEXT
            val c = MediaRelay.controller()
            c?.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            Handler(Looper.getMainLooper()).postDelayed({
                c?.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            }, intent.getIntExtra("hold", 0).toLong())
        }
        Diag.log("Prova volante: riquadri ${WheelKeys.enabled(this)}, sorgente ${MediaRelay.enabled(this)}")
        finish()
    }
}
