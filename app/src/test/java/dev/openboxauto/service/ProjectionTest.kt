package dev.openboxauto.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProjectionTest {

    private val eleven = """
        isEnabled=true isSecure=false layerStack=1080 layerStackInternal=false
        bounds=[0 0 5103 3150] viewport=[0 0 5103 3150] sourceClip=[0 0 5103 3150] destinationClip=[0 0 3159 3150] needsFiltering=false
        isEnabled=true isSecure=false layerStack=1076 layerStackInternal=false
        bounds=[0 0 1785 1050] destinationClip=[0 0 1785 1050] needsFiltering=false
    """.trimIndent()

    @Test fun `Android 11 - area vecchia e area giusta`() {
        assertEquals(true, Projection.stale(eleven.lineSequence(), 1080, 5103, 3150))
        assertEquals(false, Projection.stale(eleven.lineSequence(), 1080, 3159, 3150))
        assertEquals(false, Projection.stale(eleven.lineSequence(), 1076, 1785, 1050))
        assertNull(Projection.stale(eleven.lineSequence(), 108, 1785, 1050))
    }

    @Test fun `Android 12 e successivi`() {
        val s = """
            layerFilter={layerStack=7 toInternalDisplay=false skipScreenshot=false }
            layerStackSpace=ProjectionSpace{bounds=Rect(0, 0, 900, 400), content=Rect(0, 0, 900, 400), orientation=ROTATION_0}
            orientedDisplaySpace=ProjectionSpace{bounds=Rect(0, 0, 900, 400), content=Rect(0, 0, 900, 400), orientation=ROTATION_0}
            displaySpace=ProjectionSpace{bounds=Rect(0, 0, 900, 400), content=Rect(0, 0, 500, 400), orientation=ROTATION_0}
        """.trimIndent()
        assertEquals(true, Projection.stale(s.lineSequence(), 7, 900, 400))
        assertEquals(false, Projection.stale(s.lineSequence(), 7, 500, 400))
    }

    @Test fun `app ruotata, con le bande ai lati`() {
        val s = "layerStack=7\ndestinationClip=[300 0 500 400]"
        assertEquals(false, Projection.stale(s.lineSequence(), 7, 800, 400))
    }
}
