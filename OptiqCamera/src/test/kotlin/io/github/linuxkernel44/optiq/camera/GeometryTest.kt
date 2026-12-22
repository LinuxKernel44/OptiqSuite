package io.github.linuxkernel44.optiq.camera

import io.github.linuxkernel44.optiq.camera.engine.Geometry
import org.junit.Assert.assertEquals
import org.junit.Test

class GeometryTest {
    @Test
    fun orientationHoldsNearTheMidpoint() {
        assertEquals(0, Geometry.snapOrientation(50, 0))
        assertEquals(90, Geometry.snapOrientation(60, 0))
        assertEquals(90, Geometry.snapOrientation(40, 90))
        assertEquals(0, Geometry.snapOrientation(350, 0))
        assertEquals(0, Geometry.snapOrientation(20, 270))
    }

    @Test
    fun jpegRotationForBackAndFrontCameras() {
        // Back camera mounted at 90 degrees, phone upright then turned to landscape.
        assertEquals(90, Geometry.outputRotation(90, 0, front = false))
        assertEquals(0, Geometry.outputRotation(90, 270, front = false))
        assertEquals(180, Geometry.outputRotation(90, 90, front = false))
        // Front camera mounted at 270 degrees.
        assertEquals(270, Geometry.outputRotation(270, 0, front = true))
        assertEquals(180, Geometry.outputRotation(270, 90, front = true))
    }

    @Test
    fun tapMapsIntoSensorCoordinates() {
        // Portrait: the sensor is rotated 90 degrees, so the top left of the view is the sensor's bottom left.
        assertEquals(0f to 1f, Geometry.viewToSensor(0f, 0f, 90, mirrored = false))
        assertEquals(0f to 0f, Geometry.viewToSensor(0f, 0f, 0, mirrored = false))
        assertEquals(1f to 1f, Geometry.viewToSensor(0f, 0f, 180, mirrored = false))
        assertEquals(1f to 0f, Geometry.viewToSensor(0f, 0f, 270, mirrored = false))
        assertEquals(1f to 0f, Geometry.viewToSensor(0f, 0f, 0, mirrored = true))
    }

    @Test
    fun zoomLabels() {
        assertEquals("1×", Geometry.zoomLabel(1.0f))
        assertEquals("0.6×", Geometry.zoomLabel(0.6f))
        assertEquals("3.5×", Geometry.zoomLabel(3.46f))
    }
}
