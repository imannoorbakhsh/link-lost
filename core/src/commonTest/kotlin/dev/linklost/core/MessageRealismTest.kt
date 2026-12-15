package dev.linklost.core

import dev.linklost.core.command.CommandKind
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.FaultEvent
import dev.linklost.core.console.FaultKind
import dev.linklost.core.console.FaultTarget
import dev.linklost.core.console.ScenarioJson
import dev.linklost.core.epistemic.EpistemicKind
import dev.linklost.core.epistemic.kind
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.DroneMode
import dev.linklost.core.sim.CommandUplink
import dev.linklost.core.sim.FaultInjector
import dev.linklost.core.sim.Scenario
import dev.linklost.core.sim.SimEngine
import dev.linklost.core.sim.World
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MessageRealismTest {
    private val kestrel = DroneId(1)

    private fun World.inject(
        kind: FaultKind,
        value: Double? = null,
        target: FaultTarget = FaultTarget.Drone(kestrel),
    ): World = FaultInjector.inject(this, FaultEvent(0, target, kind, value = value))

    private fun World.run(
        ms: Long,
        actions: List<ConsoleAction> = emptyList(),
    ): World {
        var w = SimEngine.step(this, actions)
        repeat((ms / World.TICK_MS).toInt() - 1) { w = SimEngine.step(w, emptyList()) }
        return w
    }

    private fun start(): World = Scenario.initialWorld(ConsoleSimulation.DEFAULT_SEED).run(2_000)

    @Test
    fun aCommandDeliveredTwiceRunsOnce() {
        var w = start().inject(FaultKind.DuplicateRate, 1.0)
        w = w.run(100, listOf(ConsoleAction.IssueCommand(kestrel, CommandKind.HoldPosition)))
        assertEquals(2, w.inFlight.filterIsInstance<CommandUplink>().size, "every packet is duplicated")
        w = w.run(2_000)
        assertEquals(
            CommandStatus.Acknowledged,
            w.ground.commands
                .single()
                .status,
        )
        assertEquals(1, w.drone(kestrel).handled.size, "one command id handled once")
        assertEquals(DroneMode.Hold, w.drone(kestrel).mode)
    }

    @Test
    fun lostRepliesAreRetransmittedAndTheDroneStillRunsTheCommandOnce() {
        // Replies are lost until a moment after the first send; the ground retransmits, the drone answers again.
        var w = start().inject(FaultKind.DownlinkDown)
        w = w.run(100, listOf(ConsoleAction.IssueCommand(kestrel, CommandKind.ReturnHome)))
        w = w.run(1_000)
        assertEquals(DroneMode.ReturnHome, w.drone(kestrel).mode, "first copy executed")
        val holdPoint = w.drone(kestrel).holdPoint
        w = w.inject(FaultKind.LinkRestore).run(3_000)
        assertEquals(
            CommandStatus.Acknowledged,
            w.ground.commands
                .single()
                .status,
            "a retransmission got the reply through",
        )
        assertEquals(1, w.drone(kestrel).handled.size)
        assertEquals(holdPoint, w.drone(kestrel).holdPoint, "the retransmission did not run it again")
    }

    @Test
    fun aRetransmissionAfterExpiryIsRefusedSoNothingFiresLate() {
        // Uplink to the drone is gone (no copy arrives); replies could get through. After 8 s the ground gives up.
        var w = start().inject(FaultKind.UplinkDown)
        w = w.run(100, listOf(ConsoleAction.IssueCommand(kestrel, CommandKind.HoldPosition)))
        assertEquals(
            CommandStatus.Queued,
            w.ground.commands
                .single()
                .status,
            "uplink down: nothing is sent",
        )
        w = w.run(21_000)
        assertEquals(
            CommandStatus.TimedOut,
            w.ground.commands
                .single()
                .status,
        )
        // A stale copy that reaches the drone late anyway is refused by its expiry check.
        val late = CommandUplink(w.nowMs, w.ground.commands.single())
        w = w.inject(FaultKind.LinkRestore).copy(inFlight = listOf(late)).run(500)
        assertEquals(DroneMode.Route, w.drone(kestrel).mode)
    }

    @Test
    fun jitterReordersPacketsButTheGroundNeverGoesBackwards() {
        var w = start().inject(FaultKind.Jitter, 900.0)
        var lastSeq = -1L
        var regressions = 0
        repeat(80) {
            w = SimEngine.step(w, emptyList())
            val seq = w.ground.telemetry[kestrel]!!.seq
            if (seq < lastSeq) regressions++
            lastSeq = seq
        }
        assertEquals(0, regressions, "the kept report only ever moves forward")
        val arrivals = w.inFlight.filter { it is dev.linklost.core.sim.TelemetryPacket && it.droneId == kestrel }.map { it.deliverAtMs }
        assertTrue(arrivals.zipWithNext().any { (a, b) -> b < a }, "in-flight packets really are out of order")
    }

    @Test
    fun aDroneClockAheadNeverMakesDataLookFresherThanItsArrival() {
        val sim = ConsoleSimulation()
        sim.advanceBy(2_000)
        sim.dispatch(ConsoleAction.InjectFault(FaultEvent(0, FaultTarget.Drone(kestrel), FaultKind.ClockOffset, value = 5_000.0)))
        val s = sim.advanceBy(2_000)
        val seen = s.drone(kestrel)!!.batteryPct.lastSeenAtMs!!
        assertTrue(seen <= s.nowMs, "last seen $seen is not in the future (now ${s.nowMs})")
        assertEquals(EpistemicKind.Verified, s.drone(kestrel)!!.batteryPct.kind)
    }

    @Test
    fun aDroneClockBehindMakesItsDataLookOlderTheLimitWeDocument() {
        val sim = ConsoleSimulation()
        sim.advanceBy(2_000)
        sim.dispatch(ConsoleAction.InjectFault(FaultEvent(0, FaultTarget.Drone(kestrel), FaultKind.ClockOffset, value = -5_000.0)))
        val s = sim.advanceBy(2_000)
        assertEquals(EpistemicKind.Stale, s.drone(kestrel)!!.batteryPct.kind, "honest about its timestamps, so it reads as old")
        assertEquals(EpistemicKind.Verified, s.drone(DroneId(2))!!.batteryPct.kind)
    }

    @Test
    fun theNewFaultsValidateTheirValues() {
        fun ok(json: String) = ScenarioJson.parse("""{ "name": "t", "title": "T", "events": [ $json ] }""") is ScenarioJson.Result.Ok
        assertTrue(ok("""{ "atMs": 0, "target": "all", "fault": "jitter", "value": 500 }"""))
        assertTrue(ok("""{ "atMs": 0, "target": "all", "fault": "duplicateRate", "value": 0.2 }"""))
        assertTrue(ok("""{ "atMs": 0, "target": "kestrel", "fault": "clockOffset", "value": -3000 }"""))
        assertTrue(!ok("""{ "atMs": 0, "target": "all", "fault": "jitter", "value": 20000 }"""))
        assertTrue(!ok("""{ "atMs": 0, "target": "all", "fault": "duplicateRate", "value": 2 }"""))
        assertTrue(!ok("""{ "atMs": 0, "target": "all", "fault": "jitter" }"""), "needs a value")
    }
}
