package dev.openboxauto

import android.app.Activity
import android.os.Bundle

/**
 * Solo build di debug: finge una manovra di Google Maps per la scheda «Navigazione», per
 * provarla (freccia animata, testi) senza guidare.
 *
 * adb shell am start -n dev.openboxauto/.DebugNavActivity --es distance "'150 m'" --es street "'Via Roma'"
 * --es arrival "'10 min · 17:20'"   sottotesto (facoltativo)
 * --ez arrow true                   con una freccia (svolta a destra, come la large icon di Maps)
 * --ez stop true                    toglie la manovra finta
 */
class DebugNavActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra("stop", false)) {
            Diag.log("Navigazione di prova: tolta")
            NavInfo.setForTest(null)
        } else {
            val state = NavInfo.State(
                distance = intent.getStringExtra("distance") ?: "300 m",
                street = intent.getStringExtra("street") ?: "Via di prova",
                arrival = intent.getStringExtra("arrival") ?: "",
                arrow = if (intent.getBooleanExtra("arrow", false))
                    android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_turn) else null,
                key = "prova",
            )
            Diag.log("Navigazione di prova: ${state.distance} · ${state.street}")
            NavInfo.setForTest(state)
        }
        finish()
    }
}
