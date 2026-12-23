package dev.openboxauto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

/** Diario dei viaggi: inizio e fine, soste unite, totali e CSV ([TripJournal], [TripTotals], [TripCsv]). */
class TripLogTest {

    private val zone = ZoneId.of("Europe/Rome")
    private fun at(day: Int, h: Int, m: Int, month: Int = 12) = LocalDateTime.of(2026, month, day, h, m).atZone(zone).toInstant().toEpochMilli()

    /** Database finto: sopravvive al «riavvio» dell'app, come quello vero. */
    private class Memory : TripJournal.Store {
        val rows = linkedMapOf<Long, TripRecord>()
        private var next = 1L
        override fun last() = rows.values.maxByOrNull { it.start }
        override fun insert(r: TripRecord) = next++.also { rows[it] = r.copy(id = it) }
        override fun save(r: TripRecord): Boolean {
            val old = rows[r.id] ?: return false
            rows[r.id] = r.copy(tag = old.tag, note = old.note)
            return true
        }
        override fun setTag(id: Long, tag: TripTag) { rows[id]?.let { rows[id] = it.copy(tag = tag) } }
        override fun delete(id: Long) { rows.remove(id) }
        val only: TripRecord get() = rows.values.single()
    }

    private val db = Memory()
    private val journal = TripJournal(db)

    private fun trip(start: Long, minutes: Int, km: Double, liters: Double? = null, fuelKm: Double = if (liters == null) 0.0 else km,
                     price: Double? = null, car: String? = null, max: Float = 90f) =
        TripRecord(start = start, end = start + minutes * 60_000L, drivingMs = minutes * 60_000L, meters = km * 1000, maxKmh = max,
            carId = car, carName = car?.let { "Auto $it" }, liters = liters, fuelMeters = fuelKm * 1000, pricePerLiter = price,
            currency = price?.let { "EUR" })

    private fun session(vararg live: TripRecord) { journal.begin(); live.forEach(journal::update) }

    // ---- inizio e fine ----

    @Test fun `un viaggio e' una riga sola che cresce`() {
        session(trip(at(23, 8, 0), 1, 0.6), trip(at(23, 8, 0), 2, 1.5), trip(at(23, 8, 0), 30, 25.0))
        assertEquals(at(23, 8, 30), db.only.end)
        assertEquals(25_000.0, db.only.meters, 0.0)
        assertEquals(50.0, db.only.avgKmh!!, 0.01)
    }

    @Test fun `le manovre non contano e spariscono al viaggio dopo`() {
        session(trip(at(23, 8, 0), 1, 0.2))
        assertFalse(TripRules.significant(db.only))
        session(trip(at(23, 12, 0), 20, 15.0))
        assertEquals(at(23, 12, 0), db.only.start)
    }

    @Test fun `soglie dei viaggi insignificanti`() {
        assertFalse(TripRules.significant(trip(0, 5, 0.49)))
        assertFalse(TripRules.significant(trip(0, 0, 3.0)))
        assertTrue(TripRules.significant(trip(0, 1, 0.5)))
    }

    // ---- soste ----

    @Test fun `una sosta breve continua lo stesso viaggio`() {
        session(trip(at(23, 8, 0), 20, 20.0, liters = 1.2, price = 1.7, max = 110f))
        session(trip(at(23, 8, 29), 5, 5.0, liters = 0.3, price = 1.8), trip(at(23, 8, 29), 10, 10.0, liters = 0.6, price = 1.8))
        val r = db.only
        assertEquals(at(23, 8, 0), r.start)
        assertEquals(at(23, 8, 39), r.end)
        assertEquals(30 * 60_000L, r.drivingMs)
        assertEquals(39 * 60_000L, r.totalMs)
        assertEquals(30_000.0, r.meters, 0.001)
        assertEquals(110f, r.maxKmh)
        assertEquals(1.8, r.liters!!, 1e-9)
        assertEquals(1.8 * 1.8, r.cost!!, 1e-9)
    }

    @Test fun `dieci minuti di sosta fanno un viaggio nuovo`() {
        session(trip(at(23, 8, 0), 20, 20.0))
        session(trip(at(23, 8, 30), 10, 10.0))
        assertEquals(2, db.rows.size)
    }

    @Test fun `anche una manovra si unisce se la sosta e' breve`() {
        session(trip(at(23, 8, 0), 1, 0.3))
        session(trip(at(23, 8, 5), 10, 9.0))
        assertEquals(9_300.0, db.only.meters, 0.001)
    }

    @Test fun `dopo una chiusura improvvisa si riprende lo stesso viaggio`() {
        session(trip(at(23, 8, 0), 5, 5.0), trip(at(23, 8, 0), 6, 6.0))
        val again = TripJournal(db) // app riavviata: resta solo il database
        again.begin()
        again.update(trip(at(23, 8, 7), 10, 12.0))
        assertEquals(18_000.0, db.only.meters, 0.001)
        assertEquals(at(23, 8, 17), db.only.end)
    }

    @Test fun `con un'altra auto e' un altro viaggio`() {
        session(trip(at(23, 8, 0), 20, 20.0, car = "a"))
        session(trip(at(23, 8, 22), 10, 10.0, car = "b"))
        assertEquals(listOf("a", "b"), db.rows.values.map { it.carId })
    }

    @Test fun `telaio letto a viaggio cominciato separa i due viaggi`() {
        session(trip(at(23, 8, 0), 20, 20.0, car = "a"))
        session(trip(at(23, 8, 22), 1, 1.0, car = "a"), trip(at(23, 8, 22), 10, 10.0, car = "b"))
        val (first, second) = db.rows.values.toList()
        assertEquals(20_000.0, first.meters, 0.001)
        assertEquals(at(23, 8, 20), first.end)
        assertEquals(10_000.0, second.meters, 0.001)
        assertEquals(second.id, journal.currentId)
    }

    // ---- etichetta, luoghi, eliminazione ----

    @Test fun `l'etichetta messa durante il viaggio resta`() {
        session(trip(at(23, 8, 0), 5, 5.0))
        db.rows[db.only.id] = db.only.copy(tag = TripTag.WORK)
        journal.update(trip(at(23, 8, 0), 6, 6.0))
        assertEquals(TripTag.WORK, db.only.tag)
        assertEquals(6_000.0, db.only.meters, 0.0)
    }

    @Test fun `l'etichetta scelta prima di partire vale appena c'e' il viaggio`() {
        journal.begin()
        journal.tag(TripTag.WORK)
        assertTrue(db.rows.isEmpty())
        journal.update(trip(at(23, 8, 0), 5, 5.0))
        assertEquals(TripTag.WORK, db.only.tag)
        journal.tag(TripTag.PERSONAL)
        assertEquals(TripTag.PERSONAL, db.only.tag)
        session(trip(at(23, 12, 0), 5, 5.0)) // il viaggio dopo riparte da non segnato
        assertEquals(TripTag.NONE, db.rows.values.last().tag)
    }

    @Test fun `ripresa dopo una sosta breve, etichetta di prima o quella scelta adesso`() {
        session(trip(at(23, 8, 0), 20, 20.0))
        journal.tag(TripTag.WORK)
        session(trip(at(23, 8, 25), 5, 5.0))
        assertEquals(TripTag.WORK, db.only.tag)
        journal.begin()
        journal.tag(TripTag.PERSONAL)
        journal.update(trip(at(23, 8, 35), 5, 5.0))
        assertEquals(TripTag.PERSONAL, db.only.tag)
    }

    @Test fun `se l'auto era un'altra l'etichetta va al viaggio nuovo e il vecchio ritrova la sua`() {
        session(trip(at(23, 8, 0), 20, 20.0, car = "a"))
        journal.tag(TripTag.PERSONAL)
        journal.begin()
        journal.update(trip(at(23, 8, 22), 1, 1.0, car = "a"))
        journal.tag(TripTag.WORK)
        journal.update(trip(at(23, 8, 22), 10, 10.0, car = "b"))
        assertEquals(listOf(TripTag.PERSONAL, TripTag.WORK), db.rows.values.map { it.tag })
    }

    @Test fun `la nota resta mentre il viaggio cresce ed e' una riga breve`() {
        session(trip(at(23, 8, 0), 5, 5.0))
        db.rows[db.only.id] = db.only.copy(note = "cliente")
        journal.update(trip(at(23, 8, 0), 6, 6.0))
        assertEquals("cliente", db.only.note)
        assertEquals("due righe", TripRecord.cleanNote("  due\n  righe "))
        assertNull(TripRecord.cleanNote("  \n"))
        assertEquals(TripRecord.MAX_NOTE, TripRecord.cleanNote("x".repeat(500))!!.length)
    }

    @Test fun `un viaggio eliminato mentre si guida non ricompare`() {
        session(trip(at(23, 8, 0), 5, 5.0))
        db.delete(db.only.id)
        journal.update(trip(at(23, 8, 0), 6, 6.0))
        journal.update(trip(at(23, 8, 0), 7, 7.0))
        assertTrue(db.rows.isEmpty())
        assertEquals(0L, journal.currentId)
    }

    @Test fun `unendo resta la prima partenza e vale l'ultimo arrivo`() {
        session(trip(at(23, 8, 0), 20, 20.0))
        journal.places(from = "Alfa", to = "Beta")
        session(trip(at(23, 8, 25), 5, 5.0))
        assertEquals("Alfa", db.only.from)
        assertNull(db.only.to) // si riparte: Beta era una sosta
        journal.places(from = "Beta", to = "Gamma")
        assertEquals("Alfa", db.only.from)
        assertEquals("Gamma", db.only.to)
    }

    // ---- dati che mancano ----

    @Test fun `senza dati dell'auto litri e costo mancano, non sono zero`() {
        val r = trip(at(23, 8, 0), 20, 20.0, price = 1.7)
        assertNull(r.liters); assertNull(r.cost); assertNull(r.l100); assertFalse(r.partialFuel)
    }

    @Test fun `dati dell'auto solo su un tratto`() {
        val r = trip(at(23, 8, 0), 20, 20.0, liters = 0.6, fuelKm = 10.0)
        assertTrue(r.partialFuel)
        assertEquals(6.0, r.l100!!, 1e-9)
        assertFalse(trip(at(23, 8, 0), 20, 20.0, liters = 1.2, fuelKm = 19.0).partialFuel)
    }

    // ---- totali ----

    @Test fun `totali con quanti viaggi avevano i dati`() {
        val t = TripTotals.of(listOf(trip(0, 30, 25.0, liters = 1.5, price = 2.0), trip(0, 10, 5.0), trip(0, 20, 20.0, liters = 1.0, fuelKm = 8.0),
            trip(0, 20, 10.0, liters = 0.5, price = 2.0).copy(currency = "CHF")))
        assertEquals(4, t.count)
        assertEquals(60_000.0, t.meters, 0.001)
        assertEquals(80 * 60_000L, t.drivingMs)
        assertEquals(3.0, t.liters, 1e-9)
        assertEquals(3, t.withLiters)
        assertEquals(1, t.partial)
        assertEquals(mapOf("EUR" to 3.0, "CHF" to 1.0), t.cost)
        assertEquals(2, t.withCost)
    }

    @Test fun `il mese e' quello della partenza, nell'ora locale`() {
        assertEquals(YearMonth.of(2026, 11), trip(at(30, 23, 50, month = 11), 30, 20.0).month(zone))
        assertEquals(YearMonth.of(2026, 12), trip(at(1, 0, 5), 30, 20.0).month(zone))
    }

    // ---- CSV ----

    private val labels = TripCsv.Labels((1..16).map { "c$it" } + listOf("Da", "A"), { if (it == TripTag.WORK) "Lavoro" else "" },
        "nessun dato", "stima", { "stima solo per $it" }, "prezzo non noto",
        listOf("Nota", "Tariffa", "Rimborso", "Valuta"))

    private fun csv(vararg t: TripRecord, locale: Locale = Locale.ITALY, miles: Boolean = false, places: Boolean = false,
                    rates: Map<String, TripRate> = emptyMap()) = TripCsv.build(t.toList(), labels, locale, zone, miles, places, rates)

    @Test fun `csv italiano per Excel`() {
        val text = csv(trip(at(23, 8, 5), 30, 1234.56, liters = 1.5, price = 1.7, car = "a").copy(tag = TripTag.WORK))
        assertEquals('\uFEFF', text[0])
        val lines = text.drop(1).split("\r\n")
        assertEquals((1..16).joinToString(";") { "c$it" } + ";Nota;Tariffa;Rimborso;Valuta", lines[0])
        assertEquals("23/12/2026;08:05;08:35;Lavoro;Auto a;1234,6;30;30;2469;90;1,50;0,1;1,700;2,55;EUR;stima;;;;", lines[1])
        assertEquals("", lines[2])
    }

    @Test fun `csv con i dati che mancano, celle vuote e nota`() {
        val lines = csv(trip(at(23, 8, 5), 30, 20.0), trip(at(24, 9, 0), 30, 20.0, liters = 0.6, fuelKm = 10.0)).split("\r\n")
        assertEquals("23/12/2026;08:05;08:35;;;20,0;30;30;40;90;;;;;;nessun dato;;;;", lines[1])
        assertEquals("24/12/2026;09:00;09:30;;;20,0;30;30;40;90;0,60;6,0;;;;stima solo per 10,0 km. prezzo non noto;;;;", lines[2])
    }

    @Test fun `le colonne nuove stanno in fondo, con e senza luoghi`() {
        val rates = mapOf("a" to TripRate("0.4375".toBigDecimal(), "EUR", false))
        val t = trip(at(23, 8, 5), 30, 12.34, car = "a").copy(tag = TripTag.WORK, note = "Cliente; urgente", from = "Alfa", to = "Beta")
        assertTrue(csv(t, rates = rates).split("\r\n")[1].endsWith(";nessun dato;\"Cliente; urgente\";0,4375;5,38125;EUR")) // 12,3 x 0,4375 intero
        val lines = csv(t, rates = rates, places = true).split("\r\n")
        assertTrue(lines[0], lines[0].endsWith(";c16;Da;A;Nota;Tariffa;Rimborso;Valuta"))
        assertTrue(lines[1], lines[1].endsWith(";nessun dato;Alfa;Beta;\"Cliente; urgente\";0,4375;5,38125;EUR"))
        // Rimborso solo al lavoro, con la tariffa di quell'auto e nella stessa unita'.
        for (other in listOf(csv(t.copy(tag = TripTag.NONE), rates = rates), csv(t.copy(tag = TripTag.PERSONAL), rates = rates),
            csv(t.copy(carId = "b"), rates = rates), csv(t, rates = rates, miles = true)))
            assertTrue(other, other.trimEnd().endsWith("\"Cliente; urgente\";;;"))
        assertTrue(csv(t.copy(note = "=1+1")).trimEnd().endsWith(";'=1+1;;;"))
    }

    @Test fun `csv in inglese, in miglia, con i luoghi e i caratteri scomodi`() {
        val t = trip(at(23, 8, 5), 60, 160.9344).copy(carName = "=SOMMA(1)", from = "Alfa, Beta", to = "Detta \"Gamma\"")
        val line = csv(t, locale = Locale.US, miles = true, places = true).split("\r\n")[1]
        assertEquals("12/23/2026,08:05,09:05,,'=SOMMA(1),100.0,60,60,100,56,,,,,,nessun dato,\"Alfa, Beta\",\"Detta \"\"Gamma\"\"\",,,,", line)
        assertFalse(csv(t).contains("Gamma")) // i luoghi solo se chiesti
    }
}
