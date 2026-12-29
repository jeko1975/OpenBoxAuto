package dev.openboxauto

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.openboxauto.obd.ObdRecorder

/** Tiene viva l'app e sveglio il telefono mentre [ObdRecorder] registra; la notifica dice che sta registrando e la ferma. */
class RecordService : Service() {
    private var awake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) ObdRecorder.stop()
        // Va in primo piano comunque: Android chiude l'app se un servizio avviato cosi' non lo fa, anche se sta gia' finendo.
        runCatching {
            ServiceCompat.startForeground(this, ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        }.onFailure { Diag.error("registrazione in sottofondo", it); stopSelf(); return START_NOT_STICKY }
        live = this
        if (!ObdRecorder.active) stopSelf()
        else if (awake == null) awake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "openboxauto:registrazione").apply { setReferenceCounted(false); acquire(MAX_MS) }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (live === this) live = null
        awake?.release()
        awake = null
        super.onDestroy()
    }

    private fun notification(): Notification {
        val c = this
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.rec_title), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(c, 0, Intent(c, ObdRecordingsActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(c, 1, Intent(c, RecordService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_obd)
            .setContentTitle(getString(R.string.rec_now))
            .setContentIntent(open)
            .setOngoing(true)
            .setUsesChronometer(true)
            .setWhen(ObdRecorder.status.start.takeIf { it > 0 } ?: System.currentTimeMillis())
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.rec_stop), stop)
            .build()
    }

    companion object {
        private const val STOP = "dev.openboxauto.FERMA"
        private const val CHANNEL = "obd_rec"
        private const val ID = 0x0BD5
        private const val MAX_MS = 12 * 3600_000L
        private var live: RecordService? = null

        /** Solo per le registrazioni a mano, avviate con l'app davanti: se no Android puo' rifiutare. */
        fun start(context: Context) {
            if (live != null) return
            runCatching { ContextCompat.startForegroundService(context, Intent(context, RecordService::class.java)) }
                .onFailure { Diag.log("Registrazione senza servizio in sottofondo: ${it.javaClass.simpleName}") }
        }

        fun stop() { live?.stopSelf() }
    }
}
