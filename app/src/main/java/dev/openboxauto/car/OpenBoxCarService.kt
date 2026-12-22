package dev.openboxauto.car

import android.content.Intent
import android.content.res.Configuration
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import dev.openboxauto.MediaRelay

/** Punto d'ingresso per Android Auto. */
class OpenBoxCarService : CarAppService() {

    // App installata fuori dal Play Store e per uso personale: accettiamo qualsiasi host.
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    @Deprecated("Sostituito da onCreateSession(SessionInfo) nelle librerie recenti")
    override fun onCreateSession(): Session = OpenBoxSession()
}

class OpenBoxSession : Session() {
    // Segue la posizione durante la sessione e la salva alla fine (scheda «Parcheggio»).
    init { lifecycle.addObserver(dev.openboxauto.Parking.sessionObserver) }
    init {
        // Tasti del volante per le app non media di Android Auto (MediaRelay), se accesi:
        // la sessione media vive finche' l'auto e' collegata.
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) = MediaRelay.acquire(carContext, "auto")
            override fun onDestroy(owner: LifecycleOwner) {
                MediaRelay.release("auto")
                MediaRelay.release("impostazione") // acceso con l'auto gia' collegata
            }
        })
    }

    override fun onCreateScreen(intent: Intent): Screen {
        // Giorno/notte dell'auto (fari, sensore o orario, lo decide l'auto): scurisce lo sfondo.
        CarTheme.setCarNight(carContext, carContext.isDarkMode)
        // Servizio fermo (di solito dopo un riavvio del telefono senza Wi-Fi): avviso anche sul telefono,
        // con la guida per riavviarlo; l'auto mostra la pagina d'attesa.
        dev.openboxauto.ServiceWatch.checkLater(carContext, "sessione Android Auto")
        val renderer = SurfaceRenderer(carContext, lifecycle)
        // Manovra di Maps al quadro strumenti / head-up display dell'auto.
        runCatching { ClusterNav(carContext, lifecycle) }.onFailure { dev.openboxauto.Diag.error("quadro strumenti", it) }
        return MainScreen(carContext, renderer)
    }

    override fun onCarConfigurationChanged(newConfiguration: Configuration) {
        CarTheme.setCarNight(carContext, carContext.isDarkMode)
    }
}
