package dev.openboxauto.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import dev.openboxauto.Diag

/**
 * Il template di navigazione lascia all'app tutta la superficie dello schermo dell'auto.
 * Android Auto disegna sopra solo le barre di pulsanti: Home e Indietro per le app sul display,
 * PAN per ricevere gli scorrimenti (Android Auto li manda in modalita' pan).
 */
class MainScreen(
    carContext: CarContext,
    private val renderer: SurfaceRenderer,
) : Screen(carContext) {

    override fun onGetTemplate(): Template {
        val actions = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle("Home")
                    .setOnClickListener { renderer.goHome(); renderer.reset() }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle("Indietro")
                    .setOnClickListener { renderer.back() }
                    .build()
            )
            .build()
        val mapActions = ActionStrip.Builder()
            .addAction(Action.PAN)
            .build()
        return NavigationTemplate.Builder()
            .setActionStrip(actions)
            .setMapActionStrip(mapActions)
            .setPanModeListener { inPan -> Diag.log("Modalita' pan: $inPan") }
            .build()
    }
}
