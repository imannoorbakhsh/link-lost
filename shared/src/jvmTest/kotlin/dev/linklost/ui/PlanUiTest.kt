package dev.linklost.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.linklost.core.command.CommandKind
import dev.linklost.core.console.ConsoleController
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.TickClock
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.Vec2
import kotlinx.coroutines.awaitCancellation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class PlanUiTest {
    private fun ComposeUiTest.console(ui: ConsoleUiState = ConsoleUiState(introDismissed = true)): ConsoleController {
        val controller = ConsoleController(ConsoleSimulation(), TickClock { awaitCancellation() })
        setContent { LinkLostConsole(controller, ui) }
        repeat(10) { runOnIdle { controller.step() } }
        waitForIdle()
        return controller
    }

    private fun ComposeUiTest.steps(
        c: ConsoleController,
        n: Int,
    ) {
        repeat(n) { runOnIdle { c.step() } }
        waitForIdle()
    }

    @Test
    fun editReviewSendShowsTheSameCommandStates() =
        runComposeUiTest {
            val controller = console()
            onNodeWithTag("plan-edit").performScrollTo().performClick()
            onNodeWithTag("plan-summary").performScrollTo().assertIsDisplayed()
            onNodeWithText("4 waypoints", substring = true).assertIsDisplayed()
            onNodeWithTag("plan-review").performScrollTo().performClick()
            onNodeWithTag("plan-review-list").performScrollTo().assertIsDisplayed()
            onNodeWithTag("plan-send").performScrollTo().performClick()
            steps(controller, 1)
            onNodeWithText("Send route: Sent · awaiting acknowledgement").performScrollTo().assertIsDisplayed()
            steps(controller, 4)
            onNodeWithText("Send route: Acknowledged by drone").performScrollTo().assertIsDisplayed()
            assertEquals(
                CommandKind.UploadRoute,
                controller.state.value.commands
                    .last()
                    .kind,
            )
        }

    @Test
    fun routeOutsideTheGeofenceCannotBeSent() =
        runComposeUiTest {
            val bad = RouteDraft(DroneId(1), listOf(Vec2(1_000.0, 1_000.0), Vec2(9_000.0, 9_000.0)), reviewing = true)
            val controller = console(ConsoleUiState(introDismissed = true, routeDraft = bad))
            onNodeWithTag("plan-outside").performScrollTo().assertIsDisplayed()
            val send = onNodeWithTag("plan-send").performScrollTo().fetchSemanticsNode()
            assertTrue(send.config.contains(SemanticsProperties.Disabled), "Send is disabled for an invalid route")
            onNodeWithTag("plan-send").performClick()
            steps(controller, 2)
            assertEquals(0, controller.state.value.commands.size, "nothing was sent")
        }
}
