package dev.linklost.ui

import dev.linklost.core.command.CommandKind
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.DecisionCard
import dev.linklost.core.console.DecisionChoice
import dev.linklost.core.console.Severity
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.Vec2
import dev.linklost.designsystem.DensityMode
import dev.linklost.designsystem.ThemeMode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConsoleUiStateTest {
    private val base = ConsoleUiState(selected = DroneId(1))

    @Test
    fun keysMapToIntents() {
        assertEquals(UiIntent.Select(DroneId(3)), KeyInput.Digit(3).toIntent(4))
        assertNull(KeyInput.Digit(5).toIntent(4))
        assertEquals(UiIntent.Stage(CommandKind.HoldPosition), KeyInput.Space.toIntent(4))
        assertEquals(UiIntent.ConfirmStaged, KeyInput.ShiftEnter.toIntent(4))
        assertEquals(UiIntent.Cancel, KeyInput.Escape.toIntent(4))
    }

    @Test
    fun stageThenConfirmIssuesExactlyOneCommand() {
        val staged = base.reduce(UiIntent.Stage(CommandKind.HoldPosition))
        assertEquals(StagedCommand(DroneId(1), CommandKind.HoldPosition), staged.state.staged)
        assertTrue(staged.actions.isEmpty(), "staging sends nothing")
        val confirmed = staged.state.reduce(UiIntent.ConfirmStaged)
        assertNull(confirmed.state.staged)
        assertEquals(listOf<ConsoleAction>(ConsoleAction.IssueCommand(DroneId(1), CommandKind.HoldPosition)), confirmed.actions)
        assertTrue(
            confirmed.state
                .reduce(UiIntent.ConfirmStaged)
                .actions
                .isEmpty(),
            "confirming twice is a no-op",
        )
    }

    @Test
    fun escapeCancelsStagedFirstThenClosesChaos() {
        val s = base.copy(chaosOpen = true).reduce(UiIntent.Stage(CommandKind.ReturnHome)).state
        val once = s.reduce(UiIntent.Cancel).state
        assertNull(once.staged)
        assertTrue(once.chaosOpen)
        assertEquals(false, once.reduce(UiIntent.Cancel).state.chaosOpen)
    }

    @Test
    fun switchingDroneDropsAStagedCommandForAnotherDrone() {
        val s = base.reduce(UiIntent.Stage(CommandKind.HoldPosition)).state
        assertNull(s.reduce(UiIntent.Select(DroneId(2))).state.staged)
    }

    @Test
    fun nothingHappensWithoutASelection() {
        val none = ConsoleUiState(selected = null)
        assertNull(none.reduce(UiIntent.Stage(CommandKind.HoldPosition)).state.staged)
        assertTrue(none.reduce(UiIntent.IssueNow(CommandKind.HoldPosition)).actions.isEmpty())
    }

    @Test
    fun gloveSlideIssuesImmediately() {
        val r = base.copy(density = DensityMode.Glove).reduce(UiIntent.IssueNow(CommandKind.ReturnHome))
        assertEquals(listOf<ConsoleAction>(ConsoleAction.IssueCommand(DroneId(1), CommandKind.ReturnHome)), r.actions)
    }

    @Test
    fun resolvingACardSelectsItsDroneAndForwardsTheChoice() {
        val card = DecisionCard("battery-4", DroneId(4), Severity.Warning, "t", "d", 0, listOf(DecisionChoice.Dismiss))
        val r = base.reduce(UiIntent.Resolve(card, DecisionChoice.Dismiss))
        assertEquals(DroneId(4), r.state.selected)
        assertEquals(listOf<ConsoleAction>(ConsoleAction.ResolveDecision("battery-4", DecisionChoice.Dismiss)), r.actions)
    }

    @Test
    fun resolvingACardClearsAnArmedCommandForAnyDrone() {
        val card = DecisionCard("battery-4", DroneId(4), Severity.Warning, "t", "d", 0, listOf(DecisionChoice.Dismiss))
        val armed = base.reduce(UiIntent.Stage(CommandKind.ReturnHome)).state
        assertEquals(DroneId(1), armed.staged?.droneId)
        val r = armed.reduce(UiIntent.Resolve(card, DecisionChoice.Dismiss))
        assertNull(r.state.staged, "a review that is no longer on screen must not stay armed")
        assertTrue(
            r.state
                .reduce(UiIntent.ConfirmStaged)
                .actions
                .isEmpty(),
            "Shift+Enter must not send it later",
        )
    }

    @Test
    fun togglesFlip() {
        assertEquals(ThemeMode.Day, base.reduce(UiIntent.ToggleTheme).state.theme)
        assertEquals(DensityMode.Glove, base.reduce(UiIntent.ToggleDensity).state.density)
        assertTrue(base.reduce(UiIntent.ToggleChaos).state.chaosOpen)
        assertEquals(listOf<ConsoleAction>(ConsoleAction.DropLink), base.reduce(UiIntent.Chaos(ConsoleAction.DropLink)).actions)
    }
}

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
