package dev.openboxauto.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import dev.openboxauto.Diag
import dev.openboxauto.R

/**
 * Il template di navigazione lascia all'app tutta la superficie dello schermo dell'auto.
 *
 * Home, Indietro, App/Widget e Dividi stanno nella linguetta disegnata da noi sul bordo destro
 * ([NavRail]): i pulsanti di Android Auto, grandi e con il testo, coprivano la parte alta delle
 * app. Android Auto pero' esige almeno un'azione nella sua barra, quindi resta solo il microfono,
 * piccolo nell'angolo in alto a destra. Senza Shizuku (pagina di prova) restano i pulsanti
 * testuali, perche' li' la linguetta non c'e'.
 */
class MainScreen(
    carContext: CarContext,
    private val renderer: SurfaceRenderer,
) : Screen(carContext) {

    init {
        renderer.onSplitChanged = { invalidate() }
    }

    override fun onGetTemplate(): Template {
        val mic = Action.Builder()
            // Comandi vocali ("apri YouTube", "dividi"...); il resto va all'assistente AI.
            .setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_mic)).build())
            .setOnClickListener { renderer.listen() }
            .build()
        val strip = ActionStrip.Builder()
        if (!renderer.canSplit) {
            strip.addAction(
                Action.Builder().setTitle("Home")
                    .setOnClickListener { renderer.goHome(); renderer.reset() }.build()
            )
        }
        strip.addAction(mic)
        val mapActions = ActionStrip.Builder()
            .addAction(Action.PAN)
            .build()
        return NavigationTemplate.Builder()
            .setActionStrip(strip.build())
            .setMapActionStrip(mapActions)
            .setPanModeListener { inPan -> Diag.log("Modalita' pan: $inPan") }
            .build()
    }
}
