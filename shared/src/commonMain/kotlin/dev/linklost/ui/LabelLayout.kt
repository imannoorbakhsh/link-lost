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
    /** Try right on the anchor first, for labels that belong on a line. */
    val centered: Boolean = false,
)

/**
 * Greedy, deterministic label placement. Each label tries eight positions around its anchor
 * (right first, then left, above, below). It takes the first that fits inside the bounds (kept [margin]
 * away from every edge) as it is and overlaps nothing in [obstacles] or already placed; then the first
 * free one after being pushed inside the bounds; and if every position collides, the one with the least
 * overlap, so a label is never dropped. Preferring unpushed positions is what stops a label near the
 * right edge from being squashed against it instead of flipping to the left.
 */
fun placeLabels(
    requests: List<LabelRequest>,
    boundsWidth: Float,
    boundsHeight: Float,
    obstacles: List<LabelBox> = emptyList(),
    margin: Float = 0f,
): List<LabelBox> {
    val taken = obstacles.toMutableList()
    return requests.map { r ->
        val raw = candidates(r)
        val clamped = raw.map { clamp(it, boundsWidth, boundsHeight, margin) }

        fun free(c: LabelBox) = taken.none { it.overlapArea(c) > 0f }
        val chosen =
            raw.indices.firstOrNull { i -> raw[i] == clamped[i] && free(raw[i]) }?.let { raw[it] }
                ?: clamped.firstOrNull(::free)
                ?: clamped.minBy { c -> taken.sumOf { it.overlapArea(c).toDouble() } }
        taken += chosen
        chosen
    }
}

private fun candidates(r: LabelRequest): List<LabelBox> {
    val (x, y, w, h, g) = r
    val onAnchor = if (r.centered) listOf(LabelBox(x - w / 2, y - h / 2, w, h)) else emptyList()
    return onAnchor +
        listOf(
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
    margin: Float,
): LabelBox {
    // hi first, lo never above it: a label wider than the space between the margins still gets a valid range.
    val hiX = max(0f, boundsWidth - margin - b.width)
    val hiY = max(0f, boundsHeight - margin - b.height)
    return b.copy(left = b.left.coerceIn(min(margin, hiX), hiX), top = b.top.coerceIn(min(margin, hiY), hiY))
}
