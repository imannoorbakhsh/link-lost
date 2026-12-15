package dev.linklost.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.VideoFrame
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.model.Vec2
import dev.linklost.designsystem.LinkLostTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class VideoPanelTest {
    private val frame = VideoFrame(Vec2(1_000.0, 1_000.0), 90.0, capturedAtMs = 10_000)

    @Test
    fun stateTextForEveryTrustLevel() {
        assertEquals("LIVE · simulated feed", videoStateText(Epistemic.Verified(frame, 10_000), 10_500))
        assertEquals("STILL FRAME · 00:12 old", videoStateText(Epistemic.Stale(frame, 10_000), 22_000))
        assertEquals("NO VIDEO · last frame 01:05 ago", videoStateText(Epistemic.Lost(frame, 10_000), 75_000))
        assertEquals("NO VIDEO · never received", videoStateText(Epistemic.Lost<VideoFrame>(null, null), 75_000))
    }

    @Test
    fun panelRendersLiveStaleAndLost() =
        runComposeUiTest {
            val map = ConsoleSimulation().snapshot.map
            setContent {
                LinkLostTheme {
                    Column {
                        VideoPanel(Epistemic.Verified(frame, 10_000), map, 10_500)
                        VideoPanel(Epistemic.Stale(frame, 10_000), map, 22_000)
                        VideoPanel(Epistemic.Lost(frame, 10_000), map, 75_000)
                    }
                }
            }
            val texts =
                onAllNodesWithTag("video-state").fetchSemanticsNodes().map {
                    it.config[SemanticsProperties.Text].joinToString()
                }
            assertEquals(listOf("LIVE · simulated feed", "STILL FRAME · 00:12 old", "NO VIDEO · last frame 01:05 ago"), texts)
        }
}
