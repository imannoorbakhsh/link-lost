package dev.linklost.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.Vec2
import dev.linklost.designsystem.LinkLostTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@OptIn(ExperimentalTestApi::class)
class MapSemanticsTest {
    private val drone = ConsoleSimulation().advanceBy(5_000).drone(DroneId(2))!!

    @Test
    fun aDroneIsDescribedWithItsTrustErrorAndAge() {
        fun say(position: Epistemic<Vec2>) = droneDescription(drone.copy(position = position), nowMs = 100_000)
        assertEquals("Drone 2, verified, last seen 0 s", say(Epistemic.Verified(Vec2.ZERO, 99_700)))
        assertEquals("Drone 2, stale, last seen 12 s", say(Epistemic.Stale(Vec2.ZERO, 88_000)))
        assertEquals("Drone 2, estimated, error 114 m, last seen 38 s", say(Epistemic.Extrapolated(Vec2.ZERO, 62_000, 114.2)))
        assertEquals("Drone 2, lost, last seen 74 s", say(Epistemic.Lost(Vec2.ZERO, 26_000)))
        assertEquals("Drone 2, lost, never seen", say(Epistemic.Lost(null, null)))
    }

    @Test
    fun everyDroneOnTheMapIsItsOwnSelectableNode() =
        runComposeUiTest {
            val sim = ConsoleSimulation().apply { advanceBy(5_000) }
            sim.dispatch(ConsoleAction.DropLink)
            val s = sim.advanceBy(10_000)
            var ui by mutableStateOf(ConsoleUiState(introDismissed = true))
            setContent { LinkLostTheme { ConsoleScreen(s, ui, { ui = ui.reduce(it).state }) } }
            for (d in s.drones) onNodeWithTag("map-symbol-${d.id.number}").assertContentDescriptionEquals(droneDescription(d, s.nowMs))
            onNodeWithTag("map-symbol-1").assertIsSelected()
            onNodeWithTag("map-symbol-3").performSemanticsAction(SemanticsActions.OnClick)
            onNodeWithTag("map-symbol-3").assertIsSelected()
            onNodeWithTag("drone-row-3").assertIsSelected()
        }

    @Test
    fun theLastFixIsTheLastVerifiedPositionAndStaysPutWhileEstimating() {
        val sim = ConsoleSimulation()
        var t = MotionTracker()
        repeat(50) { t = t.update(sim.tick()) }
        val kestrel = DroneId(1)
        sim.dispatch(ConsoleAction.DropLink)
        // The last reports already in flight still arrive, so compare against the last verified position actually shown.
        var lastVerified: Vec2? = null
        repeat(100) {
            val s = sim.tick()
            (s.drone(kestrel)!!.position as? Epistemic.Verified)?.let { lastVerified = it.value }
            t = t.update(s)
        }
        assertNotNull(lastVerified)
        assertEquals(lastVerified, t.motion.getValue(kestrel).lastFix)
    }
}
