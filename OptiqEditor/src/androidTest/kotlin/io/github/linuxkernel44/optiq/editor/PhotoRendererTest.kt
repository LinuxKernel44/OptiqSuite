package io.github.linuxkernel44.optiq.editor

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Half
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.linuxkernel44.optiq.editor.photo.Adjustments
import io.github.linuxkernel44.optiq.editor.photo.ColorBand
import io.github.linuxkernel44.optiq.editor.photo.CubeLut
import io.github.linuxkernel44.optiq.editor.photo.CurvePoint
import io.github.linuxkernel44.optiq.editor.photo.Curves
import io.github.linuxkernel44.optiq.editor.photo.Grade
import io.github.linuxkernel44.optiq.editor.photo.Hsl
import io.github.linuxkernel44.optiq.editor.photo.PhotoRenderer
import io.github.linuxkernel44.optiq.editor.photo.Wheel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Runs the real shader on the device's GPU. */
@RunWith(AndroidJUnit4::class)
class PhotoRendererTest {

    private val renderer = PhotoRenderer()

    @After
    fun tearDown() = renderer.release()

    /** Four distinct corners, so that any rotation or flip can be told apart. */
    private fun corners(width: Int = 64, height: Int = 32): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        for (y in 0 until height) for (x in 0 until width) {
            val color = when {
                x < width / 2 && y < height / 2 -> Color.rgb(200, 40, 40)
                y < height / 2 -> Color.rgb(40, 200, 40)
                x < width / 2 -> Color.rgb(40, 40, 200)
                else -> Color.rgb(128, 128, 128)
            }
            bitmap.setPixel(x, y, color)
        }
        return bitmap
    }

    private fun assertColor(expected: Int, actual: Int, tolerance: Int = 2) {
        val close = abs(Color.red(expected) - Color.red(actual)) <= tolerance &&
            abs(Color.green(expected) - Color.green(actual)) <= tolerance &&
            abs(Color.blue(expected) - Color.blue(actual)) <= tolerance
        assertTrue("expected ${Integer.toHexString(expected)}, got ${Integer.toHexString(actual)}", close)
    }

    @Test
    fun noAdjustmentLeavesPixelsUnchanged() {
        val source = corners()
        renderer.setSource(source)
        val result = renderer.render(Adjustments())
        for (y in listOf(4, 27)) for (x in listOf(4, 59)) assertColor(source.getPixel(x, y), result.getPixel(x, y), 1)
    }

    @Test
    fun rotationAndMirrorMoveTheCorners() {
        val source = corners()
        renderer.setSource(source)
        val topLeft = source.getPixel(4, 4)
        val turned = renderer.render(Adjustments().rotated())
        assertEquals(32, turned.width)
        assertEquals(64, turned.height)
        assertColor(topLeft, turned.getPixel(27, 4))
        assertColor(topLeft, renderer.render(Adjustments().flipped()).getPixel(59, 4))
        // Mirrored first, then rotated clockwise on screen.
        assertColor(topLeft, renderer.render(Adjustments().flipped().rotated()).getPixel(27, 59))
    }

    @Test
    fun exposureContrastAndSaturationActAsNamed() {
        renderer.setSource(corners())
        val gray = renderer.render(Adjustments(exposure = 50f)).getPixel(59, 27)
        // One stop up from sRGB 128 is about 176.
        assertColor(Color.rgb(176, 176, 176), gray, 3)
        val mono = renderer.render(Adjustments(saturation = -100f)).getPixel(4, 4)
        assertEquals(Color.red(mono), Color.green(mono))
        assertEquals(Color.green(mono), Color.blue(mono))
        val warm = renderer.render(Adjustments(temperature = 100f)).getPixel(59, 27)
        // Linear gains of 1.3 and 0.7 on mid gray.
        assertColor(Color.rgb(145, 128, 108), warm, 3)
    }

    @Test
    fun tiledRenderingMatchesASinglePass() {
        val source = corners(300, 200)
        val edit = Adjustments(exposure = 10f, vignette = 80f, quarterTurns = 1)
        renderer.setSource(source)
        val whole = renderer.render(edit)
        val tiled = PhotoRenderer(tileSize = 64)
        try {
            tiled.setSource(source)
            val pieces = tiled.render(edit)
            for (y in 0 until whole.height step 7) for (x in 0 until whole.width step 7) {
                assertColor(whole.getPixel(x, y), pieces.getPixel(x, y), 1)
            }
        } finally {
            tiled.release()
        }
    }

    @Test
    fun curvesAreAppliedPerChannel() {
        renderer.setSource(corners())
        val half = listOf(CurvePoint(0f, 0f), CurvePoint(1f, 0.5f))
        val result = renderer.render(Adjustments(curves = Curves(red = half))).getPixel(59, 27)
        assertColor(Color.rgb(64, 128, 128), result)
        val inverted = Curves(master = listOf(CurvePoint(0f, 1f), CurvePoint(1f, 0f)))
        assertColor(Color.rgb(127, 127, 127), renderer.render(Adjustments(curves = inverted)).getPixel(59, 27))
    }

    @Test
    fun theMixerOnlyTouchesItsOwnColors() {
        val source = corners()
        renderer.setSource(source)
        val mixer = List(ColorBand.entries.size) { if (it == ColorBand.RED.ordinal) Hsl(saturation = -100f) else Hsl() }
        val result = renderer.render(Adjustments(mixer = mixer))
        val red = result.getPixel(4, 4)
        assertTrue("red turned gray", abs(Color.red(red) - Color.green(red)) <= 2)
        assertColor(source.getPixel(59, 4), result.getPixel(59, 4))
        assertColor(source.getPixel(4, 27), result.getPixel(4, 27))
        assertColor(source.getPixel(59, 27), result.getPixel(59, 27))
    }

    @Test
    fun aShadowWheelTintsDarkTonesMoreThanBrightOnes() {
        val bitmap = Bitmap.createBitmap(2, 1, Bitmap.Config.ARGB_8888)
        bitmap.setPixel(0, 0, Color.rgb(40, 40, 40))
        bitmap.setPixel(1, 0, Color.rgb(230, 230, 230))
        renderer.setSource(bitmap)
        val result = renderer.render(Adjustments(grade = Grade(shadows = Wheel(hue = 240f, amount = 100f))))
        val dark = result.getPixel(0, 0)
        val bright = result.getPixel(1, 0)
        assertTrue("shadows turned blue", Color.blue(dark) - Color.red(dark) > 40)
        assertTrue("highlights barely moved", Color.blue(bright) - Color.red(bright) < 8)
    }

    @Test
    fun aLookupTableIsMixedInByItsAmount() {
        renderer.setSource(corners())
        // Swaps red and blue.
        val lut = CubeLut.parse("LUT_3D_SIZE 2\n0 0 0\n0 0 1\n0 1 0\n0 1 1\n1 0 0\n1 0 1\n1 1 0\n1 1 1\n".lineSequence())
        val full = renderer.render(Adjustments(lut = "swap"), lut = lut)
        assertColor(Color.rgb(40, 40, 200), full.getPixel(4, 4))
        assertColor(Color.rgb(200, 40, 40), full.getPixel(4, 27))
        val half = renderer.render(Adjustments(lut = "swap", lutAmount = 50f), lut = lut)
        assertColor(Color.rgb(120, 40, 120), half.getPixel(4, 4))
    }

    @Test
    fun aLinearSourceIsEncodedForTheScreen() {
        val pixels = ByteBuffer.allocateDirect(4 * 8).order(ByteOrder.nativeOrder())
        // Linear 0.2140 is mid gray (128) once encoded; the second pixel is pure green.
        for (value in floatArrayOf(0.214f, 0.214f, 0.214f, 1f, 0f, 1f, 0f, 1f)) pixels.putShort(Half.toHalf(value))
        pixels.rewind()
        renderer.setLinearSource(pixels, 2, 1)
        val result = renderer.render(Adjustments())
        assertColor(Color.rgb(128, 128, 128), result.getPixel(0, 0))
        assertColor(Color.rgb(0, 255, 0), result.getPixel(1, 0))
    }
}
