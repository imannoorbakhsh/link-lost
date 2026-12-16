package dev.linklost.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.linklost.core.command.CommandKind
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.epistemic.bestValue
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.Vec2
import dev.linklost.designsystem.LinkLostTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every figure on screen comes from the snapshot. The test feeds values the simulation never produces and looks for exactly
 * those on screen: a number typed into the UI, or copied from the design, would not follow.
 */
@OptIn(ExperimentalTestApi::class)
class DataHonestyTest {
    private val kestrel = DroneId(1)

    private fun unusual(): ConsoleSnapshot {
        val s = ConsoleSimulation().advanceBy(5_000)
        val at = s.nowMs - 400
        return s.copy(
            latencyMs = 137,
            drones =
                s.drones.map { d ->
                    if (d.id != kestrel) {
                        d
                    } else {
                        d.copy(
                            position = Epistemic.Verified(s.map.home + Vec2(0.0, 1_234.0), at),
                            batteryPct = Epistemic.Verified(37.0, at),
                            altitudeM = Epistemic.Verified(461.0, at),
                            headingDeg = Epistemic.Verified(7.0, at),
                        )
                    }
                },
        )
    }

    private fun ComposeUiTest.texts(): List<String> =
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .flatMap { n ->
                n.config
                    .getOrNull(SemanticsProperties.Text)
                    .orEmpty()
                    .map { it.text }
            }

    @Test
    fun theScreenFollowsTheSnapshot() =
        runComposeUiTest {
            val s = unusual()
            val home = s.map.home
            setContent {
                LinkLostTheme {
                    ConsoleScreen(s, ConsoleUiState(introDismissed = true), {}, motion = mapOf(kestrel to Motion(Vec2(3.0, 4.0))))
                }
            }
            val shown = texts()
            // Latency, battery (roster and facts), altitude, heading, age, speed from the derived motion, and the position itself.
            for (expected in listOf("137", "37", "461", "007", "0.4", "5.0", "${(home.y + 1_234).toInt()}")) {
                assertTrue(expected in shown, "'$expected' is in the snapshot but not on screen: $shown")
            }
            assertTrue(shown.count { it == "37" } >= 2, "roster and facts read the same battery value")
        }

    @Test
    fun theReviewComputesTheReturnFromTheSnapshot() =
        runComposeUiTest {
            val s = unusual()
            val armed = ConsoleUiState(introDismissed = true, staged = StagedCommand(kestrel, CommandKind.ReturnHome))
            setContent { LinkLostTheme { ConsoleScreen(s, armed, {}, motion = mapOf(kestrel to Motion(Vec2(0.0, -10.0)))) } }
            val shown = texts()
            assertTrue("1.2" in shown, "1 234 m home is 1.2 km: $shown")
            assertTrue("02:03" in shown, "1 234 m at 10 m/s is 123 s: $shown")
            assertEquals(0, shown.count { "arrival" in it }, "battery on arrival is not in the snapshot, so it must not be shown")
        }

    @Test
    fun theGeofenceResultIsOnlyPlainWhenTheStartIsVerified() =
        runComposeUiTest {
            val verified = unusual()
            val estimated =
                verified.copy(
                    drones =
                        verified.drones.map { d ->
                            if (d.id != kestrel) d else d.copy(position = Epistemic.Stale(d.position.bestValue!!, verified.nowMs - 5_000))
                        },
                )
            val armed = ConsoleUiState(introDismissed = true, staged = StagedCommand(kestrel, CommandKind.ReturnHome))
            var snapshot by mutableStateOf(verified)
            setContent { LinkLostTheme { ConsoleScreen(snapshot, armed, {}, motion = mapOf(kestrel to Motion(Vec2(0.0, -10.0)))) } }
            assertTrue("clear" in texts(), "a verified start is a plain result: ${texts()}")
            snapshot = estimated
            waitForIdle()
            assertTrue("≈ clear" in texts(), "a stale start must be marked as an estimate: ${texts()}")
            assertEquals(0, texts().count { it == "clear" })
        }

    @Test
    fun withoutAKnownSpeedNoSpeedAndNoTimeAreShown() =
        runComposeUiTest {
            val armed = ConsoleUiState(introDismissed = true, staged = StagedCommand(kestrel, CommandKind.ReturnHome))
            setContent { LinkLostTheme { ConsoleScreen(unusual(), armed, {}) } }
            assertEquals(0, texts().count { it == "Time at current speed" })
        }
}
