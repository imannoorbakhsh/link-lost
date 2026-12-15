package dev.linklost.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.linklost.core.command.CommandKind
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleController
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.TickClock
import dev.linklost.core.model.DroneId
import dev.linklost.designsystem.DensityMode
import kotlinx.coroutines.awaitCancellation
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CommandDockUiTest {
    @Test
    fun withNothingSelectedTheDockSaysHowToStart() =
        runComposeUiTest {
            val controller = ConsoleController(ConsoleSimulation(), TickClock { awaitCancellation() })
            setContent { LinkLostConsole(controller, ConsoleUiState(introDismissed = true, selected = null)) }
            onNodeWithTag("command-dock").assertIsDisplayed()
            onNodeWithText("Select a drone (keys 1–4) to command it.").assertIsDisplayed()
        }

    @Test
    fun aQueuedCommandShowsItsCountdownAndCannotBeDuplicated() =
        runComposeUiTest {
            val sim = ConsoleSimulation().apply { advanceBy(2_000) }
            val controller = ConsoleController(sim, TickClock { awaitCancellation() })
            setContent { LinkLostConsole(controller, ConsoleUiState(introDismissed = true)) }
            controller.dispatch(ConsoleAction.DropLink)
            runOnIdle { controller.step() }
            onNodeWithTag("command-Hold position").assertIsEnabled().performClick()
            onNodeWithTag("confirm-staged").performClick()
            repeat(30) { runOnIdle { controller.step() } } // 3 s: the command waits in the queue
            waitForIdle()
            val dock = hasAnyAncestor(hasTestTag("command-dock"))
            onNode(hasText("Queued · waiting for link").and(dock)).assertIsDisplayed()
            onNode(hasText("· expires in", substring = true).and(dock)).assertIsDisplayed() // exact seconds: CommandDockLogicTest
            // The same command cannot be issued again while it waits; a different one can.
            onNodeWithTag("command-Hold position").assertIsNotEnabled()
            onNodeWithTag("command-Return home").assertIsEnabled()
        }

    @Test
    fun aQueuedCommandCanBeCancelledFromTheDockAndThenIssuedAgain() =
        runComposeUiTest {
            val sim = ConsoleSimulation().apply { advanceBy(2_000) }
            val controller = ConsoleController(sim, TickClock { awaitCancellation() })
            setContent { LinkLostConsole(controller, ConsoleUiState(introDismissed = true)) }
            controller.dispatch(ConsoleAction.DropLink)
            runOnIdle { controller.step() }
            onNodeWithTag("cancel-Hold position").assertDoesNotExist()
            onNodeWithTag("command-Hold position").performClick()
            onNodeWithTag("confirm-staged").performClick()
            repeat(3) { runOnIdle { controller.step() } }
            waitForIdle()
            // The cancel control exists only while the command is queued, and says what it cancels.
            onNode(hasContentDescription("Cancel queued Hold position for Kestrel")).assertIsDisplayed().performClick()
            runOnIdle { controller.step() }
            waitForIdle()
            onNodeWithText("Cancelled by operator").assertIsDisplayed()
            onNodeWithTag("cancel-Hold position").assertDoesNotExist()
            onNodeWithTag("command-Hold position").assertIsEnabled()
        }

    @Test
    fun inGloveModeTheCancelTargetIsAtLeast56dp() =
        runComposeUiTest {
            val sim = ConsoleSimulation().apply { advanceBy(2_000) }
            val controller = ConsoleController(sim, TickClock { awaitCancellation() })
            setContent { LinkLostConsole(controller, ConsoleUiState(introDismissed = true, density = DensityMode.Glove)) }
            controller.dispatch(ConsoleAction.DropLink)
            controller.dispatch(ConsoleAction.IssueCommand(DroneId(1), CommandKind.HoldPosition))
            repeat(3) { runOnIdle { controller.step() } }
            waitForIdle()
            val size = onNodeWithTag("cancel-Hold position").fetchSemanticsNode().size
            assertTrue(size.height >= 56 * density.density - 0.5f, "cancel is ${size.height}px tall in glove")
        }
}
