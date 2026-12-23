package dev.openboxauto.obd

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regole dello storico dei guasti: quando un codice c'e', non c'e' piu', torna. */
class FaultLogTest {

    private fun ok(vararg codes: String, ecu: String = "7E8", ecus: Set<String> = setOf("7E8"), partial: Boolean = false) =
        CodeList(Outcome.OK, codes.map { EcuCode(it, ecu) }, partial, ecus)

    private fun FaultLog.stored(at: Long, l: CodeList, km: Int? = null, declared: Int? = null) = onRead(mapOf(FaultKind.STORED to l), at, km?.let(::car), declared)
    private fun car(km: Int) = Odometer(km, about = false)
    private fun FaultLog.types(code: String) = faults.getValue(code).events.map { it.type }

    // ---- prima volta ----

    @Test fun giaPresenteAllaPrimaLettura() {
        val r = FaultLog().stored(100, ok("P0420")).faults.getValue("P0420")
        assertNull(r.before)
        assertEquals(listOf(FaultEvent(FaultEventType.SEEN, 100)), r.events)
        assertTrue(r.active)
    }

    @Test fun comparsoDopoUnaLetturaCompleta() {
        val r = FaultLog().stored(100, ok()).stored(200, ok("P0420"), km = 5000).faults.getValue("P0420")
        assertEquals(100L, r.before)
        assertEquals(listOf(FaultEvent(FaultEventType.NEW, 200, car(5000))), r.events)
        assertEquals(car(5000), r.firstKm)
    }

    /** Lettura fallita, incompleta, di un'altra centralina o di un altro tipo: non dice che prima non c'era. */
    @Test fun letturaCheNonBastaNonFaDireComparso() {
        for (l in listOf(CodeList(Outcome.FAILED), CodeList(Outcome.UNSUPPORTED), CodeList(Outcome.NO_ANSWER), ok(partial = true), ok(ecus = setOf("7E9"))))
            assertEquals(l.toString(), listOf(FaultEventType.SEEN), FaultLog().stored(100, l).stored(200, ok("P0420")).types("P0420"))
        val other = FaultLog().stored(100, ok()).onRead(mapOf(FaultKind.PENDING to ok("P0420")), 200)
        assertEquals(listOf(FaultEventType.SEEN), other.types("P0420"))
    }

    // ---- sparito ----

    @Test fun letturaNonRiuscitaNonFaSparire() {
        val log = FaultLog().stored(100, ok("P0420"))
        for (l in listOf(CodeList(Outcome.FAILED), CodeList(Outcome.UNSUPPORTED), CodeList(Outcome.NO_ANSWER), ok(partial = true),
            ok(ecus = setOf("7E9")), ok("P0700", ecu = "7E9", ecus = setOf("7E9")))) {
            val r = log.stored(200, l).faults.getValue("P0420")
            assertTrue(l.toString(), r.active)
            assertEquals(1, r.events.size)
            assertEquals(100L, r.last)
        }
        // La centralina dichiara un codice (PID 01) che nella lettura non c'e'.
        assertTrue(log.stored(200, ok(), declared = 1).faults.getValue("P0420").active)
    }

    @Test fun letturaCompletaSenzaIlCodice() {
        val r = FaultLog().stored(100, ok("P0420")).stored(150, ok("P0420")).stored(200, ok(), declared = 0).faults.getValue("P0420")
        assertFalse(r.active)
        assertEquals(150L, r.last)
        assertEquals(FaultEvent(FaultEventType.GONE, 200), r.events.last())
    }

    @Test fun unaLetturaIncompletaAggiungeMaNonToglie() {
        val log = FaultLog().stored(100, ok("P0420")).stored(200, ok("P0133", partial = true))
        assertTrue(log.faults.getValue("P0420").active)
        assertTrue(log.faults.getValue("P0133").active)
        assertEquals(100L, log.readAt(FaultKind.STORED))
    }

    @Test fun stessoCodiceDaDueCentraline() {
        val both = CodeList(Outcome.OK, listOf(EcuCode("U0100", "7E8"), EcuCode("U0100", "7E9")), ecus = setOf("7E8", "7E9"))
        val one = FaultLog().stored(100, both).stored(200, ok()) // risponde solo la prima, senza
        assertTrue(one.faults.getValue("U0100").active)
        assertFalse(one.stored(300, ok(ecus = setOf("7E9"))).faults.getValue("U0100").active)
    }

    @Test fun senzaIntestazioniValeLaLetturaCompleta() {
        val log = FaultLog().stored(100, ok("P0420")).stored(200, ok(ecus = setOf("")))
        assertFalse(log.faults.getValue("P0420").active)
    }

    // ---- tipi ----

    @Test fun ilTipoConta() {
        val log = FaultLog().onRead(mapOf(FaultKind.PENDING to ok("P0171")), 100).stored(200, ok())
        assertTrue("i memorizzati non dicono niente di quelli in attesa", log.faults.getValue("P0171").active)
        assertFalse(log.onRead(mapOf(FaultKind.PENDING to ok()), 300).faults.getValue("P0171").active)
    }

    @Test fun daInAttesaAMemorizzatoNonERicomparso() {
        val log = FaultLog().onRead(mapOf(FaultKind.PENDING to ok("P0171")), 100).stored(200, ok("P0171"))
            .onRead(mapOf(FaultKind.PENDING to ok()), 300)
        val r = log.faults.getValue("P0171")
        assertEquals(setOf(FaultKind.STORED), r.present)
        assertEquals(0, r.returns)
        assertEquals(1, r.events.size)
    }

    // ---- ricomparsa e cancellazione ----

    @Test fun ricomparsa() {
        var log = FaultLog().stored(100, ok("P0420"))
        for (i in 1..3) log = log.stored(i * 1000L, ok()).stored(i * 1000L + 1, ok("P0420")).stored(i * 1000L + 2, ok("P0420"))
        val r = log.faults.getValue("P0420")
        assertEquals(3, r.returns)
        assertEquals(100L, r.first)
        assertEquals(3002L, r.last)
        assertNull(r.afterClear)
    }

    @Test fun cancellatoENonTornato() {
        val cleared = FaultLog().stored(100, ok("P0420")).onClear(200, Odometer(9000, about = true))
        assertTrue(cleared.faults.getValue("P0420").unchecked)
        assertTrue("una rilettura fallita non lo conferma", cleared.stored(210, CodeList(Outcome.FAILED)).faults.getValue("P0420").unchecked)
        val r = cleared.stored(210, ok()).faults.getValue("P0420")
        assertFalse(r.active || r.unchecked)
        assertEquals(FaultEvent(FaultEventType.CLEARED, 200, Odometer(9000, about = true)), r.cleared)
        assertNull(r.afterClear)
    }

    @Test fun cancellatoETornato() {
        val r = FaultLog().stored(100, ok("P0420")).onClear(200).stored(210, ok()).stored(900, ok("P0420")).faults.getValue("P0420")
        assertEquals(FaultEvent(FaultEventType.BACK, 900), r.afterClear)
        assertEquals(1, r.returns)
    }

    @Test fun ancoraPresenteDopoLaCancellazione() {
        val r = FaultLog().stored(100, ok("P0420")).onClear(200).stored(210, ok("P0420")).faults.getValue("P0420")
        assertEquals(FaultEventType.STILL, r.afterClear?.type)
        assertEquals("non era sparito: non e' una ricomparsa", 0, r.returns)
    }

    /** Il mode 04 puo' non toccare i codici del costruttore: spariti dai memorizzati, ancora nella centralina PSA. */
    @Test fun psaAncoraPresenteDopoLaCancellazione() {
        val maker = ok("P1435", ecu = "", ecus = emptySet())
        val r = FaultLog().onRead(mapOf(FaultKind.STORED to ok("P1435"), FaultKind.MAKER to maker), 100).onClear(200)
            .onRead(mapOf(FaultKind.STORED to ok(), FaultKind.MAKER to maker), 210).faults.getValue("P1435")
        assertEquals(setOf(FaultKind.MAKER), r.present)
        assertEquals(FaultEventType.STILL, r.afterClear?.type)
        assertEquals(0, r.returns)
    }

    @Test fun iPermanentiRestanoDopoLaCancellazione() {
        val log = FaultLog().stored(100, ok("P0420")).onRead(mapOf(FaultKind.PERMANENT to ok("P0420")), 110).onClear(200).stored(210, ok())
        val r = log.faults.getValue("P0420")
        assertFalse(r.active)
        assertEquals(setOf(FaultKind.PERMANENT), r.present)
        assertEquals(FaultEventType.GONE, r.events.last().type)
    }

    @Test fun cancellareNonToccaIGiaSpariti() {
        val log = FaultLog().stored(100, ok("P0420")).stored(200, ok())
        assertEquals(log.faults, log.onClear(300).faults)
    }

    // ---- file e backup ----

    private val full: FaultLog get() = FaultLog().stored(50, ok(), km = 100).stored(100, ok("P0420", "U0100"), km = 200)
        .onRead(mapOf(FaultKind.PENDING to ok("P0171"), FaultKind.PERMANENT to ok("P0420")), 110)
        .onFreeze(FreezeFrames(Outcome.OK, listOf(FreezeFrame("7E8", "P0420", mapOf(0x0C to listOf(0x23, 0x28), 0x05 to listOf(130))))), 120)
        .onReadiness(ReadinessList(Outcome.OK, listOf(Readiness("7E8", true, 2, true, mapOf(Monitor.EGR_VVT to true, Monitor.NOX to false)))), null, 130)

    @Test fun andataERitornoDalFile() {
        for (log in listOf(FaultLog(), full, full.stored(300, ok()).onClear(350, Odometer(300, about = true)).stored(400, ok("P0420")), full.stored(500, ok("P0420", ecu = "", ecus = setOf("")))))
            assertEquals(log, FaultLog.fromJson(JSONObject(log.toJson().toString())))
    }

    @Test fun fileStrano() {
        val o = JSONObject("""{"faults":[{"code":"../x","first":1},{"code":"P0420"},{"code":"P0133","first":5,"last":2,"kinds":{"z":{},"s":{"is":"?"}},"events":[{"type":"?"}]},7],
            "reads":{"s":3,"q":{}},"freeze":[{"code":"P0133"}],"ready":{}}""")
        val log = FaultLog.fromJson(o)
        assertEquals(setOf("P0133"), log.faults.keys)
        assertEquals(5L, log.faults.getValue("P0133").last)
        assertNull(log.readiness)
    }

    @Test fun unireUnBackup() {
        val old = full
        val now = full.stored(300, ok()).stored(400, ok("P0420"), km = 900)
        assertEquals("lo stesso storico piu' vecchio non cambia niente", now, now.merge(old))
        assertEquals(now, old.merge(now))
        // Un telefono nuovo che ha gia' visto il codice per conto suo.
        val fresh = FaultLog().stored(1000, ok("P0420", "P0300"))
        val r = fresh.merge(now).faults
        assertEquals(setOf("P0420", "P0300", "U0100", "P0171"), r.keys)
        assertEquals(100L to 1000L, r.getValue("P0420").let { it.first to it.last })
        assertEquals(50L, r.getValue("P0420").before)
        assertEquals(listOf(FaultEventType.NEW, FaultEventType.GONE, FaultEventType.BACK), r.getValue("P0420").events.map { it.type })
        assertEquals(1, r.getValue("P0420").returns)
    }

    @Test fun gliEventiNonCresconoSenzaFine() {
        var log = FaultLog().stored(1, ok("P0420"))
        for (i in 1..200) log = log.stored(i * 10L, ok()).stored(i * 10L + 1, ok("P0420"))
        val r = log.faults.getValue("P0420")
        assertEquals(200, r.returns)
        assertTrue(r.events.size <= 60)
        assertEquals(FaultEventType.SEEN, r.events.first().type)
    }

    @Test fun datiDelGuasto() {
        val f = { n: Int, partial: Boolean -> FreezeFrames(Outcome.OK, listOf(FreezeFrame("7E8", "P0420", (1..n).associateWith { listOf(it) })), partial) }
        val log = FaultLog().onFreeze(f(5, false), 100)
        assertEquals("una lettura a meta' non prende il posto di quella intera", log.freeze, log.onFreeze(f(2, true), 200).freeze)
        assertEquals(200L, log.onFreeze(f(2, false), 200).freeze.getValue("P0420").at)
        assertEquals(log.freeze, log.onFreeze(FreezeFrames(Outcome.FAILED), 200).freeze)
        assertEquals("restano anche se la centralina non li ha piu'", log.freeze, log.onFreeze(FreezeFrames(Outcome.OK), 200).freeze)
    }

    /** Il rapporto deve poter dire che l'ultima lettura non e' riuscita, e da quando valgono i dati. */
    @Test fun siRicordaComEAndataLUltimaLettura() {
        val log = FaultLog().stored(100, ok("P0420")).stored(200, CodeList(Outcome.FAILED))
        assertEquals(Attempt(200, Outcome.FAILED, false), log.tried(FaultKind.STORED))
        assertEquals(100L, log.readAt(FaultKind.STORED))
        assertNull(log.tried(FaultKind.PENDING))
        assertEquals("meno codici di quanti ne dichiara l'auto", Attempt(300, Outcome.OK, false), log.stored(300, ok(), declared = 1).tried(FaultKind.STORED))
        assertEquals(log, FaultLog.fromJson(org.json.JSONObject(log.toJson().toString())))
        assertEquals(200L, FaultLog().stored(150, ok()).merge(log).tried(FaultKind.STORED)!!.at)
    }
}
