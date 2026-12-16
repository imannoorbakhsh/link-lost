package dev.linklost.ui

import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoutePlanningTest {
    private val fence = listOf(Vec2(0.0, 0.0), Vec2(1_000.0, 0.0), Vec2(1_000.0, 1_000.0), Vec2(0.0, 1_000.0))
    private val a = Vec2(100.0, 100.0)
    private val b = Vec2(500.0, 100.0)
    private val c = Vec2(500.0, 500.0)
    private val draft = RouteDraft(DroneId(1), listOf(a, b))

    @Test
    fun addAppendsAndSelectsTheNewWaypoint() {
        val d = draft.add(c)
        assertEquals(listOf(a, b, c), d.waypoints)
        assertEquals(2, d.selected)
    }

    @Test
    fun moveReplacesOnlyThatWaypoint() {
        assertEquals(listOf(c, b), draft.move(0, c).waypoints)
        assertEquals(draft, draft.move(5, c), "out-of-range move is a no-op")
    }

    @Test
    fun deleteRemovesTheSelectedWaypointOnly() {
        assertEquals(listOf(b), draft.select(0).deleteSelected().waypoints)
        assertEquals(draft, draft.deleteSelected(), "nothing selected, nothing deleted")
        assertNull(draft.select(9).selected, "selection is clamped to real waypoints")
    }

    @Test
    fun geofenceValidation() {
        assertTrue(draft.canSend(fence))
        val bad = draft.add(Vec2(2_000.0, 100.0))
        assertEquals(listOf(2), bad.outside(fence))
        assertFalse(bad.canSend(fence))
        assertFalse(RouteDraft(DroneId(1), emptyList()).canSend(fence), "an empty route cannot be sent")
    }

    @Test
    fun loopLengthClosesTheLoop() {
        assertEquals(800.0, draft.loopLengthM, 1e-9)
    }

    @Test
    fun nearestWithinRadius() {
        val pts = listOf(10f to 10f, 100f to 100f)
        assertEquals(1, nearestWithin(pts, 95f, 104f, 20f))
        assertNull(nearestWithin(pts, 50f, 50f, 20f))
    }

    @Test
    fun planFlowEndsInExactlyOneUploadCommand() {
        var ui = ConsoleUiState().reduce(UiIntent.PlanStart(DroneId(1), listOf(a, b))).state
        ui = ui.reduce(UiIntent.PlanAdd(c)).state
        assertTrue(ui.reduce(UiIntent.PlanSend(fence)).actions.isEmpty(), "cannot send without reviewing")
        ui = ui.reduce(UiIntent.PlanReview(true)).state
        assertEquals(ui, ui.reduce(UiIntent.PlanAdd(a)).state, "no edits while reviewing")
        val sent = ui.reduce(UiIntent.PlanSend(fence))
        assertEquals(listOf<ConsoleAction>(ConsoleAction.UploadRoute(DroneId(1), listOf(a, b, c))), sent.actions)
        assertNull(sent.state.routeDraft)
    }

    @Test
    fun invalidRouteIsNeverSent() {
        val ui =
            ConsoleUiState()
                .reduce(UiIntent.PlanStart(DroneId(1), listOf(a, Vec2(5_000.0, 5_000.0))))
                .state
                .reduce(UiIntent.PlanReview(true))
                .state
        val r = ui.reduce(UiIntent.PlanSend(fence))
        assertTrue(r.actions.isEmpty())
        assertEquals(ui, r.state)
    }

    @Test
    fun aDraftIsOnlyEditedWhileItsDroneIsSelected() {
        val editing =
            ConsoleUiState()
                .reduce(UiIntent.PlanStart(DroneId(1), listOf(a, b)))
                .state
                .reduce(UiIntent.PlanSelect(0))
                .state
        val other = editing.reduce(UiIntent.Select(DroneId(2))).state
        assertEquals(
            other.routeDraft,
            other.reduce(UiIntent.PlanAdd(c)).state.routeDraft,
            "no edit off screen",
        )
        assertEquals(other.routeDraft, other.reduce(UiIntent.PlanDeleteSelected).state.routeDraft, "Delete must not edit it either")
        val back = other.reduce(UiIntent.Select(DroneId(1))).state
        assertEquals(
            3,
            back
                .reduce(UiIntent.PlanAdd(c))
                .state.routeDraft!!
                .waypoints.size,
            "the draft resumes with its drone",
        )
    }

    @Test
    fun deleteKeyAndCancel() {
        assertEquals(UiIntent.PlanDeleteSelected, KeyInput.Delete.toIntent(4))
        val ui = ConsoleUiState().reduce(UiIntent.PlanStart(DroneId(1), listOf(a))).state
        assertNull(ui.reduce(UiIntent.PlanCancel).state.routeDraft)
    }
}
