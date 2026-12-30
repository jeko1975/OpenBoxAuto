package dev.openboxauto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Un JobService che manca dal manifest si compila lo stesso, ma `JobScheduler.schedule` lancia un'eccezione. */
class ManifestJobsTest {
    private val src = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }

    @Test fun `ogni JobService e' dichiarato nel manifest col suo permesso`() {
        val jobs = File(src, "java").walk().filter { it.extension == "kt" }.flatMap { f ->
            val text = f.readText()
            val pkg = Regex("""^package (\S+)""", RegexOption.MULTILINE).find(text)!!.groupValues[1]
            Regex("""class (\w+)[^\n{]*: JobService\(\)""").findAll(text).map { "$pkg.${it.groupValues[1]}" }
        }.toSet()
        assertTrue("$jobs", "dev.openboxauto.AutoBackupJob" in jobs)

        val manifest = File(src, "AndroidManifest.xml").readText()
        val declared = Regex("""<service\s[^>]*>""").findAll(manifest).map { it.value }
            .filter { "android.permission.BIND_JOB_SERVICE" in it }
            .map { Regex("""android:name="([^"]+)"""").find(it)!!.groupValues[1] }
            .map { if (it.startsWith(".")) "dev.openboxauto$it" else it }.toSet()
        assertEquals(emptySet<String>(), jobs - declared)
        assertTrue("setPersisted", "android.permission.RECEIVE_BOOT_COMPLETED" in manifest)
    }

    /** Chi riceve un broadcast ha 10 secondi: accoppiare e avviare il servizio ne prende di piu' (ANR del 30/12/2026). */
    @Test fun `l'accoppiamento non trattiene il broadcast`() {
        val adb = File(src, "java/dev/openboxauto/adb").listFiles()!!.filter { "goAsync()" in it.readText() }
        assertEquals(emptyList<File>(), adb)
    }
}
