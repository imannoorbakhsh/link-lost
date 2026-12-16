package dev.linklost.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.linklost.core.command.CommandKind
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.console.FaultEvent
import dev.linklost.core.console.FaultKind
import dev.linklost.core.console.FaultTarget
import dev.linklost.core.model.DroneId
import dev.linklost.designsystem.DensityMode
import dev.linklost.designsystem.LinkLostTheme
import dev.linklost.designsystem.ThemeMode
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The layout promise at 1440 x 900 (desktop density): during a link loss the decision cards and the selected drone are
 * fully on screen without scrolling, and the map is the largest area.
 */
@OptIn(ExperimentalTestApi::class)
class LayoutFitTest {
    private fun linkLostWithATimedOutCommand() =
        ConsoleSimulation()
            .apply {
                advanceBy(5_000)
                dispatch(ConsoleAction.DropLink)
                advanceBy(2_000)
                dispatch(ConsoleAction.IssueCommand(DroneId(1), CommandKind.HoldPosition))
                advanceBy(23_000)
                dispatch(ConsoleAction.DropLink) // keep the link down so the grouped card is showing
                advanceBy(8_000)
            }.snapshot

    private fun ComposeUiTest.render1440x900() {
        val snap = linkLostWithATimedOutCommand()
        setContent {
            val (w, h) = with(LocalDensity.current) { 1_440.toDp() to 900.toDp() }
            Box(Modifier.requiredSize(w, h)) {
                LinkLostTheme(theme = ThemeMode.Night) {
                    ConsoleScreen(snap, ConsoleUiState(introDismissed = true, selected = DroneId(1)), {})
                }
            }
        }
        waitForIdle()
    }

    /** Heron, the relay, goes down and takes Swift and Plover with it: the three-aircraft card of the design. */
    private fun threeAircraftLost() =
        ConsoleSimulation()
            .apply {
                fun fault(
                    kind: FaultKind,
                    drone: Int,
                    durationMs: Long? = null,
                ) = dispatch(ConsoleAction.InjectFault(FaultEvent(0, FaultTarget.Drone(DroneId(drone)), kind, durationMs)))
                advanceBy(5_000)
                fault(FaultKind.RouteViaRelay, 3)
                fault(FaultKind.RouteViaRelay, 4)
                advanceBy(5_000)
                fault(FaultKind.LinkDown, 2, durationMs = 60_000)
                advanceBy(38_000)
            }.snapshot

    private fun ComposeUiTest.render(
        snapshot: ConsoleSnapshot,
        ui: ConsoleUiState,
    ) {
        setContent {
            val (w, h) = with(LocalDensity.current) { 1_440.toDp() to 900.toDp() }
            Box(Modifier.requiredSize(w, h)) {
                LinkLostTheme(theme = ThemeMode.Night, density = ui.density) { ConsoleScreen(snapshot, ui, {}) }
            }
        }
        waitForIdle()
    }

    /** Full layout bottom, not [bounds]: those are clipped by the scrolling rail and would hide a row that does not fit. */
    private fun SemanticsNode.unclippedBottom() = positionInRoot.y + size.height

    private fun ComposeUiTest.assertEveryLinkDecisionFitsAboveTheDock(expectedRows: Int) {
        val dockTop = onNodeWithTag("command-dock").fetchSemanticsNode().positionInRoot.y
        val card =
            onAllNodes(
                SemanticsMatcher("link card or row") {
                    it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("decision-link-") == true
                },
            ).fetchSemanticsNodes()
        assertTrue(card.size == expectedRows + 1, "expected the card and $expectedRows rows, got ${card.size}")
        for (n in card) {
            assertTrue(
                n.unclippedBottom() <= dockTop + 0.5f,
                "${n.config[SemanticsProperties.TestTag]} ends at ${n.unclippedBottom()}, dock starts at $dockTop",
            )
        }
    }

    @Test
    fun inGloveDensityThreeLostAircraftFitWithFullSizeTargets() =
        runComposeUiTest {
            render(threeAircraftLost(), ConsoleUiState(introDismissed = true, selected = DroneId(2), density = DensityMode.Glove))
            assertEveryLinkDecisionFitsAboveTheDock(expectedRows = 3)
            val small =
                onAllNodes(hasClickAction()).fetchSemanticsNodes().filter { it.size.height < 56 * density.density - 0.5f }
            assertTrue(small.isEmpty(), "targets below 56 dp: ${small.map { it.config }}")
        }

    @Test
    fun onDesktopFourLostAircraftFitWithoutScrolling() =
        runComposeUiTest {
            render(linkLostWithATimedOutCommand(), ConsoleUiState(introDismissed = true, selected = DroneId(1)))
            assertEveryLinkDecisionFitsAboveTheDock(expectedRows = 4)
        }

    private fun ComposeUiTest.bounds(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun ComposeUiTest.nodesWithTagPrefix(prefix: String): List<SemanticsNode> =
        onAllNodes(
            SemanticsMatcher("tag starts with $prefix") { n ->
                n.config.getOrNull(SemanticsProperties.TestTag)?.let { it.startsWith(prefix) && !it.contains("-drone-") } == true
            },
        ).fetchSemanticsNodes()

    @Test
    fun decisionCardsTheSelectedDroneAndTheCommandDockAreFullyVisibleDuringALinkLoss() =
        runComposeUiTest {
            render1440x900()
            val root = bounds("console-root")
            val cards = nodesWithTagPrefix("decision-")
            assertTrue(cards.size >= 2, "expected the grouped link card and the timeout card, got ${cards.size}")
            for (card in cards) {
                val b = card.boundsInRoot
                assertTrue(b.bottom <= root.bottom + 0.5f, "a decision card ends below the window: $b (window ${root.bottom})")
            }
            val selected = bounds("selected-drone")
            assertTrue(selected.bottom <= root.bottom + 0.5f, "the selected drone ends below the window: $selected")
            val dock = bounds("command-dock")
            assertTrue(dock.bottom <= root.bottom + 0.5f && dock.top >= root.top, "the command dock is not fully in view: $dock")
        }

    @Test
    fun theMapIsTheLargestArea() =
        runComposeUiTest {
            render1440x900()
            val map = bounds("mission-map")
            val left = bounds("left-panel")
            val side = bounds("side-panel")
            val area = { r: Rect -> r.width * r.height }
            assertTrue(area(map) > area(left) && area(map) > area(side), "map $map, left $left, side $side")
        }
}
