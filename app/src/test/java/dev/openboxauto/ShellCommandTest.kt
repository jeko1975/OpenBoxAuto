package dev.openboxauto

import dev.openboxauto.service.ShellMain
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellCommandTest {

    private val command = ShellMain.command("/data/app/base.apk")
    private val awaited = Regex(Regex("""grep -q (\S+) /proc""").find(command)!!.groupValues[1])

    /** L'attesa finisce solo a processo partito: sh e setsid hanno il nome fra gli argomenti, non all'inizio. */
    @Test fun aspettaIlProcessoVero() {
        assertFalse(awaited.containsMatchIn("/system/bin/sh -c $command"))
        assertFalse(awaited.containsMatchIn(command.substringAfter(' ').substringBefore(" <")))
        assertTrue(awaited.containsMatchIn(ShellMain.PROCESS_NAME))
    }

    /** Il comando per il PC sta fra apici singoli. */
    @Test fun nienteVirgolette() = assertFalse('\'' in command || '"' in command)
}
