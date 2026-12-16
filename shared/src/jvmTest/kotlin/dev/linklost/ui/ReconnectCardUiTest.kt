package dev.linklost.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleController
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.TickClock
import dev.linklost.designsystem.DensityMode
import dev.linklost.designsystem.LinkLostTheme
import dev.linklost.designsystem.ThemeMode
import kotlinx.coroutines.awaitCancellation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ReconnectCardUiTest {
    private val card =
        SemanticsMatcher("reconnect card") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("decision-reconnect-") == true }

    private fun simAfterReconnect(): ConsoleSimulation =
        ConsoleSimulation().apply {
            advanceBy(5_000)
            dispatch(ConsoleAction.DropLink)
            advanceBy(35_000)
        }

    private fun ComposeUiTest.count(m: SemanticsMatcher) = onAllNodes(m).fetchSemanticsNodes().size

    @Test
    fun rendersInDayNightAndGloveWithA56dpDismiss() =
        runComposeUiTest {
            val snap = simAfterReconnect().snapshot
            var mode by mutableStateOf(ConsoleUiState(introDismissed = true, theme = ThemeMode.Day))
            setContent { LinkLostTheme(theme = mode.theme, density = mode.density) { ConsoleScreen(snap, mode, {}) } }
            for (m in listOf(
                ThemeMode.Day to DensityMode.Desktop,
                ThemeMode.Night to DensityMode.Desktop,
                ThemeMode.Night to DensityMode.Glove,
            )) {
                mode = mode.copy(theme = m.first, density = m.second)
                waitForIdle()
                onNode(card).performScrollTo().assertIsDisplayed()
                onNode(hasText("While you were disconnected", substring = true)).assertIsDisplayed()
                // Badges come from the card's structured fields, one row per drone.
                val report = snap.decisions.single { it.reconnect != null }.reconnect!!
                for (d in report.drones) {
                    onNode(hasText(d.driftLabel()).and(hasAnyAncestor(hasTestTag("reconnect-${d.callsign}")))).assertExists()
                    onNode(hasText(d.batteryLabel()).and(hasAnyAncestor(hasTestTag("reconnect-${d.callsign}")))).assertExists()
                }
                onNode(hasText("Every command got an answer.").and(hasAnyAncestor(card))).assertExists()
                if (m.second == DensityMode.Glove) {
                    val dismiss = onNode(hasText("Dismiss").and(hasClickAction()).and(hasAnyAncestor(card))).fetchSemanticsNode()
                    assertTrue(dismiss.size.height >= 56 * density.density - 0.5f, "Dismiss is ${dismiss.size.height}px in glove")
                }
            }
        }

    @Test
    fun dismissRemovesTheCard() =
        runComposeUiTest {
            val controller = ConsoleController(simAfterReconnect(), TickClock { awaitCancellation() })
            setContent { LinkLostConsole(controller, ConsoleUiState(introDismissed = true)) }
            waitForIdle()
            assertEquals(1, count(card))
            onNode(hasText("Dismiss").and(hasClickAction()).and(hasAnyAncestor(card))).performScrollTo().performClick()
            runOnIdle { controller.step() }
            waitForIdle()
            assertEquals(0, count(card))
        }
}
