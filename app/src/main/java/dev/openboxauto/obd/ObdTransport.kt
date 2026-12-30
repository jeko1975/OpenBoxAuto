package dev.openboxauto.obd

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import dev.openboxauto.Diag
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * Canale di byte verso un adattatore ELM327. Il protocollo ([Elm327]) non sa come arrivano i
 * byte: Bluetooth classico (SPP), Bluetooth LE ([BleTransport]), Wi-Fi ([ObdWifi]) e il simulatore.
 */
interface ObdTransport : Closeable {
    /** Collega (bloccante). Eccezione se non riesce. */
    @Throws(IOException::class)
    fun open()

    val input: InputStream
    val output: OutputStream
}

/** Permesso Bluetooth mancante (da Android 12: BLUETOOTH_CONNECT). */
class ObdPermissionException : IOException("permesso Bluetooth mancante")

/** Bluetooth spento. */
class ObdBluetoothOffException : IOException("Bluetooth spento")

/**
 * Adattatore scelto, salvato in [ObdPrefs] come testo: "bt:<indirizzo>" (Bluetooth classico),
 * "ble:<indirizzo>" (Bluetooth LE), "wifi:<indirizzo>:<porta>", "usb:<costruttore>:<modello>", "sim" o "" (nessuno).
 */
data class ObdSource(val kind: Kind, val address: String = "") {
    enum class Kind { NONE, BLUETOOTH, BLE, WIFI, USB, SIMULATOR }

    /** Adattatore Bluetooth (classico o LE): servono il Bluetooth acceso e il suo permesso. */
    val isBluetooth: Boolean get() = kind == Kind.BLUETOOTH || kind == Kind.BLE

    val key: String
        get() = when (kind) {
            Kind.NONE -> ""
            Kind.BLUETOOTH -> "bt:$address"
            Kind.BLE -> "ble:$address"
            Kind.WIFI -> "wifi:$address"
            Kind.USB -> "usb:$address"
            Kind.SIMULATOR -> "sim"
        }

    fun transport(context: Context): ObdTransport? = when (kind) {
        Kind.NONE -> null
        Kind.BLUETOOTH -> BluetoothSppTransport(context.applicationContext, address)
        Kind.BLE -> BleTransport(context.applicationContext, address)
        Kind.WIFI -> ObdWifi.transport(context.applicationContext, address)
        Kind.USB -> ObdUsb.Transport(context.applicationContext, address)
        Kind.SIMULATOR -> SimulatorTransport()
    }

    companion object {
        val NONE = ObdSource(Kind.NONE)

        fun parse(key: String?): ObdSource = when {
            key == null || key.isBlank() -> NONE
            key == "sim" -> ObdSource(Kind.SIMULATOR)
            key.startsWith("bt:") -> ObdSource(Kind.BLUETOOTH, key.removePrefix("bt:"))
            key.startsWith("ble:") -> ObdSource(Kind.BLE, key.removePrefix("ble:"))
            key.startsWith("usb:") -> ObdSource(Kind.USB, key.removePrefix("usb:"))
            key.startsWith("wifi:") -> ObdWifi.parse(key.removePrefix("wifi:"))?.let { ObdSource(Kind.WIFI, it.toString()) } ?: NONE
            else -> NONE
        }
    }
}

/** Permessi Bluetooth per collegarsi a un dispositivo accoppiato. */
object ObdBluetooth {
    /** Da Android 12 serve BLUETOOTH_CONNECT (a runtime); fino ad Android 11 bastano i permessi normali. */
    val runtimePermission: String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Manifest.permission.BLUETOOTH_CONNECT else null

    fun hasPermission(context: Context): Boolean = runtimePermission == null ||
        context.checkSelfPermission(runtimePermission) == PackageManager.PERMISSION_GRANTED

    fun isEnabled(context: Context): Boolean =
        runCatching { context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true }.getOrDefault(false)

    /** Dispositivo accoppiato; [le] se parla solo Bluetooth LE. */
    data class Device(val address: String, val name: String, val le: Boolean)

    /** Dispositivi accoppiati. Vuoto senza permesso o con il Bluetooth spento. */
    @SuppressLint("MissingPermission")
    fun bonded(context: Context): List<Device> {
        if (!hasPermission(context)) return emptyList()
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
        return runCatching {
            adapter.bondedDevices.orEmpty().map {
                Device(it.address, runCatching { it.name }.getOrNull() ?: it.address,
                    it.type == android.bluetooth.BluetoothDevice.DEVICE_TYPE_LE)
            }
        }.getOrDefault(emptyList())
    }

    /** Nomi che fanno pensare a un adattatore OBD: vanno in cima all'elenco. */
    fun looksLikeObd(name: String): Boolean =
        listOf("OBD", "ELM", "VGATE", "V-LINK", "VLINK", "ICAR", "KONNWEI", "VEEPEAK", "CARISTA", "SCAN", "327",
            "VIECAR", "LELINK", "NEXAS", "KIWI", "PANLONG", "BAFX", "WIC_", "WICAN", "FIXD", "CARLY", "TOPDON", "THINKCAR", "THINKDIAG",
            "AUTOPHIX", "ANCEL", "TONWON", "FOSEAL", "YAWOA", "CYEL", "MICROTECH", "NEXLINK", "FASLINK", "ECOLINK", "V-CHECKER",
            "7Q-AUTO", "MAPCAR", "KOBRA", "KW9", "MX+", "DRAGY")
            .any { name.uppercase().contains(it) }
}

/**
 * Bluetooth classico, profilo seriale SPP (UUID 00001101-...): il tipo di ELM327 piu' diffuso.
 * L'accoppiamento (PIN 1234 o 0000) si fa dalle impostazioni Bluetooth di Android.
 */
class BluetoothSppTransport(private val context: Context, private val address: String) : ObdTransport {

    private var socket: BluetoothSocket? = null

    override val input: InputStream get() = socket?.inputStream ?: throw IOException("non collegato")
    override val output: OutputStream get() = socket?.outputStream ?: throw IOException("non collegato")

    @SuppressLint("MissingPermission")
    override fun open() {
        if (!ObdBluetooth.hasPermission(context)) throw ObdPermissionException()
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?: throw IOException("Bluetooth assente")
        if (!adapter.isEnabled) throw ObdBluetoothOffException()
        // La ricerca di dispositivi rallenta il collegamento. Fermarla vuole BLUETOOTH_ADMIN fino
        // ad Android 11 e BLUETOOTH_SCAN da 12 (che non chiediamo): se manca, pazienza.
        runCatching { if (adapter.isDiscovering) adapter.cancelDiscovery() }
        val device = adapter.getRemoteDevice(address)
        // Prima il collegamento normale; molti cloni ELM327 rispondono solo a quello "insecure"
        // o, i piu' vecchi, solo al canale 1 aperto direttamente.
        val attempts = listOf<Pair<String, () -> BluetoothSocket>>(
            "sicuro" to { device.createRfcommSocketToServiceRecord(SPP) },
            "insecure" to { device.createInsecureRfcommSocketToServiceRecord(SPP) },
            "canale 1" to {
                device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                    .invoke(device, 1) as BluetoothSocket
            },
        )
        var last: Throwable? = null
        for ((name, make) in attempts) {
            val s = runCatching { make() }.getOrElse { last = it; null } ?: continue
            try {
                s.connect()
                socket = s
                Diag.log("OBD: Bluetooth collegato ($name)")
                return
            } catch (e: IOException) {
                last = e
                runCatching { s.close() }
            }
        }
        throw (last as? IOException) ?: IOException("collegamento non riuscito", last)
    }

    override fun close() {
        runCatching { socket?.close() }
        socket = null
    }

    companion object {
        private val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}
