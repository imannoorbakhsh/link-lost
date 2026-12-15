package dev.linklost.core.model

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sqrt

/** Local mission-frame coordinates in metres: x grows east, y grows north. */
data class Vec2(
    val x: Double,
    val y: Double,
) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)

    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)

    operator fun times(k: Double) = Vec2(x * k, y * k)

    val length: Double get() = sqrt(x * x + y * y)

    fun distanceTo(o: Vec2): Double = (this - o).length

    fun normalized(): Vec2 = if (length == 0.0) ZERO else this * (1.0 / length)

    companion object {
        val ZERO = Vec2(0.0, 0.0)
    }
}

/** Compass heading in degrees (0 = north, clockwise) of travel along [v]. */
fun headingOf(v: Vec2): Double {
    val deg = atan2(v.x, v.y) * 180.0 / PI
    return (deg + 360.0) % 360.0
}

/** Even-odd point-in-polygon test. */
fun Vec2.isInside(polygon: List<Vec2>): Boolean {
    var inside = false
    var j = polygon.lastIndex
    for (i in polygon.indices) {
        val a = polygon[i]
        val b = polygon[j]
        if ((a.y > y) != (b.y > y) && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x) inside = !inside
        j = i
    }
    return inside
}

/** Shortest distance from this point to the closed polygon outline. */
fun Vec2.distanceToOutline(polygon: List<Vec2>): Double =
    polygon.indices.minOf { i -> distanceToSegment(polygon[i], polygon[(i + 1) % polygon.size]) }

private fun Vec2.distanceToSegment(
    a: Vec2,
    b: Vec2,
): Double {
    val ab = b - a
    val lenSq = ab.x * ab.x + ab.y * ab.y
    if (lenSq == 0.0) return distanceTo(a)
    val t = (((x - a.x) * ab.x + (y - a.y) * ab.y) / lenSq).coerceIn(0.0, 1.0)
    return distanceTo(a + ab * t)
}
