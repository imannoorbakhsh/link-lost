package dev.linklost.ui

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.linklost.core.console.ConsoleController
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.TickClock
import kotlinx.coroutines.awaitCancellation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ScenarioUiTest {
    private fun ComposeUiTest.start(): ConsoleController {
        val controller = ConsoleController(ConsoleSimulation(), TickClock { awaitCancellation() })
        setContent { LinkLostConsole(controller) }
        waitForIdle()
        return controller
    }

    private fun ComposeUiTest.runFor(
        controller: ConsoleController,
        ms: Long,
    ) {
        repeat((ms / ConsoleSimulation.TICK_MS).toInt()) {
            runOnIdle { controller.step() }
            waitForIdle()
        }
    }

    private fun ComposeUiTest.exists(tag: String) = onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun firstFrameExplainsTheConsoleAndOffersTheScenario() =
        runComposeUiTest {
            start()
            // No ticks, no input: what a visitor sees immediately.
            onNodeWithTag("intro-text").assertIsDisplayed()
            onNodeWithTag("run-scenario").assertIsDisplayed()
            onNodeWithTag("dismiss-intro").assertIsDisplayed()
        }

    @Test
    fun scenarioDropsTheLinkAndUpdatesTheHint() =
        runComposeUiTest {
            val controller = start()
            onNodeWithTag("run-scenario").performClick()
            runFor(controller, 500)
            onNodeWithTag("scenario-hint").assertTextEquals(GuidedScenario.steps[0].hint)
            assertTrue(controller.state.value.link.up)
            runFor(controller, 3_000)
            assertFalse(controller.state.value.link.up, "link dropped by the scenario")
            onNodeWithTag("scenario-hint").assertTextEquals(GuidedScenario.steps[1].hint)
            onNodeWithTag("link-down").assertIsDisplayed()
        }

    @Test
    fun skipEndsTheScenarioAndRestoresTheLink() =
        runComposeUiTest {
            val controller = start()
            onNodeWithTag("run-scenario").performClick()
            runFor(controller, 4_000)
            assertFalse(controller.state.value.link.up)
            onNodeWithTag("skip-scenario").performClick()
            runFor(controller, 200)
            assertTrue(controller.state.value.link.up, "skip resets chaos")
            assertFalse(exists("guide-banner"), "banner gone after skip")
            // After the banner goes, the scenario stays reachable from the Chaos drawer (not the operator top bar).
            onNodeWithTag("toggle-chaos").performClick()
            onNodeWithTag("run-scenario-chaos").assertIsDisplayed()
        }

    @Test
    fun restartReplaysFromTheBeginning() =
        runComposeUiTest {
            val controller = start()
            onNodeWithTag("run-scenario").performClick()
            runFor(controller, 11_000)
            assertTrue(controller.state.value.gnss.jammed)
            onNodeWithTag("restart-scenario").performClick()
            runFor(controller, 200)
            assertTrue(controller.state.value.link.up, "restart resets the link")
            assertFalse(controller.state.value.gnss.jammed, "restart clears the jam")
            onNodeWithTag("scenario-hint").assertTextEquals(GuidedScenario.steps[0].hint)
        }

    @Test
    fun dismissingTheIntroLeavesTheTopBarEntryPoint() =
        runComposeUiTest {
            start()
            onNodeWithTag("dismiss-intro").performClick()
            waitForIdle()
            assertEquals(false, exists("guide-banner"))
            // After the banner goes, the scenario stays reachable from the Chaos drawer (not the operator top bar).
            onNodeWithTag("toggle-chaos").performClick()
            onNodeWithTag("run-scenario-chaos").assertIsDisplayed()
        }
}
