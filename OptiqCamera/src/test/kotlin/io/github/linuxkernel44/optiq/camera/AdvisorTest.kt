package io.github.linuxkernel44.optiq.camera

import io.github.linuxkernel44.optiq.camera.ai.Advisor
import io.github.linuxkernel44.optiq.camera.ai.Possible
import io.github.linuxkernel44.optiq.camera.ai.Scene
import io.github.linuxkernel44.optiq.camera.engine.CaptureMode
import io.github.linuxkernel44.optiq.camera.engine.Lens
import io.github.linuxkernel44.optiq.camera.engine.ManualLimits
import io.github.linuxkernel44.optiq.camera.engine.Metered
import io.github.linuxkernel44.optiq.camera.engine.Setup
import io.github.linuxkernel44.optiq.camera.engine.VideoChoice
import io.github.linuxkernel44.optiq.camera.engine.VideoQuality
import io.github.linuxkernel44.optiq.camera.engine.ZoomChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvisorTest {

    private val phone = Possible(CaptureMode.PHOTO, front = false, hasTwo = true, hasWide = true, raw = true)

    @Test
    fun aSceneIsReadFromTheAnswer() {
        val scene = Advisor.scene("""{"subject":"a dog","scene":"animal","light":"backlit","moving":true,"tip":"Get down to its eye level."}""")!!
        assertEquals("animal", scene.scene)
        assertTrue(scene.moving)
        assertEquals("Get down to its eye level.", scene.tip)
        assertNull(Advisor.scene("nonsense"))
    }

    @Test
    fun suggestionsFollowTheSceneAndWhatThePhoneCanDo() {
        val sunset = Scene("sea", "sunset", "golden hour", moving = false, tip = "")
        val setup = Advisor.combine(Advisor.suggestions(sunset, phone))
        assertEquals(true, setup.raw)
        assertEquals(-0.7f, setup.stops)
        assertNull(Advisor.combine(Advisor.suggestions(sunset, phone.copy(raw = false))).raw)

        val portrait = Scene("a face", "portrait", "soft daylight", moving = false, tip = "")
        assertEquals(ZoomChoice.TWO, Advisor.combine(Advisor.suggestions(portrait, phone)).zoom)
        assertNull(Advisor.combine(Advisor.suggestions(portrait, phone.copy(front = true))).zoom)
    }

    @Test
    fun aFastShutterIsOnlySuggestedWithLight() {
        val running = Scene("a runner", "sport", "bright sun", moving = true, tip = "")
        assertEquals(2_000_000L, Advisor.combine(Advisor.suggestions(running, phone)).shutterNs)
        assertNull(Advisor.combine(Advisor.suggestions(running.copy(light = "low light"), phone)).shutterNs)
        assertNull(Advisor.combine(Advisor.suggestions(running, phone.copy(mode = CaptureMode.VIDEO))).shutterNs)
    }

    @Test
    fun aTwoTimesCropIsNotOfferedTogetherWithRaw() {
        val portrait = Scene("a face", "portrait", "low light", moving = false, tip = "")
        val setup = Advisor.combine(Advisor.suggestions(portrait, phone))
        assertEquals(ZoomChoice.TWO, setup.zoom)
        assertNull(setup.raw)
        assertEquals(true, Advisor.combine(Advisor.suggestions(portrait, phone.copy(hasTwo = false))).raw)
    }

    @Test
    fun aFastShutterKeepsTheBrightnessAsked() {
        val limits = ManualLimits(iso = 50..3200, shutterNs = 100_000L..1_000_000_000L)
        val wanted = 2_000_000L
        // Plenty of light: 1/100 s at ISO 100 becomes 1/500 s at ISO 500.
        assertEquals(500 to wanted, Setup.fasterExposure(Metered(100, 10_000_000), wanted, 0f, limits))
        assertEquals(1000 to wanted, Setup.fasterExposure(Metered(100, 10_000_000), wanted, 1f, limits))
        assertEquals(250 to wanted, Setup.fasterExposure(Metered(100, 10_000_000), wanted, -1f, limits))
        // Indoors the sensitivity runs out, so the shutter stays as long as the light needs.
        assertEquals(3200 to 16_000_000L, Setup.fasterExposure(Metered(1600, 32_000_000), wanted, 0f, limits))
        // Already at the highest sensitivity: nothing faster is possible.
        assertNull(Setup.fasterExposure(Metered(3200, 32_000_000), wanted, 0f, limits))
    }

    @Test
    fun aSpokenSetupKeepsOnlyKnownValues() {
        val spoken = Advisor.spoken(
            """{"changes":[{"set":"video","to":"slow motion"},{"set":"camera","to":"front"},{"set":"timer","to":"10 seconds"},{"set":"zoom","to":"100x"}],"reply":"Ready."}""",
        )
        assertEquals(CaptureMode.VIDEO, spoken.setup.mode)
        assertEquals(VideoChoice.SLOW, spoken.setup.video)
        assertEquals(true, spoken.setup.front)
        assertNull(spoken.setup.zoom)
        assertEquals(10, spoken.timerSeconds)
        assertEquals("Ready.", spoken.reply)
        assertTrue(!Advisor.spoken("""{"changes":[],"reply":"Hi."}""").changes)
    }

    @Test
    fun lensesAndVideoModesAreMatchedToWhatTheDeviceHas() {
        val lenses = listOf(Lens("0", 0.6f, 0.6f, false), Lens("0", 1f, 1f, false), Lens("0", 2f, 2f, false), Lens("0", 3.5f, 3.5f, false), Lens("1", 1f, 1f, true))
        assertEquals(0.6f, Setup.pickLens(lenses, front = false, ZoomChoice.WIDE)!!.ratio)
        assertEquals(3.5f, Setup.pickLens(lenses, front = false, ZoomChoice.TELE)!!.ratio)
        assertEquals("1", Setup.pickLens(lenses, front = true, ZoomChoice.WIDE)!!.cameraId)

        val qualities = listOf(VideoQuality(3840, 2160, 120, true), VideoQuality(1920, 1080, 120, true), VideoQuality(3840, 2160, 30), VideoQuality(1920, 1080, 30))
        assertEquals(2160, Setup.pickQuality(qualities, VideoChoice.SLOW)!!.height)
        assertEquals(30, Setup.pickQuality(qualities, VideoChoice.UHD)!!.fps)
        assertNull(Setup.pickQuality(listOf(VideoQuality(1920, 1080, 30)), VideoChoice.SLOW))
    }
}
