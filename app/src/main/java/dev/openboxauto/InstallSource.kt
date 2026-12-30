package dev.openboxauto

import android.content.Context
import android.os.Build
import dev.openboxauto.service.Reinstall

/**
 * Provenienza registrata dal sistema per questa app, mostrata sul telefono per diagnosi.
 *
 * Android Auto puo' nascondere le app per l'auto non installate dal Play Store: per questo c'e' tools/installa.ps1. Sul Realme X2 Pro
 * (Android 11, Android Auto 18.2, modalita' sviluppatore di Android Auto attiva) OpenBoxAuto
 * compare comunque, anche se ColorOS registra ogni installazione da adb con installer "pc".
 * Se un aggiornamento di Android Auto la nascondesse, questo e' il primo dato da guardare.
 * Il 26/12/2026 e' successo in auto col Pixel 7: da qui l'app si reinstalla da sola con la provenienza dal
 * Play Store ([InstallSourceUi]), senza PC.
 */
object InstallSource {

    /** Fuori dalle preferenze "openbox*": vale per questa installazione, non va nel backup. */
    private const val PREFS = "install_source"
    private const val KEY_PENDING = "pending"
    private const val KEY_WANTED = "wanted"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Pacchetto che risulta aver installato l'app, o null. */
    fun installer(context: Context): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
        else @Suppress("DEPRECATION") context.packageManager.getInstallerPackageName(context.packageName)
    }.getOrNull()

    fun fromPlay(context: Context): Boolean = installer(context) == Reinstall.PLAY_STORE

    /**
     * Installata davvero dal Play Store, non solo dichiarata tale da adb. Li' l'app e' divisa in piu' APK (reinstallarla
     * dal solo base.apk non riesce) e ha un'altra firma: anche gli aggiornamenti arrivano solo dal Play Store.
     */
    fun reallyFromPlay(context: Context): Boolean = runCatching {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            context.packageManager.getInstallSourceInfo(context.packageName).initiatingPackageName == Reinstall.PLAY_STORE
    }.getOrDefault(false)

    /** Prima di reinstallare: l'app si chiude, l'esito lo dice alla riapertura. */
    fun begin(context: Context) { prefs(context).edit().putBoolean(KEY_PENDING, true).commit() }

    fun failed(context: Context) { prefs(context).edit().remove(KEY_PENDING).apply() }

    /** Dopo una reinstallazione, una volta sola: true se la provenienza e' rimasta, false se no; null se non ce n'e' stata una. */
    fun takeOutcome(context: Context): Boolean? {
        if (!prefs(context).getBoolean(KEY_PENDING, false)) return null
        val ok = fromPlay(context)
        prefs(context).edit().remove(KEY_PENDING).putBoolean(KEY_WANTED, ok).apply()
        return ok
    }

    /** C'era riuscita, e un aggiornamento fatto in un altro modo l'ha tolta. */
    fun lost(context: Context): Boolean = prefs(context).getBoolean(KEY_WANTED, false) && !fromPlay(context)

    /** Lascia perdere: non lo ricorda piu'. */
    fun forget(context: Context) { prefs(context).edit().remove(KEY_WANTED).apply() }

    /** null anche quando c'e' ma l'app non lo vede (ColorOS scrive «pc», che non e' un pacchetto). */
    private fun name(context: Context, pkg: String?) = pkg ?: context.getString(R.string.install_play_unknown)

    fun describe(context: Context): String {
        val pm = context.packageManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val info = pm.getInstallSourceInfo(context.packageName)
            context.getString(R.string.setup_install_source_full,
                name(context, info.installingPackageName), name(context, info.initiatingPackageName))
        } else {
            @Suppress("DEPRECATION")
            context.getString(R.string.setup_install_source, name(context, pm.getInstallerPackageName(context.packageName)))
        }
    }
}
