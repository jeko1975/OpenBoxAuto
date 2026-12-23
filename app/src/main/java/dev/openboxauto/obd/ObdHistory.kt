package dev.openboxauto.obd

import android.content.Context
import android.os.SystemClock
import dev.openboxauto.Diag
import dev.openboxauto.Garage
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.OpenBoxApp
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Dati OBD conservati nel tempo: storico della batteria ([BatteryHistory]), dei guasti ([FaultHistory]) e
 * registrazioni ([ObdRecorder]). [Obd] passa qui ogni stato pubblicato: si mette solo in coda, conti e scritture
 * li fa un thread suo, cosi' la lettura dell'adattatore e le lancette non aspettano il disco.
 *
 * I dati del simulatore stanno in una cartella a parte ([SIM]) e non si mescolano mai con quelli
 * dell'auto vera. Restano sul telefono; nel backup entra solo lo storico dei guasti, con la sua casella.
 */
object ObdHistory {
    const val SIM = "sim"
    private const val REAL = "auto"

    internal val io: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "OBD-storia").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1 }
    }

    internal fun run(what: String, block: () -> Unit) {
        io.execute { runCatching(block).onFailure { Diag.error(what, it) } }
    }

    internal fun every(ms: Long, what: String, block: () -> Unit) =
        io.scheduleWithFixedDelay({ runCatching(block).onFailure { Diag.error(what, it) } }, ms, ms, TimeUnit.MILLISECONDS)

    fun root(context: Context, sim: Boolean): File =
        File(context.filesDir, "obd_history/" + if (sim) SIM else REAL)

    /** La sorgente scelta adesso e' il simulatore: le schermate mostrano i suoi dati, non quelli veri. */
    fun simulated(context: Context): Boolean = ObdPrefs.source(context).kind == ObdSource.Kind.SIMULATOR

    /** Chiave dell'auto: id del garage, "sim" per il simulatore, "none" senza garage. */
    fun carKey(context: Context, sim: Boolean): String =
        if (sim) SIM else Garage.current(context)?.id ?: "none"

    /** Da [Obd], su qualunque thread, a ogni pubblicazione. */
    fun onState(s: Obd.State) {
        val context = OpenBoxApp.instance
        val battery = BatteryHistory.enabled(context)
        if (!battery && !ObdRecorder.active) return
        // L'ora di sistema delle letture si ricava qui: in coda potrebbe passare del tempo.
        val clock = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        run("dati OBD") {
            val sim = s.source == ObdSource(ObdSource.Kind.SIMULATOR).key
            if (battery) BatteryHistory.onState(context, s, sim, clock)
            ObdRecorder.onState(context, s, sim, clock)
        }
    }

    internal fun prefs(context: Context) = LauncherPrefs.prefs(context)
}
