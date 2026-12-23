package dev.openboxauto.obd

import androidx.annotation.StringRes
import dev.openboxauto.R
import dev.openboxauto.tr
import java.util.Locale

/**
 * Valori che la scheda OBD sa leggere: PID standard del mode 01 (SAE J1979), sola lettura.
 * [decode] riceve i byte di dati della risposta (dopo "41 <pid>").
 */
enum class ObdPid(
    val pid: Int,
    @StringRes val labelRes: Int,
    @StringRes val unitRes: Int,
    /** Byte di dati attesi nella risposta. */
    val bytes: Int,
    /** Cifre decimali da mostrare. */
    val decimals: Int,
    val decode: (IntArray) -> Double,
) {
    SPEED(0x0D, R.string.obd_pid_speed, R.string.obd_unit_kmh, 1, 0, { it[0].toDouble() }),
    RPM(0x0C, R.string.obd_pid_rpm, R.string.obd_unit_rpm, 2, 0, { (it[0] * 256 + it[1]) / 4.0 }),
    COOLANT(0x05, R.string.obd_pid_coolant, R.string.obd_unit_celsius, 1, 0, { it[0] - 40.0 }),
    LOAD(0x04, R.string.obd_pid_load, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }),
    FUEL(0x2F, R.string.obd_pid_fuel, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }),
    VOLTAGE(0x42, R.string.obd_pid_voltage, R.string.obd_unit_volt, 2, 1, { (it[0] * 256 + it[1]) / 1000.0 }),
    INTAKE(0x0F, R.string.obd_pid_intake, R.string.obd_unit_celsius, 1, 0, { it[0] - 40.0 }),
    THROTTLE(0x11, R.string.obd_pid_throttle, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }),
    MAP(0x0B, R.string.obd_pid_map, R.string.obd_unit_kpa, 1, 0, { it[0].toDouble() }),
    OIL(0x5C, R.string.obd_pid_oil, R.string.obd_unit_celsius, 1, 0, { it[0] - 40.0 }),
    AMBIENT(0x46, R.string.obd_pid_ambient, R.string.obd_unit_celsius, 1, 0, { it[0] - 40.0 }),
    // Per la scheda Consumi ([FuelCalc]): consumo dichiarato dalla centralina, flusso d'aria e
    // rapporto aria/carburante comandato (lambda, utile soprattutto per il gasolio).
    FUEL_RATE(0x5E, R.string.fuel_pid_rate, R.string.fuel_unit_lh, 2, 1, { (it[0] * 256 + it[1]) / 20.0 }),
    MAF(0x10, R.string.fuel_pid_maf, R.string.fuel_unit_gs, 2, 1, { (it[0] * 256 + it[1]) / 100.0 }),
    LAMBDA(0x44, R.string.fuel_pid_lambda, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }),
    // Per i tasti K.I.T.T. ([dev.openboxauto.car.KittPanel]): temperatura del catalizzatore (bancata 1) e
    // pressione dell'aria fuori, che tolta al collettore da' la pressione del turbo.
    CATALYST(0x3C, R.string.obd_pid_catalyst, R.string.obd_unit_celsius, 2, 0, { (it[0] * 256 + it[1]) / 10.0 - 40 }),
    BARO(0x33, R.string.obd_diag_baro, R.string.obd_unit_kpa, 1, 0, { it[0].toDouble() });

    val label: String get() = tr(labelRes)
    val unit: String get() = tr(unitRes)

    /** "1800", "13.9" nel formato della lingua di sistema. */
    fun format(value: Double): String = String.format(Locale.getDefault(), "%.${decimals}f", value)

    /** Codice esadecimale a due cifre, come si salva nelle preferenze ("0D"). */
    val hex: String get() = "%02X".format(pid)

    companion object {
        fun of(pid: Int): ObdPid? = entries.firstOrNull { it.pid == pid }
        fun ofHex(hex: String): ObdPid? = hex.trim().toIntOrNull(16)?.let { of(it) }

        /**
         * Valori che cambiano in fretta: col cruscotto a tutto schermo si leggono a ogni giro,
         * gli altri (temperature, carburante, tensione) uno ogni [Obd] SLOW_EVERY giri.
         */
        val FAST: Set<ObdPid> get() = setOf(SPEED, RPM, LOAD, THROTTLE, MAP)

        /** PID 01: spia del motore (MIL) e numero di codici memorizzati; non e' un valore della scheda. */
        const val MONITOR_STATUS = 0x01

        /** PID 41: controlli sulle emissioni in questo viaggio. */
        const val MONITOR_TRIP = 0x41

        /** PID 51: tipo di carburante (codice SAE J1979, letto una volta per collegamento). */
        const val FUEL_TYPE = 0x51
    }
}

/** Codici di errore (DTC) dai byte del mode 03: due byte per codice, 0000 = posto vuoto. */
object Dtc {
    fun decode(b1: Int, b2: Int): String? {
        if (b1 == 0 && b2 == 0) return null
        val system = "PCBU"[b1 shr 6]
        return "%c%d%X%02X".format(system, (b1 shr 4) and 0x3, b1 and 0xF, b2)
    }
}
