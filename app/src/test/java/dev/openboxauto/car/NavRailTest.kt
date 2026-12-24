package dev.openboxauto.car

import dev.openboxauto.trForTests
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class NavRailTest {

    @Before fun testi() { trForTests = { id, _ -> "$id" } }
    @After fun via() { trForTests = null }

    private class State(override val otherIsApps: Boolean, override val isSplit: Boolean, override val editState: Boolean?) : NavRail.Actions {
        override val ratio = 0.5f
        override fun home() = Unit
        override fun other() = Unit
        override fun back() = Unit
        override fun toggleSplit() = Unit
        override fun voice() = Unit
        override fun edit() = Unit
        override fun nextRatio() = Unit
    }

    private val states = listOf(true, false).flatMap { apps -> listOf(true, false).flatMap { split ->
        listOf(null, false, true).map { State(apps, split, it) } } }

    /** Il dock ha sempre gli stessi pulsanti nello stesso ordine: cosi' la colonna non si muove. */
    @Test fun ilDockNonCambiaMisura() {
        val fixed = listOf("home", "other", "back", "split", "ratio", "voice", "edit", "pin")
        for (s in states) assertEquals(fixed, NavRail.commands(s, dock = true).map { it.id })
    }

    /** Quelli che non servono restano al loro posto, spenti. */
    @Test fun ilDockSpegneQuelloCheNonServe() {
        for (s in states) {
            val off = NavRail.commands(s, dock = true).filterNot { it.on }.map { it.id }
            assertEquals(listOfNotNull("ratio".takeIf { !s.isSplit }, "edit".takeIf { s.editState == null }), off)
        }
    }

    /** La linguetta si apre e si chiude: mostra solo quello che serve. */
    @Test fun laLinguettaMostraSoloQuelloCheServe() {
        for (s in states) {
            val items = NavRail.commands(s, dock = false)
            assertEquals(true, items.all { it.on })
            assertEquals(s.isSplit, items.any { it.id == "ratio" })
            assertEquals(s.editState != null, items.any { it.id == "edit" })
        }
    }
}
