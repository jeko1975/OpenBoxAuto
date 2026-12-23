package dev.openboxauto

import dev.openboxauto.car.BannerSpot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BannerSpotTest {
    private val spot = BannerSpot().apply { place(98f, 20f, 658f, 84f, 0) }

    @Test fun `il tocco arriva dopo che la striscia e' scesa`() {
        spot.place(98f, 96f, 658f, 160f, 10_000)
        assertEquals(442f to 32f, spot.local(540f, 52f, 6f, 10_500))
        assertEquals(442f to 32f, spot.local(540f, 128f, 6f, 10_500))
    }

    @Test fun `il posto vecchio vale poco`() {
        spot.place(98f, 96f, 658f, 160f, 10_000)
        assertNull(spot.local(540f, 52f, 6f, 10_000 + BannerSpot.KEEP_MS))
    }

    @Test fun `ridisegnata nello stesso posto non allunga l'attesa`() {
        spot.place(98f, 96f, 658f, 160f, 10_000)
        spot.place(98f, 96f, 658f, 160f, 11_100)
        assertNull(spot.local(540f, 52f, 6f, 11_500))
    }

    @Test fun `con un'altra misura o un altro avviso il posto vecchio non conta`() {
        spot.place(98f, 96f, 658f, 216f, 10_000)
        assertNull(spot.local(540f, 52f, 6f, 10_100))
        spot.forget()
        assertNull(spot.local(540f, 128f, 6f, 10_100))
    }

    @Test fun `fuori dalla striscia va alle app`() = assertNull(spot.local(540f, 200f, 6f, 100))
}
