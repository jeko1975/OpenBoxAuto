package dev.openboxauto.obd

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import dev.openboxauto.Diag
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Adattatore ELM327 Bluetooth Low Energy (per esempio Veepeak OBDCheck BLE+, Vgate iCar Pro
 * BLE). Non c'e' un profilo seriale: l'adattatore espone un servizio GATT con una
 * caratteristica in cui si scrivono i comandi e una che notifica le risposte. Qui le due
 * diventano i flussi di byte che [Elm327] gia' usa per il Bluetooth classico.
 *
 * Di solito non serve accoppiarlo: si sceglie dalla ricerca ([ObdBleScan]) e ci si collega per indirizzo. OBDLink CX
 * e WiCAN invece rispondono solo da accoppiati: la richiesta di Android compare quando si accendono le notifiche ([enableNotify]).
 */
class BleTransport(private val context: Context, private val address: String) : ObdTransport {

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    @Volatile private var closed = false

    /** Esiti delle operazioni GATT, che Android consegna sul proprio thread. */
    private data class Event(val kind: String, val status: Int, val value: Int = 0)
    private val events = LinkedBlockingQueue<Event>()

    /** Byte arrivati con le notifiche e non ancora letti. */
    private val inbox = java.io.ByteArrayOutputStream()

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState != BluetoothProfile.STATE_CONNECTED) closed = true
            events.put(Event("conn", status, newState))
        }
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { events.put(Event("disc", status)) }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { events.put(Event("desc", status)) }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { events.put(Event("write", status)) }

        // Fino ad Android 12: il valore sta nella caratteristica.
        @Deprecated("Android 13 usa la variante col valore")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION") received(c.value)
        }
        // Da Android 13 (non chiama la variante vecchia: niente doppioni).
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            received(value)
        }
    }

    private fun received(bytes: ByteArray?) {
        if (bytes == null || bytes.isEmpty()) return
        synchronized(inbox) { inbox.write(bytes) }
    }

    override val input: InputStream = object : InputStream() {
        override fun available(): Int {
            val n = synchronized(inbox) { inbox.size() }
            if (n == 0 && closed) throw IOException("collegamento Bluetooth LE perso")
            return n
        }
        override fun read(): Int {
            val b = ByteArray(1)
            return if (read(b, 0, 1) == 1) b[0].toInt() and 0xFF else -1
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int = synchronized(inbox) {
            val all = inbox.toByteArray()
            if (all.isEmpty()) return if (closed) -1 else 0
            val n = minOf(len, all.size)
            System.arraycopy(all, 0, b, off, n)
            inbox.reset()
            inbox.write(all, n, all.size - n)
            n
        }
    }

    override val output: OutputStream = object : OutputStream() {
        private val pending = java.io.ByteArrayOutputStream()
        override fun write(b: Int) { pending.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) { pending.write(b, off, len) }
        override fun flush() {
            val data = pending.toByteArray()
            pending.reset()
            // 20 byte per scrittura: il massimo con l'MTU predefinito (23), che va bene a tutti.
            var i = 0
            while (i < data.size) {
                send(data.copyOfRange(i, minOf(data.size, i + 20)))
                i += 20
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun send(chunk: ByteArray) {
        val g = gatt ?: throw IOException("non collegato")
        val c = writeChar ?: throw IOException("non collegato")
        if (closed) throw IOException("collegamento Bluetooth LE perso")
        val type = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0)
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        events.clear()
        val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(c, chunk, type) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            c.writeType = type
            @Suppress("DEPRECATION")
            c.value = chunk
            @Suppress("DEPRECATION")
            g.writeCharacteristic(c)
        }
        if (!ok) throw IOException("scrittura Bluetooth LE rifiutata")
        val e = await("write", 3000) ?: throw IOException("scrittura Bluetooth LE senza risposta")
        if (e.status != BluetoothGatt.GATT_SUCCESS) throw IOException("scrittura Bluetooth LE: errore ${e.status}")
    }

    /** Aspetta l'esito di tipo [kind]; null se non arriva in tempo. Uno scollegamento interrompe. */
    private fun await(kind: String, timeoutMs: Long): Event? {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = end - System.currentTimeMillis()
            if (left <= 0) return null
            val e = events.poll(left, TimeUnit.MILLISECONDS) ?: return null
            if (e.kind == kind) return e
            if (e.kind == "conn" && e.value != BluetoothProfile.STATE_CONNECTED) {
                throw IOException("Bluetooth LE scollegato (stato ${e.status})")
            }
            if (e.kind == "close") throw IOException("chiuso")
        }
    }

    @SuppressLint("MissingPermission")
    override fun open() {
        if (!ObdBluetooth.hasPermission(context)) throw ObdPermissionException()
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?: throw IOException("Bluetooth assente")
        if (!adapter.isEnabled) throw ObdBluetoothOffException()
        val device = adapter.getRemoteDevice(address)
        val g = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            ?: throw IOException("collegamento Bluetooth LE non avviato")
        gatt = g
        val conn = await("conn", 12_000) ?: throw IOException("l'adattatore Bluetooth LE non risponde (spento o lontano?)")
        if (conn.value != BluetoothProfile.STATE_CONNECTED) throw IOException("collegamento Bluetooth LE non riuscito (stato ${conn.status})")
        if (!g.discoverServices()) throw IOException("ricerca dei servizi non avviata")
        val disc = await("disc", 10_000) ?: throw IOException("servizi Bluetooth LE non trovati")
        if (disc.status != BluetoothGatt.GATT_SUCCESS) throw IOException("servizi Bluetooth LE: errore ${disc.status}")
        val (notify, write) = pick(g) ?: run {
            Diag.log("OBD: servizi dell'adattatore BLE: " + g.services.joinToString(" ") { s ->
                short(s.uuid) + "[" + s.characteristics.joinToString(",") { short(it.uuid) + ":" + it.properties } + "]" })
            throw IOException("l'adattatore Bluetooth LE non ha un canale seriale conosciuto")
        }
        writeChar = write
        enableNotify(g, notify, device)
        Diag.log("OBD: Bluetooth LE collegato (servizio ${short(notify.service.uuid)}, notifica ${short(notify.uuid)}, scrittura ${short(write.uuid)})")
    }

    /**
     * Accende le notifiche. Qui un adattatore protetto chiede l'accoppiamento: si aspetta che l'utente confermi, e se
     * Android non riprova da solo si ripete. Un altro errore non ferma: certi cloni lo danno e rispondono lo stesso, e se
     * non rispondono lo dice il protocollo.
     */
    @SuppressLint("MissingPermission")
    private fun enableNotify(g: BluetoothGatt, c: BluetoothGattCharacteristic, device: BluetoothDevice) {
        if (!g.setCharacteristicNotification(c, true)) throw IOException("notifiche Bluetooth LE rifiutate")
        val cccd = c.getDescriptor(CCCD) ?: return // senza descrittore alcuni notificano comunque
        val value = if (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0)
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        fun switchOn(): Event? {
            events.clear()
            val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeDescriptor(cccd, value) == BluetoothGatt.GATT_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                cccd.value = value
                @Suppress("DEPRECATION")
                g.writeDescriptor(cccd)
            }
            if (!ok) throw IOException("notifiche Bluetooth LE non attivate")
            return await("desc", 5000) ?: if (device.bondState == BluetoothDevice.BOND_BONDING) await("desc", PAIRING_MS) else null
        }
        var e = switchOn()
        if (e != null && wantsPairing(e.status) || e == null && device.bondState == BluetoothDevice.BOND_BONDING) {
            Diag.log("OBD: l'adattatore vuole l'accoppiamento")
            if (device.bondState == BluetoothDevice.BOND_NONE) device.createBond()
            val end = System.currentTimeMillis() + PAIRING_MS
            while (device.bondState != BluetoothDevice.BOND_BONDED && System.currentTimeMillis() < end) {
                if (closed) throw IOException("collegamento perso durante l'accoppiamento")
                Thread.sleep(200)
            }
            if (device.bondState != BluetoothDevice.BOND_BONDED) throw IOException("l'adattatore risponde solo dopo l'accoppiamento")
            e = switchOn()
            if (e != null && wantsPairing(e.status)) throw IOException("notifiche Bluetooth LE rifiutate anche dopo l'accoppiamento (errore ${e.status})")
        }
        if (e?.status != BluetoothGatt.GATT_SUCCESS) Diag.log("OBD: notifiche Bluetooth LE non confermate (${e?.status ?: "nessuna risposta"}), si prosegue")
    }

    @SuppressLint("MissingPermission")
    override fun close() {
        closed = true
        events.put(Event("close", 0))
        val g = gatt
        gatt = null
        writeChar = null
        if (g != null) runCatching { g.disconnect() }.also { runCatching { g.close() } }
    }

    companion object {
        private val CCCD: UUID = uuid("2902")
        /** Quanto si aspetta la conferma dell'accoppiamento: un codice di sei cifre va anche scritto. */
        private const val PAIRING_MS = 30_000L

        /**
         * Coppie conosciute (servizio, notifica, scrittura). FFF0/FFF1/FFF2 e' quella di Veepeak
         * e di quasi tutti gli ELM327 BLE; FFE0/FFE1 (una sola caratteristica per i due versi)
         * dei moduli HM-10; 18F0/2AF0/2AF1 di Vgate iCar Pro BLE e vLinker. Poi le seriali dei moduli piu' usati:
         * Microchip/ISSC (piu' caratteristiche: la prima che capita puo' non essere quella giusta), E7810A71 di certi
         * vLinker e Veepeak, Nordic UART degli adattatori su ESP32. Non provate su adattatori veri: gli
         * identificativi sono quelli di AndrOBD e di altri progetti aperti, concordi fra loro.
         * In fondo: FEE0 dei WiCAN (dal manuale di MeatPi), poi DODYMPS, iOBD2 mini, TOPDON e Kiwi 3, letti da adattatori
         * veri nello studio DongleScope. Chi ha altro ancora passa dalla ricerca generica di [pick].
         */
        private val KNOWN = listOf(
            Triple("fff0", "fff1", "fff2"),
            Triple("ffe0", "ffe1", "ffe1"),
            Triple("ffe0", "ffe1", "ffe2"),
            Triple("18f0", "2af0", "2af1"),
            Triple("49535343-fe7d-4ae5-8fa9-9fafd205e455", "49535343-1e4d-4bd9-ba61-23c647249616", "49535343-8841-43f4-a8d4-ecbe34729bb3"),
            Triple("e7810a71-73ae-499d-8c15-faa9aef0c3f2", "bef8d6c9-9c21-4c9e-b632-bd58c1009f9f", "bef8d6c9-9c21-4c9e-b632-bd58c1009f9f"),
            Triple("6e400001-b5a3-f393-e0a9-e50e24dcca9e", "6e400003-b5a3-f393-e0a9-e50e24dcca9e", "6e400002-b5a3-f393-e0a9-e50e24dcca9e"),
            Triple("fee0", "fee1", "fee3"),
            Triple("1000", "1002", "1001"),
            Triple("e010", "e011", "e011"),
            Triple("0783b03e-8535-b5a0-7140-a304d2495cb7", "0783b03e-8535-b5a0-7140-a304d2495cb8", "0783b03e-8535-b5a0-7140-a304d2495cba"),
            Triple("e47c8027-cca1-4e3b-981f-bdc47abeb5b5", "cacc07ff-ffff-4c48-8fae-a9ef71b75e26", "1cce1ea8-bd34-4813-a00a-c76e028fadcb"),
        )

        /**
         * Servizi che da soli fanno pensare a un adattatore OBD: chi li annuncia senza un nome si mostra lo stesso
         * nella ricerca. FFE0 e le seriali generiche no: le annunciano anche lampadine, bilance e telecomandi.
         */
        private val ADAPTER_SERVICES = setOf("fff0", "18f0", "beef", "e7810a71-73ae-499d-8c15-faa9aef0c3f2",
            "0783b03e-8535-b5a0-7140-a304d2495cb7", "e47c8027-cca1-4e3b-981f-bdc47abeb5b5")
        internal fun looksLikeAdapter(services: List<UUID>): Boolean = services.any { short(it) in ADAPTER_SERVICES }
        /**
         * Servizi che si saltano nella ricerca generica: quelli standard (18xx, tranne 18F0 che e' di Vgate) non portano dati,
         * e in quelli per aggiornare il modulo Bluetooth (Nordic, Dialog, Silicon Labs, Telink) non si scrive mai.
         */
        private val UPDATE = setOf("fe59", "fef5", "1d14d6ee-fd63-4fa1-bfa4-8f47b42119f0", "00010203-0405-0607-0809-0a0b0c0d1912")
        internal fun skipped(service: String): Boolean = service in UPDATE || service.length == 4 && service.startsWith("18") && service != "18f0"

        /** Esiti che vogliono dire "prima l'accoppiamento": autenticazione, cifratura, e il 137 generico di Android. */
        internal fun wantsPairing(status: Int): Boolean = status in setOf(5, 8, 12, 15, 137)

        /** Da "fff1" o dall'UUID intero. */
        private fun uuid(s: String): UUID = UUID.fromString(if (s.length == 4) "0000$s-0000-1000-8000-00805f9b34fb" else s)

        /** "fff1" per gli UUID a 16 bit, l'UUID intero per gli altri. */
        fun short(u: UUID): String {
            val s = u.toString()
            return if (s.startsWith("0000") && s.endsWith("-0000-1000-8000-00805f9b34fb")) s.substring(4, 8) else s
        }

        private fun canNotify(c: BluetoothGattCharacteristic) =
            c.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
        private fun canWrite(c: BluetoothGattCharacteristic) =
            c.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0

        /** Sceglie (notifica, scrittura): prima le coppie conosciute, poi un servizio qualsiasi che le abbia. */
        private fun pick(g: BluetoothGatt): Pair<BluetoothGattCharacteristic, BluetoothGattCharacteristic>? {
            for ((s, n, w) in KNOWN) {
                val service = g.getService(uuid(s)) ?: continue
                val notify = service.getCharacteristic(uuid(n))?.takeIf { canNotify(it) } ?: continue
                val write = service.getCharacteristic(uuid(w))?.takeIf { canWrite(it) } ?: continue
                return notify to write
            }
            for (service in g.services) {
                if (skipped(short(service.uuid))) continue
                val notify = service.characteristics.firstOrNull { canNotify(it) } ?: continue
                val write = service.characteristics.firstOrNull { canWrite(it) && it !== notify }
                    ?: service.characteristics.firstOrNull { canWrite(it) } ?: continue
                return notify to write
            }
            return null
        }
    }
}

/**
 * Ricerca degli adattatori Bluetooth LE vicini, per sceglierne uno nella configurazione.
 * Permessi: da Android 12 BLUETOOTH_SCAN (dichiarato "neverForLocation": non ricaviamo la
 * posizione) e BLUETOOTH_CONNECT; fino ad Android 11 la posizione precisa e la posizione accesa.
 */
object ObdBleScan {
    val permissions: Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    fun hasPermission(context: Context) =
        permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /** Fino ad Android 11 la ricerca BLE non trova nulla con la posizione spenta. */
    fun needsLocationOn(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
        runCatching { context.getSystemService(LocationManager::class.java)?.isLocationEnabled == false }.getOrDefault(false)

    /**
     * Cerca per [ms] millisecondi; [onFound] (sul thread principale) per ogni dispositivo con un
     * nome, o senza nome ma con un servizio da adattatore OBD, una volta sola. Restituisce la funzione che ferma la ricerca prima del tempo.
     */
    @SuppressLint("MissingPermission")
    fun scan(context: Context, ms: Long, onFound: (address: String, name: String) -> Unit, onDone: () -> Unit): () -> Unit {
        val main = Handler(Looper.getMainLooper())
        val scanner = context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner
        if (scanner == null) { main.post(onDone); return {} }
        val seen = HashSet<String>()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val addr = result.device.address
                val name = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull()
                val shown = if (!name.isNullOrBlank()) name
                    else if (BleTransport.looksLikeAdapter(result.scanRecord?.serviceUuids.orEmpty().map { it.uuid })) "OBD ?"
                    else return
                main.post { if (seen.add(addr)) onFound(addr, shown) }
            }
            override fun onScanFailed(errorCode: Int) {
                Diag.log("OBD: ricerca Bluetooth LE non riuscita (errore $errorCode)")
            }
        }
        var running = true
        val stop: () -> Unit = {
            if (running) {
                running = false
                runCatching { scanner.stopScan(cb) }
                main.post(onDone)
            }
        }
        try {
            scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
        } catch (e: Exception) {
            Diag.error("ricerca Bluetooth LE", e)
            running = false
            main.post(onDone)
            return {}
        }
        main.postDelayed({ stop() }, ms)
        return stop
    }
}
