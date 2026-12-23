package dev.openboxauto.cams

import java.util.Locale

/**
 * Dove ci sono i dati e dove gli avvisi non si possono usare alla guida. Fonti viste il 23/12/2026;
 * non e' un parere legale e le regole cambiano, per questo il testo dell'app dice di controllare.
 *
 * Italia: art. 45 commi 9-bis e 9-ter del Codice della Strada vietano i dispositivi che segnalano e
 * localizzano gli apparecchi di controllo; la circolare del Ministero dell'Interno del 6/7/2007
 * (300/A/1/24236/144/5/20/5) ne esclude i navigatori con le posizioni registrate prima.
 */
object SpeedCamCountries {

    /**
     * Paesi con l'elenco da scaricare, gli stessi di `tools/speedcams.py`: solo quelli in cui gli
     * avvisi delle postazioni fisse risultano permessi (elenco dell'automobile club austriaco OeAMTC).
     */
    val AVAILABLE = listOf("IT", "AT", "BE", "DK", "ES", "FI", "GB", "HR", "HU", "LU", "NL", "NO", "PT", "RS", "SE", "SI")

    /**
     * Paesi in cui risultano vietati o limitati: gli avvisi si sospendono.
     * DE: § 23 (1c) StVO, vale anche per la funzione di un'app. CH e LI: art. 98a LCStr (letto solo in
     * fonti secondarie: ADAC, OeAMTC, TomTom). FR: art. R413-15, solo zone di pericolo generiche.
     * BA, BY, CY, IE, MK, SK: elenco OeAMTC. TR: TomTom. Dove le fonti non concordano (IE, SK, TR) si
     * sta dalla parte prudente.
     */
    val BANNED = setOf("DE", "CH", "LI", "FR", "BA", "BY", "CY", "IE", "MK", "SK", "TR")

    /** [iso] come lo da' la rete dell'operatore ("it", "de"); vuoto se non c'e' campo. */
    fun banned(iso: String?): Boolean = iso?.uppercase(Locale.ROOT) in BANNED

    fun name(iso: String, locale: Locale = Locale.getDefault()): String =
        Locale.Builder().setRegion(iso).build().getDisplayCountry(locale).ifEmpty { iso }
}
