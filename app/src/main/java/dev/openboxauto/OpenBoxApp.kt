package dev.openboxauto

import android.app.Application

class OpenBoxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        ShizukuBridge.init()
    }

    companion object {
        /** L'applicazione, per leggere i testi tradotti da oggetti senza Context (vedi [tr]). */
        lateinit var instance: OpenBoxApp
            private set
    }
}
