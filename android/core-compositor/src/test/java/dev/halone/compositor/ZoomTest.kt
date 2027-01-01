package dev.halone.compositor

import dev.halone.glasses.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test

class ZoomTest {

    private fun forward() = Vec3(0f, 0f, -1f)

    @Test
    fun `zooming a window scales the angle it subtends`() {
        val scene = Scene()
        val panel = scene.add(panel("a"))
        val before = panel.pose.widthMetres

        assertEquals(true, scene.setZoom(panel, 2f))

        assertEquals(before * 2f, panel.pose.widthMetres, 1e-4f)
        assertEquals(2f, panel.zoom, 1e-4f)
    }

    @Test
    fun `zoom is clamped at both ends`() {
        val scene = Scene()
        val panel = scene.add(panel("a"))

        scene.setZoom(panel, 10f)
        assertEquals(PanelScene.MAX_ZOOM, panel.zoom, 1e-4f)

        scene.setZoom(panel, 0.01f)
        assertEquals(PanelScene.MIN_ZOOM, panel.zoom, 1e-4f)
    }

    @Test
    fun `a zoomed window is still hit through its centre`() {
        val scene = Scene()
        val panel = scene.add(panel("a"))
        scene.setZoom(panel, 2f)

        val hit = scene.hitTest(forward())

        assertNotNull(hit)
        assertEquals(640f, hit!!.hit.x, 1f)
        assertEquals(400f, hit.hit.y, 1f)
    }

    @Test
    fun `overlays are not windows and do not zoom`() {
        val scene = Scene()
        val dock = panel("dock")
        scene.setOverlays(dock, null)

        assertFalse(scene.setZoom(dock, 2f))
    }

    /**
     * A grab freezes the layout, and the hand holding it owns the pointer.
     * Worn: pinching while a window was held by its title bar magnified the
     * window the pointer had moved over, while the held one stayed in the hand.
     */
    @Test
    fun `a pinch cannot zoom any window while one is held`() {
        val scene = Scene()
        val held = scene.add(panel("held"))
        val other = scene.add(panel("other", yawDegrees = 30f))
        val otherWidth = other.pose.widthMetres

        scene.beginGrab(held, forward())

        assertFalse(scene.setZoom(other, 2f))
        assertEquals(otherWidth, other.pose.widthMetres, 1e-6f)
        assertEquals(1f, other.zoom, 1e-4f)
        assertFalse(scene.setZoom(held, 2f))
        assertEquals(1f, held.zoom, 1e-4f)

        // Once it is put down, zooming is allowed again.
        scene.endGrab(0f)
        assertEquals(true, scene.setZoom(other, 2f))
        assertEquals(2f, other.zoom, 1e-4f)
    }

    @Test
    fun `re-fitting to the field keeps the zoom`() {
        val scene = Scene()
        val panel = scene.add(panel("a"))
        panel.fitToFov(verticalFovDegrees = 19f, verticalFill = 0.75f)
        val fitted = panel.pose.heightMetres
        scene.setZoom(panel, 2f)

        panel.fitToFov(verticalFovDegrees = 19f, verticalFill = 0.75f)

        assertEquals(fitted * 2f, panel.pose.heightMetres, 1e-4f)
    }
}
