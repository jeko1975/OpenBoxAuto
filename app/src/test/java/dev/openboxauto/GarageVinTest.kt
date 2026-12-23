package dev.openboxauto

import dev.openboxauto.obd.ObdSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Il telaio letto dall'adattatore e il garage. I telai sono inventati. */
class GarageVinTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var ctx: FakeContext
    private val sim = ObdSource(ObdSource.Kind.SIMULATOR)
    private val wifi = ObdSource.parse("wifi:192.0.2.1:35000")
    private val fake = "L6T000000S0000001"
    private val real = "WVW000000A0000002"

    @Before fun prima() {
        ctx = FakeContext(tmp.root)
    }

    @Test fun ilSimulatoreNonCreaAuto() {
        Garage.onVinRead(ctx, fake, sim)
        assertTrue(Garage.cars(ctx).isEmpty())
    }

    @Test fun ilSimulatoreNonToccaLAutoVera() {
        val senza = Garage.Car(id = "a", name = "Prova", obdSource = wifi.key)
        Garage.put(ctx, senza)
        Garage.onVinRead(ctx, fake, sim)
        assertEquals(listOf(senza), Garage.cars(ctx))

        val con = senza.copy(vin = real)
        Garage.put(ctx, con)
        Garage.onVinRead(ctx, fake, sim)
        assertEquals(listOf(con), Garage.cars(ctx))
        assertEquals("a", Garage.current(ctx)?.id)
    }

    @Test fun ilTelaioVeroRiempieIlCampoVuoto() {
        Garage.put(ctx, Garage.Car(id = "a", name = "Prova", obdSource = wifi.key))
        Garage.onVinRead(ctx, fake, sim)
        Garage.onVinRead(ctx, real, wifi)
        assertEquals(real, Garage.cars(ctx).single().vin)
    }

    @Test fun unAltroTelaioVeroAggiungeLAuto() {
        Garage.put(ctx, Garage.Car(id = "a", vin = real))
        Garage.onVinRead(ctx, "WVW000000A0000003", wifi)
        assertEquals(2, Garage.cars(ctx).size)
        assertEquals("WVW000000A0000003", Garage.current(ctx)?.vin)
    }
}
