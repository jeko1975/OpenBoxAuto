package dev.openboxauto.obd

import dev.openboxauto.R
import java.util.Locale

/**
 * Codici di errore della centralina motore delle auto PSA (Peugeot, Citroën, DS e le Opel nate su
 * quella piattaforma): che componente riguardano. Servono soprattutto a distinguere additivo del filtro
 * (cerina), AdBlue e filtro antiparticolato, che sul quadro si confondono.
 *
 * Codici e componenti vengono dagli elenchi pubblici di undici centraline motore PSA
 * (arduino-psa-diag, GPL-3.0): qui solo quelli su cui gli elenchi concordano. I testi sono scritti qui. Gli elenchi dicono il componente, non il tipo di guasto.
 */
object PsaDtc {

    private val GROUPS: List<Pair<Int, String>> = listOf(
        R.string.psa_dtc_additive_pump to "P1434 P1435 P1442 P1443 P1444",
        R.string.psa_dtc_additive_link to "U0118",
        R.string.psa_dtc_additive_tank to "P1446 P15B3",
        R.string.psa_dtc_filter_ash to "P242F",
        R.string.psa_dtc_filter to "P1412 P1448 P2463 P246B P246C P24A4 P3057",
        R.string.psa_dtc_filter_pressure to "P16E8 P2452 P2455",
        R.string.psa_dtc_adblue_level to "P202D P21C5",
        R.string.psa_dtc_adblue_fluid to "P207F",
        R.string.psa_dtc_adblue_temp to "P2043 P2044",
        R.string.psa_dtc_adblue_injector to "P2047 P2048 P2049",
        R.string.psa_dtc_adblue_pressure to "P204E P20E8 P20E9 P3052 P3053 P3054",
        R.string.psa_dtc_adblue_heater to "P202C P20BA P20BC",
        R.string.psa_dtc_adblue_system to "P2062 P2063 P2064 P208E P20A2 P20EE P20F6 P249E P16EA",
        R.string.psa_dtc_adblue_link to "U029D U029E U059E U059F U1200 U1535 U1536",
        R.string.psa_dtc_nox to "P2200 P2201 P2202 P2204 P2207 P220A P2A00",
        R.string.psa_dtc_exhaust_temp to "P2032 P2033 P2084",
        R.string.psa_dtc_egr to "P12B3 P12B4 P1461",
        R.string.psa_dtc_turbo to "P1496 P1497 P149C P2562 P2563",
        R.string.psa_dtc_boost to "P107A P107B P11AB P2261 P2262 P2279",
        R.string.psa_dtc_throttle to "P1498 P1499 P14AA P2100 P2101 P2102 P2103 P2109 P2111 P2112 P2118 P2163 P3011 P3015 " +
            "P3034 P3064 P3065 P3066 P3067",
        R.string.psa_dtc_fuel_high to "P1113 P1164 P1166 P306F P3070 P3071",
        R.string.psa_dtc_fuel_low to "P2541 P2542 P2635",
        R.string.psa_dtc_fuel_water to "P2265",
        R.string.psa_dtc_glow to "P1349 P1350 U0106",
        R.string.psa_dtc_heater to "P1403 P1404 P1408",
        R.string.psa_dtc_oil_worn to "P119F P16D6",
        R.string.psa_dtc_oil_pressure to "P15A0 P15A1 P15A2 P15A3 P15A4 P15A7 P15A8",
        R.string.psa_dtc_oil_level to "P250A P250C P250D",
        R.string.psa_dtc_oil_vapour to "P16A5 P16A6 P16A7",
        R.string.psa_dtc_coolant to "P16D2 P16D4 P16D5 P16DD P16DE P16DF P16E0 P2681 P2682 P2683 P26A4 P26A5",
        R.string.psa_dtc_accelerator to "P11B4 P15B4 P1614 P1643 P1644 P2137 P2138 P2299",
        R.string.psa_dtc_brake_pedal to "P1536 P171B P171C",
        R.string.psa_dtc_brake_vacuum to "P1181 P1182 P1183 P1184 P11B9 P11BA P11BB P11BC P16CE",
        R.string.psa_dtc_misfire to "P1336 P1337 P1338 P1339 P1340",
        R.string.psa_dtc_preignition to "P1032 P1033 P1034 P1035 P1037 P1038 P1039 P1385 P3060 P3061 P3062",
        R.string.psa_dtc_coil to "P2300 P2301 P2303 P2304 P2306 P2307 P2309 P2310",
        R.string.psa_dtc_o2_before to "P2195 P2196 P3019",
        R.string.psa_dtc_o2_after to "P2270 P2271",
        R.string.psa_dtc_camshaft to "P11A8 P11A9 P2088 P2089 P2090 P2091",
        R.string.psa_dtc_belt to "P1382 P1383",
        R.string.psa_dtc_starter to "P13C0 P13C1 P16BA P16BB P1694 P1695 P1696 P16D8 P16D9",
        R.string.psa_dtc_alternator to "P0A1A P0A23 P0A3B P1527 P1528",
        R.string.psa_dtc_atmospheric to "P2227 P2228 P2229",
        R.string.psa_dtc_sensor_supply to "P16DB P2670 P2684 P2685 P2686",
        R.string.psa_dtc_clutch to "P16D0 P1771",
        R.string.psa_dtc_ecu to "P13AB P13AC P13AD P13AE P13B3 P13B4 P13B6 P13B7 P13B8 P13B9 P1621 P1627 P162A P162C " +
            "P1631 P1632 P1648 P16E6 P306E P3072 P3073 P3074 P3075 P3076 U131F",
        R.string.psa_dtc_link_body to "U0322 U0422 U1118 U1218 U1318",
        R.string.psa_dtc_link_gearbox to "U0103 U0304 U0404 U1109 U1209 U1309",
        R.string.psa_dtc_link_abs to "U0315 U0415 U1113 U1213 U1313",
        R.string.psa_dtc_link_steering to "U1105 U1121 U1205 U1305 U1321",
        R.string.psa_dtc_link_network to "U0019 U0028 U0055 U0073",
    )

    /** Codice -> testo. */
    val TEXTS: Map<String, Int> = GROUPS.flatMap { (text, codes) -> codes.split(' ').map { it to text } }.toMap()

    /** Cilindro delle bobine di accensione: P2300 e P2301 il primo, P2303 e P2304 il secondo... */
    fun cylinder(code: String): Int = (code.drop(3).toInt() / 3) + 1

    private val MAKES = setOf("peugeot", "citroën", "citroen", "ds")
    private val OPEL = setOf("opel", "vauxhall")

    /**
     * Opel e Vauxhall progettate con PSA, e da che anno (0 = da sempre). Le altre sono di origine GM: li' gli
     * stessi codici vogliono dire altro, quindi per loro queste descrizioni non si usano.
     */
    private val OPEL_MODELS = mapOf("crossland" to 0, "grandland" to 0, "zafira life" to 0, "combo" to 2019, "corsa" to 2020,
        "vivaro" to 2020, "mokka" to 2021, "astra" to 2022, "frontera" to 2024)

    /** Queste descrizioni valgono per l'auto? Senza modello o anno di una Opel non si sa: no. */
    fun applies(make: String, model: String, year: Int): Boolean {
        val m = make.trim().lowercase(Locale.ROOT)
        if (m in MAKES) return true
        if (m !in OPEL) return false
        val name = model.trim().lowercase(Locale.ROOT)
        val from = OPEL_MODELS.entries.firstOrNull { name == it.key || name.startsWith(it.key + " ") }?.value ?: return false
        return from == 0 || year >= from
    }
}
