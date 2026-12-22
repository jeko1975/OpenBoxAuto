package dev.openboxauto

import android.app.Application

class OpenBoxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        // «Dove ho parcheggiato»: salva la posizione quando l'auto si scollega.
        Parking.init(this)
        ServiceWatch.init(this)
        // Promemoria delle scadenze del garage: controllo periodico e uno subito.
        runCatching {
            GarageReminder.schedule(this)
            GarageReminder.check(this)
        }.onFailure { Diag.error("promemoria del garage", it) }
    }

    companion object {
        /** L'applicazione, per leggere i testi tradotti da oggetti senza Context (vedi [tr]). */
        lateinit var instance: OpenBoxApp
            private set
    }
}
