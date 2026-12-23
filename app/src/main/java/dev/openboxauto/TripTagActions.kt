package dev.openboxauto

import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon

/**
 * «Lavoro» e «Personale» per il viaggio appena finito, dentro la notifica del parcheggio ([Parking]): e' l'unica
 * che arriva a fine viaggio, e un'altra apposta non serve. Senza parcheggio salvato si etichetta dal diario.
 */
object TripTagActions {
    private const val EXTRA_ID = "trip"
    private const val EXTRA_TAG = "tag"
    /** La posizione si salva allo scollegamento: il viaggio finito molto prima non e' quello di adesso. */
    private const val NEAR_MS = 15 * 60_000L

    /** Aggiunge i pulsanti a [b] se nel diario c'e' il viaggio finito con la sosta delle [parkedAt]. */
    fun add(context: Context, b: Notification.Builder, parkedAt: Long) {
        runCatching {
            if (!TripLog.enabled(context)) return
            val t = TripLog.store(context).last()?.takeIf { matches(it, parkedAt) } ?: return
            for (tag in listOf(TripTag.WORK, TripTag.PERSONAL)) {
                val on = t.tag == tag
                val i = Intent(context, TripTagReceiver::class.java).putExtra(EXTRA_ID, t.id).putExtra(EXTRA_TAG, (if (on) TripTag.NONE else tag).key)
                val p = PendingIntent.getBroadcast(context, tag.ordinal, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                b.addAction(Notification.Action.Builder(null as Icon?, (if (on) "✓ " else "") + context.getString(tag.labelRes), p).build())
            }
        }.onFailure { Diag.error("etichetta nella notifica", it) }
    }

    internal fun matches(t: TripRecord, parkedAt: Long) = TripRules.significant(t) && parkedAt - t.end in -NEAR_MS..NEAR_MS

    fun onTap(context: Context, i: Intent) {
        val id = i.getLongExtra(EXTRA_ID, 0L)
        if (id == 0L) return
        TripLog.setTag(context, id, TripTag.of(i.getStringExtra(EXTRA_TAG)))
        Parking.renotify(context)
    }
}

class TripTagReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = TripTagActions.onTap(context.applicationContext, intent)
}
