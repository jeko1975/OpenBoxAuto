package dev.openboxauto

import android.app.Application

class OpenBoxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ShizukuBridge.init()
    }
}
