package io.github.linuxkernel44.optiq.camera

import io.github.linuxkernel44.optiq.camera.engine.ColorScience
import io.github.linuxkernel44.optiq.camera.engine.Exposure
import io.github.linuxkernel44.optiq.camera.engine.FrameAnalysis
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualControlsTest {
    /** XYZ to linear sRGB: a "camera" for which daylight is already neutral. */
    private val srgb = doubleArrayOf(3.2406, -1.5372, -0.4986, -0.9689, 1.8758, 0.0415, 0.0557, -0.2040, 1.0570)

    @Test
    fun daylightNeedsNoCorrectionOnADaylightSensor() {
        val gains = ColorScience.whiteBalanceGains(6504, srgb, 6504, null, 6504)
        assertArrayEquals(floatArrayOf(1f, 1f, 1f), gains, 0.05f)
    }

    @Test
    fun warmLightIsCorrectedByBoostingBlue() {
        val (red, green, blue) = ColorScience.whiteBalanceGains(2856, srgb, 6504, null, 6504).toList()
        assertEquals(1f, red, 0.001f)
        assertTrue("green $green", green > 1.2f)
        assertTrue("blue $blue", blue > 2.5f)
    }

    @Test
    fun coolLightIsCorrectedByBoostingRed() {
        val (red, _, blue) = ColorScience.whiteBalanceGains(10_000, srgb, 6504, null, 6504).toList()
        assertEquals(1f, blue, 0.001f)
        assertTrue("red $red", red > 1.15f)
    }

    @Test
    fun chromaticityMatchesKnownIlluminants() {
        assertEquals(0.3127, ColorScience.chromaticity(6504).first, 0.001)
        assertEquals(0.4476, ColorScience.chromaticity(2856).first, 0.001)
    }

    @Test
    fun shutterSpeedsReadLikeACamera() {
        assertEquals("1/125", Exposure.shutterLabel(8_000_000))
        assertEquals("1/4", Exposure.shutterLabel(250_000_000))
        assertEquals("0.5s", Exposure.shutterLabel(500_000_000))
        assertEquals("2s", Exposure.shutterLabel(2_000_000_000))
    }

    @Test
    fun dialsStayInsideTheCameraLimits() {
        val iso = Exposure.isoStops(100..6400)
        assertEquals(100, iso.first())
        assertEquals(6400, iso.last())
        val shutter = Exposure.shutterStops(85_034L..30_000_000_000L)
        assertTrue(shutter.first() >= 85_034L)
        assertEquals(30_000_000_000L, shutter.last())
        assertEquals(8_000_000L, shutter[Exposure.nearest(shutter, 8_200_000L)])
    }

    @Test
    fun zebrasMarkClippingAndPeakingMarksEdges() {
        // Left half black, right half white.
        val width = 8
        val height = 4
        val pixels = IntArray(width * height) { if (it % width < 4) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        val histogram = IntArray(FrameAnalysis.BINS)
        val mask = IntArray(pixels.size)

        FrameAnalysis.analyze(pixels, width, height, zebras = true, peaking = false, histogram, mask)
        assertEquals(16, histogram.first())
        assertEquals(16, histogram.last())
        assertEquals(0, mask[width + 1])
        assertTrue(mask[width + 6] != 0)

        FrameAnalysis.analyze(pixels, width, height, zebras = false, peaking = true, histogram, mask)
        assertTrue(mask[width + 3] != 0)
        assertTrue(mask[width + 4] != 0)
        assertEquals(0, mask[width + 1])
        assertEquals(0, mask[width + 6])
    }
}
