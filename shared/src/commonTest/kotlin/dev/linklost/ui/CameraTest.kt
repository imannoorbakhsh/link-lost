package dev.linklost.ui

import dev.linklost.core.model.Vec2
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CameraTest {
    private val w = 1_000f
    private val h = 800f

    private fun near(
        a: Double,
        b: Double,
    ) = assertTrue(abs(a - b) < 1e-6, "$a != $b")

    @Test
    fun screenWorldRoundTrip() {
        val cam = Camera(Vec2(2_000.0, 1_500.0), 0.25)
        val (x, y) = cam.toScreen(Vec2(2_400.0, 1_000.0), w, h)
        val back = cam.toWorld(x, y, w, h)
        near(2_400.0, back.x)
        near(1_000.0, back.y)
        assertEquals(w / 2 to h / 2, cam.toScreen(cam.center, w, h))
    }

    @Test
    fun northIsUp() {
        val cam = Camera(Vec2.ZERO, 1.0)
        assertTrue(cam.toScreen(Vec2(0.0, 10.0), w, h).second < h / 2)
    }

    @Test
    fun zoomKeepsTheAnchorFixed() {
        val cam = Camera(Vec2(2_000.0, 1_500.0), 0.25)
        val anchor = cam.toWorld(200f, 100f, w, h)
        val zoomed = cam.zoomAt(2.0, 200f, 100f, w, h)
        val after = zoomed.toWorld(200f, 100f, w, h)
        near(anchor.x, after.x)
        near(anchor.y, after.y)
        near(0.5, zoomed.pxPerMeter)
    }

    @Test
    fun zoomIsClamped() {
        val cam = Camera(Vec2.ZERO, 1.0)
        assertEquals(Camera.MAX_PX_PER_M, cam.zoomAt(100.0, 0f, 0f, w, h).pxPerMeter)
        assertEquals(Camera.MIN_PX_PER_M, cam.zoomAt(0.0001, 0f, 0f, w, h).pxPerMeter)
    }

    @Test
    fun panFollowsThePointer() {
        val cam = Camera(Vec2(100.0, 100.0), 0.5)
        val panned = cam.panBy(50f, 20f)
        near(0.0, panned.center.x)
        near(140.0, panned.center.y)
    }

    @Test
    fun fitShowsTheWholeArea() {
        val cam = Camera.fit(4_000.0, 3_000.0, w, h)
        val (x0, y0) = cam.toScreen(Vec2(0.0, 0.0), w, h)
        val (x1, y1) = cam.toScreen(Vec2(4_000.0, 3_000.0), w, h)
        assertTrue(x0 >= 0 && x1 <= w && y1 >= 0 && y0 <= h)
    }
}
