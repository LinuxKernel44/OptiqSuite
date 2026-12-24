package io.github.linuxkernel44.optiq.editor

import io.github.linuxkernel44.optiq.editor.photo.Adjustments
import io.github.linuxkernel44.optiq.editor.photo.CurvePoint
import io.github.linuxkernel44.optiq.editor.photo.Curves
import io.github.linuxkernel44.optiq.editor.photo.EditCodec
import io.github.linuxkernel44.optiq.editor.photo.Grade
import io.github.linuxkernel44.optiq.editor.photo.History
import io.github.linuxkernel44.optiq.editor.photo.Hsl
import io.github.linuxkernel44.optiq.editor.photo.Wheel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class EditsTest {

    @Test
    fun everySettingSurvivesBeingKept() {
        val edit = Adjustments(
            exposure = 12.5f,
            contrast = -3f,
            highlights = 4f,
            shadows = 5f,
            temperature = 6f,
            tint = 7f,
            saturation = -100f,
            vignette = 9f,
            curves = Curves(
                master = listOf(CurvePoint(0f, 0.1f), CurvePoint(0.5f, 0.6f), CurvePoint(1f, 1f)),
                red = listOf(CurvePoint(0f, 0f), CurvePoint(1f, 0.8f)),
            ),
            mixer = Adjustments().mixer.mapIndexed { i, band -> if (i == 3) Hsl(1f, 2f, 3f) else band },
            grade = Grade(shadows = Wheel(200f, 30f, -4f), highlights = Wheel(40f, 10f, 2f)),
            lut = "Film = 2, warm.cube",
            lutAmount = 60f,
            quarterTurns = 3,
            mirrored = true,
        )
        assertEquals(edit, EditCodec.decode(EditCodec.encode(edit)))
    }

    @Test
    fun aDamagedEditIsIgnored() {
        assertNull(EditCodec.decode("exposure=much"))
        assertEquals(Adjustments(), EditCodec.decode("something new=1"))
    }

    @Test
    fun aRefinementIsUndoneWithWhatItRefines() {
        val history = History(0)
        history.commit(1)
        history.amend(2)
        assertEquals(0, history.undo())
        assertFalse(history.canUndo)
    }
}
