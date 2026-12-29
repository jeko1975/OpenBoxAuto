package dev.openboxauto

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Cosa serve a OpenBoxAuto e se c'e' gia': la usano "Da sistemare" in cima alla configurazione
 * ([MainActivity]) e la configurazione guidata ([SetupGuideActivity]). Solo letture: le
 * richieste di permesso le fanno le Activity.
 */
object SetupChecks {

    const val ANDROID_AUTO_PACKAGE = "com.google.android.projection.gearhead"

    const val STAY_ON = "stay_on_while_plugged_in"
    const val FORCE_RESIZABLE = "force_resizable_activities"

    const val ADB_KEY_TIME = "adb_allowed_connection_time"

    /** Resta attivo con qualsiasi carica: USB, alimentatore e senza fili (1|2|4). */
    const val STAY_ON_ALL = "7"

    fun granted(context: Context, permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun installed(context: Context, pkg: String) =
        runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess

    // ---- servizio (avvio interno con il Debug wireless) ----
    fun serviceReady() = ServiceBridge.service != null
    fun servicePaired(context: Context) = dev.openboxauto.adb.ServiceStarter.paired(context)
    fun wifi(context: Context) = dev.openboxauto.adb.ServiceStarter.wifiConnected(context)

    // ---- permessi ----
    fun location(context: Context) = granted(context, Manifest.permission.ACCESS_FINE_LOCATION)
    fun microphone(context: Context) = granted(context, Manifest.permission.RECORD_AUDIO)
    fun calendar(context: Context) = granted(context, Manifest.permission.READ_CALENDAR)
    fun notifications(context: Context) = MediaListener.isEnabled(context)

    /** Notifiche dell'app accese: servono per l'accoppiamento e per l'avviso "servizio fermo" ([ServiceWatch]). */
    fun appNotifications(context: Context) = ServiceWatch.notificationsAllowed(context)

    /** La scheda Agenda e' accesa sull'auto o sulla dashboard del telefono. */
    fun calendarCardOn(context: Context) =
        WidgetPrefs.enabledIds(context, false).contains("calendar") ||
            WidgetPrefs.enabledIds(context, true).contains("calendar")

    // ---- opzioni sviluppatore ----
    /**
     * Da Android 17 l'app legge sempre 0 ([dev.openboxauto.adb.ServiceStarter.debugSettingsHidden]):
     * li' vale come prova il servizio collegato, che senza opzioni sviluppatore non partirebbe.
     */
    fun developerOptions(context: Context) =
        Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 0 ||
            serviceReady()

    fun stayAwake(context: Context) =
        Settings.Global.getInt(context.contentResolver, Settings.Global.STAY_ON_WHILE_PLUGGED_IN, 0) != 0

    /** Null se Android non la lascia leggere. */
    fun forceResizable(context: Context): Boolean? =
        runCatching { Settings.Global.getInt(context.contentResolver, FORCE_RESIZABLE, 0) != 0 }.getOrNull()

    /**
     * «Disattiva timeout autorizzazione adb» acceso: l'accoppiamento non scade. Altrimenti Android lo dimentica dopo 7
     * giorni anche se lo si usa: i collegamenti col Debug wireless non spostano la scadenza, solo quelli USB
     * (`AdbDebuggingManager`, da Android 11 in poi). Null se Android non la lascia leggere.
     */
    fun pairingKept(context: Context): Boolean? =
        runCatching { Settings.Global.getString(context.contentResolver, ADB_KEY_TIME)?.trim() == "0" }.getOrNull()

    /** Realme, Oppo e OnePlus recenti: ColorOS, con il "monitoraggio autorizzazione" che limita la shell di adb. */
    fun isColorOs(): Boolean =
        Build.MANUFACTURER.lowercase() in setOf("realme", "oppo", "oneplus") ||
            systemProperty("persist.sys.permission.enable").isNotEmpty()

    /**
     * "Disabilita il monitoraggio autorizzazione" di ColorOS: true se acceso (la proprieta'
     * persist.sys.permission.enable vale false), null se non si legge.
     */
    fun colorOsMonitoringDisabled(): Boolean? = when (systemProperty("persist.sys.permission.enable")) {
        "false" -> true
        "true" -> false
        else -> null
    }

    private fun systemProperty(name: String): String = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
            .invoke(null, name) as String
    }.getOrDefault("")

    // ---- dove portare l'utente ----

    /** Avvia la prima Intent che Android sa aprire; false se nessuna. */
    fun open(context: Context, vararg intents: Intent): Boolean {
        for (i in intents) {
            try {
                context.startActivity(i)
                return true
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        return false
    }

    fun appDetails(pkg: String) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))

    fun playStore(pkg: String) = arrayOf(
        Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")),
        Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg")),
    )

    /** Impostazioni di Android Auto (su Android 10+ non ha icona nel launcher). */
    fun androidAutoSettings(context: Context): Array<Intent> = listOfNotNull(
        Intent("$ANDROID_AUTO_PACKAGE.SETTINGS").setPackage(ANDROID_AUTO_PACKAGE),
        Intent().setClassName(ANDROID_AUTO_PACKAGE, "$ANDROID_AUTO_PACKAGE.companion.settings.DefaultSettingsActivity"),
        context.packageManager.getLaunchIntentForPackage(ANDROID_AUTO_PACKAGE),
        appDetails(ANDROID_AUTO_PACKAGE),
    ).toTypedArray()

    fun developerSettings() = arrayOf(
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )

    fun aboutPhone() = arrayOf(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS), Intent(Settings.ACTION_SETTINGS))
}
