package io.github.linuxkernel44.optiq.editor

import io.github.linuxkernel44.optiq.editor.photo.Adjustments
import io.github.linuxkernel44.optiq.editor.photo.ColorBand
import io.github.linuxkernel44.optiq.editor.photo.CubeLut
import io.github.linuxkernel44.optiq.editor.photo.Curve
import io.github.linuxkernel44.optiq.editor.photo.CurvePoint
import io.github.linuxkernel44.optiq.editor.photo.Curves
import io.github.linuxkernel44.optiq.editor.photo.Grade
import io.github.linuxkernel44.optiq.editor.photo.Hsl
import io.github.linuxkernel44.optiq.editor.photo.Scope
import io.github.linuxkernel44.optiq.editor.photo.Scopes
import io.github.linuxkernel44.optiq.editor.photo.Wheel
import io.github.linuxkernel44.optiq.editor.photo.XmpPreset
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorToolsTest {

    @Test
    fun theIdentityCurveChangesNothing() {
        val samples = Curve.sample(Curve.IDENTITY, 256)
        samples.forEachIndexed { i, value -> assertEquals(i / 255f, value, 0.001f) }
    }

    @Test
    fun aRisingCurveNeverGoesBackDown() {
        val points = listOf(CurvePoint(0f, 0f), CurvePoint(0.2f, 0.7f), CurvePoint(0.25f, 0.72f), CurvePoint(1f, 1f))
        val samples = Curve.sample(points, 512)
        for (i in 1 until samples.size) assertTrue("dip at $i", samples[i] >= samples[i - 1] - 1e-5f)
        assertEquals(0.7f, samples[(0.2f * 511).toInt()], 0.02f)
    }

    @Test
    fun draggingAwayFromAPointAddsOneAndTheEndsStayPut() {
        val (added, index) = Curve.grab(Curve.IDENTITY, CurvePoint(0.5f, 0.8f), reach = 0.05f)
        assertEquals(1, index)
        assertEquals(3, added.size)
        val moved = Curve.move(added, 0, CurvePoint(0.4f, 0.2f))
        assertEquals(CurvePoint(0f, 0.2f), moved.first())
        // A point cannot pass its neighbors.
        assertTrue(Curve.move(added, 1, CurvePoint(5f, 0.5f))[1].x < 1f)
    }

    @Test
    fun readsACubeLut() {
        val text = "TITLE \"swap\"\n# red and blue swapped\nLUT_3D_SIZE 2\n" +
            "0 0 0\n0 0 1\n0 1 0\n0 1 1\n1 0 0\n1 0 1\n1 1 0\n1 1 1\n"
        val lut = CubeLut.parse(text.lineSequence())
        assertEquals(2, lut.size)
        // The second entry is pure red in, pure blue out.
        assertArrayEquals(floatArrayOf(0f, 0f, 1f), lut.data.copyOfRange(3, 6), 0f)
    }

    @Test
    fun refusesBrokenLuts() {
        for (text in listOf("LUT_1D_SIZE 4\n0 0 0", "LUT_3D_SIZE 2\n0 0 0", "LUT_3D_SIZE 500", "hello", "LUT_3D_SIZE 2\n" + "0 0 0\n".repeat(9))) {
            assertThrows(IllegalArgumentException::class.java) { CubeLut.parse(text.lineSequence()) }
        }
    }

    @Test
    fun aPresetSurvivesSavingAndLoading() {
        val original = Adjustments(
            exposure = 25f, contrast = -10f, highlights = 5f, shadows = 30f, temperature = -20f, tint = 8f, saturation = 12f, vignette = 40f,
            curves = Curves(master = listOf(CurvePoint(0f, 0f), CurvePoint(0.2f, 0.4f), CurvePoint(1f, 1f))),
            mixer = List(ColorBand.entries.size) { if (it == ColorBand.BLUE.ordinal) Hsl(10f, -20f, 30f) else Hsl() },
            grade = Grade(shadows = Wheel(220f, 35f, -5f), highlights = Wheel(40f, 20f, 10f)),
        )
        val loaded = XmpPreset.apply(XmpPreset.write(original, "My <look> & more").toByteArray(), Adjustments()).adjustments
        assertEquals(original.copy(curves = loaded.curves), loaded)
        assertEquals(0.2f, loaded.curves.master[1].x, 0.01f)
        assertEquals(0.4f, loaded.curves.master[1].y, 0.01f)
    }

    @Test
    fun readsLightroomSettingsAndReportsTheRest() {
        val xmp = """<x:xmpmeta xmlns:x="adobe:ns:meta/">
            <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
             <rdf:Description xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/"
               crs:Exposure2012="+0.50" crs:Clarity2012="+25" crs:Dehaze="0" crs:PostCropVignetteAmount="-30"/>
            </rdf:RDF></x:xmpmeta>"""
        val result = XmpPreset.apply(xmp.toByteArray(), Adjustments(contrast = 15f))
        assertEquals(25f, result.adjustments.exposure, 0.001f)
        assertEquals(30f, result.adjustments.vignette, 0.001f)
        // Settings the preset does not mention are left as they were.
        assertEquals(15f, result.adjustments.contrast, 0f)
        assertEquals(listOf("Clarity2012"), result.ignored)
    }

    @Test
    fun refusesFilesThatAreNotPresets() {
        val entity = "<!DOCTYPE x [<!ENTITY a \"b\">]><x>&a;</x>"
        for (text in listOf("not xml", "<a/>", entity)) {
            assertThrows(IllegalArgumentException::class.java) { XmpPreset.apply(text.toByteArray(), Adjustments()) }
        }
    }

    @Test
    fun anEvenSpreadOfLevelsGivesAFlatHistogram() {
        // Each of the 256 levels once: no column may stand out although there are fewer columns.
        val ramp = IntArray(256) { 0xFF000000.toInt() or (it * 0x010101) }
        val histogram = Scopes.draw(Scope.HISTOGRAM, ramp, 16, 16)
        val heights = (1 until Scopes.WIDTH - 1).map { x ->
            (0 until Scopes.HEIGHT).count { y -> histogram[y * Scopes.WIDTH + x] shr 16 and 0xFF == 0xE0 }
        }
        assertTrue("uneven: ${heights.min()} to ${heights.max()}", heights.max() - heights.min() <= 1)
    }

    @Test
    fun scopesShowWhereThePixelsAre() {
        val red = IntArray(64 * 64) { 0xFFFF0000.toInt() }
        val histogram = Scopes.draw(Scope.HISTOGRAM, red, 64, 64)
        // Red piles up at the right end, green and blue at the left.
        val bottom = (Scopes.HEIGHT - 1) * Scopes.WIDTH
        assertEquals(0xE0, histogram[bottom + Scopes.WIDTH - 1] shr 16 and 0xFF)
        assertEquals(0xE0, histogram[bottom] and 0xFF)
        val vectorscope = Scopes.draw(Scope.VECTORSCOPE, red, 64, 64)
        val lit = vectorscope.indices.filter { vectorscope[it] shr 16 and 0xFF > 200 }
        assertTrue("red is plotted above the center", lit.any { it / Scopes.WIDTH < Scopes.HEIGHT / 4 })
        assertEquals(Scopes.WIDTH * Scopes.HEIGHT, Scopes.draw(Scope.WAVEFORM, red, 64, 64).size)
    }
}
