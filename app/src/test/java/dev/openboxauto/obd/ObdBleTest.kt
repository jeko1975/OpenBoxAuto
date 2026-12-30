package dev.openboxauto.obd

import java.util.UUID
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ObdBleTest {

    private fun u(s: String) = listOf(UUID.fromString(if (s.length == 4) "0000$s-0000-1000-8000-00805f9b34fb" else s))

    /** Senza nome si mostra solo chi annuncia un servizio da adattatore: FFE0 e le seriali generiche le hanno anche le lampadine. */
    @Test fun adattatoriSenzaNome() {
        for (s in listOf("fff0", "18f0", "beef", "e7810a71-73ae-499d-8c15-faa9aef0c3f2")) assertTrue(s, BleTransport.looksLikeAdapter(u(s)))
        for (s in listOf("ffe0", "180f", "6e400001-b5a3-f393-e0a9-e50e24dcca9e")) assertFalse(s, BleTransport.looksLikeAdapter(u(s)))
        assertFalse(BleTransport.looksLikeAdapter(emptyList()))
    }

    /** Nella ricerca generica non si scrive nei servizi standard ne' in quelli che aggiornano il modulo Bluetooth. */
    @Test fun serviziSaltati() {
        for (s in listOf("1800", "1805", "180d", "fe59", "fef5", "1d14d6ee-fd63-4fa1-bfa4-8f47b42119f0")) assertTrue(s, BleTransport.skipped(s))
        for (s in listOf("18f0", "fff0", "786ef0cc-2a93-332c-0356-0cc60629af99")) assertFalse(s, BleTransport.skipped(s))
        assertTrue(BleTransport.wantsPairing(5) && BleTransport.wantsPairing(15))
        assertFalse(BleTransport.wantsPairing(0) || BleTransport.wantsPairing(133))
    }

    @Test fun indirizziWifi() {
        for ((address, _) in ObdWifi.PLACES) assertTrue(address, ObdWifi.parse(address).toString() == address)
    }

    @Test fun nomiDegliAdattatori() {
        for (n in listOf("OBDII", "V-LINK", "VIECAR", "LELink", "KIWI 3", "OBDLink CX", "WiC_14c19f", "UniCarScan", "FIXD", "TOPDON_760110", "V-checker", "7Q-Automati")) assertTrue(n, ObdBluetooth.looksLikeObd(n))
        for (n in listOf("Galaxy Buds", "JBL Flip")) assertFalse(n, ObdBluetooth.looksLikeObd(n))
    }
}
