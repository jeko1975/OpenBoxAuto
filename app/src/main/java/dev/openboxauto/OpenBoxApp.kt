package dev.openboxauto

import android.app.Application

class OpenBoxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        ShizukuBridge.init()
        // «Dove ho parcheggiato»: salva la posizione quando l'auto si scollega.
        Parking.init(this)
        ShizukuWatch.init(this)
    }

    companion object {
        /** L'applicazione, per leggere i testi tradotti da oggetti senza Context (vedi [tr]). */
        lateinit var instance: OpenBoxApp
            private set
    }
}
