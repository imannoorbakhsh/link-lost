package dev.linklost.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.model.Vec2
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Focus, hover, disabled and "nothing jumps", checked on the drawn pixels and measured sizes, not on the code's intent. */
@OptIn(ExperimentalTestApi::class)
class InteractionStatesTest {
    private fun Color.near(o: Color) = abs(red - o.red) < 0.03f && abs(green - o.green) < 0.03f && abs(blue - o.blue) < 0.03f

    private fun ComposeUiTest.pixel(
        tag: String,
        x: Int,
        y: Int? = null,
    ): Color = onNodeWithTag(tag).captureToImage().toPixelMap().let { it[x, y ?: (it.height / 2)] }

    @Test
    fun keyboardFocusIsVisibleOnEveryEmphasisInBothThemes() {
        for (mode in ThemeMode.entries) {
            for (emphasis in Emphasis.entries) {
                runComposeUiTest {
                    val p = Tokens.palette(mode)
                    setContent {
                        LinkLostTheme(theme = mode) {
                            Box(Modifier.background(p.surface)) { LlButton("Go", {}, Modifier.testTag("b"), emphasis) }
                        }
                    }
                    if (emphasis != Emphasis.Primary) assertTrue(!pixel("b", 1).near(p.accent), "$mode $emphasis shows a ring unfocused")
                    onNodeWithTag("b").requestFocus()
                    waitForIdle()
                    // 2 px of accent on the edge, then a contrasting line, so the ring also shows on an accent-filled button.
                    assertTrue(pixel("b", 0).near(p.accent) && pixel("b", 1).near(p.accent), "$mode $emphasis: no accent ring")
                    assertTrue(pixel("b", 2).near(p.onAccent), "$mode $emphasis: no contrast line inside the ring")
                }
            }
        }
    }

    @Test
    fun hoverChangesTheFill() =
        runComposeUiTest {
            val p = Tokens.palette(ThemeMode.Night)
            setContent {
                LinkLostTheme(
                    ThemeMode.Night,
                ) { Box(Modifier.background(p.surface)) { LlButton("Go", {}, Modifier.testTag("b")) } }
            }
            assertTrue(pixel("b", 4).near(p.elevated))
            onNodeWithTag("b").performMouseInput { moveTo(center) }
            waitForIdle()
            assertTrue(pixel("b", 4).near(p.selected), "hover must be visible")
        }

    @Test
    fun disabledIsNotJustAColour() =
        runComposeUiTest {
            val p = Tokens.palette(ThemeMode.Night)
            setContent {
                LinkLostTheme(ThemeMode.Night) {
                    Box(Modifier.background(p.surface)) { LlButton("Go", {}, Modifier.testTag("b").width(120.dp), enabled = false) }
                }
            }
            onNodeWithTag("b").assertIsNotEnabled()
            assertTrue(pixel("b", 4).near(p.surface), "a disabled button has no fill")
            // The outline is dotted: walking along the top edge finds both line and gap.
            val top = onNodeWithTag("b").captureToImage().toPixelMap()
            val edge = (10 until top.width - 10).map { top[it, 0].near(p.surface) }
            assertTrue(true in edge && false in edge, "a disabled button has a dotted outline")
        }

    @Test
    fun aRosterRowKeepsItsHeightWhateverItsCommandDoes() =
        runComposeUiTest {
            var command by mutableStateOf<RosterCommand?>(null)
            setContent {
                LinkLostTheme {
                    Column(Modifier.width(LinkLost.layout.railKnow)) {
                        RosterRow(
                            "Drone 1",
                            Epistemic.Verified(Vec2.ZERO, 9_900),
                            10_000,
                            "Kestrel",
                            Epistemic.Verified(80.0, 9_900),
                            command,
                            selected = false,
                            onClick = {},
                            modifier = Modifier.testTag("row"),
                        )
                    }
                }
            }
            val empty = onNodeWithTag("row").fetchSemanticsNode().size
            for (status in CommandStatus.entries) {
                command = RosterCommand("Hold position", Progress("expires in", 12), status.style())
                waitForIdle()
                assertEquals(empty, onNodeWithTag("row").fetchSemanticsNode().size, "$status moved the row")
            }
        }

    @Test
    fun countdownsAndAgesKeepTheirWidthAsDigitsChange() =
        runComposeUiTest {
            var seconds by mutableStateOf(10L)
            setContent {
                LinkLostTheme {
                    Column {
                        ProgressText(Progress("expires in", seconds), Modifier.testTag("progress"))
                        ValueSlot(ageMeasure(seconds * 1_000), Modifier.testTag("age"))
                    }
                }
            }
            val before = listOf("progress", "age").map { onNodeWithTag(it).fetchSemanticsNode().size }
            for (next in listOf(9L, 1L, 0L)) {
                seconds = next
                waitForIdle()
                assertEquals(
                    before,
                    listOf("progress", "age").map { onNodeWithTag(it).fetchSemanticsNode().size },
                    "width changed at $next",
                )
            }
        }

    @Test
    fun onlyTheRecommendedActionSaysSo() =
        runComposeUiTest {
            setContent {
                LinkLostTheme { ActionRow(listOf(DecisionAction("Return home", {}, recommended = true), DecisionAction("Hold", {}))) }
            }
            assertEquals(1, onAllNodes(hasText("Recommended")).fetchSemanticsNodes().size)
        }
}
