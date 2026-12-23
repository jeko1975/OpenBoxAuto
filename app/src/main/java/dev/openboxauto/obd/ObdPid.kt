package dev.openboxauto.obd

import androidx.annotation.StringRes
import dev.openboxauto.R
import dev.openboxauto.TempUnit
import dev.openboxauto.Temperature
import dev.openboxauto.tr
import java.util.Locale

/** Al posto di un'unita' fissa: e' una temperatura, letta in Celsius e mostrata come vuole [Temperature]. */
private const val DEGREES = 0

/**
 * Valori che la scheda OBD sa leggere: PID standard del mode 01 (SAE J1979), sola lettura.
 * [decode] riceve i byte di dati della risposta (dopo "41 <pid>").
 *
 * Con [did] il valore non e' standard: e' un dato PSA ([Psa]) letto col servizio 22, e [pid] e' solo
 * il suo numero nell'app (preferenze, registrazioni), in una zona che il mode 01 non usa.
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
    /** Identificativo del servizio 22 ([Psa]); 0 = PID standard. */
    val did: Int = 0,
    /** Fuori da qui il valore PSA non e' credibile e non si mostra. */
    val plausible: ClosedFloatingPointRange<Double>? = null,
) {
    SPEED(0x0D, R.string.obd_pid_speed, R.string.obd_unit_kmh, 1, 0, { it[0].toDouble() }),
    RPM(0x0C, R.string.obd_pid_rpm, R.string.obd_unit_rpm, 2, 0, { (it[0] * 256 + it[1]) / 4.0 }),
    COOLANT(0x05, R.string.obd_pid_coolant, DEGREES, 1, 0, { it[0] - 40.0 }),
    LOAD(0x04, R.string.obd_pid_load, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }),
    FUEL(0x2F, R.string.obd_pid_fuel, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }),
    VOLTAGE(0x42, R.string.obd_pid_voltage, R.string.obd_unit_volt, 2, 1, { (it[0] * 256 + it[1]) / 1000.0 }),
    INTAKE(0x0F, R.string.obd_pid_intake, DEGREES, 1, 0, { it[0] - 40.0 }),
    THROTTLE(0x11, R.string.obd_pid_throttle, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }),
    MAP(0x0B, R.string.obd_pid_map, R.string.obd_unit_kpa, 1, 0, { it[0].toDouble() }),
    OIL(0x5C, R.string.obd_pid_oil, DEGREES, 1, 0, { it[0] - 40.0 }),
    AMBIENT(0x46, R.string.obd_pid_ambient, DEGREES, 1, 0, { it[0] - 40.0 }),
    // Per la scheda Consumi ([FuelCalc]): consumo dichiarato dalla centralina, flusso d'aria e
    // rapporto aria/carburante comandato (lambda, utile soprattutto per il gasolio).
    FUEL_RATE(0x5E, R.string.fuel_pid_rate, R.string.fuel_unit_lh, 2, 1, { (it[0] * 256 + it[1]) / 20.0 }),
    MAF(0x10, R.string.fuel_pid_maf, R.string.fuel_unit_gs, 2, 1, { (it[0] * 256 + it[1]) / 100.0 }),
    LAMBDA(0x44, R.string.fuel_pid_lambda, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }),
    // Per i tasti K.I.T.T. ([dev.openboxauto.car.KittPanel]): temperatura del catalizzatore (bancata 1) e
    // pressione dell'aria fuori, che tolta al collettore da' la pressione del turbo.
    CATALYST(0x3C, R.string.obd_pid_catalyst, DEGREES, 2, 0, { (it[0] * 256 + it[1]) / 10.0 - 40 }),
    BARO(0x33, R.string.obd_diag_baro, R.string.obd_unit_kpa, 1, 0, { it[0].toDouble() }),
    // Dati PSA ([Psa]). I numeri 0xD0-0xDA restano nelle registrazioni: non vanno riusati per altro.
    PSA_CHARGE(0xD0, R.string.psa_charge, R.string.obd_unit_percent, 2, 0, { Psa.unsigned(it) / 16.0 }, 0xD467, 1.0..100.0),
    PSA_CURRENT(0xD1, R.string.psa_current, R.string.psa_unit_ampere, 4, 1, { Psa.signed(it) / 1024.0 }, 0xD497, -1500.0..500.0),
    PSA_BATTERY_TEMP(0xD2, R.string.psa_battery_temp, DEGREES, 2, 0, { Psa.signed(it) / 2.0 }, 0xD496, -40.0..100.0),
    PSA_ODOMETER(0xD3, R.string.psa_odometer, R.string.psa_unit_km, 3, 0, { Psa.unsigned(it).toDouble() }, 0xD49C, 1.0..2_000_000.0),
    PSA_OIL_SINCE(0xD4, R.string.psa_oil_since, R.string.psa_unit_km, 2, 0, { Psa.unsigned(it).toDouble() }, 0xD43F, 0.0..60_000.0),
    PSA_OIL_NEXT(0xD5, R.string.psa_oil_next, R.string.psa_unit_km, 2, 0, { Psa.unsigned(it).toDouble() }, 0xD536, 0.0..60_000.0),
    PSA_SOOT(0xD6, R.string.psa_soot, R.string.obd_unit_percent, 2, 0, { Psa.unsigned(it) / 10.24 }, 0xD52F, 0.0..400.0),
    PSA_REGEN_SINCE(0xD7, R.string.psa_regen_since, R.string.psa_unit_km, 2, 0, { Psa.unsigned(it) / 16.0 }, 0xD519, 0.0..4095.0),
    PSA_REGEN_AVERAGE(0xD8, R.string.psa_regen_average, R.string.psa_unit_km, 2, 0, { Psa.unsigned(it) / 16.0 }, 0xD525, 0.0..4095.0),
    PSA_FILTER_LEFT(0xD9, R.string.psa_filter_left, R.string.psa_unit_km, 2, 0, { Psa.signed(it) * 16.0 }, 0xD530, -100_000.0..500_000.0),
    PSA_ADBLUE(0xDA, R.string.psa_adblue, R.string.psa_unit_km, 1, 0, { it[0] * 50.0 }, 0xD513, 0.0..12_700.0);

    val label: String get() = tr(labelRes)
    val temperature: Boolean get() = unitRes == DEGREES
    val unit: String get() = unit(Temperature.unit)

    /** Nei file e nel registro le temperature restano in Celsius: [temp] e' li' [TempUnit.CELSIUS]. */
    fun unit(temp: TempUnit): String = if (temperature) temp.symbol else tr(unitRes)

    /** "Velocità (km/h)": colonna di un CSV, dove le temperature sono sempre in °C come i valori. */
    val fileLabel: String get() = label + unit(TempUnit.CELSIUS).let { if (it.isBlank()) "" else " ($it)" }

    /** "1800", "13.9" nel formato della lingua di sistema; [value] e' in Celsius anche se si mostra in Fahrenheit. */
    fun format(value: Double, temp: TempUnit = Temperature.unit): String =
        if (temperature) temp.number(value, decimals) else String.format(Locale.getDefault(), "%.${decimals}f", value)

    /** "87 km/h", "212 °F". */
    fun text(value: Double, temp: TempUnit = Temperature.unit): String = "${format(value, temp)} ${unit(temp)}"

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
