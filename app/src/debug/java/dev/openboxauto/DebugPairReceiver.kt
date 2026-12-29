package dev.openboxauto

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Prova dell'accoppiamento senza aprire niente: una schermata sopra la finestra «Associa dispositivo con codice» la chiude,
 * e con lei la sua porta. Solo dalla shell (permesso DUMP):
 * `am broadcast -n dev.openboxauto/.DebugPairReceiver --es code "123456 37123"`
 */
class DebugPairReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        dev.openboxauto.adb.PairingNotification.pairAndStart(context, intent.getStringExtra("code").orEmpty()) { pending.finish() }
    }
}
