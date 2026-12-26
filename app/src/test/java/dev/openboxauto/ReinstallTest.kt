package dev.openboxauto

import dev.openboxauto.service.Reinstall
import dev.openboxauto.service.ShellMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReinstallTest {

    private val lines = Reinstall.script("dev.openboxauto").lines()

    @Test fun maiDisinstallare() = assertFalse(lines.any { "uninstall" in it || "pm clear" in it || Regex("""\brm\b""").containsMatchIn(it) })

    @Test fun installaSopraConLaProvenienza() =
        assertEquals("out=\$(pm install -r -i com.android.vending \"\$apk\" 2>&1)", lines.single { "pm install" in it })

    /** Dopo l'installazione l'APK ha un altro percorso: il servizio riparte da quello. */
    @Test fun ilServizioRiparteDallApkNuovo() {
        val install = lines.indexOfFirst { "pm install" in it }
        val find = lines.withIndex().filter { it.value.startsWith("apk=\$(pm path dev.openboxauto ") }.map { it.index }
        val start = lines.indexOfFirst { ShellMain.PROCESS_NAME in it }
        assertEquals(2, find.size)
        assertTrue(find[0] < install && install < find[1] && find[1] < start)
        assertTrue(lines[start].startsWith("CLASSPATH=\"\$apk\" setsid "))
    }

    /** Se scrivesse dopo l'installazione, senza piu' nessuno che legge, si chiuderebbe prima di riavviare tutto. */
    @Test fun dopoLInstallazioneNonScrive() {
        val done = lines.indexOfFirst { it.startsWith("case ") }
        assertFalse(lines.drop(done + 1).any { "echo" in it })
        assertTrue(lines.last().endsWith(">/dev/null 2>&1"))
    }
}
