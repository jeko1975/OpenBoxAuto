package dev.openboxauto.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.core.graphics.drawable.IconCompat
import dev.openboxauto.R
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import dev.openboxauto.Diag

/**
 * Il template di navigazione lascia all'app tutta la superficie dello schermo dell'auto.
 * Android Auto disegna sopra solo la barra dei pulsanti: Home e Indietro agiscono sul riquadro
 * attivo, Dividi/Intero apre o chiude il secondo riquadro.
 */
class MainScreen(
    carContext: CarContext,
    private val renderer: SurfaceRenderer,
) : Screen(carContext) {

    init {
        renderer.onSplitChanged = { invalidate() }
    }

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
            .addAction(
                Action.Builder()
                    .setTitle(if (renderer.isSplit) "Intero" else "Dividi")
                    .setOnClickListener { renderer.toggleSplit() }
                    .build()
            )
            .addAction(
                // Comandi vocali ("apri YouTube", "dividi"...); il resto va all'assistente AI.
                Action.Builder()
                    .setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_mic)).build())
                    .setOnClickListener { renderer.listen() }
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
