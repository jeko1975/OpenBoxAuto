package dev.openboxauto.obd

import java.util.UUID
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ObdBleTest {

    private fun u(s: String) = listOf(UUID.fromString(if (s.length == 4) "0000$s-0000-1000-8000-00805f9b34fb" else s))

    /** Senza nome si mostra solo chi annuncia un servizio da adattatore: FFE0 e le seriali generiche le hanno anche le lampadine. */
    @Test fun adattatoriSenzaNome() {
        for (s in listOf("fff0", "18f0", "e7810a71-73ae-499d-8c15-faa9aef0c3f2")) assertTrue(s, BleTransport.looksLikeAdapter(u(s)))
        for (s in listOf("ffe0", "180f", "6e400001-b5a3-f393-e0a9-e50e24dcca9e")) assertFalse(s, BleTransport.looksLikeAdapter(u(s)))
        assertFalse(BleTransport.looksLikeAdapter(emptyList()))
    }

    @Test fun nomiDegliAdattatori() {
        for (n in listOf("OBDII", "V-LINK", "VIECAR", "LELink", "KIWI 3")) assertTrue(n, ObdBluetooth.looksLikeObd(n))
        for (n in listOf("Galaxy Buds", "JBL Flip")) assertFalse(n, ObdBluetooth.looksLikeObd(n))
    }
}
