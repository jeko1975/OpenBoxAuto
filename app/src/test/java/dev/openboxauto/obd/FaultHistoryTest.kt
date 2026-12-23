package dev.openboxauto.obd

import dev.openboxauto.Backup
import dev.openboxauto.FakeContext
import dev.openboxauto.Garage
import dev.openboxauto.trForTests
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** File dello storico dei guasti: piu' auto, simulatore a parte, backup. Targa e telaio inventati. */
class FaultHistoryTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var c: FakeContext

    @Before fun prima() {
        trForTests = { id, _ -> "testo $id" }
        c = FakeContext(tmp.newFolder("telefono"))
        Garage.put(c, Garage.Car(id = "auto-a", name = "A", plate = "XX000XX", vin = "L6T000000S0000001"))
        Garage.put(c, Garage.Car(id = "auto-b", name = "B"))
    }

    @After fun dopo() { trForTests = null }

    private fun read(car: String, vararg codes: String, sim: Boolean = false, context: FakeContext = c) =
        FaultHistory.onRead(context, car, sim, mapOf(FaultKind.STORED to CodeList(Outcome.OK, codes.map { EcuCode(it, "7E8") }, ecus = setOf("7E8"))))

    private fun load(car: String, sim: Boolean = false, context: FakeContext = c): FaultLog {
        var out: FaultLog? = null
        val done = CountDownLatch(1)
        FaultHistory.load(context, car, sim) { out = it; done.countDown() }
        assertTrue(done.await(10, TimeUnit.SECONDS))
        return out!!
    }

    @Test fun ogniAutoHaIlSuo() {
        read("auto-a", "P0420")
        read("auto-b", "P1435")
        read("auto-a")
        assertEquals(setOf("P0420"), load("auto-a").faults.keys)
        assertFalse(load("auto-a").faults.getValue("P0420").active)
        assertEquals(setOf("P1435"), load("auto-b").faults.keys)
        assertTrue(load("auto-b").faults.getValue("P1435").active)
    }

    @Test fun ilSimulatoreStaAParte() {
        read(ObdHistory.SIM, "P0133", sim = true)
        read("auto-a", "P0420")
        assertEquals(setOf("P0133"), load(ObdHistory.SIM, sim = true).faults.keys)
        assertEquals(setOf("auto-a"), FaultHistory.all(c).keys)
        assertTrue(File(c.filesDir, "obd_history/sim/faults/sim.json").exists())
        assertEquals(listOf("auto-a.json"), File(c.filesDir, "obd_history/auto/faults").list()?.toList())
    }

    @Test fun spentoNonAggiunge() {
        FaultHistory.setEnabled(c, false)
        read("auto-a", "P0420")
        assertEquals(FaultLog(), load("auto-a"))
        FaultHistory.setEnabled(c, true)
    }

    @Test fun autoToltaDalGarage() {
        read("auto-a", "P0420")
        read("auto-b", "P1435")
        Garage.remove(c, "auto-a")
        assertEquals(setOf("auto-b"), FaultHistory.all(c).keys)
    }

    @Test fun nomeDiFileMaiFuoriDallaCartella() {
        read("../../fuori", "P0420")
        assertTrue(FaultHistory.all(c).isEmpty())
        assertFalse(File(c.filesDir, "fuori.json").exists())
    }

    @Test fun backup() {
        read("auto-a", "P0420")
        read("auto-b", "P1435")
        fun file(faults: Boolean) = ByteArrayOutputStream().also { Backup.export(c, it, faults = if (faults) FaultHistory.all(c) else emptyMap()) }.toByteArray()
        val bytes = file(true)
        val zip = java.util.zip.ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            generateSequence { z.nextEntry }.associate { it.name to z.readBytes().toString(Charsets.UTF_8) }
        }
        val text = zip.getValue("faults.json")
        assertTrue("P1435" in text)
        for (secret in listOf("XX000XX", "L6T000000S0000001")) assertFalse(zip.values.any { secret in it })

        val new = FakeContext(tmp.newFolder("nuovo"))
        val plan = Backup.plan(new, Backup.read(ByteArrayInputStream(bytes)))
        assertEquals(2, plan.faults)
        Backup.apply(new, plan)
        assertEquals(FaultHistory.all(c), FaultHistory.all(new))
        // Ripristinato due volte: niente doppioni, e i guasti letti nel frattempo restano.
        read("auto-a", "P0420", "P0300", context = new)
        Backup.apply(new, plan)
        val a = load("auto-a", context = new)
        assertEquals(setOf("P0420", "P0300"), a.faults.keys)
        assertEquals(1, a.faults.getValue("P0420").events.size)
        // Senza la casella il file non ne parla e il ripristino non li tocca.
        Backup.apply(new, Backup.plan(new, Backup.read(ByteArrayInputStream(file(false)))))
        assertEquals(setOf("P0420", "P0300"), load("auto-a", context = new).faults.keys)
    }
}
