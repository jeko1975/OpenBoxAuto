package dev.openboxauto.obd

import androidx.annotation.StringRes
import dev.openboxauto.R
import dev.openboxauto.TempUnit
import dev.openboxauto.Temperature
import dev.openboxauto.tr
import java.util.Locale

/** I valori che si cercano fra i dati salvati al momento del guasto (mode 02): gli stessi del mode 01. */
object FreezePid {
    internal val ALL: List<ObdPid> = ObdPid.entries.filter { it.did == 0 }
    val PIDS: Set<Int> = ALL.map { it.request }.toSet()

    /** Nome e valore ("87 km/h") di quello che si sa leggere in [values]. */
    fun rows(values: Map<Int, List<Int>>): List<Pair<String, String>> = ALL.mapNotNull { p ->
        values[p.request]?.let { p.value(it.toIntArray()) }?.let { p.label to p.text(it * ObdScales(values).of(p)) }
    }
}

/**
 * Nomi dei controlli e delle prove (SAE J1979). Quello che lo standard lascia al costruttore si
 * mostra col suo numero, senza inventare un significato.
 */
object ObdDiagInfo {

    fun monitor(m: Monitor): String = tr(when (m) {
        Monitor.MISFIRE -> R.string.obd_mon_misfire
        Monitor.FUEL -> R.string.obd_mon_fuel
        Monitor.COMPONENTS -> R.string.obd_mon_components
        Monitor.CATALYST -> R.string.obd_mon_catalyst
        Monitor.HEATED_CATALYST -> R.string.obd_mon_heated_catalyst
        Monitor.EVAP -> R.string.obd_mon_evap
        Monitor.SECONDARY_AIR -> R.string.obd_mon_secondary_air
        Monitor.GPF_OR_AC -> R.string.obd_mon_gpf_ac
        Monitor.O2_SENSOR -> R.string.obd_mon_o2
        Monitor.O2_HEATER -> R.string.obd_mon_o2_heater
        Monitor.NMHC_CATALYST -> R.string.obd_mon_nmhc
        Monitor.NOX -> R.string.obd_mon_nox
        Monitor.BOOST -> R.string.obd_mon_boost
        Monitor.EXHAUST_SENSOR -> R.string.obd_mon_exhaust_sensor
        Monitor.PARTICULATE -> R.string.obd_mon_particulate
        Monitor.EGR_VVT -> R.string.obd_mon_egr
    })

    /** Cosa controlla un MID del mode 06; per quelli del costruttore o riservati solo il numero. */
    fun mid(mid: Int): String {
        fun bank(@StringRes res: Int, first: Int) = tr(R.string.obd_mid_bank, tr(res), mid - first + 1)
        return when (mid) {
            in 0x01..0x10 -> tr(R.string.obd_dtc_o2, (mid - 1) / 4 + 1, (mid - 1) % 4 + 1)
            in 0x21..0x24 -> bank(R.string.obd_mon_catalyst, 0x21)
            in 0x31..0x34 -> bank(R.string.obd_mid_egr, 0x31)
            in 0x35..0x38 -> bank(R.string.obd_mid_vvt, 0x35)
            0x39 -> tr(R.string.obd_mid_evap_cap)
            0x3A -> tr(R.string.obd_mid_evap_leak, "2,3 mm")
            0x3B -> tr(R.string.obd_mid_evap_leak, "1 mm")
            0x3C -> tr(R.string.obd_mid_evap_leak, "0,5 mm")
            0x3D -> tr(R.string.obd_mid_purge)
            in 0x41..0x50 -> tr(R.string.obd_mid_o2_heater, (mid - 0x41) / 4 + 1, (mid - 0x41) % 4 + 1)
            in 0x61..0x64 -> bank(R.string.obd_mon_heated_catalyst, 0x61)
            in 0x71..0x74 -> tr(R.string.obd_mon_secondary_air) + " ${mid - 0x70}"
            in 0x81..0x84 -> bank(R.string.obd_mon_fuel, 0x81)
            in 0x85..0x86 -> bank(R.string.obd_mon_boost, 0x85)
            in 0x90..0x91 -> bank(R.string.obd_mid_nox_adsorber, 0x90)
            in 0x98..0x99 -> bank(R.string.obd_mid_nox_catalyst, 0x98)
            0xA1 -> tr(R.string.obd_mon_misfire)
            in 0xA2..0xAD -> tr(R.string.obd_dtc_misfire_cyl, mid - 0xA1)
            in 0xB0..0xB1 -> bank(R.string.obd_mon_particulate, 0xB0)
            else -> tr(R.string.obd_mid_unknown, "%02X".format(mid))
        }
    }

    /** Quale prova: le prime dodici sono dello standard, le altre solo col numero. */
    fun tid(tid: Int): String = when (tid) {
        0x01 -> tr(R.string.obd_tid_01)
        0x02 -> tr(R.string.obd_tid_02)
        0x03 -> tr(R.string.obd_tid_03)
        0x04 -> tr(R.string.obd_tid_04)
        0x05 -> tr(R.string.obd_tid_05)
        0x06 -> tr(R.string.obd_tid_06)
        0x07 -> tr(R.string.obd_tid_07)
        0x08 -> tr(R.string.obd_tid_08)
        0x09 -> tr(R.string.obd_tid_09)
        0x0A -> tr(R.string.obd_tid_0a)
        0x0B -> tr(R.string.obd_tid_0b)
        0x0C -> tr(R.string.obd_tid_0c)
        else -> tr(R.string.obd_tid_unknown, "%02X".format(tid))
    }

    /** "1,52 (limiti da 0 a 1,2)" con l'unita'; numeri grezzi se l'unita' non e' nota. */
    fun values(t: SelfTest): String {
        val uas = Uas.of(t.unit) ?: return tr(R.string.obd_test_raw, t.value.toString(), t.min.toString(), t.max.toString())
        val decimals = when {
            uas.scale >= 1 -> 0
            uas.scale >= 0.1 -> 1
            uas.scale >= 0.01 -> 2
            else -> 3
        }
        val temp = Temperature.unit.takeIf { uas.unit == TempUnit.CELSIUS.symbol }
        val unit = temp?.symbol ?: uas.unit
        fun n(raw: Int) = t.scaled(raw)?.let { temp?.number(it, decimals) ?: String.format(Locale.getDefault(), "%.${decimals}f", it) }.orEmpty()
        return tr(R.string.obd_test_values, n(t.value) + if (unit.isEmpty()) "" else " $unit", n(t.min), n(t.max))
    }

    /** Nome di una centralina ([Ecus.Slot.kind]). */
    fun ecu(kind: String): String = tr(when (kind) {
        "engine" -> R.string.ecu_engine
        "transmission" -> R.string.ecu_transmission
        "abs" -> R.string.ecu_abs
        "airbag" -> R.string.ecu_airbag
        "steering" -> R.string.ecu_steering
        "cluster" -> R.string.ecu_cluster
        "body" -> R.string.ecu_body
        "door" -> R.string.ecu_door
        "hvac" -> R.string.ecu_hvac
        "gateway" -> R.string.ecu_gateway
        "battery" -> R.string.ecu_battery
        "motor" -> R.string.ecu_motor
        "charger" -> R.string.ecu_charger
        "hybrid" -> R.string.ecu_hybrid
        "vehicle" -> R.string.ecu_vehicle
        "telematics" -> R.string.ecu_telematics
        "media" -> R.string.ecu_media
        "adas" -> R.string.ecu_adas
        "awd" -> R.string.ecu_awd
        else -> R.string.ecu_other
    })

    /** "presente adesso · circuito interrotto". */
    fun fault(f: UdsFault): String = listOfNotNull(tr(when (f.state) {
        UdsFault.State.PRESENT -> R.string.ecu_state_present
        UdsFault.State.STORED -> R.string.ecu_state_stored
        UdsFault.State.PENDING -> R.string.ecu_state_pending
    }), when (Ecus.TYPES[f.type]) {
        "general" -> R.string.fault_general
        "short_ground" -> R.string.fault_short_ground
        "short_battery" -> R.string.fault_short_battery
        "open" -> R.string.fault_open
        "short_ground_open" -> R.string.fault_short_ground_open
        "short_battery_open" -> R.string.fault_short_battery_open
        "low" -> R.string.fault_low
        "high" -> R.string.fault_high
        "range" -> R.string.fault_range
        "resistance" -> R.string.fault_resistance
        "intermittent" -> R.string.fault_intermittent
        "stuck_signal" -> R.string.fault_stuck_signal
        "invalid" -> R.string.fault_invalid
        "no_signal" -> R.string.fault_no_signal
        "frequency" -> R.string.fault_frequency
        "internal" -> R.string.fault_internal
        "configuration" -> R.string.fault_configuration
        "hot" -> R.string.fault_hot
        "implausible" -> R.string.fault_implausible
        "stuck" -> R.string.fault_stuck
        "mechanical" -> R.string.fault_mechanical
        "leak" -> R.string.fault_leak
        "no_message" -> R.string.fault_no_message
        "performance" -> R.string.fault_performance
        "blocked" -> R.string.fault_blocked
        else -> null
    }?.let { tr(it) }).joinToString(" · ")

    /** "Ricambio 8K0907115 · software 0010"; null se non lo dice. */
    fun part(e: Ecu): String? = listOfNotNull((e.info[0xF187] ?: e.info[0xF191])?.let { tr(R.string.ecus_part, it) },
        (e.info[0xF189] ?: e.info[0xF195])?.let { tr(R.string.ecus_software, it) }).joinToString(" · ").ifEmpty { null }

    /** Perche' una lettura non ha dato niente; null se e' andata bene. */
    fun problem(o: Outcome): String? = when (o) {
        Outcome.OK -> null
        Outcome.UNSUPPORTED -> tr(R.string.obd_diag_unsupported)
        Outcome.NO_ANSWER -> tr(R.string.obd_diag_no_answer)
        Outcome.FAILED -> tr(R.string.obd_diag_failed)
    }
}
