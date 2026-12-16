package dev.linklost.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ScrollWheel
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.linklost.core.console.ConsoleController
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.TickClock
import dev.linklost.core.epistemic.bestValue
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.Vec2
import kotlinx.coroutines.awaitCancellation
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/** Real pointer input on the map canvas; screen positions come from the same camera fit the map uses. */
@OptIn(ExperimentalTestApi::class)
class MapPointerTest {
    private fun ComposeUiTest.console(): ConsoleController {
        val controller = ConsoleController(ConsoleSimulation(), TickClock { awaitCancellation() })
        setContent { LinkLostConsole(controller, ConsoleUiState(introDismissed = true)) }
        steps(controller, 10)
        return controller
    }

    private fun ComposeUiTest.steps(
        c: ConsoleController,
        n: Int,
    ) {
        repeat(n) { runOnIdle { c.step() } }
        waitForIdle()
    }

    /** Screen offset (relative to the map node) of a world point, using the map's initial fit. */
    private fun ComposeUiTest.onMap(
        c: ConsoleController,
        p: Vec2,
    ): Offset {
        val size = onNodeWithTag("mission-map").fetchSemanticsNode().size
        val map = c.state.value.map
        val (x, y) =
            Camera
                .fit(
                    map.widthM,
                    map.heightM,
                    size.width.toFloat(),
                    size.height.toFloat(),
                ).toScreen(p, size.width.toFloat(), size.height.toFloat())
        return Offset(x, y)
    }

    private fun ComposeUiTest.toWorld(
        c: ConsoleController,
        o: Offset,
    ): Vec2 {
        val size = onNodeWithTag("mission-map").fetchSemanticsNode().size
        val map = c.state.value.map
        return Camera
            .fit(
                map.widthM,
                map.heightM,
                size.width.toFloat(),
                size.height.toFloat(),
            ).toWorld(o.x, o.y, size.width.toFloat(), size.height.toFloat())
    }

    @Test
    fun tapOnADroneSelectsItAtItsCurrentPosition() =
        runComposeUiTest {
            val c = console()
            steps(c, 150) // 15 s of flight: positions are far from where they were at first composition
            val swift =
                c.state.value
                    .drone(DroneId(3))!!
                    .position.bestValue!!
            onNodeWithTag("mission-map").performTouchInput { click(onMap(c, swift)) }
            waitForIdle()
            onNodeWithTag("drone-row-3").assertIsSelected()
        }

    @Test
    fun sidewaysScrollDoesNotZoom() =
        runComposeUiTest {
            val c = console()
            onNodeWithTag("mission-map").performMouseInput {
                // From a corner, a zoom would move every drone a long way from where the tap below expects it.
                moveTo(Offset(1f, 1f))
                scroll(1f, ScrollWheel.Horizontal)
            }
            waitForIdle()
            val swift =
                c.state.value
                    .drone(DroneId(3))!!
                    .position.bestValue!!
            onNodeWithTag("mission-map").performTouchInput { click(onMap(c, swift)) }
            waitForIdle()
            onNodeWithTag("drone-row-3").assertIsSelected()
        }

    @Test
    fun tapWhileEditingAddsAWaypoint() =
        runComposeUiTest {
            val c = console()
            onNodeWithTag("plan-edit").performScrollTo().performClick()
            onNodeWithText("4 waypoints", substring = true).assertExists()
            onNodeWithTag("mission-map").performTouchInput { click(onMap(c, Vec2(2_000.0, 1_000.0))) }
            waitForIdle()
            onNodeWithText("5 waypoints", substring = true).assertExists()
        }

    @Test
    fun dragMovesAWaypointToWhereThePointerIsReleased() =
        runComposeUiTest {
            val c = console()
            val first =
                c.state.value
                    .drone(DroneId(1))!!
                    .route
                    .first()
            onNodeWithTag("plan-edit").performScrollTo().performClick()
            val from = onMap(c, first)
            val to = from + Offset(60f, 40f)
            onNodeWithTag("mission-map").performTouchInput {
                down(from)
                moveTo(from + Offset(20f, 10f))
                moveTo(to)
                up()
            }
            waitForIdle()
            val expected = toWorld(c, to)
            onNodeWithTag("plan-review").performScrollTo().performClick()
            val row =
                onNodeWithTag("plan-review-list")
                    .fetchSemanticsNode()
                    .let { node ->
                        node.children
                            .first()
                            .config[SemanticsProperties.Text]
                            .joinToString()
                    }
            val e = Regex("E (\\d+) m").find(row)!!.groupValues[1].toDouble()
            val n = Regex("N (\\d+) m").find(row)!!.groupValues[1].toDouble()
            assertTrue(abs(e - expected.x) <= 2 && abs(n - expected.y) <= 2, "waypoint 1 is at ($e, $n), expected ~$expected")
            assertTrue(abs(e - first.x) > 20 || abs(n - first.y) > 20, "it actually moved from $first")
        }

    @Test
    fun tapAWaypointThenDeleteKeyRemovesIt() =
        runComposeUiTest {
            val c = console()
            val second =
                c.state.value
                    .drone(DroneId(1))!!
                    .route[1]
            onNodeWithTag("plan-edit").performScrollTo().performClick()
            onNodeWithTag("mission-map").performTouchInput { click(onMap(c, second)) }
            waitForIdle()
            onNodeWithText("Delete waypoint 2").assertExists()
            // Clicking Edit route moved focus to the button; keys go to the focused console root.
            onNodeWithTag("console-root").requestFocus()
            onNodeWithTag("console-root").performKeyInput { pressKey(Key.Delete) }
            waitForIdle()
            onNodeWithText("3 waypoints", substring = true).assertExists()
        }
}
