package dev.linklost.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LabelLayoutTest {
    @Test
    fun aCenteredLabelSitsOnItsAnchorUnlessThatIsTaken() {
        val onRing = LabelRequest(100f, 100f, 40f, 20f, gap = 5f, centered = true)
        assertEquals(LabelBox(80f, 90f, 40f, 20f), placeLabels(listOf(onRing), 400f, 400f).single())
        val blocked = placeLabels(listOf(onRing), 400f, 400f, obstacles = listOf(LabelBox(90f, 95f, 10f, 10f))).single()
        assertEquals(LabelBox(105f, 90f, 40f, 20f), blocked)
    }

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
    fun aLabelNearTheRightEdgeFlipsLeftInsteadOfTouchingTheEdge() {
        // The narrow-layout bug: right-hand labels were pushed flush against the edge.
        val b = placeLabels(listOf(req(900f, 300f)), w, h, margin = 8f).single()
        assertTrue(b.right <= 900f, "expected the label left of its anchor, got $b")
        assertTrue(b.left >= 8f && b.right <= w - 8f)
    }

    @Test
    fun marginIsKeptFromEveryEdge() {
        val boxes = placeLabels(listOf(req(995f, 5f), req(2f, 598f), req(500f, 2f)), w, h, margin = 8f)
        for (b in boxes) assertTrue(b.left >= 8f && b.top >= 8f && b.right <= w - 8f && b.bottom <= h - 8f, "$b within 8 px of an edge")
    }

    @Test
    fun aLabelWiderThanTheSpaceBetweenMarginsDoesNotCrash() {
        val b = placeLabels(listOf(LabelRequest(50f, 20f, width = 195f, height = 20f, gap = 4f)), 200f, 40f, margin = 8f).single()
        assertTrue(b.left >= 0f && b.right <= 200f)
    }

    @Test
    fun placementIsDeterministic() {
        val input = listOf(req(500f, 300f), req(520f, 302f), req(530f, 290f))
        assertEquals(placeLabels(input, w, h), placeLabels(input, w, h))
    }
}
