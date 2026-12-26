package dev.openboxauto

import android.content.Context
import android.os.Build

/**
 * Provenienza registrata dal sistema per questa app, mostrata sul telefono per diagnosi.
 *
 * Android Auto puo' nascondere le app per l'auto non installate dal Play Store: per questo c'e' tools/installa.ps1. Sul Realme X2 Pro
 * (Android 11, Android Auto 18.2, modalita' sviluppatore di Android Auto attiva) OpenBoxAuto
 * compare comunque, anche se ColorOS registra ogni installazione da adb con installer "pc".
 * Se un aggiornamento di Android Auto la nascondesse, questo e' il primo dato da guardare.
 */
object InstallSource {

    fun describe(context: Context): String {
        val pm = context.packageManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val info = pm.getInstallSourceInfo(context.packageName)
            context.getString(R.string.setup_install_source_full,
                info.installingPackageName.toString(), info.initiatingPackageName.toString())
        } else {
            @Suppress("DEPRECATION")
            context.getString(R.string.setup_install_source, pm.getInstallerPackageName(context.packageName).toString())
        }
    }
}
