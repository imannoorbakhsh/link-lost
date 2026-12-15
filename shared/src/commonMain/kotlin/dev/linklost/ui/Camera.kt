package dev.linklost.ui

import dev.linklost.core.model.Vec2
import kotlin.math.min

/**
 * Map camera: world metres (y north) <-> screen pixels (y down). Pure, so pan/zoom is unit tested.
 * [center] is the world point shown at the middle of the viewport.
 */
data class Camera(
    val center: Vec2,
    val pxPerMeter: Double,
) {
    fun toScreen(
        world: Vec2,
        widthPx: Float,
        heightPx: Float,
    ): Pair<Float, Float> {
        val x = widthPx / 2 + ((world.x - center.x) * pxPerMeter).toFloat()
        val y = heightPx / 2 - ((world.y - center.y) * pxPerMeter).toFloat()
        return x to y
    }

    fun toWorld(
        x: Float,
        y: Float,
        widthPx: Float,
        heightPx: Float,
    ): Vec2 = Vec2(center.x + (x - widthPx / 2) / pxPerMeter, center.y - (y - heightPx / 2) / pxPerMeter)

    /** Drag by screen pixels; content follows the pointer. */
    fun panBy(
        dxPx: Float,
        dyPx: Float,
    ): Camera = copy(center = Vec2(center.x - dxPx / pxPerMeter, center.y + dyPx / pxPerMeter))

    /** Zoom by [factor] keeping the world point under ([ax], [ay]) fixed on screen. */
    fun zoomAt(
        factor: Double,
        ax: Float,
        ay: Float,
        widthPx: Float,
        heightPx: Float,
    ): Camera {
        val newScale = (pxPerMeter * factor).coerceIn(MIN_PX_PER_M, MAX_PX_PER_M)
        val anchor = toWorld(ax, ay, widthPx, heightPx)
        val zoomed = copy(pxPerMeter = newScale)
        val drifted = zoomed.toWorld(ax, ay, widthPx, heightPx)
        return zoomed.copy(center = zoomed.center + (anchor - drifted))
    }

    companion object {
        const val MIN_PX_PER_M = 0.02
        const val MAX_PX_PER_M = 2.0

        /** Fits a [w] x [h] metre area into the viewport with a small margin. */
        fun fit(
            w: Double,
            h: Double,
            widthPx: Float,
            heightPx: Float,
        ): Camera {
            val scale = min(widthPx / w, heightPx / h) * 0.92
            return Camera(Vec2(w / 2, h / 2), scale.coerceIn(MIN_PX_PER_M, MAX_PX_PER_M))
        }
    }
}
