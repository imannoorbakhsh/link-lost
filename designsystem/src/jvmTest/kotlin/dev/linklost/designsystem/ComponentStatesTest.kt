package dev.linklost.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class ComponentStatesTest {
    @Test
    fun telemetryValueRendersEveryTrustState() =
        runComposeUiTest {
            setContent {
                LinkLostTheme {
                    Column {
                        TelemetryValue("A", Epistemic.Verified(1.0, 9_000), 10_000, { "v$it" })
                        TelemetryValue("B", Epistemic.Stale(2.0, 4_000), 10_000, { "v$it" })
                        TelemetryValue("C", Epistemic.Extrapolated(Vec2(1.0, 1.0), 4_000, 23.0), 10_000, { "pos" })
                        TelemetryValue("D", Epistemic.Lost(4.0, 0), 70_000, { "v$it" })
                    }
                }
            }
            onNodeWithText("v1.0").assertIsDisplayed()
            onNodeWithText("Stale · Last seen 00:06 ago").assertIsDisplayed()
            onNodeWithText("≈ pos").assertIsDisplayed()
            onNodeWithText("Extrapolated ±23 m · Last seen 00:06 ago").assertIsDisplayed()
            onNodeWithText("Lost · Last seen 01:10 ago").assertIsDisplayed()
        }

    @Test
    fun commandButtonNeverClaimsSuccessBeforeAcknowledgement() =
        runComposeUiTest {
            setContent {
                LinkLostTheme {
                    Column {
                        CommandStatus.entries.forEach { s -> CommandButton("Do ${s.name}", s, {}) }
                        CommandButton("Fresh", null, {})
                        CommandButton("Off", null, {}, enabled = false)
                    }
                }
            }
            onNodeWithText("Queued · waiting for link").assertIsDisplayed()
            onNodeWithText("Sent · awaiting acknowledgement").assertIsDisplayed()
            onNodeWithText("Acknowledged by drone").assertIsDisplayed()
            onNodeWithText("Timed out · outcome unknown").assertIsDisplayed()
            onNodeWithText("Failed").assertIsDisplayed()
            assertEquals(1, onAllNodesWithTextCount("Acknowledged by drone"))
        }

    private fun ComposeUiTest.onAllNodesWithTextCount(text: String): Int = onAllNodes(hasText(text)).fetchSemanticsNodes().size

    @Test
    fun slideToCommitDoesNotCommitOnTapButExposesAccessibleAction() =
        runComposeUiTest {
            var commits = 0
            setContent {
                LinkLostTheme(density = DensityMode.Glove) {
                    SlideToCommit("return home", { commits++ })
                }
            }
            onNodeWithTag("slide-return home").performClick()
            assertEquals(0, commits, "a tap must not commit")
            onNodeWithTag("slide-return home").performSemanticsAction(SemanticsActions.OnClick)
            assertEquals(1, commits)
        }

    @Test
    fun disabledSlideHasNoAction() =
        runComposeUiTest {
            setContent {
                LinkLostTheme(density = DensityMode.Glove) {
                    SlideToCommit("hold", {}, enabled = false)
                }
            }
            val node = onNodeWithTag("slide-hold").fetchSemanticsNode()
            assertEquals(false, node.config.contains(SemanticsActions.OnClick))
        }
}
