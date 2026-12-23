package dev.openboxauto

import androidx.car.app.HostException
import dev.openboxauto.car.hostCall
import dev.openboxauto.crash.CrashText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HostCallsTest {

    private val gone = HostException(
        "Remote setSurfaceListener call failed",
        HostException(
            "Remote getHost(App) call failed",
            IllegalStateException("Accessed the car host after it became invalidated"),
        ),
    )

    @Test
    fun autoStaccataNonChiudeLApp() {
        val said = mutableListOf<String>()
        assertFalse(hostCall("superficie", { said += it }) { throw gone })
        assertEquals(1, said.size)
        assertTrue(said[0].contains("became invalidated"))
        // La riga entra anche nel registro delle chiusure.
        assertEquals(said[0], CrashText.line(said[0]))
    }

    @Test
    fun autoCollegata() {
        var done = false
        assertTrue(hostCall("superficie", { error(it) }) { done = true })
        assertTrue(done)
    }

    @Test
    fun gliAltriErroriPassano() {
        assertThrows(SecurityException::class.java) { hostCall("superficie", {}) { throw SecurityException("x") } }
    }

    @Test
    fun ilRegistroDiceCosaNonHaRisposto() {
        assertTrue(CrashText.error(gone).contains("Remote setSurfaceListener call failed"))
    }
}
