package io.github.linuxkernel44.optiq.camera

import io.github.linuxkernel44.optiq.camera.engine.VideoQuality
import io.github.linuxkernel44.optiq.camera.engine.decodeVideoQuality
import io.github.linuxkernel44.optiq.camera.engine.encode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SetupMemoryTest {

    @Test
    fun aVideoQualityIsKept() {
        val quality = VideoQuality(3840, 2160, 120, highSpeed = true)
        assertEquals(quality, decodeVideoQuality(quality.encode()))
    }

    @Test
    fun anythingElseIsIgnored() {
        assertNull(decodeVideoQuality(null))
        assertNull(decodeVideoQuality("4K"))
        assertNull(decodeVideoQuality("a,b,c,d"))
    }
}
