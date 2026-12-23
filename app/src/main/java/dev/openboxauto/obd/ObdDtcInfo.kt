package dev.openboxauto.obd

import dev.openboxauto.R
import dev.openboxauto.tr

/**
 * Significato dei codici di errore. I generici (P0xxx, P2xxx, U0xxx...) sono standard (SAE
 * J2012 / ISO 15031-6) e valgono per tutte le auto: per i piu' comuni c'e' una descrizione
 * scritta qui nelle 5 lingue, per cilindri e sonde lambda uno schema, per gli altri la
 * famiglia. Quelli del costruttore (P1xxx, U1xxx, B1xxx...) cambiano da marca a marca e non
 * c'e' un elenco pubblico completo: si dice che lo sono e si cercano in rete con la marca. Per le
 * auto PSA ci sono i componenti di [PsaDtc].
 */
object ObdDtcInfo {

    /** Codice standard, uguale per tutte le marche. */
    fun isGeneric(code: String): Boolean {
        if (code.length != 5) return false
        val second = code[1]
        return when (code[0]) {
            // P3000-P33FF del costruttore, P3400 e seguenti generici.
            'P' -> second == '0' || second == '2' || (second == '3' && code[2] >= '4')
            else -> second == '0' || second == '3'
        }
    }

    /** Descrizione nella lingua dell'app; null solo per codici malformati. [psa] = auto a cui vale [PsaDtc]. */
    fun describe(code: String, psa: Boolean = false): String? {
        if (code.length != 5) return null
        if (psa) PsaDtc.TEXTS[code]?.let { return if (it == R.string.psa_dtc_coil) tr(it, PsaDtc.cylinder(code)) else tr(it) }
        if (!isGeneric(code)) return tr(R.string.obd_dtc_maker, family(code))
        SPECIFIC[code]?.let { return tr(it) }
        val n = code.substring(1).toIntOrNull(16)
        if (code[0] == 'P' && n != null) {
            // P0301-P0312: mancate accensioni nel cilindro; P0201-P0212: iniettore del cilindro.
            val cyl = code.substring(3).toIntOrNull()?.takeIf { it in 1..12 }
            if (cyl != null && n in 0x0301..0x0312) return tr(R.string.obd_dtc_misfire_cyl, cyl)
            if (cyl != null && n in 0x0201..0x0212) return tr(R.string.obd_dtc_injector_cyl, cyl)
            // P0130-P0167: sonde lambda, sei codici per sensore, tre sensori per banco.
            val dec = code.substring(1).toIntOrNull()
            if (dec != null && dec in 130..167 && dec !in 148..149) {
                val i = if (dec >= 150) dec - 150 + 18 else dec - 130
                if (i in 0..35) return tr(R.string.obd_dtc_o2, i / 18 + 1, (i % 18) / 6 + 1)
            }
        }
        return tr(R.string.obd_dtc_generic, family(code))
    }

    /** Famiglia del codice dalla lettera e, per i P, dalla terza cifra. */
    private fun family(code: String): String = tr(when (code[0]) {
        'P' -> when (code[2]) {
            '0', '1' -> R.string.obd_dtc_cat_fuel
            '2' -> R.string.obd_dtc_cat_injector
            '3' -> R.string.obd_dtc_cat_ignition
            '4' -> R.string.obd_dtc_cat_emission
            '5' -> R.string.obd_dtc_cat_idle
            '6' -> R.string.obd_dtc_cat_computer
            '7', '8', '9' -> R.string.obd_dtc_cat_transmission
            else -> R.string.obd_dtc_cat_hybrid
        }
        'U' -> R.string.obd_dtc_cat_network
        'B' -> R.string.obd_dtc_cat_body
        else -> R.string.obd_dtc_cat_chassis
    })

    private val SPECIFIC: Map<String, Int> = mapOf(
        "P0100" to R.string.obd_dtc_p0100,
        "P0101" to R.string.obd_dtc_p0101,
        "P0102" to R.string.obd_dtc_p0102,
        "P0103" to R.string.obd_dtc_p0103,
        "P0106" to R.string.obd_dtc_p0106,
        "P0107" to R.string.obd_dtc_p0107,
        "P0108" to R.string.obd_dtc_p0108,
        "P0110" to R.string.obd_dtc_p0110,
        "P0112" to R.string.obd_dtc_p0112,
        "P0113" to R.string.obd_dtc_p0113,
        "P0115" to R.string.obd_dtc_p0115,
        "P0116" to R.string.obd_dtc_p0116,
        "P0117" to R.string.obd_dtc_p0117,
        "P0118" to R.string.obd_dtc_p0118,
        "P0120" to R.string.obd_dtc_p0120,
        "P0121" to R.string.obd_dtc_p0121,
        "P0122" to R.string.obd_dtc_p0122,
        "P0123" to R.string.obd_dtc_p0123,
        "P0125" to R.string.obd_dtc_p0125,
        "P0128" to R.string.obd_dtc_p0128,
        "P0171" to R.string.obd_dtc_p0171,
        "P0172" to R.string.obd_dtc_p0172,
        "P0174" to R.string.obd_dtc_p0174,
        "P0175" to R.string.obd_dtc_p0175,
        "P0230" to R.string.obd_dtc_p0230,
        "P0234" to R.string.obd_dtc_p0234,
        "P0299" to R.string.obd_dtc_p0299,
        "P0300" to R.string.obd_dtc_p0300,
        "P0325" to R.string.obd_dtc_p0325,
        "P0335" to R.string.obd_dtc_p0335,
        "P0340" to R.string.obd_dtc_p0340,
        "P0380" to R.string.obd_dtc_p0380,
        "P0400" to R.string.obd_dtc_p0400,
        "P0401" to R.string.obd_dtc_p0401,
        "P0402" to R.string.obd_dtc_p0402,
        "P0420" to R.string.obd_dtc_p0420,
        "P0430" to R.string.obd_dtc_p0430,
        "P0440" to R.string.obd_dtc_p0440,
        "P0441" to R.string.obd_dtc_p0441,
        "P0442" to R.string.obd_dtc_p0442,
        "P0446" to R.string.obd_dtc_p0446,
        "P0455" to R.string.obd_dtc_p0455,
        "P0456" to R.string.obd_dtc_p0456,
        "P0500" to R.string.obd_dtc_p0500,
        "P0505" to R.string.obd_dtc_p0505,
        "P0506" to R.string.obd_dtc_p0506,
        "P0507" to R.string.obd_dtc_p0507,
        "P0562" to R.string.obd_dtc_p0562,
        "P0563" to R.string.obd_dtc_p0563,
        "P0600" to R.string.obd_dtc_p0600,
        "P0603" to R.string.obd_dtc_p0603,
        "P0606" to R.string.obd_dtc_p0606,
        "P0700" to R.string.obd_dtc_p0700,
        "P0A80" to R.string.obd_dtc_p0a80,
        "P2002" to R.string.obd_dtc_p2002,
        "P2096" to R.string.obd_dtc_p2096,
        "P2097" to R.string.obd_dtc_p2097,
        "P2135" to R.string.obd_dtc_p2135,
        "P2187" to R.string.obd_dtc_p2187,
        "P2188" to R.string.obd_dtc_p2188,
        "U0100" to R.string.obd_dtc_u0100,
        "U0101" to R.string.obd_dtc_u0101,
        "U0121" to R.string.obd_dtc_u0121,
        "U0140" to R.string.obd_dtc_u0140,
        "U0155" to R.string.obd_dtc_u0155,
    )
}
