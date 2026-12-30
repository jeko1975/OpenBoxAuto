package dev.openboxauto.obd

import androidx.annotation.StringRes
import dev.openboxauto.R
import dev.openboxauto.TempUnit
import dev.openboxauto.Temperature
import dev.openboxauto.Units
import dev.openboxauto.tr
import java.util.Locale

/** Al posto di un'unita' fissa: e' una temperatura, letta in Celsius e mostrata come vuole [Temperature]. */
private const val DEGREES = 0

/**
 * Valori che la scheda OBD sa leggere: PID standard del mode 01 (SAE J1979), sola lettura.
 * [decode] riceve i byte del valore (dopo "41 <pid>", a partire da [at]).
 *
 * Di un PID con piu' valori il primo ha il numero del PID, gli altri lo stesso piu' 0x100, 0x200...: [pid] e' il numero
 * nell'app, [request] quello che si chiede all'auto.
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
    /** Identificativo del servizio 22 ([Psa]), o [Ev.DID] per le auto elettriche; 0 = PID standard. */
    val did: Int = 0,
    /** Fuori da qui il valore PSA o della batteria di trazione non e' credibile e non si mostra. */
    val plausible: ClosedFloatingPointRange<Double>? = null,
    /** Da quale byte comincia: certi PID danno piu' valori insieme. */
    val at: Int = 0,
    /** Bit del primo byte che dice se quel sensore c'e'; 0 = c'e' sempre. */
    val bit: Int = 0,
    /** Per i nomi con un numero dentro («Sonda lambda 2»). */
    val args: List<String> = emptyList(),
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
    // Correzioni della miscela, accensione e iniezione.
    TRIM_SHORT_1(0x06, R.string.obd_diag_stft1, R.string.obd_unit_percent, 1, 1, { (it[0] - 128) * 100.0 / 128 }),
    TRIM_LONG_1(0x07, R.string.obd_diag_ltft1, R.string.obd_unit_percent, 1, 1, { (it[0] - 128) * 100.0 / 128 }),
    TRIM_SHORT_2(0x08, R.string.obd_diag_stft2, R.string.obd_unit_percent, 1, 1, { (it[0] - 128) * 100.0 / 128 }),
    TRIM_LONG_2(0x09, R.string.obd_diag_ltft2, R.string.obd_unit_percent, 1, 1, { (it[0] - 128) * 100.0 / 128 }),
    TIMING(0x0E, R.string.obd_diag_timing, R.string.val_unit_degree, 1, 1, { it[0] / 2.0 - 64 }),
    INJECTION(0x5D, R.string.val_injection, R.string.val_unit_degree, 2, 1, { (it[0] * 256 + it[1]) / 128.0 - 210 }),
    LOAD_ABSOLUTE(0x43, R.string.val_load_absolute, R.string.obd_unit_percent, 2, 0, { (it[0] * 256 + it[1]) * 100.0 / 255 }),
    TORQUE_ASKED(0x61, R.string.val_torque_asked, R.string.obd_unit_percent, 1, 0, { it[0] - 125.0 }),
    TORQUE(0x62, R.string.val_torque, R.string.obd_unit_percent, 1, 0, { it[0] - 125.0 }),
    TORQUE_MAX(0x63, R.string.val_torque_max, R.string.val_unit_nm, 2, 0, { (it[0] * 256 + it[1]) / 1.0 }),
    TORQUE_FRICTION(0x8E, R.string.val_torque_friction, R.string.obd_unit_percent, 1, 0, { it[0] - 125.0 }),
    // Farfalla e pedale.
    THROTTLE_RELATIVE(0x45, R.string.val_throttle_relative, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }),
    THROTTLE_B(0x47, R.string.val_throttle_n, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }, args = listOf("B")),
    THROTTLE_C(0x48, R.string.val_throttle_n, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }, args = listOf("C")),
    THROTTLE_G(0x8D, R.string.val_throttle_n, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }, args = listOf("G")),
    THROTTLE_ASKED(0x4C, R.string.val_throttle_asked, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }),
    PEDAL_D(0x49, R.string.val_pedal, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }, args = listOf("D")),
    PEDAL_E(0x4A, R.string.val_pedal, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }, args = listOf("E")),
    PEDAL_F(0x4B, R.string.val_pedal, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }, args = listOf("F")),
    PEDAL_RELATIVE(0x5A, R.string.val_pedal_relative, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }),
    // Pressione del carburante.
    FUEL_PRESSURE(0x0A, R.string.val_fuel_pressure, R.string.obd_unit_kpa, 1, 0, { it[0] * 3.0 }),
    RAIL_RELATIVE(0x22, R.string.val_rail_relative, R.string.obd_unit_kpa, 2, 0, { (it[0] * 256 + it[1]) * 0.079 }),
    RAIL(0x23, R.string.obd_diag_rail, R.string.val_unit_bar, 2, 0, { (it[0] * 256 + it[1]) / 10.0 }),
    RAIL_ABSOLUTE(0x59, R.string.val_rail_absolute, R.string.val_unit_bar, 2, 0, { (it[0] * 256 + it[1]) / 10.0 }),
    RAIL_ASKED(0x16D, R.string.val_rail_asked, R.string.val_unit_bar, 2, 0, { (it[0] * 256 + it[1]) / 10.0 }, at = 1, bit = 1),
    RAIL_ACTUAL(0x26D, R.string.val_rail_actual, R.string.val_unit_bar, 2, 0, { (it[0] * 256 + it[1]) / 10.0 }, at = 3, bit = 2),
    ETHANOL(0x52, R.string.val_ethanol, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }),
    FUEL_MASS(0x9D, R.string.val_fuel_mass, R.string.fuel_unit_gs, 2, 2, { (it[0] * 256 + it[1]) / 50.0 }),
    FUEL_STROKE(0xA2, R.string.val_fuel_stroke, R.string.val_unit_mg, 2, 1, { (it[0] * 256 + it[1]) / 32.0 }),
    // Sonde lambda: a tensione (14-1B) o a larga banda (24-2B con la tensione, 34-3B con la corrente).
    O2_1_VOLTS(0x14, R.string.val_o2_volts, R.string.obd_unit_volt, 1, 2, { it[0] / 200.0 }, args = listOf("1")),
    O2_2_VOLTS(0x15, R.string.val_o2_volts, R.string.obd_unit_volt, 1, 2, { it[0] / 200.0 }, args = listOf("2")),
    O2_3_VOLTS(0x16, R.string.val_o2_volts, R.string.obd_unit_volt, 1, 2, { it[0] / 200.0 }, args = listOf("3")),
    O2_4_VOLTS(0x17, R.string.val_o2_volts, R.string.obd_unit_volt, 1, 2, { it[0] / 200.0 }, args = listOf("4")),
    O2_5_VOLTS(0x18, R.string.val_o2_volts, R.string.obd_unit_volt, 1, 2, { it[0] / 200.0 }, args = listOf("5")),
    O2_6_VOLTS(0x19, R.string.val_o2_volts, R.string.obd_unit_volt, 1, 2, { it[0] / 200.0 }, args = listOf("6")),
    O2_7_VOLTS(0x1A, R.string.val_o2_volts, R.string.obd_unit_volt, 1, 2, { it[0] / 200.0 }, args = listOf("7")),
    O2_8_VOLTS(0x1B, R.string.val_o2_volts, R.string.obd_unit_volt, 1, 2, { it[0] / 200.0 }, args = listOf("8")),
    O2_1_WIDE(0x24, R.string.val_o2_ratio, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }, args = listOf("1")),
    O2_1_WIDE_VOLTS(0x124, R.string.val_o2_volts, R.string.obd_unit_volt, 2, 2, { (it[0] * 256 + it[1]) / 8192.0 }, at = 2, args = listOf("1")),
    O2_2_WIDE(0x25, R.string.val_o2_ratio, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }, args = listOf("2")),
    O2_2_WIDE_VOLTS(0x125, R.string.val_o2_volts, R.string.obd_unit_volt, 2, 2, { (it[0] * 256 + it[1]) / 8192.0 }, at = 2, args = listOf("2")),
    O2_3_WIDE(0x26, R.string.val_o2_ratio, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }, args = listOf("3")),
    O2_3_WIDE_VOLTS(0x126, R.string.val_o2_volts, R.string.obd_unit_volt, 2, 2, { (it[0] * 256 + it[1]) / 8192.0 }, at = 2, args = listOf("3")),
    O2_4_WIDE(0x27, R.string.val_o2_ratio, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }, args = listOf("4")),
    O2_4_WIDE_VOLTS(0x127, R.string.val_o2_volts, R.string.obd_unit_volt, 2, 2, { (it[0] * 256 + it[1]) / 8192.0 }, at = 2, args = listOf("4")),
    O2_5_WIDE(0x28, R.string.val_o2_ratio, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }, args = listOf("5")),
    O2_5_WIDE_VOLTS(0x128, R.string.val_o2_volts, R.string.obd_unit_volt, 2, 2, { (it[0] * 256 + it[1]) / 8192.0 }, at = 2, args = listOf("5")),
    O2_6_WIDE(0x29, R.string.val_o2_ratio, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }, args = listOf("6")),
    O2_6_WIDE_VOLTS(0x129, R.string.val_o2_volts, R.string.obd_unit_volt, 2, 2, { (it[0] * 256 + it[1]) / 8192.0 }, at = 2, args = listOf("6")),
    O2_7_WIDE(0x2A, R.string.val_o2_ratio, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }, args = listOf("7")),
    O2_7_WIDE_VOLTS(0x12A, R.string.val_o2_volts, R.string.obd_unit_volt, 2, 2, { (it[0] * 256 + it[1]) / 8192.0 }, at = 2, args = listOf("7")),
    O2_8_WIDE(0x2B, R.string.val_o2_ratio, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }, args = listOf("8")),
    O2_8_WIDE_VOLTS(0x12B, R.string.val_o2_volts, R.string.obd_unit_volt, 2, 2, { (it[0] * 256 + it[1]) / 8192.0 }, at = 2, args = listOf("8")),
    O2_1_RATIO(0x34, R.string.val_o2_ratio, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }, args = listOf("1")),
    O2_1_CURRENT(0x134, R.string.val_o2_current, R.string.val_unit_ma, 2, 2, { (it[0] * 256 + it[1]) / 256.0 - 128 }, at = 2, args = listOf("1")),
    O2_2_RATIO(0x35, R.string.val_o2_ratio, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }, args = listOf("2")),
    O2_2_CURRENT(0x135, R.string.val_o2_current, R.string.val_unit_ma, 2, 2, { (it[0] * 256 + it[1]) / 256.0 - 128 }, at = 2, args = listOf("2")),
    O2_3_RATIO(0x36, R.string.val_o2_ratio, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }, args = listOf("3")),
    O2_3_CURRENT(0x136, R.string.val_o2_current, R.string.val_unit_ma, 2, 2, { (it[0] * 256 + it[1]) / 256.0 - 128 }, at = 2, args = listOf("3")),
    O2_4_RATIO(0x37, R.string.val_o2_ratio, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }, args = listOf("4")),
    O2_4_CURRENT(0x137, R.string.val_o2_current, R.string.val_unit_ma, 2, 2, { (it[0] * 256 + it[1]) / 256.0 - 128 }, at = 2, args = listOf("4")),
    O2_5_RATIO(0x38, R.string.val_o2_ratio, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }, args = listOf("5")),
    O2_5_CURRENT(0x138, R.string.val_o2_current, R.string.val_unit_ma, 2, 2, { (it[0] * 256 + it[1]) / 256.0 - 128 }, at = 2, args = listOf("5")),
    O2_6_RATIO(0x39, R.string.val_o2_ratio, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }, args = listOf("6")),
    O2_6_CURRENT(0x139, R.string.val_o2_current, R.string.val_unit_ma, 2, 2, { (it[0] * 256 + it[1]) / 256.0 - 128 }, at = 2, args = listOf("6")),
    O2_7_RATIO(0x3A, R.string.val_o2_ratio, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }, args = listOf("7")),
    O2_7_CURRENT(0x13A, R.string.val_o2_current, R.string.val_unit_ma, 2, 2, { (it[0] * 256 + it[1]) / 256.0 - 128 }, at = 2, args = listOf("7")),
    O2_8_RATIO(0x3B, R.string.val_o2_ratio, R.string.fuel_unit_lambda, 2, 2, { (it[0] * 256 + it[1]) * 2.0 / 65536 }, args = listOf("8")),
    O2_8_CURRENT(0x13B, R.string.val_o2_current, R.string.val_unit_ma, 2, 2, { (it[0] * 256 + it[1]) / 256.0 - 128 }, at = 2, args = listOf("8")),
    TRIM_REAR_SHORT_1(0x55, R.string.val_trim2_short, R.string.obd_unit_percent, 1, 1, { (it[0] - 128) * 100.0 / 128 }, args = listOf("1")),
    TRIM_REAR_LONG_1(0x56, R.string.val_trim2_long, R.string.obd_unit_percent, 1, 1, { (it[0] - 128) * 100.0 / 128 }, args = listOf("1")),
    TRIM_REAR_SHORT_2(0x57, R.string.val_trim2_short, R.string.obd_unit_percent, 1, 1, { (it[0] - 128) * 100.0 / 128 }, args = listOf("2")),
    TRIM_REAR_LONG_2(0x58, R.string.val_trim2_long, R.string.obd_unit_percent, 1, 1, { (it[0] - 128) * 100.0 / 128 }, args = listOf("2")),
    // Ricircolo dei gas e vapori del serbatoio.
    EGR(0x2C, R.string.val_egr, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }),
    EGR_ACTUAL(0x69, R.string.val_egr_actual, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }, at = 2, bit = 2),
    EGR_ERROR(0x2D, R.string.val_egr_error, R.string.obd_unit_percent, 1, 1, { (it[0] - 128) * 100.0 / 128 }),
    PURGE(0x2E, R.string.val_purge, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }),
    EVAP(0x32, R.string.val_evap, R.string.val_unit_pa, 2, 0, { Psa.signed(it) / 4.0 }),
    EVAP_ABSOLUTE(0x53, R.string.val_evap, R.string.obd_unit_kpa, 2, 1, { (it[0] * 256 + it[1]) / 200.0 }),
    EVAP_WIDE(0x54, R.string.val_evap, R.string.val_unit_pa, 2, 0, { Psa.signed(it) / 1.0 }),
    // Aria, turbo e raffreddamento; il primo byte dice quali sensori ci sono.
    MAF_A(0x66, R.string.val_maf, R.string.fuel_unit_gs, 2, 1, { (it[0] * 256 + it[1]) / 32.0 }, at = 1, bit = 1, args = listOf("A")),
    MAF_B(0x166, R.string.val_maf, R.string.fuel_unit_gs, 2, 1, { (it[0] * 256 + it[1]) / 32.0 }, at = 3, bit = 2, args = listOf("B")),
    COOLANT_1(0x67, R.string.val_coolant, DEGREES, 1, 0, { it[0] - 40.0 }, at = 1, bit = 1, args = listOf("1")),
    COOLANT_2(0x167, R.string.val_coolant, DEGREES, 1, 0, { it[0] - 40.0 }, at = 2, bit = 2, args = listOf("2")),
    INTAKE_1(0x68, R.string.val_intake, DEGREES, 1, 0, { it[0] - 40.0 }, at = 1, bit = 1, args = listOf("1")),
    INTAKE_2(0x168, R.string.val_intake, DEGREES, 1, 0, { it[0] - 40.0 }, at = 2, bit = 2, args = listOf("2")),
    BOOST_ASKED(0x70, R.string.val_boost_asked, R.string.obd_unit_kpa, 2, 0, { (it[0] * 256 + it[1]) / 32.0 }, at = 1, bit = 1),
    BOOST(0x170, R.string.val_boost, R.string.obd_unit_kpa, 2, 0, { (it[0] * 256 + it[1]) / 32.0 }, at = 3, bit = 2),
    TURBO_IN(0x75, R.string.val_turbo_in, DEGREES, 1, 0, { it[0] - 40.0 }, at = 1, bit = 1),
    TURBO_OUT(0x175, R.string.val_turbo_out, DEGREES, 1, 0, { it[0] - 40.0 }, at = 2, bit = 2),
    TURBO_GAS_IN(0x275, R.string.val_turbo_gas_in, DEGREES, 2, 0, { (it[0] * 256 + it[1]) / 10.0 - 40 }, at = 3, bit = 4),
    TURBO_GAS_OUT(0x375, R.string.val_turbo_gas_out, DEGREES, 2, 0, { (it[0] * 256 + it[1]) / 10.0 - 40 }, at = 5, bit = 8),
    CHARGE_AIR_1(0x77, R.string.val_charge_air, DEGREES, 1, 0, { it[0] - 40.0 }, at = 1, bit = 1, args = listOf("1")),
    CHARGE_AIR_2(0x177, R.string.val_charge_air, DEGREES, 1, 0, { it[0] - 40.0 }, at = 2, bit = 2, args = listOf("2")),
    CHARGE_AIR_3(0x277, R.string.val_charge_air, DEGREES, 1, 0, { it[0] - 40.0 }, at = 3, bit = 4, args = listOf("3")),
    CHARGE_AIR_4(0x377, R.string.val_charge_air, DEGREES, 1, 0, { it[0] - 40.0 }, at = 4, bit = 8, args = listOf("4")),
    MANIFOLD_TEMP(0x84, R.string.val_manifold_temp, DEGREES, 1, 0, { it[0] - 40.0 }),
    // Scarico, filtro antiparticolato e AdBlue.
    CATALYST_21(0x3D, R.string.val_catalyst, DEGREES, 2, 0, { (it[0] * 256 + it[1]) / 10.0 - 40 }, args = listOf("2", "1")),
    CATALYST_12(0x3E, R.string.val_catalyst, DEGREES, 2, 0, { (it[0] * 256 + it[1]) / 10.0 - 40 }, args = listOf("1", "2")),
    CATALYST_22(0x3F, R.string.val_catalyst, DEGREES, 2, 0, { (it[0] * 256 + it[1]) / 10.0 - 40 }, args = listOf("2", "2")),
    EXHAUST_11(0x78, R.string.val_exhaust, DEGREES, 2, 0, { (it[0] * 256 + it[1]) / 10.0 - 40 }, at = 1, bit = 1, args = listOf("1", "1")),
    EXHAUST_12(0x178, R.string.val_exhaust, DEGREES, 2, 0, { (it[0] * 256 + it[1]) / 10.0 - 40 }, at = 3, bit = 2, args = listOf("1", "2")),
    EXHAUST_13(0x278, R.string.val_exhaust, DEGREES, 2, 0, { (it[0] * 256 + it[1]) / 10.0 - 40 }, at = 5, bit = 4, args = listOf("1", "3")),
    EXHAUST_14(0x378, R.string.val_exhaust, DEGREES, 2, 0, { (it[0] * 256 + it[1]) / 10.0 - 40 }, at = 7, bit = 8, args = listOf("1", "4")),
    EXHAUST_21(0x79, R.string.val_exhaust, DEGREES, 2, 0, { (it[0] * 256 + it[1]) / 10.0 - 40 }, at = 1, bit = 1, args = listOf("2", "1")),
    EXHAUST_22(0x179, R.string.val_exhaust, DEGREES, 2, 0, { (it[0] * 256 + it[1]) / 10.0 - 40 }, at = 3, bit = 2, args = listOf("2", "2")),
    EXHAUST_23(0x279, R.string.val_exhaust, DEGREES, 2, 0, { (it[0] * 256 + it[1]) / 10.0 - 40 }, at = 5, bit = 4, args = listOf("2", "3")),
    EXHAUST_24(0x379, R.string.val_exhaust, DEGREES, 2, 0, { (it[0] * 256 + it[1]) / 10.0 - 40 }, at = 7, bit = 8, args = listOf("2", "4")),
    DPF_DELTA(0x7A, R.string.val_dpf_delta, R.string.obd_unit_kpa, 2, 1, { Psa.signed(it) / 100.0 }, at = 1, bit = 1),
    DPF_IN(0x7C, R.string.val_dpf_in, DEGREES, 2, 0, { (it[0] * 256 + it[1]) / 10.0 - 40 }, at = 1, bit = 1),
    DPF_OUT(0x17C, R.string.val_dpf_out, DEGREES, 2, 0, { (it[0] * 256 + it[1]) / 10.0 - 40 }, at = 3, bit = 2),
    NOX_1(0x83, R.string.val_nox, R.string.val_unit_ppm, 2, 0, { (it[0] * 256 + it[1]) / 1.0 }, at = 1, bit = 1, args = listOf("1")),
    NOX_2(0x183, R.string.val_nox, R.string.val_unit_ppm, 2, 0, { (it[0] * 256 + it[1]) / 1.0 }, at = 3, bit = 2, args = listOf("2")),
    ADBLUE(0x85, R.string.val_adblue, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }, at = 5, bit = 4),
    ADBLUE_SENSOR(0x9B, R.string.val_adblue_sensor, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }, at = 3, bit = 8),
    ADBLUE_DOSE(0xA5, R.string.val_adblue_dose, R.string.obd_unit_percent, 1, 1, { it[0] / 2.0 }, at = 1, bit = 1),
    EXHAUST_FLOW(0x9E, R.string.val_exhaust_flow, R.string.val_unit_kgh, 2, 0, { (it[0] * 256 + it[1]) / 5.0 }),
    // Batteria ibrida, cambio e contatori.
    HYBRID(0x5B, R.string.val_hybrid, R.string.obd_unit_percent, 1, 0, { it[0] * 100.0 / 255 }),
    GEAR_RATIO(0xA4, R.string.val_gear_ratio, R.string.val_unit_none, 2, 2, { (it[0] * 256 + it[1]) / 1000.0 }, at = 2, bit = 2),
    RUNTIME(0x1F, R.string.obd_diag_runtime, R.string.val_unit_min, 2, 0, { (it[0] * 256 + it[1]) / 60.0 }),
    RUN_TOTAL(0x7F, R.string.val_run_total, R.string.val_unit_hours, 4, 0, { Psa.unsigned(it) / 3600.0 }, at = 1, bit = 1),
    KM_MIL(0x21, R.string.val_km_mil, R.string.psa_unit_km, 2, 0, { (it[0] * 256 + it[1]) / 1.0 }),
    TIME_MIL(0x4D, R.string.val_time_mil, R.string.val_unit_min, 2, 0, { (it[0] * 256 + it[1]) / 1.0 }),
    KM_CLEAR(0x31, R.string.val_km_clear, R.string.psa_unit_km, 2, 0, { (it[0] * 256 + it[1]) / 1.0 }),
    TIME_CLEAR(0x4E, R.string.val_time_clear, R.string.val_unit_min, 2, 0, { (it[0] * 256 + it[1]) / 1.0 }),
    WARMUPS(0x30, R.string.val_warmups, R.string.val_unit_none, 1, 0, { it[0].toDouble() }),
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
    PSA_ADBLUE(0xDA, R.string.psa_adblue, R.string.psa_unit_km, 1, 0, { it[0] * 50.0 }, 0xD513, 0.0..12_700.0),
    // Batteria delle auto elettriche ([Ev]): i byte li legge ev.txt, qui la formula non serve. Numeri 0xE0-0xEB, anche nelle registrazioni.
    EV_SOC(0xE0, R.string.ev_soc, R.string.obd_unit_percent, 1, 0, { it[0].toDouble() }, 0x10000, 0.0..100.5),
    EV_SOH(0xE1, R.string.ev_soh, R.string.obd_unit_percent, 1, 0, { it[0].toDouble() }, 0x10000, 20.0..110.0),
    EV_VOLTAGE(0xE2, R.string.ev_voltage, R.string.obd_unit_volt, 1, 0, { it[0].toDouble() }, 0x10000, 50.0..1000.0),
    EV_CURRENT(0xE3, R.string.ev_current, R.string.psa_unit_ampere, 1, 1, { it[0].toDouble() }, 0x10000, -1200.0..1200.0),
    EV_POWER(0xE4, R.string.ev_power, R.string.val_unit_kw, 1, 1, { it[0].toDouble() }, 0x10000, -1200.0..1200.0),
    EV_TEMP(0xE5, R.string.ev_temp, DEGREES, 1, 0, { it[0].toDouble() }, 0x10000, -39.0..99.0),
    EV_TEMP_MAX(0xE6, R.string.ev_temp_max, DEGREES, 1, 0, { it[0].toDouble() }, 0x10000, -39.0..99.0),
    EV_TEMP_MIN(0xE7, R.string.ev_temp_min, DEGREES, 1, 0, { it[0].toDouble() }, 0x10000, -39.0..99.0),
    EV_CELL_MAX(0xE8, R.string.ev_cell_max, R.string.obd_unit_volt, 1, 3, { it[0].toDouble() }, 0x10000, 1.5..4.6),
    EV_CELL_MIN(0xE9, R.string.ev_cell_min, R.string.obd_unit_volt, 1, 3, { it[0].toDouble() }, 0x10000, 1.5..4.6),
    EV_CELL_DELTA(0xEA, R.string.ev_cell_delta, R.string.val_unit_mv, 1, 0, { it[0].toDouble() }, 0x10000, 0.0..3000.0),
    EV_RANGE(0xEB, R.string.ev_range, R.string.psa_unit_km, 1, 0, { it[0].toDouble() }, 0x10000, 0.0..1500.0),
    /** Energia passata nella batteria da quando l'auto e' nuova. */
    EV_ENERGY_IN(0xEC, R.string.ev_energy_in, R.string.val_unit_kwh, 1, 0, { it[0].toDouble() }, 0x10000, 1.0..900000.0),
    EV_ENERGY_OUT(0xED, R.string.ev_energy_out, R.string.val_unit_kwh, 1, 0, { it[0].toDouble() }, 0x10000, 1.0..900000.0),
    /** 1 = in carica. */
    EV_CHARGING(0xEE, R.string.ev_charging, R.string.val_unit_none, 1, 0, { it[0].toDouble() }, 0x10000, 0.0..1.0),
    GEAR_OIL(0xDB, R.string.gear_oil, DEGREES, 1, 0, { it[0].toDouble() }, 0x10000, -39.0..160.0),
    TYRE_FL(0xDC, R.string.tyre_fl, R.string.val_unit_bar, 1, 1, { it[0].toDouble() }, 0x10000, 0.7..9.0),
    TYRE_FR(0xDD, R.string.tyre_fr, R.string.val_unit_bar, 1, 1, { it[0].toDouble() }, 0x10000, 0.7..9.0),
    TYRE_RL(0xDE, R.string.tyre_rl, R.string.val_unit_bar, 1, 1, { it[0].toDouble() }, 0x10000, 0.7..9.0),
    TYRE_RR(0xDF, R.string.tyre_rr, R.string.val_unit_bar, 1, 1, { it[0].toDouble() }, 0x10000, 0.7..9.0);

    val request: Int get() = pid and 0xFF

    /** Il valore dai byte di dati della risposta; null se quel sensore non c'e' o i byte non bastano. */
    fun value(data: IntArray): Double? =
        if (data.size < at + bytes || !present(data)) null
        else if (request == 0x83 && data[at] == 0xFF && data[at + 1] == 0xFF) null // NOx: sonda ancora fredda
        else decode(data.copyOfRange(at, at + bytes))

    /** Falso per i numeri con cui una centralina dice «non lo so» senza usare tutti FF. */
    fun credible(v: Double): Boolean = when (this) {
        SPEED -> v != 192.0 && v != 255.0
        RPM -> v < 16000
        VOLTAGE -> v in 6.0..16.5
        COOLANT, INTAKE, OIL, AMBIENT -> v > -40 && v < 200
        else -> true
    }

    fun present(data: IntArray): Boolean = bit == 0 || data.isNotEmpty() && data[0] and bit != 0

    val label: String get() = if (args.isEmpty()) tr(labelRes) else tr(labelRes, *args.map { it.toIntOrNull() ?: it }.toTypedArray())
    val temperature: Boolean get() = unitRes == DEGREES
    val unit: String get() = unit(Temperature.unit)

    /** Unita' da mostrare; [imperial] converte miglia, psi e galloni ([Units]). */
    fun unit(temp: TempUnit, imperial: Boolean = Units.imperial): String =
        if (temperature) temp.symbol else tr(if (imperial) Units.of(unitRes)?.unitRes ?: unitRes else unitRes)

    /** "Velocità (km/h)": colonna di un CSV, dove le unita' sono sempre °C e metriche come i valori. */
    val fileLabel: String get() = label + unit(TempUnit.CELSIUS, false).let { if (it.isBlank()) "" else " ($it)" }

    /** Il numero nell'unita' che si mostra (per soglie e grafici); dentro l'app i valori sono sempre metrici. */
    fun shown(value: Double, temp: TempUnit = Temperature.unit, imperial: Boolean = Units.imperial): Double =
        if (temperature) temp.from(value) else value * (Units.of(unitRes)?.takeIf { imperial }?.factor ?: 1.0)

    /** Il contrario di [shown]: una soglia scritta dall'utente. */
    fun stored(shown: Double, temp: TempUnit = Temperature.unit, imperial: Boolean = Units.imperial): Double =
        if (temperature) (if (temp == TempUnit.FAHRENHEIT) (shown - 32) * 5 / 9 else shown)
        else shown / (Units.of(unitRes)?.takeIf { imperial }?.factor ?: 1.0)

    /** "1800", "13.9" nel formato della lingua di sistema; [value] e' metrico e in Celsius anche se si mostra altro. */
    fun format(value: Double, temp: TempUnit = Temperature.unit, imperial: Boolean = Units.imperial): String =
        if (temperature) temp.number(value, decimals) else if (this == EV_CHARGING) tr(if (value > 0) R.string.val_yes else R.string.val_no) else {
            val d = decimals + if (imperial && Units.of(unitRes)?.more == true) 1 else 0
            String.format(Locale.getDefault(), "%.${d}f", shown(value, temp, imperial).let { if (kotlin.math.abs(it) < 0.5 * Math.pow(10.0, -d.toDouble())) 0.0 else it })
        }

    /** "87 km/h", "212 °F". */
    fun text(value: Double, temp: TempUnit = Temperature.unit, imperial: Boolean = Units.imperial): String =
        "${format(value, temp, imperial)} ${unit(temp, imperial)}".trim()

    /** Codice esadecimale a due cifre, come si salva nelle preferenze ("0D"). */
    val hex: String get() = "%02X".format(pid)

    companion object {
        fun of(pid: Int): ObdPid? = entries.firstOrNull { it.pid == pid }
        fun ofHex(hex: String): ObdPid? = hex.trim().toIntOrNull(16)?.let { of(it) }

        /**
         * Valori che cambiano in fretta: col cruscotto a tutto schermo si leggono a ogni giro,
         * gli altri (temperature, carburante, tensione) pochi alla volta, a turno.
         */
        val FAST: Set<ObdPid> get() = setOf(SPEED, RPM, LOAD, THROTTLE, MAP)

        /** Quelli che si propongono anche prima di sapere cosa da' l'auto. */
        val COMMON: Set<ObdPid> get() = entries.filterTo(linkedSetOf()) { it < TRIM_SHORT_1 }

        /** PID 01: spia del motore (MIL) e numero di codici memorizzati; non e' un valore della scheda. */
        const val MONITOR_STATUS = 0x01

        /** PID 41: controlli sulle emissioni in questo viaggio. */
        const val MONITOR_TRIP = 0x41

        /** PID 51: tipo di carburante (codice SAE J1979, letto una volta per collegamento). */
        const val FUEL_TYPE = 0x51
    }
}

/**
 * Quanto moltiplicare certi valori: l'auto puo' dichiarare un massimo suo (PID 4F: sonde lambda e pressione del collettore;
 * PID 50: aria aspirata), 0 = quello solito. Renault e Dacia per esempio danno la pressione a passi di 10 kPa.
 */
class ObdScales(private val limits: IntArray = IntArray(0), private val air: IntArray = IntArray(0)) {
    /** Dai valori salvati con un guasto, dove stanno insieme agli altri ([bytes]). */
    constructor(values: Map<Int, List<Int>>) : this(values[0x4F].orEmpty().toIntArray(), values[0x50].orEmpty().toIntArray())

    val bytes: Map<Int, List<Int>> get() = mapOf(0x4F to limits.toList(), 0x50 to air.toList()).filterValues { it.isNotEmpty() }

    fun of(p: ObdPid): Double {
        if (p == ObdPid.MAF) return air.firstOrNull()?.takeIf { it > 0 }?.let { it * 1000.0 / 65535 } ?: 1.0
        if (limits.size < 4 || p.did != 0) return 1.0
        val second = p.at == 2
        val (top, usual) = when (p.request) {
            0x0B -> limits[3] * 10 to 255
            in 0x24..0x2B -> if (second) limits[1] to 8 else limits[0] to 2
            in 0x34..0x3B -> if (second) limits[2] to 128 else limits[0] to 2
            else -> 0 to 1
        }
        return if (top == 0) 1.0 else top.toDouble() / usual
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
