package dev.openboxauto.radio

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.Diag

/**
 * La radio riparte quando si collega il Bluetooth scelto (l'autoradio), con le regole di [RadioResume]: solo se suonava quando
 * si e' scollegato. Di base non e' scelto nessuno, e allora Android non chiama neanche l'app.
 */
internal object RadioBluetooth {
    private const val KEY = "radio_bluetooth"

    /** Gli indirizzi scelti. */
    fun chosen(c: Context): Set<String> = LauncherPrefs.prefs(c).getStringSet(KEY, null).orEmpty()
    fun enabled(c: Context) = chosen(c).isNotEmpty()

    fun choose(c: Context, some: Set<String>) {
        LauncherPrefs.prefs(c).edit().putStringSet(KEY, some).apply()
        c.packageManager.setComponentEnabledSetting(ComponentName(c, BluetoothReceiver::class.java),
            if (some.isEmpty()) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        if (some.isEmpty()) RadioResume.onBluetooth(false)
        Diag.log("Radio: riparte col Bluetooth, scelti ${some.size}")
    }

    /** Da Android 12 i dispositivi abbinati si vedono solo col permesso. */
    fun allowed(c: Context) = Build.VERSION.SDK_INT < 31 || c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** I dispositivi abbinati che suonano: (indirizzo, nome). Vuoto anche a Bluetooth spento. */
    @SuppressLint("MissingPermission")
    fun paired(c: Context): List<Pair<String, String>> = runCatching {
        if (!allowed(c)) emptyList() else c.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty().filter { d ->
            d.bluetoothClass?.let { it.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO || it.hasService(BluetoothClass.Service.AUDIO) } ?: true
        }.map { it.address to (it.name ?: it.address) }.sortedBy { it.second.lowercase() }
    }.onFailure { Diag.error("bluetooth", it) }.getOrDefault(emptyList())
}

/**
 * Un dispositivo audio Bluetooth si e' collegato o scollegato. E' un messaggio che Android da' anche all'app chiusa, e da li' la
 * radio puo' partire; lo manda il Bluetooth, che non e' il sistema, percio' e' «exported»: nessun'altra app puo' mandarlo.
 */
class BluetoothReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != ACTION) return
        @Suppress("DEPRECATION") val who = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)?.address
        if (who == null || who !in RadioBluetooth.chosen(c)) return
        when (i.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)) {
            BluetoothProfile.STATE_CONNECTED -> {
                Diag.log("Radio: Bluetooth dell'auto collegato")
                RadioResume.onBluetooth(true)
                // Senza, Android puo' fermare l'app prima che siano passati i secondi di attesa.
                val wait = goAsync()
                Handler(Looper.getMainLooper()).postDelayed({ wait.finish() }, ResumeRules.SETTLE_MS + 2_000)
            }
            BluetoothProfile.STATE_DISCONNECTED -> RadioResume.onBluetooth(false)
        }
    }

    private companion object { const val ACTION = "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED" }
}
