package dev.linklost.ui

import kotlin.math.max
import kotlin.math.min

/** Axis-aligned box in screen pixels. */
data class LabelBox(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height

    fun overlapArea(o: LabelBox): Float {
        val w = min(right, o.right) - max(left, o.left)
        val h = min(bottom, o.bottom) - max(top, o.top)
        return if (w > 0f && h > 0f) w * h else 0f
    }
}

/** A label of [width] x [height] to place near the point ([anchorX], [anchorY]), at least [gap] away. */
data class LabelRequest(
    val anchorX: Float,
    val anchorY: Float,
    val width: Float,
    val height: Float,
    val gap: Float,
)

/**
 * Greedy, deterministic label placement. Each label tries eight positions around its anchor
 * (right first, then left, above, below) and takes the first that stays inside the bounds and does
 * not overlap any [obstacles] or previously placed label. If every position collides, it takes the
 * one with the least overlap, so a label is never dropped.
 */
fun placeLabels(
    requests: List<LabelRequest>,
    boundsWidth: Float,
    boundsHeight: Float,
    obstacles: List<LabelBox> = emptyList(),
): List<LabelBox> {
    val taken = obstacles.toMutableList()
    return requests.map { r ->
        val candidates = candidates(r).map { clamp(it, boundsWidth, boundsHeight) }
        val chosen =
            candidates.firstOrNull { c -> taken.none { it.overlapArea(c) > 0f } }
                ?: candidates.minBy { c -> taken.sumOf { it.overlapArea(c).toDouble() } }
        taken += chosen
        chosen
    }
}

private fun candidates(r: LabelRequest): List<LabelBox> {
    val (x, y, w, h, g) = r
    return listOf(
        LabelBox(x + g, y - h / 2, w, h), // right
        LabelBox(x + g, y - g - h, w, h), // right, above
        LabelBox(x + g, y + g, w, h), // right, below
        LabelBox(x - g - w, y - h / 2, w, h), // left
        LabelBox(x - g - w, y - g - h, w, h), // left, above
        LabelBox(x - g - w, y + g, w, h), // left, below
        LabelBox(x - w / 2, y - g - h, w, h), // above
        LabelBox(x - w / 2, y + g, w, h), // below
    )
}

private fun clamp(
    b: LabelBox,
    boundsWidth: Float,
    boundsHeight: Float,
): LabelBox =
    b.copy(
        left = b.left.coerceIn(0f, max(0f, boundsWidth - b.width)),
        top = b.top.coerceIn(0f, max(0f, boundsHeight - b.height)),
    )
