package dev.openboxauto.car

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import android.telephony.TelephonyManager
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.R
import java.util.Locale

/**
 * Scheda "Stato" della schermata a widget: Wi-Fi, Bluetooth, rete, GPS e memoria libera.
 * La batteria sta gia' nella scheda "Telefono".
 *
 * Riceve la scheda gia' costruita dal cruscotto (titolo e colori come le altre) e una
 * fabbrica per le righe di testo, cosi' lo stile resta uno solo. Il cruscotto chiama
 * [update] a ogni secondo: le letture vere si fanno al massimo ogni [EVERY_MS].
 *
 * Niente permessi pericolosi in piu': stato di rete e Wi-Fi sono permessi normali, il nome
 * della rete Wi-Fi si legge grazie alla posizione gia' concessa (se la localizzazione e'
 * accesa), il Bluetooth usa il permesso BLUETOOTH, normale fino ad Android 11. Da Android 12
 * il nome del dispositivo collegato richiederebbe BLUETOOTH_CONNECT: si mostra solo lo stato.
 *
 * Questo e' lo stile Elenco; negli altri ([StatusStyle]) le stesse letture le disegna [StatusView]
 * e le righe restano fuori dalla scheda.
 */
class StatusCard(val view: LinearLayout, row: () -> TextView, style: String = "list") {

    private val context: Context = view.context
    private val drawn = if (style == "list") null else StatusView(context, style).also {
        view.addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            .apply { topMargin = (6 * context.resources.displayMetrics.density).toInt() })
    }
    private val icons = mutableMapOf<TextView, ImageView>()
    private val iconRes = mutableMapOf<TextView, Int>()
    private val items = mutableMapOf<TextView, StatusView.Item>()
    private var extra = StatusView.Extra(0f, 0f, "", "", null)
    private val wifi = line(row, dev.openboxauto.R.drawable.ic_wifi)
    private val bluetooth = line(row, dev.openboxauto.R.drawable.ic_bluetooth)
    private val network = line(row, dev.openboxauto.R.drawable.ic_signal)
    private val gps = line(row, dev.openboxauto.R.drawable.ic_gps)
    private val memory = line(row, dev.openboxauto.R.drawable.ic_memory)
    private var last = 0L

    init {
        update()
    }

    /** Riga: icona tinta secondo lo stato, poi "Nome  valore". */
    private fun line(row: () -> TextView, icon: Int): TextView {
        val d = context.resources.displayMetrics.density
        val tv = row().apply { maxLines = 1 }
        val iv = ImageView(context).apply { setImageResource(icon) }
        iconRes[tv] = icon
        val holder = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (2 * d).toInt(), 0, 0)
            addView(iv, LinearLayout.LayoutParams((14 * d).toInt(), (14 * d).toInt()).apply { marginEnd = (6 * d).toInt() })
            addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        if (drawn == null) view.addView(holder)
        icons[tv] = iv
        return tv
    }

    /** Rilegge lo stato; leggero, si puo' chiamare a ogni tick. */
    fun update() {
        val now = SystemClock.elapsedRealtime()
        // Scheda tolta dal cruscotto (ricostruito): non si aggiorna piu'.
        if (last != 0L && !view.isAttachedToWindow) return
        if (last != 0L && now - last < EVERY_MS) return
        last = now
        runCatching { showWifi() }.onFailure { set(wifi, OFF, "Wi-Fi", "--") }
        runCatching { showBluetooth() }.onFailure { set(bluetooth, OFF, "Bluetooth", "--") }
        runCatching { showNetwork() }.onFailure { set(network, OFF, context.getString(R.string.info_status_network), "--") }
        runCatching { showGps() }.onFailure { set(gps, OFF, "GPS", "--") }
        runCatching { showMemory() }.onFailure { set(memory, OFF, context.getString(R.string.info_status_memory), "--") }
        drawn?.set(listOf(wifi, bluetooth, network, gps, memory).mapNotNull { items[it] }, extra)
    }

    // ---- letture ----

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun showWifi() {
        val wm = context.applicationContext.getSystemService(WifiManager::class.java)
        if (wm == null || !wm.isWifiEnabled) {
            set(wifi, OFF, "Wi-Fi", context.getString(R.string.info_status_off)); return
        }
        if (!transports().contains(NetworkCapabilities.TRANSPORT_WIFI)) {
            set(wifi, PARTIAL, "Wi-Fi", context.getString(R.string.info_status_on_not_connected)); return
        }
        // Su Android 11 il nome si legge con la posizione concessa e la localizzazione accesa;
        // altrimenti il sistema restituisce "<unknown ssid>".
        val ssid = wm.connectionInfo?.ssid?.trim('"')
            ?.takeIf { it.isNotBlank() && it != WifiManager.UNKNOWN_SSID }
        set(wifi, ON, "Wi-Fi", ssid ?: context.getString(R.string.info_status_connected))
    }

    @SuppressLint("MissingPermission")
    private fun showBluetooth() {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null) {
            set(bluetooth, OFF, "Bluetooth", context.getString(R.string.info_status_missing)); return
        }
        if (!adapter.isEnabled) {
            set(bluetooth, OFF, "Bluetooth", context.getString(R.string.info_status_off)); return
        }
        val name = Bt.connectedName(context, adapter)
        val connected = name != null || listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET).any {
            runCatching { adapter.getProfileConnectionState(it) == BluetoothAdapter.STATE_CONNECTED }
                .getOrDefault(false)
        }
        when {
            name != null -> set(bluetooth, ON, "Bluetooth", name)
            connected -> set(bluetooth, ON, "Bluetooth", context.getString(R.string.info_status_connected))
            else -> set(bluetooth, PARTIAL, "Bluetooth", context.getString(R.string.info_status_on))
        }
    }

    private fun showNetwork() {
        val airplane = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        val t = transports()
        val tm = context.getSystemService(TelephonyManager::class.java)
        val operator = runCatching { tm?.networkOperatorName }.getOrNull()?.takeIf { it.isNotBlank() }
        // Livello del segnale 0-4: non chiede permessi (API 28+).
        val signal = runCatching { tm?.signalStrength?.level }.getOrNull()
        extra = StatusView.Extra(extra.ramUsed, extra.diskUsed, extra.ramFree, extra.diskFree,
            signal.takeIf { NetworkCapabilities.TRANSPORT_CELLULAR in t || operator != null })
        val vpn = if (NetworkCapabilities.TRANSPORT_VPN in t) " · VPN" else ""
        val label = context.getString(R.string.info_status_network)
        when {
            NetworkCapabilities.TRANSPORT_CELLULAR in t -> set(network, ON, label,
                listOfNotNull(context.getString(R.string.info_status_mobile_data), operator,
                    signal?.let { context.getString(R.string.info_status_signal, it) }).joinToString(" · ") + vpn)
            NetworkCapabilities.TRANSPORT_WIFI in t -> set(network, ON, label,
                "Wi-Fi" + (operator?.let { " · SIM $it" } ?: "") + vpn)
            NetworkCapabilities.TRANSPORT_ETHERNET in t -> set(network, ON, label, context.getString(R.string.info_status_cable) + vpn)
            NetworkCapabilities.TRANSPORT_BLUETOOTH in t -> set(network, ON, label, context.getString(R.string.info_status_bt_tethering) + vpn)
            airplane -> set(network, OFF, label, context.getString(R.string.info_status_airplane))
            else -> {
                // Permesso normale ACCESS_NETWORK_STATE (API 26+).
                val dataOn = runCatching { tm?.isDataEnabled }.getOrNull()
                set(network, OFF, label, context.getString(
                    if (dataOn == false) R.string.info_status_none_data_off else R.string.info_status_no_connection))
            }
        }
    }

    private fun showGps() {
        val lm = context.getSystemService(LocationManager::class.java)
        val on = lm?.isLocationEnabled == true
        val gpsOn = on && runCatching { lm!!.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
        when {
            gpsOn -> set(gps, ON, "GPS", context.getString(R.string.info_status_location_on))
            on -> set(gps, PARTIAL, "GPS", context.getString(R.string.info_status_network_only))
            else -> set(gps, OFF, "GPS", context.getString(R.string.info_status_location_off))
        }
    }

    private fun showMemory() {
        val mi = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(mi)
        val fs = StatFs(Environment.getDataDirectory().path)
        val disk = fs.availableBytes
        extra = StatusView.Extra(
            if (mi.totalMem > 0) 1f - mi.availMem.toFloat() / mi.totalMem else 0f,
            if (fs.totalBytes > 0) 1f - disk.toFloat() / fs.totalBytes else 0f,
            gb(mi.availMem), gb(disk), extra.signal)
        set(memory, if (mi.lowMemory) PARTIAL else ON, context.getString(R.string.info_status_memory),
            context.getString(R.string.info_status_memory_free, gb(mi.availMem), gb(disk)))
    }

    // ---- aiuti ----

    /** Trasporti della rete attiva (Wi-Fi, dati, VPN...). */
    private fun transports(): Set<Int> {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return emptySet()
        val caps = runCatching { cm.getNetworkCapabilities(cm.activeNetwork) }.getOrNull() ?: return emptySet()
        return listOf(
            NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_CELLULAR,
            NetworkCapabilities.TRANSPORT_ETHERNET, NetworkCapabilities.TRANSPORT_BLUETOOTH,
            NetworkCapabilities.TRANSPORT_VPN,
        ).filter { caps.hasTransport(it) }.toSet()
    }

    private fun gb(bytes: Long): String {
        val g = bytes / 1_073_741_824.0
        val n = if (g >= 10) String.format(Locale.getDefault(), "%.0f", g) else String.format(Locale.getDefault(), "%.1f", g)
        return context.getString(R.string.info_status_gb, n)
    }

    /** Icona colorata per lo stato, nome in bianco, valore nel grigio della riga. */
    private fun set(tv: TextView, state: Int, label: String, value: String) {
        val item = StatusView.Item(iconRes[tv] ?: 0, state, label, value)
        if (items.put(tv, item) == item) return // uguale a prima: niente da riscrivere
        icons[tv]?.imageTintList = android.content.res.ColorStateList.valueOf(state)
        val s = SpannableStringBuilder()
        val start = s.length
        s.append(label)
        s.setSpan(ForegroundColorSpan(Color.WHITE), start, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(StyleSpan(Typeface.BOLD), start, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.append("  ").append(value)
        tv.text = s
    }

    /**
     * Nome del dispositivo Bluetooth collegato (audio o chiamate, di solito l'auto).
     * I proxy dei profili arrivano in modo asincrono: alla prima lettura si chiedono, dalle
     * successive si usano. Restano aperti per tutto il processo (sono due, leggeri).
     */
    private object Bt {
        private val proxies = mutableMapOf<Int, BluetoothProfile>()
        private var asked = false

        private val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                proxies[profile] = proxy
            }
            override fun onServiceDisconnected(profile: Int) {
                proxies.remove(profile)
            }
        }

        @SuppressLint("MissingPermission")
        fun connectedName(context: Context, adapter: BluetoothAdapter): String? {
            if (!asked) {
                asked = true
                for (p in listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)) {
                    runCatching { adapter.getProfileProxy(context.applicationContext, listener, p) }
                }
            }
            // Da Android 12 serve BLUETOOTH_CONNECT: SecurityException, e si resta sullo stato.
            val device = proxies.values.asSequence()
                .flatMap { runCatching { it.connectedDevices }.getOrDefault(emptyList()).asSequence() }
                .firstOrNull() ?: return null
            return runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.info_status_connected)
        }
    }

    companion object {
        /** Colore del titolo della scheda (azzurro acqua, diverso dalle altre schede). */
        const val ACCENT = 0xFF4FD6E0.toInt()
        private const val EVERY_MS = 3000L
        private const val ON = 0xFF5EE0A0.toInt()
        private const val PARTIAL = 0xFFFFC857.toInt()
        private const val OFF = 0xFF6A737E.toInt()
    }
}
