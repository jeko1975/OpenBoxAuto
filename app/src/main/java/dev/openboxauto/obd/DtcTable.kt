package dev.openboxauto.obd

import dev.openboxauto.R
import dev.openboxauto.tr
import java.util.Locale

/**
 * Componente (e per i codici standard tipo di guasto, cilindro, banco e sensore) di ogni codice di errore,
 * da `resources/dev/openboxauto/obd/dtc.txt`: li' ci sono le fonti e il formato. I testi sono scritti qui, nelle
 * cinque lingue. Dice che parte riguarda il codice, non la causa.
 */
object DtcTable {

    /** Un codice standard: componente, tipo di guasto, e dove (0 = non detto). */
    data class Entry(val part: String, val fault: Char?, val cylinder: Int, val bank: Int, val sensor: Int,
        /** Dove, per ruote, sedili e airbag: 1-4 le ruote, 5-8 i lati ([PLACES]). */
        val place: Int = 0)

    /** Codici standard, validi per tutte le marche. */
    val standard: Map<String, Entry> by lazy { tables.standard }

    /** Codici delle centraline motore PSA -> componenti; piu' di uno quando dipende dal motore. */
    val psa: Map<String, List<String>> by lazy { tables.psa }

    /** Codici P1 dei costruttori: marca minuscola -> codici. Elenchi vecchi e di una fonte sola: solo indicativi. */
    val makers: Map<String, Map<String, Entry>> by lazy { tables.makers }

    fun describe(code: String): String? = standard[code]?.let(::text)

    /** Codice del costruttore [make] (com'e' scritto nel garage), se il suo elenco lo ha. */
    fun describeMaker(code: String, make: String): String? =
        makers[make.trim().lowercase(Locale.ROOT)]?.get(code)?.let { tr(R.string.obd_dtc_maker_list, text(it), make.trim()) }

    private fun text(e: Entry): String = listOfNotNull(
        PARTS[e.part]?.let { tr(it) },
        PLACES.getOrNull(e.place - 1)?.let { tr(it) },
        e.cylinder.takeIf { it > 0 }?.let { tr(R.string.dtc_at_cylinder, it) },
        e.bank.takeIf { it > 0 }?.let { tr(R.string.dtc_at_bank, it) },
        e.sensor.takeIf { it > 0 }?.let { tr(R.string.dtc_at_sensor, it) },
        e.fault?.let { FAULTS[it] }?.let { tr(it) },
    ).joinToString(", ")

    fun describePsa(code: String): String? {
        val parts = psa[code]?.mapNotNull { PARTS[it] }?.map { tr(it) } ?: return null
        if (parts.size < 2) return parts.firstOrNull()
        val low = parts.mapIndexed { i, p -> if (i == 0) p else inSentence(p, Locale.getDefault().language) }
        return tr(R.string.dtc_at_either, low.dropLast(1).joinToString(", "), low.last())
    }

    /** Minuscola a meta' frase, tranne in tedesco (sostantivi), nelle sigle e nei nomi propri. */
    internal fun inSentence(text: String, language: String): String =
        if (language == "de" || text.startsWith("AdBlue") || text.getOrNull(1)?.isLowerCase() != true) text
        else text.replaceFirstChar { it.lowercase() }

    private class Tables {
        val standard = HashMap<String, Entry>(12_000)
        val psa = HashMap<String, List<String>>(3_000)
        val makers = HashMap<String, Map<String, Entry>>()
    }

    private val tables: Tables by lazy {
        val t = Tables()
        var inPsa = false
        var into = t.standard
        val file = DtcTable::class.java.getResourceAsStream("/dev/openboxauto/obd/dtc.txt")
        file?.bufferedReader()?.useLines { lines ->
            for (line in lines) {
                if (line.isEmpty() || line[0] == '#') continue
                if (line[0] == '[') {
                    inPsa = line == "[psa]"
                    if (line.startsWith("[marca ")) {
                        into = HashMap()
                        line.removeSurrounding("[marca ", "]").split(',').forEach { t.makers[it] = into }
                    } else into = t.standard
                    continue
                }
                val part = line.substringBefore('|')
                val codes = line.substringAfter('|').split(' ')
                if (inPsa) part.split(' ').let { p -> codes.forEach { t.psa[it] = p } }
                else codes.forEach { into[it.take(5)] = entry(part, it.drop(5)) }
            }
        }
        t
    }

    /** [s]: per esempio "lB1S2" o "C12". */
    private fun entry(part: String, s: String): Entry {
        fun number(key: Char) = s.indexOf(key).let { i -> if (i < 0) 0 else s.drop(i + 1).takeWhile { it.isDigit() }.toInt() }
        return Entry(part, s.firstOrNull()?.takeIf { it.isLowerCase() }, number('C'), number('B'), number('S'), number('W'))
    }

    private val PLACES = listOf(R.string.dtc_at_place1, R.string.dtc_at_place2, R.string.dtc_at_place3, R.string.dtc_at_place4,
        R.string.dtc_at_place5, R.string.dtc_at_place6, R.string.dtc_at_place7, R.string.dtc_at_place8)

    internal val PARTS: Map<String, Int> = mapOf(
        "ac" to R.string.dtc_part_ac,
        "abs" to R.string.dtc_part_abs,
        "abs_pump" to R.string.dtc_part_abs_pump,
        "abs_valves" to R.string.dtc_part_abs_valves,
        "acceleration" to R.string.dtc_part_acceleration,
        "aero" to R.string.dtc_part_aero,
        "airbag" to R.string.dtc_part_airbag,
        "brake_booster" to R.string.dtc_part_brake_booster,
        "brake_fluid" to R.string.dtc_part_brake_fluid,
        "brake_pads" to R.string.dtc_part_brake_pads,
        "brake_pressure" to R.string.dtc_part_brake_pressure,
        "brakes" to R.string.dtc_part_brakes,
        "camera" to R.string.dtc_part_camera,
        "esp" to R.string.dtc_part_esp,
        "outlet" to R.string.dtc_part_outlet,
        "pedestrian" to R.string.dtc_part_pedestrian,
        "restraint" to R.string.dtc_part_restraint,
        "seat_belt" to R.string.dtc_part_seat_belt,
        "seat_occupant" to R.string.dtc_part_seat_occupant,
        "steering_angle" to R.string.dtc_part_steering_angle,
        "stop_lamp" to R.string.dtc_part_stop_lamp,
        "tyre" to R.string.dtc_part_tyre,
        "washer" to R.string.dtc_part_washer,
        "wheel_speed" to R.string.dtc_part_wheel_speed,
        "accelerator" to R.string.psa_dtc_accelerator,
        "adblue_fluid" to R.string.psa_dtc_adblue_fluid,
        "adblue_heater" to R.string.psa_dtc_adblue_heater,
        "adblue_injector" to R.string.psa_dtc_adblue_injector,
        "adblue_level" to R.string.psa_dtc_adblue_level,
        "adblue_pressure" to R.string.psa_dtc_adblue_pressure,
        "adblue_system" to R.string.psa_dtc_adblue_system,
        "adblue_temp" to R.string.psa_dtc_adblue_temp,
        "additive_tank" to R.string.psa_dtc_additive_tank,
        "air_inj" to R.string.dtc_part_air_inj,
        "air_mixer" to R.string.dtc_part_air_mixer,
        "airflow" to R.string.dtc_part_airflow,
        "alt_fuel" to R.string.dtc_part_alt_fuel,
        "alternator" to R.string.psa_dtc_alternator,
        "ambient" to R.string.dtc_part_ambient,
        "atmospheric" to R.string.psa_dtc_atmospheric,
        "battery12" to R.string.dtc_part_battery12,
        "belt" to R.string.psa_dtc_belt,
        "boost" to R.string.psa_dtc_boost,
        "brake_pedal" to R.string.psa_dtc_brake_pedal,
        "brake_vacuum" to R.string.psa_dtc_brake_vacuum,
        "cac" to R.string.dtc_part_cac,
        "cam_sensor" to R.string.dtc_part_cam_sensor,
        "camshaft" to R.string.psa_dtc_camshaft,
        "cat_temp" to R.string.dtc_part_cat_temp,
        "catalyst" to R.string.dtc_part_catalyst,
        "charge_line" to R.string.dtc_part_charge_line,
        "charger" to R.string.dtc_part_charger,
        "clutch" to R.string.dtc_part_clutch,
        "collision" to R.string.dtc_part_collision,
        "combustion" to R.string.dtc_part_combustion,
        "config" to R.string.dtc_part_config,
        "coolant" to R.string.dtc_part_coolant,
        "crank" to R.string.dtc_part_crank,
        "crankcase" to R.string.dtc_part_crankcase,
        "cruise" to R.string.dtc_part_cruise,
        "dcdc" to R.string.dtc_part_dcdc,
        "drive_mode" to R.string.dtc_part_drive_mode,
        "ect" to R.string.dtc_part_ect,
        "ecu" to R.string.psa_dtc_ecu,
        "egr" to R.string.psa_dtc_egr,
        "egr_cooler" to R.string.dtc_part_egr_cooler,
        "engine_mount" to R.string.dtc_part_engine_mount,
        "engine_speed" to R.string.dtc_part_engine_speed,
        "evap" to R.string.dtc_part_evap,
        "exhaust" to R.string.dtc_part_exhaust,
        "exhaust_fuel" to R.string.dtc_part_exhaust_fuel,
        "exhaust_heat" to R.string.dtc_part_exhaust_heat,
        "exhaust_pressure" to R.string.dtc_part_exhaust_pressure,
        "exhaust_temp" to R.string.psa_dtc_exhaust_temp,
        "fan" to R.string.dtc_part_fan,
        "filter" to R.string.psa_dtc_filter,
        "filter_pressure" to R.string.psa_dtc_filter_pressure,
        "flex" to R.string.dtc_part_flex,
        "fourwd" to R.string.dtc_part_fourwd,
        "fuel" to R.string.dtc_part_fuel,
        "fuel_door" to R.string.dtc_part_fuel_door,
        "fuel_heater" to R.string.dtc_part_fuel_heater,
        "fuel_high" to R.string.psa_dtc_fuel_high,
        "fuel_level" to R.string.dtc_part_fuel_level,
        "fuel_pump" to R.string.dtc_part_fuel_pump,
        "fuel_rail" to R.string.dtc_part_fuel_rail,
        "fuel_reg" to R.string.dtc_part_fuel_reg,
        "fuel_temp" to R.string.dtc_part_fuel_temp,
        "fuel_water" to R.string.psa_dtc_fuel_water,
        "gear_lever" to R.string.dtc_part_gear_lever,
        "gear_oil" to R.string.dtc_part_gear_oil,
        "gear_ratio" to R.string.dtc_part_gear_ratio,
        "gear_speed" to R.string.dtc_part_gear_speed,
        "gearbox" to R.string.dtc_part_gearbox,
        "generator" to R.string.dtc_part_generator,
        "glow_plug" to R.string.dtc_part_glow_plug,
        "glow_unit" to R.string.psa_dtc_glow,
        "grille" to R.string.dtc_part_grille,
        "heater" to R.string.psa_dtc_heater,
        "hv_batt_temp" to R.string.dtc_part_hv_batt_temp,
        "hv_battery" to R.string.dtc_part_hv_battery,
        "hv_circuit" to R.string.dtc_part_hv_circuit,
        "hydrogen" to R.string.dtc_part_hydrogen,
        "iat" to R.string.dtc_part_iat,
        "idle" to R.string.dtc_part_idle,
        "ign_switch" to R.string.dtc_part_ign_switch,
        "ignition" to R.string.dtc_part_ignition,
        "immobiliser" to R.string.dtc_part_immobiliser,
        "injection" to R.string.dtc_part_injection,
        "injector" to R.string.dtc_part_injector,
        "intake" to R.string.dtc_part_intake,
        "intake_heater" to R.string.dtc_part_intake_heater,
        "intake_o2" to R.string.dtc_part_intake_o2,
        "inverter" to R.string.dtc_part_inverter,
        "knock" to R.string.dtc_part_knock,
        "link_abs" to R.string.dtc_part_link_abs,
        "link_adas" to R.string.dtc_part_link_adas,
        "link_airbag" to R.string.dtc_part_link_airbag,
        "link_body" to R.string.dtc_part_link_body,
        "link_charger" to R.string.dtc_part_link_charger,
        "link_climate" to R.string.dtc_part_link_climate,
        "link_cluster" to R.string.dtc_part_link_cluster,
        "link_doors" to R.string.dtc_part_link_doors,
        "link_engine" to R.string.dtc_part_link_engine,
        "link_gearbox" to R.string.psa_dtc_link_gearbox,
        "link_hybrid" to R.string.dtc_part_link_hybrid,
        "link_media" to R.string.dtc_part_link_media,
        "link_network" to R.string.psa_dtc_link_network,
        "link_nox" to R.string.dtc_part_link_nox,
        "link_steering" to R.string.psa_dtc_link_steering,
        "manifold" to R.string.dtc_part_manifold,
        "map" to R.string.dtc_part_map,
        "mil" to R.string.dtc_part_mil,
        "misfire" to R.string.dtc_part_misfire,
        "mixture" to R.string.dtc_part_mixture,
        "motor" to R.string.dtc_part_motor,
        "nox" to R.string.psa_dtc_nox,
        "o2" to R.string.dtc_part_o2,
        "o2_after" to R.string.psa_dtc_o2_after,
        "o2_before" to R.string.psa_dtc_o2_before,
        "o2_heater" to R.string.dtc_part_o2_heater,
        "oil" to R.string.dtc_part_oil,
        "oil_level" to R.string.psa_dtc_oil_level,
        "oil_pressure" to R.string.psa_dtc_oil_pressure,
        "oil_temp" to R.string.dtc_part_oil_temp,
        "oil_worn" to R.string.psa_dtc_oil_worn,
        "park_brake" to R.string.dtc_part_park_brake,
        "pm_sensor" to R.string.dtc_part_pm_sensor,
        "power" to R.string.dtc_part_power,
        "preignition" to R.string.psa_dtc_preignition,
        "psa_link_abs" to R.string.psa_dtc_link_abs,
        "psa_link_body" to R.string.psa_dtc_link_body,
        "pto" to R.string.dtc_part_pto,
        "rcd" to R.string.dtc_part_rcd,
        "sensor_supply" to R.string.psa_dtc_sensor_supply,
        "shift_sol" to R.string.dtc_part_shift_sol,
        "starter" to R.string.psa_dtc_starter,
        "steering" to R.string.dtc_part_steering,
        "throttle" to R.string.psa_dtc_throttle,
        "torque" to R.string.dtc_part_torque,
        "torque_conv" to R.string.dtc_part_torque_conv,
        "tps" to R.string.dtc_part_tps,
        "turbo" to R.string.dtc_part_turbo,
        "vacuum" to R.string.dtc_part_vacuum,
        "valves" to R.string.dtc_part_valves,
        "vss" to R.string.dtc_part_vss,
    )

    internal val FAULTS: Map<Char, Int> = mapOf(
        'a' to R.string.dtc_fault_a,
        'b' to R.string.dtc_fault_b,
        'c' to R.string.dtc_fault_c,
        'd' to R.string.dtc_fault_d,
        'e' to R.string.dtc_fault_e,
        'f' to R.string.dtc_fault_f,
        'g' to R.string.dtc_fault_g,
        'h' to R.string.dtc_fault_h,
        'i' to R.string.dtc_fault_i,
        'j' to R.string.dtc_fault_j,
        'k' to R.string.dtc_fault_k,
        'l' to R.string.dtc_fault_l,
        'n' to R.string.dtc_fault_n,
        'o' to R.string.dtc_fault_o,
        'p' to R.string.dtc_fault_p,
        'q' to R.string.dtc_fault_q,
        'r' to R.string.dtc_fault_r,
        's' to R.string.dtc_fault_s,
        't' to R.string.dtc_fault_t,
        'u' to R.string.dtc_fault_u,
        'v' to R.string.dtc_fault_v,
        'w' to R.string.dtc_fault_w,
        'x' to R.string.dtc_fault_x,
        'y' to R.string.dtc_fault_y,
        'z' to R.string.dtc_fault_z,
    )
}
