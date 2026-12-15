package dev.linklost.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LabelLayoutTest {
    private val w = 1_000f
    private val h = 600f

    private fun req(
        x: Float,
        y: Float,
    ) = LabelRequest(x, y, width = 180f, height = 20f, gap = 12f)

    private fun assertNoOverlaps(boxes: List<LabelBox>) {
        for (i in boxes.indices) {
            for (j in i + 1 until boxes.size) {
                assertEquals(0f, boxes[i].overlapArea(boxes[j]), "labels $i and $j overlap: ${boxes[i]} / ${boxes[j]}")
            }
        }
    }

    @Test
    fun loneLabelGoesToTheRightOfItsAnchor() {
        val b = placeLabels(listOf(req(100f, 100f)), w, h).single()
        assertEquals(112f, b.left)
        assertEquals(90f, b.top)
    }

    @Test
    fun twoAnchorsSideBySideGetSeparateLabels() {
        // The case seen in the GNSS screenshot: two drones ~20 px apart horizontally.
        assertNoOverlaps(placeLabels(listOf(req(500f, 300f), req(520f, 302f)), w, h))
    }

    @Test
    fun aTightClusterOfFourStillDoesNotOverlap() {
        assertNoOverlaps(placeLabels(listOf(req(500f, 300f), req(505f, 305f), req(510f, 295f), req(495f, 310f)), w, h))
    }

    @Test
    fun labelsStayInsideTheBounds() {
        val boxes = placeLabels(listOf(req(995f, 5f), req(2f, 598f)), w, h)
        for (b in boxes) assertTrue(b.left >= 0f && b.top >= 0f && b.right <= w && b.bottom <= h, "$b out of bounds")
    }

    @Test
    fun labelsAvoidObstacles() {
        // Blocks every right-hand position, leaves the left free: the label must move left.
        val blocker = LabelBox(505f, 280f, 250f, 40f)
        val b = placeLabels(listOf(req(500f, 300f)), w, h, obstacles = listOf(blocker)).single()
        assertEquals(0f, b.overlapArea(blocker))
        assertTrue(b.right <= 500f, "expected the label left of its anchor, got $b")
    }

    @Test
    fun anImpossibleLayoutStillPlacesEveryLabel() {
        val tiny = placeLabels(List(6) { req(50f, 10f) }, 200f, 40f)
        assertEquals(6, tiny.size)
    }

    @Test
    fun placementIsDeterministic() {
        val input = listOf(req(500f, 300f), req(520f, 302f), req(530f, 290f))
        assertEquals(placeLabels(input, w, h), placeLabels(input, w, h))
    }
}
