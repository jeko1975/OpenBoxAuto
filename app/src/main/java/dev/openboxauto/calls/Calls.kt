package dev.openboxauto.calls

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import dev.openboxauto.BuildConfig
import dev.openboxauto.Diag
import dev.openboxauto.SecretFile

/**
 * I contatti della scheda «Chiamate» e l'avvio della telefonata. Solo thread principale.
 *
 * La telefonata si chiede al sistema con [TelecomManager.placeCall], non aprendo un'app: nel riquadro dell'auto non si apre niente e
 * funziona anche a telefono bloccato. Da li' in poi e' una telefonata come le altre: la schermata e l'audio li decide Android, che con
 * Android Auto collegato li affida a lui e al vivavoce dell'auto. Senza permesso si apre il tastierino col numero pronto.
 *
 * Nessun registro delle chiamate e nessun numero in arrivo: se la linea e' occupata lo si capisce dalla modalita' dell'audio.
 */
object Calls {

    enum class Start { CALLING, BUSY, NO_SIM, FAILED, MISSING }

    private val file = SecretFile("openbox_calls", "calls.bin")
    private var cache: List<CallContact>? = null

    /** Il file c'e' ma non si apre (chiave persa): i contatti vanno scelti di nuovo. */
    var unreadable = false
        private set

    val tracker = CallTracker()
    private val listeners = LinkedHashSet<() -> Unit>()

    /** Linea finta delle prove (solo debug): null = quella vera. */
    var fakeLine: Line? = null

    /** Permesso finto delle prove (solo debug): ci credono solo i contatti senza numero, vedi [CallRules.direct]. */
    var fakePermission = false

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    private fun changed() = listeners.toList().forEach { it() }

    fun contacts(context: Context): List<CallContact> = cache ?: runCatching {
        file.read(context)?.let { CallRules.fromJson(it, trials = BuildConfig.DEBUG) }
    }.onFailure {
        unreadable = true
        Diag.log("Chiamate: contatti illeggibili (${it.javaClass.simpleName})")
    }.getOrNull().orEmpty().also { cache = it }

    fun save(context: Context, contacts: List<CallContact>): Boolean = runCatching {
        file.write(context, CallRules.toJson(contacts))
        cache = contacts
        unreadable = false
    }.onFailure { Diag.log("Chiamate: contatti non salvati (${it.javaClass.simpleName})") }.isSuccess.also { if (it) changed() }

    fun allowed(context: Context): Boolean = context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    /** Un tocco e la conferma bastano; altrimenti si apre il tastierino. */
    fun direct(context: Context, c: CallContact): Boolean =
        CallRules.direct(c, allowed(context), BuildConfig.DEBUG && fakePermission) { emergency(context, it) }

    /** Nel dubbio si': il numero si vede sul tastierino e lo si chiama da li'. */
    private fun emergency(context: Context, number: String): Boolean = runCatching {
        context.getSystemService(TelephonyManager::class.java).isEmergencyNumber(number)
    }.getOrDefault(true)

    private fun line(context: Context): Line = fakeLine ?: when (val mode = context.getSystemService(AudioManager::class.java)?.mode ?: AudioManager.MODE_NORMAL) {
        AudioManager.MODE_RINGTONE -> Line.RINGING
        else -> if (mode > AudioManager.MODE_NORMAL) Line.BUSY else Line.FREE
    }

    /** Guarda la linea: ogni secondo finche' la scheda si vede, e prima di chiamare. */
    fun refresh(context: Context) {
        if (tracker.tick(line(context), SystemClock.elapsedRealtime())) changed()
    }

    private fun noSim(context: Context): Boolean = runCatching {
        val t = context.getSystemService(TelephonyManager::class.java)
        @Suppress("DEPRECATION") val slots = t.phoneCount
        slots > 0 && (0 until slots).all { t.getSimState(it) == TelephonyManager.SIM_STATE_ABSENT }
    }.getOrDefault(false)

    /** Due SIM e nessuna predefinita per le chiamate: a ogni telefonata Android chiede quale usare. */
    fun asksSim(context: Context): Boolean = runCatching {
        val t = context.getSystemService(TelephonyManager::class.java)
        @Suppress("DEPRECATION") val ready = (0 until t.phoneCount).count { t.getSimState(it) == TelephonyManager.SIM_STATE_READY }
        ready > 1 && SubscriptionManager.getDefaultVoiceSubscriptionId() == SubscriptionManager.INVALID_SUBSCRIPTION_ID
    }.getOrDefault(false)

    /** Chiede la telefonata, dopo la conferma. Le regole si ricontrollano: nel frattempo puo' essere cambiato tutto. */
    @SuppressLint("MissingPermission")
    fun call(context: Context, id: String): Start {
        val list = contacts(context)
        val c = list.firstOrNull { it.id == id } ?: return Start.MISSING
        refresh(context)
        if (!tracker.free) return Start.BUSY
        if (!direct(context, c)) return Start.FAILED
        // Nel registro il posto nell'elenco: le segnalazioni si condividono.
        val number = list.indexOf(c) + 1
        if (c.trial) Diag.log("Chiamate: avrei chiamato il contatto di prova $number")
        else {
            if (noSim(context)) return Start.NO_SIM
            val t = context.getSystemService(TelecomManager::class.java) ?: return Start.FAILED
            // Del guasto solo il tipo: il messaggio di Android puo' contenere il numero.
            runCatching { t.placeCall(uri(c), Bundle()) }.onFailure {
                Diag.log("Chiamate: contatto $number, telefonata rifiutata (${it.javaClass.simpleName})")
                return Start.FAILED
            }
            Diag.log("Chiamate: contatto $number, telefonata chiesta ad Android")
        }
        tracker.started(id, SystemClock.elapsedRealtime())
        changed()
        return Start.CALLING
    }

    private fun uri(c: CallContact): Uri = Uri.fromParts("tel", c.number, null)

    /** Il tastierino col numero pronto, che non chiama da solo. */
    fun dialIntent(c: CallContact): Intent = Intent(Intent.ACTION_DIAL, uri(c)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Lo stesso per `am start`, che lo apre nel riquadro dell'auto. */
    fun dialArgs(c: CallContact): List<String> = listOf("-a", Intent.ACTION_DIAL, "-f", "0x10000000", "-d", uri(c).toString())
}
