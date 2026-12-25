package dev.openboxauto

import android.app.Application
import android.content.Context
import dev.openboxauto.crash.CrashLog

class OpenBoxApp : Application() {
    /** Il processo del ricevitore AirPlay (mirror/AirPlayService.kt): li' non serve niente del resto. */
    private val airPlay by lazy { getProcessName().endsWith(":airplay") }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        if (airPlay) return
        CrashLog.install(base)
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        if (airPlay) return
        CrashLog.start(this)
        // «Dove ho parcheggiato»: salva la posizione quando l'auto si scollega.
        Parking.init(this)
        // Scadenza della sosta: avvisi arretrati e allarmi persi (arresto forzato, permesso tolto).
        runCatching { ParkTimer.init(this) }.onFailure { Diag.error("scadenza della sosta", it) }
        ServiceWatch.init(this)
        // Promemoria delle scadenze del garage: controllo periodico e uno subito.
        runCatching {
            GarageReminder.schedule(this)
            GarageReminder.check(this)
        }.onFailure { Diag.error("promemoria del garage", it) }
        // Backup automatico: un arresto forzato dell'app toglie il lavoro periodico.
        runCatching { AutoBackup.schedule(this) }.onFailure { Diag.error("backup automatico", it) }
    }

    companion object {
        /** L'applicazione, per leggere i testi tradotti da oggetti senza Context (vedi [tr]). */
        lateinit var instance: OpenBoxApp
            private set

        /** Null sul PC, nei test. */
        val orNull: OpenBoxApp? get() = if (::instance.isInitialized) instance else null
    }
}
