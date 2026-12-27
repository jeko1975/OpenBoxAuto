package dev.openboxauto.crash

import android.app.ApplicationExitInfo
import dev.openboxauto.crash.CrashStore.Proc
import dev.openboxauto.service.ShellCrash
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

/** Registro delle chiusure (crash/): cosa si toglie, quanto cresce, quali chiusure contano. Dati inventati. */
class CrashTest {

    @get:Rule
    val folder = TemporaryFolder()

    // ---- ripulitura ----

    @Test
    fun toglieIDatiPersonali() {
        for ((from, to) in listOf(
            "AA:BB:CC:00:11:22 non risponde" to "<indirizzo> non risponde",
            "da /192.0.2.10 (port 5555)" to "da /<rete> (port 5555)",
            "da fe80::1:2 e 2001:db8:0:1::5" to "da <rete> e <rete>",
            "telaio L6T000000S0000001" to "telaio <telaio>",
            "targa AA123BB e AA 123 BB" to "targa <targa> e <targa>",
            "a 45.1234567,9.7654321" to "a <posizione>",
            "a 45.12, 9.76" to "a <posizione>",
            "lat 45,12345" to "lat <posizione>",
            "apertura https://example.com/a?q=via+roma ora" to "apertura <indirizzo web> ora",
            "geo:0,0?q=Via+Inventata+1" to "<indirizzo web>",
            "google.navigation:q=Via+Inventata" to "<indirizzo web>",
            "scrivi a nome.cognome@example.com" to "scrivi a <email>",
            "chiama +39 333 0000000" to "chiama <numero>",
            "Wi-Fi \"Casa inventata\" «Titolo» “Altro”" to "Wi-Fi «…» «…» «…»",
            "file /storage/emulated/0/Music/canzone.mp3 perso" to "file <file> perso",
            "Intent { act=android.intent.action.VIEW dat=geo:1,2?q=Via cmp=a.b/.C (has extras) }" to "Intent { act=android.intent.action.VIEW cmp=a.b/.C }",
        )) assertEquals(to, CrashText.clean(from))
    }

    @Test
    fun nonRovinaIDatiTecnici() {
        for (s in listOf(
            "Superficie dell'auto: 1920x1080, 160 dpi", "Compositore pronto (EGL 1.5)",
            "Failed to allocate a 104857616 byte allocation with 8388608 free bytes and 255MB until OOM",
            "Apro com.google.android.apps.maps/com.google.android.maps.MapsActivity su 12", "ore 16:48:19",
        )) assertEquals(s, CrashText.clean(s))
        val npe = "Attempt to invoke virtual method 'int java.lang.String.length()' on a null object reference"
        assertEquals(npe, CrashText.cleanMessage(npe))
        assertEquals("nome «…» sbagliato, l'auto e l'app", CrashText.cleanMessage("nome 'Via Inventata' sbagliato, l'auto e l'app"))
    }

    @Test
    fun deiMessaggiPassanoSoloQuelliPrevisti() {
        for (s in listOf("Prossimo impegno: dentista", "Via Inventata 1", "Notifica Waze: «a» «b»", "OBD: dati PSA: 001122",
            "Garage: auto in uso Nome inventato", "Destinazione Casa: salvata", "Scheda aggiunta: widget di un'altra app",
            "Paese: Italia")) assertNull(s, CrashText.line(s))
    }

    @Test
    fun deiMessaggiConDatiRestaSoloLInizio() {
        for ((from, to) in listOf(
            "Comando vocale: portami in Via Inventata 1" to "Comando vocale …",
            "Navigazione Maps: «200 m» «Via Inventata»" to "Navigazione …",
            "Navigazione verso Casa di Nome" to "Navigazione …",
            "Quadro strumenti: manovra tipo 7 · Via Inventata" to "Quadro strumenti: manovra …",
            "Messaggio da com.example.chat: avviso sull'auto" to "Messaggio da …",
            "OBD: collegato a NOME (ELM327 v2.1), PID: 05" to "OBD: collegato a …",
            "OBD: stato CONNECTING (NOME)" to "OBD: stato CONNECTING",
            "Apro com.example/.Main su 7: Starting: Intent { dat=geo:1,2 }" to "Apro com.example/.Main su 7",
            "ERRORE apertura https://example.com/x: ActivityNotFoundException: No Activity found Via Inventata" to "ERRORE apertura <indirizzo web>: ActivityNotFoundException",
            "ERRORE tasti del volante: sessioni: SecurityException: nome" to "ERRORE tasti del volante: sessioni: SecurityException",
            "ERRORE strano Via Inventata" to "ERRORE …",
        )) assertEquals(to, CrashText.line(from))
    }

    @Test
    fun ilMessaggioDellErroreSegueIlTipo() {
        assertEquals(CrashText.HIDDEN, CrashText.message(IOException("Via Inventata 1")))
        assertEquals(CrashText.HIDDEN, CrashText.message(NumberFormatException("For input string: Via")))
        assertEquals("stato sbagliato «…»", CrashText.message(IllegalStateException("stato sbagliato \"Nome\"")))
        // La causa citata nel messaggio di chi la avvolge non rientra da li'.
        val wrapped = RuntimeException("Unable to start: java.io.IOException: Via Inventata 1", IOException("Via Inventata 1"))
        assertEquals("Unable to start: java.io.IOException: ${CrashText.HIDDEN}", CrashText.message(wrapped))
        assertFalse("Inventata" in CrashText.error(RuntimeException(IOException("Via Inventata 1"))))
    }

    // ---- errori ----

    @Test
    fun erroreConCausaELimiti() {
        val text = CrashText.error(IllegalStateException("a", IllegalArgumentException("b")))
        assertTrue(text.startsWith("java.lang.IllegalStateException: a\n    at dev.openboxauto.crash.CrashTest"))
        assertTrue("Causato da: java.lang.IllegalArgumentException: b\n" in text)

        fun deep(n: Int): Int = if (n == 0) throw IllegalStateException("x") else deep(n - 1) + 1
        val long = runCatching { deep(500) }.exceptionOrNull()!!
        assertTrue(CrashText.error(long).lines().size < 65)
        assertTrue(" righe" in CrashText.error(long))

        // Cause che girano in tondo: si ferma.
        val a = RuntimeException("a"); val b = RuntimeException("b", a); a.initCause(b)
        assertEquals(4, CrashText.error(a).split("Causato da: ").size - 1)
        CrashText.message(a); CrashText.signature(a)
    }

    @Test
    fun laFirmaDistingueGliErrori() {
        fun boom() = IllegalStateException("Via Inventata")
        val (a, b) = List(2) { boom() }
        assertEquals(CrashText.signature(a), CrashText.signature(RuntimeException(b)))
        assertNotEquals(CrashText.signature(a), CrashText.signature(IllegalStateException("altrove")))
    }

    @Test
    fun delBloccoSoloIlThreadPrincipaleEChiLoFerma() {
        val trace = """
            |----- pid 1 at 2026-12-23 -----
            |Cmd line: dev.openboxauto
            |
            |"main" prio=5 tid=1 Blocked
            |  | group="main" sCount=1
            |  at dev.openboxauto.A.x(A.kt:1)
            |  - waiting to lock <0x01> (a java.lang.Object) held by thread 7
            |  at dev.openboxauto.B.y(B.kt:2)
            |
            |"altro" prio=5 tid=6 Waiting
            |  at java.lang.Object.wait(Native method)
            |
            |"lavoro" prio=5 tid=7 Sleeping
            |  at java.lang.Thread.sleep(Native method)
            |""".trimMargin()
        val t = CrashText.anrThreads(trace.lineSequence())
        assertEquals("Thread main:\n    at dev.openboxauto.A.x(A.kt:1)\n" +
            "    - waiting to lock <0x01> (a java.lang.Object) held by thread 7\n    at dev.openboxauto.B.y(B.kt:2)\n\n" +
            "Thread lavoro:\n    at java.lang.Thread.sleep(Native method)\n", t)
        assertEquals("", CrashText.anrThreads(emptySequence()))
    }

    // ---- quali chiusure contano ----

    @Test
    fun chiusureNormali() {
        for (use in listOf(false, true)) for (r in listOf(ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED,
            ApplicationExitInfo.REASON_PACKAGE_UPDATED, ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE, ApplicationExitInfo.REASON_PERMISSION_CHANGE))
            assertNull("$r", CrashKind.ofExit(r, 0, use))
    }

    @Test
    fun inSottofondoIlSistemaChiudeSpesso() {
        for ((r, kind) in listOf(ApplicationExitInfo.REASON_LOW_MEMORY to CrashKind.MEMORY, ApplicationExitInfo.REASON_OTHER to CrashKind.SYSTEM,
            ApplicationExitInfo.REASON_SIGNALED to CrashKind.SYSTEM, ApplicationExitInfo.REASON_FREEZER to CrashKind.SYSTEM,
            ApplicationExitInfo.REASON_DEPENDENCY_DIED to CrashKind.SYSTEM, ApplicationExitInfo.REASON_UNKNOWN to CrashKind.SYSTEM, 99 to CrashKind.SYSTEM)) {
            assertNull("$r", CrashKind.ofExit(r, 9, inUse = false))
            assertEquals("$r", kind, CrashKind.ofExit(r, 9, inUse = true))
        }
    }

    @Test
    fun erroriVeriSempre() {
        for ((r, kind) in listOf(ApplicationExitInfo.REASON_CRASH to CrashKind.JAVA, ApplicationExitInfo.REASON_CRASH_NATIVE to CrashKind.NATIVE,
            ApplicationExitInfo.REASON_ANR to CrashKind.ANR, ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE to CrashKind.RESOURCES))
            assertEquals(kind, CrashKind.ofExit(r, 0, inUse = false))
        assertEquals(CrashKind.NATIVE, CrashKind.ofExit(ApplicationExitInfo.REASON_SIGNALED, 11, inUse = false))
    }

    @Test
    fun durantelAggiornamento() {
        // ColorOS, reinstallando con l'auto collegata: motivo 13, 0,7 s dopo l'ora dell'installazione.
        for (r in listOf(ApplicationExitInfo.REASON_OTHER, ApplicationExitInfo.REASON_UNKNOWN, ApplicationExitInfo.REASON_SIGNALED))
            assertNull("$r", CrashKind.ofExit(r, 9, inUse = true, updating = true))
        // Un errore vero resta un errore anche in quei secondi.
        assertEquals(CrashKind.JAVA, CrashKind.ofExit(ApplicationExitInfo.REASON_CRASH, 0, inUse = true, updating = true))
        assertEquals(CrashKind.NATIVE, CrashKind.ofExit(ApplicationExitInfo.REASON_SIGNALED, 11, inUse = true, updating = true))
        assertTrue(CrashKind.duringUpdate(1_000_700, 1_000_000)); assertTrue(CrashKind.duringUpdate(999_000, 1_000_000))
        assertFalse(CrashKind.duringUpdate(1_060_000, 1_000_000)); assertFalse(CrashKind.duringUpdate(900_000, 1_000_000))
        assertFalse(CrashKind.duringUpdate(5_000, 0))
    }

    @Test
    fun servizioChiusoDavvero() {
        val old = ShellCrash.Mark(10, "boot", "/data/app/x/base.apk")
        assertEquals(10, ShellCrash.Mark.read(old.write())!!.pid)
        assertNull(ShellCrash.Mark.read("rotto"))
        assertTrue(ShellCrash.abrupt(old, "boot", emptySet(), apkExists = true))
        assertFalse(ShellCrash.abrupt(old, "altro", emptySet(), apkExists = true))
        assertFalse(ShellCrash.abrupt(old, "boot", setOf(10), apkExists = true))
        assertFalse(ShellCrash.abrupt(old, "boot", emptySet(), apkExists = false))
    }

    // ---- file ----

    @Test
    fun quantiEPerQuantoTempo() {
        val s = CrashStore(folder.root)
        val now = 1_800_000_000_000
        repeat(30) { s.write(now - it, Proc.APP, CrashKind.JAVA, 1, "%08x".format(it), "testo $it") }
        s.prune(now)
        assertEquals(CrashStore.MAX_COUNT, s.list().size)
        assertEquals(now, s.list().first().at)
        s.prune(now + CrashStore.MAX_AGE_MS + 1)
        assertEquals(0, s.list().size)
    }

    @Test
    fun loStessoErroreNonScacciaGliAltri() {
        val s = CrashStore(folder.root)
        s.write(1, Proc.APP, CrashKind.ANR, 1, "aa", "blocco")
        repeat(25) { s.write(100L + it, Proc.APP, CrashKind.JAVA, it, "bb", "stesso") }
        s.prune(1000)
        assertEquals(CrashStore.MAX_SAME, s.list().count { it.signature == "bb" })
        assertEquals("blocco", s.list().last().file.readText())
    }

    @Test
    fun dimensioneECancellazione() {
        val s = CrashStore(folder.root)
        assertTrue(s.write(1, Proc.SERVICE, CrashKind.SYSTEM, 5, "0f", "x".repeat(100_000)).length() < CrashStore.MAX_CHARS + 50)
        folder.newFile("running.txt")
        s.delete("../../altro"); s.delete("running.txt")
        assertEquals(1, s.list().size)
        s.deleteAll()
        assertEquals(listOf("running.txt"), folder.root.list()!!.toList())
    }

    @Test
    fun statoEConsegnaDelServizio() {
        val r = Running.read(Running(42, true, "a\nb").write())!!
        assertEquals(Triple(42, true, "a\nb"), Triple(r.pid, r.inUse, r.context))
        assertNull(Running.read(""))
        val s = ServiceReport.read(ServiceReport(7, CrashKind.JAVA, 3, "ab", "x\ny").write())!!
        assertEquals("7 JAVA 3 ab x\ny", "${s.at} ${s.kind} ${s.pid} ${s.signature} ${s.body}")
        assertNull(ServiceReport.read("7 java 3 ../../x\ny"))
    }

    @Test
    fun lePreferenzeRestanoFuoriDalBackup() = assertFalse(CrashLog.PREFS.startsWith("openbox"))
}
