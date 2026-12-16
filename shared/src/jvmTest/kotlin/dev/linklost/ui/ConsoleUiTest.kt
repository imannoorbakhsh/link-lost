package dev.linklost.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleController
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.console.TickClock
import dev.linklost.designsystem.DensityMode
import dev.linklost.designsystem.LinkLost
import dev.linklost.designsystem.LinkLostTheme
import kotlinx.coroutines.awaitCancellation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/** Spec requirement for glove mode (WCAG-style large targets), in dp. */
private const val GLOVE_MIN_TARGET_DP = 56f

@OptIn(ExperimentalTestApi::class)
class ConsoleUiTest {
    private fun tagPrefix(prefix: String) =
        SemanticsMatcher("testTag starts with $prefix") {
            it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(prefix) == true
        }

    private fun ComposeUiTest.count(m: SemanticsMatcher) = onAllNodes(m).fetchSemanticsNodes().size

    private fun snapshotAfterLinkDrop(lostForMs: Long): ConsoleSnapshot {
        val sim = ConsoleSimulation()
        sim.advanceBy(5_000)
        sim.dispatch(ConsoleAction.DropLink)
        if (lostForMs < 25_000) return sim.advanceBy(lostForMs)
        // A drop lasts 30 s; extend it so the link is still down when the test looks (drones that report again leave the card).
        sim.advanceBy(25_000)
        sim.dispatch(ConsoleAction.DropLink)
        return sim.advanceBy(lostForMs - 25_000)
    }

    /** The real stateful host, on a controller that only moves when the test calls step(). */
    private fun ComposeUiTest.liveConsole(
        controller: ConsoleController,
        ui: ConsoleUiState = ConsoleUiState(introDismissed = true),
    ) {
        setContent { LinkLostConsole(controller, ui) }
    }

    private fun ComposeUiTest.steps(
        controller: ConsoleController,
        n: Int,
    ) {
        repeat(n) { runOnIdle { controller.step() } }
        waitForIdle()
    }

    @Test
    fun linkDropRendersStaleAndExtrapolatedEverywhere() =
        runComposeUiTest {
            val snap = snapshotAfterLinkDrop(5_000)
            setContent { LinkLostTheme { ConsoleScreen(snap, ConsoleUiState(), {}) } }
            onNodeWithTag("link-down").assertIsDisplayed()
            assertEquals(0, count(hasTestTagExactly("epistemic-Verified")), "nothing may look live")
            assertTrue(count(hasTestTagExactly("epistemic-Extrapolated")) >= 4, "every drone position is extrapolated")
            assertTrue(count(hasText("Stale · Last seen", substring = true)) >= 1, "stale telemetry says so in words")
            assertTrue(count(hasText("Extrapolated ±", substring = true)) >= 1, "position shows its uncertainty")
            assertEquals(0, count(tagPrefix("decision-link-")), "no recovery card before 30 s")
        }

    @Test
    fun recoveryCardAppearsAfterThirtySecondsOfLostLink() =
        runComposeUiTest {
            val snap = snapshotAfterLinkDrop(31_000)
            setContent { LinkLostTheme { ConsoleScreen(snap, ConsoleUiState(), {}) } }
            val card =
                SemanticsMatcher("link card") { n ->
                    n.config.getOrNull(SemanticsProperties.TestTag)?.let {
                        it.startsWith("decision-link-") &&
                            "-drone-" !in it
                    } ==
                        true
                }
            val droneRows =
                SemanticsMatcher("drone row in card") { n ->
                    n.config.getOrNull(SemanticsProperties.TestTag)?.contains("-drone-") ==
                        true
                }
            assertEquals(1, count(card), "one card for the shared cause")
            assertEquals(4, count(droneRows), "with a row of actions per drone")
            // Title is inside the card (the Situation "Next:" line repeats it on purpose).
            onNode(hasText("No link to 4 drones since", substring = true).and(hasAnyAncestor(card))).assertIsDisplayed()
            onNodeWithText("All: Return home").assertIsDisplayed()
            onNodeWithText("Next:", substring = true).assertIsDisplayed()
        }

    private fun hasTestTagExactly(tag: String) =
        SemanticsMatcher("testTag == $tag") { it.config.getOrNull(SemanticsProperties.TestTag) == tag }

    @Test
    fun commandShowsSentThenAcknowledgedNeverEarly() =
        runComposeUiTest {
            val controller = ConsoleController(ConsoleSimulation(), TickClock { awaitCancellation() })
            liveConsole(controller)
            steps(controller, 10)
            onNodeWithTag("command-Hold position").performScrollTo().performClick()
            onNodeWithTag("staged-confirm").performScrollTo().assertIsDisplayed()
            assertEquals(0, count(tagPrefix("command-status-")), "staging sends nothing")
            onNodeWithTag("confirm-staged").performScrollTo().performClick()
            steps(controller, 1)
            onNodeWithText("Sent · awaiting acknowledgement").performScrollTo().assertIsDisplayed()
            assertEquals(0, count(hasText("Acknowledged by drone")))
            steps(controller, 4)
            onNodeWithText("Acknowledged by drone").performScrollTo().assertIsDisplayed()
        }

    @Test
    fun refusedCommandShowsFailedAndCanBeRetriedFromTheQueue() =
        runComposeUiTest {
            val controller = ConsoleController(ConsoleSimulation(), TickClock { awaitCancellation() })
            liveConsole(controller)
            steps(controller, 10)
            onNodeWithTag("drone-row-4").performClick()
            onNodeWithTag("command-Resume route").performScrollTo().performClick()
            onNodeWithTag("confirm-staged").performScrollTo().performClick()
            steps(controller, 6)
            onNodeWithText("Failed").performScrollTo().assertIsDisplayed()
            onNodeWithTag("decision-cmd-C1").performScrollTo().assertIsDisplayed()
            onNode(hasText("Retry").and(hasClickAction())).performScrollTo().performClick()
            steps(controller, 1)
            assertEquals(0, count(hasTestTagExactly("decision-cmd-C1")), "card closes on retry")
            assertEquals(
                "C1",
                controller.state.value.commands
                    .last()
                    .retryOf,
            )
        }

    @Test
    fun keyboardSelectsStagesCancelsAndConfirms() =
        runComposeUiTest {
            val controller = ConsoleController(ConsoleSimulation(), TickClock { awaitCancellation() })
            setContent { LinkLostConsole(controller) }
            waitForIdle()
            steps(controller, 10)
            val root = onNodeWithTag("console-root")
            root.performKeyInput { pressKey(Key.Two) }
            onNodeWithTag("drone-row-2").assertIsSelected()
            root.performKeyInput { pressKey(Key.Spacebar) }
            onNodeWithTag("staged-confirm").performScrollTo().assertIsDisplayed()
            root.performKeyInput { pressKey(Key.Escape) }
            assertEquals(0, count(hasTestTagExactly("staged-confirm")))
            root.performKeyInput { pressKey(Key.Spacebar) }
            root.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Enter) } }
            steps(controller, 1)
            val cmd =
                controller.state.value.commands
                    .single()
            assertEquals(2, cmd.droneId.number)
            onNodeWithText("Sent · awaiting acknowledgement").performScrollTo().assertIsDisplayed()
        }

    @Test
    fun enterActivatesAKeyboardFocusedButton() =
        runComposeUiTest {
            val controller = ConsoleController(ConsoleSimulation(), TickClock { awaitCancellation() })
            setContent { LinkLostConsole(controller) }
            waitForIdle()
            steps(controller, 10)
            onNodeWithTag("console-root").performKeyInput { pressKey(Key.Two) }
            onNodeWithTag("toggle-theme").requestFocus()
            onNodeWithTag("toggle-theme").performKeyInput { pressKey(Key.Enter) }
            waitForIdle()
            onNodeWithText("Day").assertIsDisplayed()
        }

    @Test
    fun mapControlsAreNamedForScreenReaders() =
        runComposeUiTest {
            setContent { LinkLostTheme { ConsoleScreen(ConsoleSimulation().advanceBy(1_000), ConsoleUiState(introDismissed = true), {}) } }
            for (name in listOf("Zoom in", "Zoom out", "Fit the whole map")) {
                onNode(hasText(name) and hasClickAction()).assertIsDisplayed()
            }
        }

    @Test
    fun anOldReportAgeIsMinutesAndSecondsWithoutAUnit() =
        runComposeUiTest {
            val sim = ConsoleSimulation()
            sim.advanceBy(5_000)
            sim.dispatch(ConsoleAction.DropLink)
            val s = sim.advanceBy(4_000)
            setContent { LinkLostTheme { ConsoleScreen(s, ConsoleUiState(introDismissed = true), {}) } }
            val inSituation = hasAnyAncestor(hasTestTagExactly("situation"))
            onNode(hasText("00:04") and inSituation, useUnmergedTree = true).assertExists()
            assertEquals(0, onAllNodes(hasText("min") and inSituation, useUnmergedTree = true).fetchSemanticsNodes().size)
        }

    @Test
    fun everyClickableIsAtLeast56dpInGloveMode() =
        runComposeUiTest {
            val wide = snapshotAfterLinkDrop(31_000) // many cards and controls on screen
            var narrowMode by mutableStateOf(false)
            setContent {
                val ui = ConsoleUiState(density = DensityMode.Glove, chaosOpen = true)
                LinkLostTheme(density = DensityMode.Glove) {
                    if (narrowMode) {
                        Box(Modifier.width(LinkLost.layout.railAct * 2)) { ConsoleScreen(wide, ui, {}) }
                    } else {
                        ConsoleScreen(wide, ui, {})
                    }
                }
            }
            for (narrow in listOf(false, true)) {
                narrowMode = narrow
                waitForIdle()
                if (narrow) onNodeWithTag("bottom-panel").assertIsDisplayed()
                // The requirement, not the token: a test that reads the token cannot catch a wrong token.
                val minPx = GLOVE_MIN_TARGET_DP * density.density
                val nodes = onAllNodes(hasClickAction()).fetchSemanticsNodes()
                assertTrue(nodes.size > 10, "expected many controls, found ${nodes.size}")
                val small =
                    nodes.filter { it.size.width < minPx - 0.5f || it.size.height < minPx - 0.5f }.map {
                        "${it.config.getOrNull(SemanticsProperties.TestTag) ?: it.config.getOrNull(SemanticsProperties.Text)} ${it.size}"
                    }
                if (small.isNotEmpty()) fail("narrow=$narrow: below 56 dp: $small")
            }
        }
}
