package dev.linklost.ui

import dev.linklost.core.command.CommandKind
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.model.DroneId
import kotlin.test.Test
import kotlin.test.assertTrue

class MotionTrackerTest {
    private fun track(
        sim: ConsoleSimulation,
        ms: Long,
        start: MotionTracker = MotionTracker(),
    ): MotionTracker {
        var t = start
        val end = sim.snapshot.nowMs + ms
        while (sim.snapshot.nowMs < end) t = t.update(sim.tick())
        return t
    }

    @Test
    fun noMotionUntilReportsSpanASecond() {
        val sim = ConsoleSimulation()
        assertTrue(track(sim, 500).motion.isEmpty())
        assertTrue(track(sim, 2_000).motion.size == 4)
    }

    @Test
    fun cruisingDronesShowARealisticSpeed() {
        val m = track(ConsoleSimulation(), 5_000).motion
        for ((id, motion) in m) assertTrue(motion.velocity.length in 5.0..30.0, "$id at ${motion.velocity.length} m/s")
    }

    @Test
    fun aHoldingDroneSlowsToAlmostZero() {
        val sim = ConsoleSimulation()
        var t = track(sim, 3_000)
        sim.dispatch(ConsoleAction.IssueCommand(DroneId(1), CommandKind.HoldPosition))
        t = track(sim, 10_000, t)
        assertTrue(
            t.motion
                .getValue(DroneId(1))
                .velocity.length < 0.5,
            "holding: ${t.motion[DroneId(1)]}",
        )
    }

    @Test
    fun withoutReportsTheLastMotionIsKeptAndNotRefreshed() {
        val sim = ConsoleSimulation()
        val before = track(sim, 3_000)
        sim.dispatch(ConsoleAction.DropLink)
        val during = track(sim, 10_000, before)
        val kestrel = DroneId(1)
        // During the outage the position is extrapolated; the motion may follow the estimate but never jumps.
        val a = before.motion.getValue(kestrel).velocity
        val b = during.motion.getValue(kestrel).velocity
        assertTrue((a - b).length < 1.0, "velocity jumped from $a to $b")
    }
}
