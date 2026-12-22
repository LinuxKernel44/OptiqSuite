package io.github.linuxkernel44.optiq.editor

import io.github.linuxkernel44.optiq.editor.photo.Adjustments
import io.github.linuxkernel44.optiq.editor.photo.AiEdit
import io.github.linuxkernel44.optiq.editor.photo.AiSlider
import io.github.linuxkernel44.optiq.editor.photo.AutoAdjust
import io.github.linuxkernel44.optiq.editor.photo.Mood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AiTest {

    private fun picture(red: Int, green: Int, blue: Int, spread: Int): IntArray {
        val random = Random(1)
        return IntArray(4096) {
            val noise = random.nextInt(-spread, spread + 1)
            fun channel(value: Int) = (value + noise).coerceIn(0, 255)
            (0xFF shl 24) or (channel(red) shl 16) or (channel(green) shl 8) or channel(blue)
        }
    }

    @Test
    fun aDarkPictureIsBrightenedAndABrightOneDarkened() {
        assertTrue(AutoAdjust.measure(picture(40, 40, 40, 30)).exposure > 20)
        assertTrue(AutoAdjust.measure(picture(215, 215, 215, 30)).exposure < -15)
        assertEquals(0f, AutoAdjust.measure(picture(115, 115, 115, 90)).exposure)
    }

    @Test
    fun aNightStaysDark() {
        val night = picture(30, 30, 30, 25)
        assertTrue(AutoAdjust.measure(night, Mood.NIGHT).exposure < AutoAdjust.measure(night).exposure / 2)
    }

    @Test
    fun aColorCastIsCorrectedTowardsNeutral() {
        val blue = AutoAdjust.measure(picture(100, 115, 135, 40))
        assertTrue("$blue", blue.temperature > 10)
        val green = AutoAdjust.measure(picture(105, 135, 105, 40))
        assertTrue("$green", green.tint > 10)
        // The warmth of a sunset is mostly left in place.
        val warm = picture(140, 118, 100, 40)
        assertTrue(AutoAdjust.measure(warm, Mood.WARM_LIGHT).temperature > AutoAdjust.measure(warm).temperature)
    }

    @Test
    fun aFlatPictureGainsContrastAndGrayStaysGray() {
        val flat = AutoAdjust.measure(picture(118, 118, 118, 20))
        assertTrue(flat.contrast > 10)
        assertEquals(0f, flat.saturation)
        assertEquals(0f, flat.temperature)
    }

    @Test
    fun movesAddToWhatIsThereAndStayInRange() {
        val answer = AiEdit.parse("""{"moves":[{"slider":"temperature","amount":2},{"slider":"exposure","amount":-1},{"slider":"exposure","amount":3}],"reply":"Warmer."}""")
        val edited = answer.applyTo(Adjustments(temperature = 90f, exposure = 5f))
        assertEquals(100f, edited.temperature)
        assertEquals(-7f, edited.exposure)
        assertEquals("Warmer.", answer.reply)
    }

    @Test
    fun blackAndWhiteRemovesAllColorAndAVignetteStopsAtNone() {
        assertEquals(-100f, AiSlider.SATURATION.move(Adjustments(saturation = 30f), -3).saturation)
        assertEquals(0f, AiSlider.VIGNETTE.move(Adjustments(vignette = 25f), -2).vignette)
        assertEquals(0f, AiSlider.VIGNETTE.move(Adjustments(), -2).vignette)
    }

    @Test
    fun anAnswerCutShortKeepsItsWholeMoves() {
        val answer = AiEdit.parse("""{"moves":[{"slider":"contrast","amount":2},{"slider":"sha""")
        assertEquals(listOf(AiSlider.CONTRAST), answer.moves.map { it.slider })
        assertEquals("", answer.reply)
        assertEquals("night", AiEdit.scene("""{"scene":"night"}"""))
    }
}
