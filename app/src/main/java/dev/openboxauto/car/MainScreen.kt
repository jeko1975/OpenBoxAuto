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
import dev.openboxauto.tr

/**
 * Il template di navigazione lascia all'app tutta la superficie dello schermo dell'auto.
 *
 * Home, Indietro, App/Widget e Dividi stanno nella linguetta disegnata da noi sul bordo destro
 * ([NavRail]): i pulsanti di Android Auto, grandi e con il testo, coprivano la parte alta delle
 * app. Android Auto pero' esige almeno un'azione nella sua barra e la mostra qualche secondo dopo
 * ogni tocco: resta solo «App»/«Widget» (il microfono e' nella linguetta),
 * piccolo nell'angolo in alto a destra. Senza servizio (pagina d'attesa) c'e' anche Home,
 * perche' li' la linguetta non c'e'.
 */
class MainScreen(
    carContext: CarContext,
    private val renderer: SurfaceRenderer,
) : Screen(carContext) {

    init {
        // Schermo diviso, riquadro attivo o contenuto cambiati: si rifanno i pulsanti.
        renderer.onSplitChanged = { invalidate() }
    }

    override fun onGetTemplate(): Template {
        // App o Widget secondo cosa mostra il riquadro attivo (griglia sopra i widget, widget
        // sopra la griglia). Era il microfono, che c'e' gia' nella linguetta ("Voce").
        val icon = if (renderer.otherShowsApps) R.drawable.ic_apps else R.drawable.ic_widgets
        val apps = Action.Builder()
            .setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, icon)).build())
            .setOnClickListener { renderer.openOther() }
            .build()
        val strip = ActionStrip.Builder()
        if (!renderer.canSplit) {
            strip.addAction(
                Action.Builder().setTitle(tr(R.string.car_action_home))
                    .setOnClickListener { renderer.goHome(); renderer.reset() }.build()
            )
        }
        strip.addAction(apps)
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
