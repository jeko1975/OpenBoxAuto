package dev.openboxauto.adb

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import dev.openboxauto.Diag
import dev.openboxauto.PhoneUi
import dev.openboxauto.R
import dev.openboxauto.ServiceGuideActivity
import java.util.concurrent.Executors

/**
 * Notifica con risposta diretta per il codice di accoppiamento del Debug wireless. La finestra
 * con il codice e' nelle Impostazioni e si chiude se si cambia app: dalla tendina delle
 * notifiche invece si scrive il codice restando li'.
 */
object PairingNotification {

    private const val CHANNEL = "adb_pairing"
    private const val ID = 7304
    private const val KEY_CODE = "code"

    private fun manager(context: Context): NotificationManager {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL,
                context.getString(R.string.adb_pair_channel), NotificationManager.IMPORTANCE_HIGH))
        }
        return nm
    }

    /** Mostra la notifica e apre la pagina del Debug wireless nelle opzioni sviluppatore. */
    fun startPairing(context: Context) {
        show(context, context.getString(R.string.adb_pair_notif_text), input = true)
        openWirelessDebugging(context)
    }

    fun openWirelessDebugging(context: Context) {
        // ":settings:fragment_args_key" evidenzia la voce «Debug wireless» nella pagina.
        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { Diag.error("apertura delle opzioni sviluppatore", it) }
    }

    fun show(context: Context, text: String, input: Boolean, done: Boolean = false) {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT
        val guide = PendingIntent.getActivity(context, 0,
            Intent(context, ServiceGuideActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            flags or PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_link)
            .setColor(PhoneUi.ACCENT)
            .setContentTitle(context.getString(if (done) R.string.adb_pair_done_title else R.string.adb_pair_notif_title))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(guide)
            .setOnlyAlertOnce(true)
            .setAutoCancel(done)
            .setCategory(Notification.CATEGORY_STATUS)
        if (done) b.setTimeoutAfter(15_000)
        if (input) {
            val reply = PendingIntent.getBroadcast(context, 2,
                Intent(context, PairingReceiver::class.java),
                // La risposta diretta ha bisogno di una PendingIntent modificabile.
                flags or PendingIntent.FLAG_MUTABLE)
            val ri = RemoteInput.Builder(KEY_CODE).setLabel(context.getString(R.string.adb_pair_input_hint)).build()
            b.addAction(Notification.Action.Builder(null, context.getString(R.string.adb_pair_input), reply)
                .addRemoteInput(ri).build())
        }
        manager(context).notify(ID, b.build())
    }

    fun cancel(context: Context) = manager(context).cancel(ID)

    /** "123456" oppure "123456 37123" (codice e porta, se la ricerca automatica non la trova). */
    fun parse(text: String): Pair<String, Int?>? {
        val numbers = Regex("""\d+""").findAll(text).map { it.value }.toList()
        val code = numbers.firstOrNull { it.length == 6 } ?: return null
        val port = numbers.firstOrNull { it.length in 4..5 }?.toInt()?.takeIf { it in 1024..65535 }
        return code to port
    }

    internal fun codeFrom(intent: Intent): String? =
        RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_CODE)?.toString()

    private val executor = Executors.newSingleThreadExecutor { Thread(it, "accoppiamento") }

    /** Accoppia e poi avvia il servizio, aggiornando la notifica a ogni passo. */
    fun pairAndStart(context: Context, input: String, finish: () -> Unit = {}) {
        val app = context.applicationContext
        val parsed = parse(input)
        if (parsed == null) {
            show(app, app.getString(R.string.adb_pair_bad_code), input = true)
            finish()
            return
        }
        show(app, app.getString(R.string.adb_pair_working), input = false)
        executor.execute {
            try {
                ServiceStarter.pair(app, parsed.first, parsed.second)
                show(app, app.getString(R.string.adb_pair_starting), input = false)
                val ok = ServiceStarter.start(app, "dopo l'accoppiamento")
                show(app, if (ok) app.getString(R.string.adb_pair_done_text) else ServiceStarter.statusText(),
                    input = false, done = true)
            } catch (e: AdbPairing.WrongCodeException) {
                show(app, app.getString(R.string.adb_pair_wrong_code), input = true)
            } catch (e: ServiceStarter.PairingPortNotFound) {
                show(app, app.getString(R.string.adb_pair_no_dialog), input = true)
            } catch (t: Throwable) {
                show(app, app.getString(R.string.adb_pair_error, t.message ?: t.javaClass.simpleName), input = true)
            } finally {
                finish()
            }
        }
    }
}

/** Risposta diretta della notifica: il codice scritto dall'utente. */
class PairingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val code = PairingNotification.codeFrom(intent) ?: return
        val pending = goAsync()
        PairingNotification.pairAndStart(context, code) { pending.finish() }
    }
}
