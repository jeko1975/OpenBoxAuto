package dev.openboxauto.drive

import dev.openboxauto.OpenMeteoSource
import dev.openboxauto.TestStrings
import dev.openboxauto.WeatherSchedule.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Punti, tempi, soglie, silenzi e ripetizioni del meteo lungo il percorso. Posti: citta' note. */
class RouteRuleTest {

    private val milan = Place(45.4642, 9.1900)
    private val bologna = Place(44.4949, 11.3426)
    private val min = 60_000L
    private val hour = 60 * min
    private val now = 1_798_131_600_000L + 20 * min // le e venti

    // ---- punti e tempi ----

    @Test fun `punti fra auto e arrivo, arrotondati, coi tempi in proporzione`() {
        val p = RoutePlan.of(milan, bologna, 215.0, 140 * min)
        assertNull(p.why)
        assertEquals(10, p.points.size) // 201 km a passi di 25
        assertEquals(0L, p.points.first().afterMs)
        assertEquals(140 * min, p.points.last().afterMs)
        assertEquals(140 * min / 3, p.points[3].afterMs)
        assertEquals(45.5, p.points.first().place.latitude, 1e-9)
        assertEquals(9.2, p.points.first().place.longitude, 1e-9)
        assertEquals(45.1, p.points[3].place.latitude, 1e-9)
        for (q in p.points) {
            assertEquals(q.place.latitude * 10, Math.rint(q.place.latitude * 10), 1e-6)
            assertEquals(q.place.longitude * 10, Math.rint(q.place.longitude * 10), 1e-6)
            assertNull(q.place.altitude)
        }
    }

    @Test fun `mai piu' di dieci punti`() {
        assertEquals(10, RoutePlan.of(milan, Place(41.9, 12.5), 575.0, 6 * hour).points.size)
    }

    @Test fun `quando la stima non vale si tace`() {
        fun why(to: Place, km: Double, minutes: Int) = RoutePlan.of(milan, to, km, minutes * min).why
        assertEquals(RoutePlan.Why.SHORT, why(Place(45.5845, 9.2744), 20.0, 35)) // Monza
        assertEquals(RoutePlan.Why.SHORT, why(bologna, 215.0, 10))
        assertEquals(RoutePlan.Why.LONG, why(Place(40.8518, 14.2681), 775.0, 460)) // Napoli
        // Strada troppo lunga per somigliare alla linea retta.
        assertEquals(RoutePlan.Why.WINDING, why(bologna, 320.0, 200))
        // Meno strada della linea retta: Maps va altrove.
        assertEquals(RoutePlan.Why.MISMATCH, why(bologna, 90.0, 60))
        // A piedi, traghetto.
        assertEquals(RoutePlan.Why.SPEED, why(Place(45.13, 9.19), 40.0, 400))
        assertTrue(RoutePlan.of(milan, bologna, 320.0, 200 * min).points.isEmpty())
    }

    @Test fun `una strada corta e tortuosa non puo' andare lontano`() {
        val lecco = Place(45.8566, 9.3977) // 46 km in linea retta
        assertNull(RoutePlan.of(milan, lecco, 66.0, 70 * min).why)
        assertTrue(RoutePlan.sideKm(46.0, 66.0) < RoutePlan.SIDE_KM)
        assertEquals(0.0, RoutePlan.sideKm(50.0, 49.0), 0.0)
    }

    @Test fun `oltre il meridiano 180 per la via corta`() {
        val p = RoutePlan.of(Place(-17.0, 179.0), Place(-17.0, -179.0), 230.0, 200 * min)
        assertTrue(p.points.all { it.place.longitude >= 179.0 || it.place.longitude <= -179.0 })
    }

    // ---- fenomeni ----

    private fun h(end: Long, c: Double? = 8.0, mm: Double? = 0.0, snow: Double? = 0.0, code: Int? = 3, p: Int? = 80) = RouteSky.Hour(end, c, mm, snow, code, p)

    /** Un punto col tempo sempre uguale. */
    private fun sky(elevation: Double? = 50.0, c: Double? = 8.0, mm: Double? = 0.0, snow: Double? = 0.0, code: Int? = 3, p: Int? = 80) =
        RouteSky(elevation, (-3..10).map { h(now - 20 * min + it * hour, c, mm, snow, code, p) })

    private val clear = sky()
    private val rain = sky(mm = 5.0, code = 63)
    private val snow = sky(c = -1.0, mm = 1.0, snow = 0.7, code = 73)

    private fun points(n: Int, step: Long = 20 * min) = List(n) { RoutePlan.Point(milan, it * step) }
    private fun outlook(vararg s: RouteSky) = RouteOutlook.of(now, points(s.size), s.toList())!!
    private fun hits(vararg s: RouteSky) = outlook(*s).hits.map { Triple(it.hazard, it.level, (it.at - now) / min) }

    @Test fun `sereno, niente`() = assertTrue(hits(clear, clear, clear, clear).isEmpty())

    @Test fun `dice il primo punto dove si trova`() {
        assertEquals(listOf(Triple(Hazard.RAIN, 1, 40L)), hits(clear, clear, rain, rain))
        assertEquals(listOf(Triple(Hazard.SNOW, 1, 60L)), hits(clear, clear, clear, snow))
        assertEquals(-1.0, outlook(clear, snow).hits.single().celsius!!, 0.0)
    }

    @Test fun `fenomeni diversi, il piu' vicino per primo`() {
        assertEquals(listOf(Triple(Hazard.SNOW, 1, 20L), Triple(Hazard.RAIN, 1, 60L)), hits(clear, snow, clear, rain))
    }

    @Test fun `quello che c'e' gia' qui non si dice, se non peggiora`() {
        assertTrue(hits(rain, rain, clear).isEmpty())
        assertEquals(listOf(Triple(Hazard.RAIN, 2, 40L)), hits(rain, rain, sky(mm = 12.0, code = 65)))
    }

    @Test fun `vale l'ora in cui ci si passa, non adesso`() {
        // Piove forte solo fra due e tre ore, contate dalle ore piene.
        val later = RouteSky(50.0, (-3..10).map { h(now - 20 * min + it * hour, mm = if (it == 3) 8.0 else 0.0) })
        assertTrue(RouteOutlook.of(now, points(3), listOf(clear, later, later))!!.hits.isEmpty())
        val o = RouteOutlook.of(now, points(3, 60 * min), listOf(clear, later, later))!!
        assertEquals(120L, (o.hits.single().at - now) / min)
        // La somma e' dell'ora che finisce: al minuto esatto vale ancora quella.
        assertEquals(8.0, later.at(now - 20 * min + 3 * hour)!!.precipitationMm!!, 0.0)
        assertEquals(0.0, later.at(now - 20 * min + 3 * hour + 1)!!.precipitationMm!!, 0.0)
    }

    private fun level(h: Hazard, s: RouteSky) = RouteOutlook.level(h, s, now)

    @Test fun `soglie della pioggia`() {
        assertEquals(0, level(Hazard.RAIN, sky(mm = 3.9)))
        assertEquals(1, level(Hazard.RAIN, sky(mm = 4.0)))
        assertEquals(2, level(Hazard.RAIN, sky(mm = 10.0)))
        assertEquals(0, level(Hazard.RAIN, sky(mm = 6.0, p = 30))) // poco probabile
        assertEquals(1, level(Hazard.RAIN, sky(mm = 6.0, p = null)))
        assertEquals(1, level(Hazard.RAIN, sky(mm = 2.5, code = 95)))
        assertEquals(0, level(Hazard.RAIN, sky(mm = 0.5, code = 95)))
        assertEquals(2, level(Hazard.RAIN, sky(mm = 2.5, code = 96)))
        // Tanta neve non e' pioggia.
        assertEquals(0, level(Hazard.RAIN, sky(c = -1.0, mm = 5.0, snow = 3.5, code = 75)))
        assertEquals(0, level(Hazard.RAIN, sky(mm = null, snow = null, code = null)))
    }

    @Test fun `soglie della neve`() {
        assertEquals(0, level(Hazard.SNOW, sky(snow = 0.1)))
        assertEquals(1, level(Hazard.SNOW, sky(snow = 0.2)))
        assertEquals(2, level(Hazard.SNOW, sky(snow = 1.5)))
        assertEquals(0, level(Hazard.SNOW, sky(snow = 1.5, p = 10)))
    }

    @Test fun `ghiaccio solo sotto zero e col bagnato, o con la pioggia che gela`() {
        assertEquals(0, level(Hazard.ICE, sky(c = -3.0))) // freddo e asciutto
        assertEquals(1, level(Hazard.ICE, sky(c = 0.0, mm = 0.2)))
        assertEquals(0, level(Hazard.ICE, sky(c = 0.5, mm = 0.2)))
        assertEquals(1, level(Hazard.ICE, sky(c = -1.0, code = 48)))
        assertEquals(2, level(Hazard.ICE, sky(c = 1.0, mm = 0.5, code = 66)))
        assertEquals(0, level(Hazard.ICE, snow)) // lo dice gia' la neve
        assertEquals(0, level(Hazard.ICE, sky(c = null, mm = 1.0)))
        // Ha piovuto prima, adesso no.
        fun rained(hoursAgo: Int) = RouteSky(50.0, (-5..10).map { h(now - 20 * min + it * hour, c = -1.0, mm = if (it == 1 - hoursAgo) 1.0 else 0.0) })
        assertEquals(1, level(Hazard.ICE, rained(2)))
        assertEquals(0, level(Hazard.ICE, rained(5)))
    }

    // ---- montagna, mare, dati mancanti ----

    @Test fun `una cima fra due valli non conta per neve e ghiaccio`() {
        val peak = sky(elevation = 2400.0, c = -6.0, mm = 1.0, snow = 1.0, code = 73)
        val o = outlook(sky(250.0), peak, sky(400.0))
        assertTrue(o.hits.isEmpty())
        assertTrue(o.mountain)
        // La pioggia forte si'.
        assertEquals(Hazard.RAIN, outlook(sky(250.0), sky(2400.0, mm = 9.0), sky(400.0)).hits.single().hazard)
        // Una salita graduale conta.
        assertEquals(Hazard.SNOW, outlook(sky(250.0), sky(600.0), sky(1000.0, c = -1.0, mm = 1.0, snow = 1.0)).hits.single().hazard)
        assertFalse(outlook(sky(250.0), sky(600.0), sky(1000.0)).mountain)
    }

    @Test fun `troppo mare, si tace`() {
        val sea = sky(0.0, mm = 9.0)
        assertNull(RouteOutlook.of(now, points(6), listOf(clear, sea, sea, sea, clear, clear)))
        // Un golfo o la costa si'.
        assertNotNull(RouteOutlook.of(now, points(6), listOf(sea, clear, sea, clear, clear, sea)))
    }

    @Test fun `previsioni mancanti, si tace`() {
        assertNull(RouteOutlook.of(now, points(3), listOf(clear, clear)))
        assertNull(RouteOutlook.of(now, points(3), emptyList()))
        assertNull(RouteOutlook.of(now, points(3), listOf(clear, RouteSky(50.0, emptyList()), clear)))
        assertNull(RouteOutlook.of(now, points(3, 9 * hour), listOf(clear, clear, clear))) // oltre le ore scaricate
    }

    @Test fun `la stima scade e quello che e' passato non si mostra`() {
        val o = outlook(clear, clear, rain)
        assertEquals(1, o.ahead(now).size)
        assertTrue(o.ahead(now + 36 * min).isEmpty())
        assertTrue(o.fresh(now + 45 * min))
        assertFalse(o.fresh(now + 46 * min))
    }

    // ---- ripetizioni ----

    @Test fun `un avviso per fenomeno, un altro solo se peggiora`() {
        val m = RouteMemory()
        fun news(o: RouteOutlook, ice: Boolean = false) = m.news(now, o, ice).map { it.hazard to it.level }
        assertEquals(listOf(Hazard.RAIN to 1), news(outlook(clear, clear, rain)))
        assertTrue(news(outlook(clear, clear, rain)).isEmpty())
        assertTrue(news(outlook(clear, clear, clear)).isEmpty())
        assertTrue(news(outlook(clear, rain, rain)).isEmpty())
        val worse = outlook(clear, clear, sky(mm = 12.0))
        assertEquals(listOf(Hazard.RAIN to 2), news(worse))
        assertTrue(news(worse).isEmpty())
        assertTrue(news(outlook(clear, clear, rain)).isEmpty())
        assertEquals(listOf(Hazard.SNOW to 1), news(outlook(clear, rain, snow)))
    }

    @Test fun `non fa il doppione di possibile ghiaccio`() {
        val m = RouteMemory()
        val ice = outlook(clear, clear, sky(c = -1.0, mm = 0.2))
        assertTrue(m.news(now, ice, iceHere = true).isEmpty())
        // Passato quello di qui, il previsto si dice.
        assertEquals(1, m.news(now, ice, iceHere = false).size)
        // La pioggia che gela si dice comunque.
        assertEquals(1, RouteMemory().news(now, outlook(clear, clear, sky(c = 0.0, mm = 1.0, code = 66)), iceHere = true).size)
    }

    // ---- quando chiedere ----

    @Test fun `poche richieste per viaggio`() {
        val s = RouteSchedule()
        s.settle(0)
        assertFalse(s.due(29_000))
        assertTrue(s.due(30_000))
        s.result(30_000, true)
        assertFalse(s.due(30_000 + 29 * min))
        assertTrue(s.due(30_000 + 30 * min))
        var t = hour
        var asked = 0
        while (t < 48 * hour) { if (s.due(t)) { s.result(t, true); asked++ }; t += 5_000 }
        assertEquals(RouteSchedule.MAX_REQUESTS - 1, asked)
    }

    @Test fun `dopo un errore riprova sempre piu' di rado`() {
        val s = RouteSchedule()
        s.result(0, false)
        assertFalse(s.due(2 * min - 1)); assertTrue(s.due(2 * min))
        s.result(2 * min, false)
        assertFalse(s.due(7 * min - 1)); assertTrue(s.due(7 * min))
        s.result(7 * min, false)
        assertTrue(s.due(17 * min))
        // Tacere non e' una richiesta.
        s.silent(17 * min)
        assertEquals(3, s.requests)
    }

    // ---- testi e risposta di Open-Meteo ----

    @Test fun `minuti arrotondati`() {
        for ((exact, said) in listOf(5 to 10, 14 to 10, 15 to 20, 38 to 40, 54 to 50, 55 to 60, 70 to 60, 80 to 90, 118 to 120, 200 to 210))
            assertEquals("$exact", said, RouteOutlook.roughMinutes(exact * min))
    }

    @Test fun `coordinate scritte come destinazione`() {
        assertEquals(44.49, RouteWeather.coordinates("44.49, 11.34")!!.latitude, 0.0)
        assertEquals(-3.7, RouteWeather.coordinates("40.4,-3.7")!!.longitude, 0.0)
        assertNull(RouteWeather.coordinates("Via Roma 1, Bologna"))
        assertNull(RouteWeather.coordinates("95.0,11.0"))
    }

    @Test fun `risposta con piu' punti, coi valori mancanti`() {
        fun one(elevation: String) = """{"latitude":45.5,"longitude":9.2,"elevation":$elevation,"hourly":{"time":[1798131600,1798135200],
            "temperature_2m":[-1.5,null],"precipitation":[0.4,1.0],"snowfall":[0.28,null],"weather_code":[73,3],"precipitation_probability":[null,55]}}"""
        val s = OpenMeteoSource.routeOf("[${one("132.0")},${one("0.0")}]")
        assertEquals(listOf(132.0, 0.0), s.map { it.elevation })
        val (a, b) = s[0].hours
        assertEquals(1_798_131_600_000L, a.end)
        assertEquals(-1.5, a.celsius!!, 0.0); assertEquals(73, a.code); assertNull(a.probability)
        assertNull(b.celsius); assertNull(b.snowCm); assertEquals(55, b.probability)
        assertEquals(1, OpenMeteoSource.routeOf(one("5.0")).size)
    }

    @Test fun `testi nelle cinque lingue, con circa`() {
        val names = TestStrings("strings_route.xml", "en").byName.keys
        for ((lang, about) in mapOf("en" to "about", "it" to "circa", "fr" to "environ", "de" to "etwa", "es" to "aproximadamente")) {
            val s = TestStrings("strings_route.xml", lang).byName
            assertEquals(lang, names, s.keys)
            for (k in listOf("route_say_rain", "route_say_snow", "route_say_ice")) {
                assertTrue("$lang $k", about in s.getValue(k) && "%1\$s" in s.getValue(k))
            }
            for (must in listOf("Open-Meteo", "Google", "10 km", "90")) assertTrue("$lang $must", must in s.getValue("route_ask"))
        }
    }
}
