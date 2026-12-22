package io.github.linuxkernel44.optiq.editor

import io.github.linuxkernel44.optiq.editor.photo.Adjustments
import io.github.linuxkernel44.optiq.editor.photo.History
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdjustmentsTest {
    @Test
    fun rotationSwapsDimensions() {
        assertEquals(4000 to 3000, Adjustments().outputSize(4000, 3000))
        assertEquals(3000 to 4000, Adjustments().rotated().outputSize(4000, 3000))
        assertEquals(Adjustments(), Adjustments().rotated().rotated().rotated().rotated())
    }

    @Test
    fun rotatingAMirroredImageTurnsItTheSameWayOnScreen() {
        // Mirroring reverses the direction of the stored turns.
        assertEquals(3, Adjustments().flipped().rotated().quarterTurns)
    }

    @Test
    fun comparingKeepsFramingButDropsTone() {
        val edit = Adjustments(exposure = 40f, saturation = -20f, quarterTurns = 1, mirrored = true)
        assertEquals(Adjustments(quarterTurns = 1, mirrored = true), edit.geometryOnly())
    }

    @Test
    fun undoAndRedo() {
        val history = History(0)
        history.commit(1)
        history.commit(1)
        history.commit(2)
        assertEquals(1, history.undo())
        assertEquals(0, history.undo())
        assertFalse(history.canUndo)
        assertEquals(1, history.redo())
        history.commit(5)
        assertFalse(history.canRedo)
        assertTrue(history.canUndo)
    }
}
