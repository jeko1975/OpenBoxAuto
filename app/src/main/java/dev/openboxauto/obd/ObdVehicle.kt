package dev.openboxauto.obd

import android.content.Context
import dev.openboxauto.Diag
import dev.openboxauto.Garage
import dev.openboxauto.LauncherPrefs
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Calendar
import java.util.Locale

/**
 * L'auto della scheda OBD: e' l'auto in uso del [Garage]. Marca, modello e anno scelti a mano
 * oppure, se non scelti, quelli ricavati dal numero di telaio letto dall'adattatore ([Vin]).
 * Servono a dare un senso ai codici di errore del costruttore (P1xxx, U1xxx...), che
 * cambiano da marca a marca: la ricerca in rete del codice ci aggiunge l'auto.
 */
object ObdVehicle {
    /** Modelli scaricati da vPIC per marca: stato, rifatto quando serve. */
    const val MODELS_PREFIX = "obd_models_"

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    fun vin(context: Context): String = Garage.current(context)?.vin.orEmpty()
    fun model(context: Context): String = Garage.current(context)?.model.orEmpty()

    /** Marca da usare: quella scelta, se no quella del telaio. */
    fun effectiveMake(context: Context): String = Garage.current(context)?.effectiveMake.orEmpty()

    /** Auto a cui valgono i codici di [PsaDtc]: per marca e modello, o perche' ha gia' dato i dati PSA. */
    fun isPsa(context: Context, s: Obd.State): Boolean {
        if (s.supported?.any { p -> Psa.PIDS.any { it.pid == p } } == true) return true
        if (ObdHistory.simulated(context)) return SimulatorTransport.psa
        val car = Garage.current(context) ?: return false
        return PsaDtc.applies(car.effectiveMake, car.model, car.effectiveYear)
    }

    /** "Geely Starray 2025", "Geely 2025" o "" se non si sa nulla. */
    fun describe(context: Context): String {
        val car = Garage.current(context) ?: return ""
        return listOf(car.effectiveMake, car.model, car.effectiveYear.takeIf { it > 0 }?.toString().orEmpty())
            .filter { it.isNotEmpty() }.joinToString(" ")
    }

    // ---- marche e modelli ----

    /**
     * Marche di automobili conosciute, di tutto il mondo, per la scelta con ricerca. Non e' un
     * elenco ufficiale: se manca la propria si scrive a mano.
     */
    val MAKES: List<String> = listOf(
        "Abarth", "Acura", "Aiways", "Aixam", "Alfa Romeo", "Alpina", "Alpine", "Aston Martin", "Audi",
        "Avatr", "BAIC", "Baojun", "Bentley", "Bestune", "BMW", "Borgward", "Bugatti", "Buick", "BYD",
        "Cadillac", "Changan", "Chery", "Chevrolet", "Chrysler", "Citroën", "Cupra", "Dacia", "Daewoo",
        "Daihatsu", "Deepal", "Denza", "Dodge", "Dongfeng", "DR", "DS", "Exeed", "EVO", "Ferrari", "Fiat",
        "Fisker", "Ford", "Forthing", "GAC", "Genesis", "Geely", "GMC", "Great Wall", "Haval", "Hiphi",
        "Holden", "Honda", "Hongqi", "Hummer", "Hyundai", "Ineos", "Infiniti", "Isuzu", "Iveco", "JAC",
        "Jaecoo", "Jaguar", "Jeep", "Jetour", "Kia", "KGM", "Koenigsegg", "Lada", "Lamborghini", "Lancia",
        "Land Rover", "Leapmotor", "Lexus", "Li Auto", "Lincoln", "Lotus", "Lucid", "Lynk & Co", "Mahindra",
        "Maserati", "Maxus", "Maybach", "Mazda", "McLaren", "Mercedes-Benz", "MG", "Microcar", "Mini",
        "Mitsubishi", "Morgan", "NIO", "Nissan", "Omoda", "Opel", "ORA", "Pagani", "Peugeot", "Piaggio",
        "Polestar", "Pontiac", "Porsche", "Proton", "RAM", "Renault", "Rivian", "Rolls-Royce", "Rover",
        "Saab", "Seat", "Seres", "Škoda", "Smart", "SsangYong", "Subaru", "Suzuki", "Tata", "Tesla",
        "Toyota", "Vauxhall", "VinFast", "Volkswagen", "Volvo", "Voyah", "Wey", "Wuling", "Xpeng",
        "Zeekr", "Zotye",
    ).sortedBy { it.lowercase(Locale.ROOT) }

    /**
     * Modelli per le marche nuove in Europa, che il database americano vPIC non conosce o
     * conosce poco (soprattutto cinesi). Per le altre si chiedono a vPIC; si puo' sempre
     * scrivere il modello a mano.
     */
    private val KNOWN_MODELS: Map<String, List<String>> = mapOf(
        "geely" to listOf("Starray", "Starray EM-i", "EX5", "EX5 EM-i", "E5 EM-i", "Starship 7 EM-i", "EX2", "Coolray", "Atlas", "Tugella", "Monjaro",
            "Okavango", "Preface", "Emgrand", "Geometry A", "Geometry C", "Galaxy E5", "Galaxy L6", "Galaxy L7", "Boyue", "Xingyue L"),
        "proton" to listOf("e.MAS 7", "e.MAS 7 PHEV", "X50", "X70", "X90", "S70", "Saga", "Persona", "Iriz"),
        "lynk & co" to listOf("01", "02", "03", "05", "06", "08", "09", "Z10"),
        "byd" to listOf("Atto 2", "Atto 3", "Dolphin", "Dolphin Surf", "Seal", "Seal U", "Seal U DM-i", "Sealion 7",
            "Han", "Tang", "Seal 6", "Song", "Qin", "Yuan Plus"),
        "mg" to listOf("MG3", "MG4", "MG5", "MG HS", "MG EHS", "MG ZS", "MG ZS EV", "MG Marvel R", "MG Cyberster", "MG S5", "MG4 XPower"),
        "polestar" to listOf("Polestar 2", "Polestar 3", "Polestar 4"),
        "opel" to listOf("Adam", "Agila", "Ampera", "Antara", "Astra", "Cascada", "Combo", "Corsa", "Crossland", "Crossland X",
            "Frontera", "Grandland", "Grandland X", "Insignia", "Karl", "Meriva", "Mokka", "Mokka X", "Movano", "Vivaro", "Zafira", "Zafira Life"),
        "leapmotor" to listOf("T03", "C10", "B10", "B05", "B03X", "C11", "C16"),
        "omoda" to listOf("Omoda 5", "Omoda 5 Hybrid", "Omoda E5", "Omoda 7", "Omoda 9"),
        "jaecoo" to listOf("Jaecoo 5", "Jaecoo 7", "Jaecoo 7 SHS"),
        "dr" to listOf("DR 1.0", "DR 3.0", "DR 4.0", "DR 5.0", "DR 6.0", "DR 7.0", "DR F35"),
        "evo" to listOf("EVO 3", "EVO 4", "EVO 5", "EVO Cross 4"),
        "xpeng" to listOf("G3", "G6", "G9", "P5", "P7", "X9"),
        "zeekr" to listOf("001", "007", "7X", "X"),
        "nio" to listOf("ET5", "ET5 Touring", "ET7", "EL6", "EL7", "EL8", "ES6", "ES8"),
        "ora" to listOf("Funky Cat", "03", "07"),
        "great wall" to listOf("Poer", "Steed"),
        "haval" to listOf("H2", "H6", "Jolion", "Dargo"),
        "chery" to listOf("Tiggo 4", "Tiggo 7", "Tiggo 8", "Arrizo 5"),
        "smart" to listOf("fortwo", "forfour", "#1", "#3", "#5"),
        "aiways" to listOf("U5", "U6"),
        "tesla" to listOf("Model 3", "Model S", "Model X", "Model Y", "Cybertruck"),
        "dongfeng" to listOf("Box", "Seres 3", "Glory 580"),
        "seres" to listOf("Seres 3", "Seres 5"),
        "voyah" to listOf("Free", "Dream", "Courage"),
        "denza" to listOf("D9", "Z9 GT"),
        "kgm" to listOf("Tivoli", "Korando", "Torres", "Torres EVX", "Rexton", "Musso"),
        "changan" to listOf("Deepal S05", "Deepal S07", "Deepal L07", "CS55", "CS75", "UNI-K", "UNI-T"),
        "deepal" to listOf("S05", "S07", "L07"),
        "gac" to listOf("Aion V", "Aion Y", "Aion UT", "GS3", "GS8"),
        "fisker" to listOf("Ocean"),
        "vinfast" to listOf("VF 5", "VF 6", "VF 7", "VF 8", "VF 9"),
    )

    /**
     * Modelli gia' noti senza rete: quelli scritti qui oppure, per le marche che qui non ci
     * sono, quelli scaricati prima da vPIC. Le due fonti non si mescolano: per alcune marche
     * vPIC ha voci che non sono auto (per Geely "1 series", "2 series"...).
     */
    fun knownModels(context: Context, make: String): List<String> {
        val key = make.lowercase(Locale.ROOT)
        val list = KNOWN_MODELS[key] ?: prefs(context).getString(MODELS_PREFIX + key, null)?.split('\n').orEmpty()
        return list.filter { it.isNotBlank() }.distinctBy { it.lowercase(Locale.ROOT) }.sortedBy { it.lowercase(Locale.ROOT) }
    }

    /** Vale la pena di chiedere a vPIC: marca senza elenco qui e non ancora chiesta. */
    fun shouldFetch(context: Context, make: String): Boolean {
        val key = make.lowercase(Locale.ROOT)
        return make.isNotBlank() && key !in KNOWN_MODELS && !prefs(context).contains(MODELS_PREFIX + key)
    }

    /**
     * Modelli della marca dal database pubblico vPIC (NHTSA, USA): gratuito e senza chiave, ma
     * americano: per le marche vendute solo in Europa o in Cina puo' non avere nulla. Va
     * chiamato fuori dal thread principale. Manda solo il nome della marca, mai il telaio.
     */
    fun fetchModels(context: Context, make: String): List<String> {
        val url = URL("https://vpic.nhtsa.dot.gov/api/vehicles/GetModelsForMake/" +
            URLEncoder.encode(make, "UTF-8").replace("+", "%20") + "?format=json")
        val c = url.openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 8000
            c.readTimeout = 10_000
            val body = c.inputStream.bufferedReader().use { it.readText() }
            val results = org.json.JSONObject(body).optJSONArray("Results") ?: return emptyList()
            // vPIC cerca la marca per parte del nome: si tengono solo le voci della marca esatta.
            val models = (0 until results.length()).mapNotNull { i ->
                val o = results.optJSONObject(i) ?: return@mapNotNull null
                if (!o.optString("Make_Name").trim().equals(make.trim(), ignoreCase = true)) return@mapNotNull null
                o.optString("Model_Name").trim().takeIf { it.isNotEmpty() }
            }.distinctBy { it.lowercase(Locale.ROOT) }
            prefs(context).edit().putString(MODELS_PREFIX + make.lowercase(Locale.ROOT), models.joinToString("\n")).apply()
            Diag.log("OBD: modelli di $make da vPIC: ${models.size}")
            models
        } finally {
            c.disconnect()
        }
    }

    /** Anni da scegliere: dal prossimo indietro fino al 1996 (da li' l'OBD-II e' obbligatorio negli USA). */
    fun years(): List<Int> = (Calendar.getInstance().get(Calendar.YEAR) + 1 downTo 1996).toList()
}

/**
 * Numero di telaio (VIN, ISO 3779): i primi 3 caratteri (WMI) dicono il costruttore, il primo
 * il paese; il decimo, per le auto di USA, Canada e Cina (in Europa non e' obbligatorio), l'anno
 * del modello. Tutto senza rete: il telaio non esce dal telefono.
 */
object Vin {
    data class Decoded(val make: String?, val country: String?, val year: Int?)

    /** WMI piu' diffusi; per gli altri si dice solo il paese. */
    private val WMI: Map<String, String> = mapOf(
        // Germania
        "WVW" to "Volkswagen", "WV1" to "Volkswagen", "WV2" to "Volkswagen", "WAU" to "Audi", "WUA" to "Audi",
        "WBA" to "BMW", "WBS" to "BMW", "WBY" to "BMW", "WMW" to "Mini", "WDB" to "Mercedes-Benz",
        "WDD" to "Mercedes-Benz", "WDC" to "Mercedes-Benz", "W1K" to "Mercedes-Benz", "W1N" to "Mercedes-Benz",
        "W1V" to "Mercedes-Benz", "WME" to "Smart", "WP0" to "Porsche", "WP1" to "Porsche", "W0L" to "Opel",
        "W0V" to "Opel", "VXK" to "Opel", "WF0" to "Ford", "XP7" to "Tesla",
        // Francia, Spagna, Italia
        "VF1" to "Renault", "VF3" to "Peugeot", "VF7" to "Citroën", "VR3" to "Peugeot", "VR7" to "Citroën",
        "VR1" to "DS", "VSS" to "Seat", "VSK" to "Nissan", "VNK" to "Toyota", "ZFA" to "Fiat", "ZAR" to "Alfa Romeo",
        "ZLA" to "Lancia", "ZFF" to "Ferrari", "ZHW" to "Lamborghini", "ZAM" to "Maserati", "ZCF" to "Iveco",
        // Regno Unito, Svezia, Europa dell'est
        "SAJ" to "Jaguar", "SAL" to "Land Rover", "SCC" to "Lotus", "SCF" to "Aston Martin", "SCB" to "Bentley",
        "SCA" to "Rolls-Royce", "SB1" to "Toyota", "SHH" to "Honda", "SJN" to "Nissan", "YV1" to "Volvo",
        "YV4" to "Volvo", "YS3" to "Saab", "TMB" to "Škoda", "TMA" to "Hyundai", "TSM" to "Suzuki",
        "UU1" to "Dacia", "U5Y" to "Kia",
        // Giappone, Corea
        "JTD" to "Toyota", "JTE" to "Toyota", "JTN" to "Toyota", "JTM" to "Toyota", "JT2" to "Toyota",
        "JTH" to "Lexus", "JHM" to "Honda", "JN1" to "Nissan", "JN8" to "Nissan", "JMZ" to "Mazda",
        "JM1" to "Mazda", "JF1" to "Subaru", "JF2" to "Subaru", "JMB" to "Mitsubishi", "JSA" to "Suzuki",
        "KMH" to "Hyundai", "KMF" to "Hyundai", "KNA" to "Kia", "KND" to "Kia", "KNE" to "Kia",
        "KPT" to "SsangYong",
        // Cina
        "L6T" to "Geely", "LGX" to "BYD", "LC0" to "BYD", "LSJ" to "MG", "LRW" to "Tesla",
        "LYV" to "Volvo", "LPS" to "Polestar", "LVV" to "Chery", "LGW" to "Great Wall",
        // Nord America
        "1FA" to "Ford", "1FM" to "Ford", "1FT" to "Ford", "1G1" to "Chevrolet", "1GC" to "Chevrolet",
        "1C4" to "Jeep", "1J4" to "Jeep", "5YJ" to "Tesla", "7SA" to "Tesla", "2T1" to "Toyota",
        "4T1" to "Toyota", "1HG" to "Honda", "5NP" to "Hyundai",
    )

    /** Paese (codice ISO) dai primi due caratteri; null se non e' fra i piu' comuni. */
    private fun countryCode(vin: String): String? {
        val a = vin[0]
        val b = vin[1]
        return when (a) {
            'J' -> "JP"
            'K' -> if (b in 'L'..'R') "KR" else null
            'L' -> "CN"
            'S' -> if (b in 'A'..'M') "GB" else null
            'T' -> when (b) { in 'A'..'H' -> "CH"; in 'J'..'P' -> "CZ"; in 'R'..'V' -> "HU"; else -> null }
            'U' -> when (b) { 'U' -> "RO"; '5' -> "SK"; '6' -> "SK"; else -> null }
            'V' -> when (b) { in 'A'..'E' -> "AT"; in 'F'..'R', 'X' -> "FR"; in 'S'..'W' -> "ES"; else -> null }
            'W' -> "DE"
            'X' -> when (b) { 'P' -> "DE"; in 'L'..'R' -> "NL"; else -> null }
            'Y' -> when (b) { in 'A'..'E' -> "BE"; in 'F'..'K' -> "FI"; in 'S'..'W' -> "SE"; else -> null }
            'Z' -> if (b in 'A'..'R') "IT" else null
            '1', '4', '5', '7' -> "US"
            '2' -> "CA"
            '3' -> "MX"
            '6' -> "AU"
            '9' -> if (b in 'A'..'E') "BR" else null
            else -> null
        }
    }

    private const val YEAR_CODES = "ABCDEFGHJKLMNPRSTVWXY123456789"

    /** Anno del modello dal decimo carattere: il piu' recente possibile (i codici tornano ogni 30 anni). */
    private fun year(c: Char): Int? {
        val i = YEAR_CODES.indexOf(c)
        if (i < 0) return null
        val max = Calendar.getInstance().get(Calendar.YEAR) + 1
        var y = 1980 + i
        while (y + 30 <= max) y += 30
        return y
    }

    /** Codici di fabbrica giapponesi e turchi di auto per l'Europa: Mazda e Ford. */
    private val EUROPEAN = setOf("JMZ", "NM0")

    fun decode(vin: String): Decoded? {
        if (vin.length != 17) return null
        val cc = countryCode(vin)
        return Decoded(
            make = WMI[vin.substring(0, 3)],
            country = cc?.let { Locale("", it).displayCountry },
            // In Europa il decimo carattere non e' per forza l'anno: lo si prende solo dove lo e'.
            year = if ((cc in setOf("US", "CA", "MX", "CN", "KR", "JP") || cc == null) && vin.take(3) !in EUROPEAN) year(vin[9]) else null,
        )
    }
}
