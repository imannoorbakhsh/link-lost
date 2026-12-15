package dev.linklost.core

import dev.linklost.core.command.CommandKind
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.console.BuiltInScenarios
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.console.FaultEvent
import dev.linklost.core.console.FaultKind
import dev.linklost.core.console.FaultTarget
import dev.linklost.core.epistemic.EpistemicKind
import dev.linklost.core.epistemic.kind
import dev.linklost.core.model.DroneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinkAndSensorFaultTest {
    private val kestrel = DroneId(1)
    private val heron = DroneId(2)
    private val swift = DroneId(3)
    private val plover = DroneId(4)

    private fun ConsoleSimulation.runUntil(ms: Long): ConsoleSnapshot {
        while (snapshot.nowMs < ms) tick()
        return snapshot
    }

    private fun ConsoleSimulation.fault(
        kind: FaultKind,
        target: FaultTarget,
        durationMs: Long? = null,
        value: Double? = null,
    ) = dispatch(ConsoleAction.InjectFault(FaultEvent(0, target, kind, durationMs, value)))

    private fun warmedUp() = ConsoleSimulation().apply { runUntil(3_000) }

    @Test
    fun byDefaultEveryLinkIsUpAndNobodyRoutesThroughTheRelay() {
        val s = warmedUp().snapshot
        assertTrue(s.link.up)
        assertTrue(s.drones.all { it.link.uplinkUp && it.link.downlinkUp && !it.link.viaRelay })
        assertEquals(listOf(heron), s.drones.filter { it.link.isRelay }.map { it.id })
    }

    @Test
    fun uplinkDownAloneQueuesCommandsWhileTelemetryKeepsArriving() {
        val sim = warmedUp()
        sim.fault(FaultKind.UplinkDown, FaultTarget.Drone(heron))
        sim.tick()
        sim.dispatch(ConsoleAction.IssueCommand(heron, CommandKind.HoldPosition))
        sim.dispatch(ConsoleAction.IssueCommand(kestrel, CommandKind.HoldPosition))
        val s = sim.runUntil(sim.snapshot.nowMs + 3_000)
        assertEquals(EpistemicKind.Verified, s.drone(heron)!!.batteryPct.kind, "Heron still reports")
        assertEquals(CommandStatus.Queued, s.commands.single { it.droneId == heron }.status, "but cannot be commanded")
        assertEquals(CommandStatus.Acknowledged, s.commands.single { it.droneId == kestrel }.status, "Kestrel is unaffected")
        assertTrue(!s.link.up && !s.drone(heron)!!.link.uplinkUp && s.drone(heron)!!.link.downlinkUp)
    }

    @Test
    fun downlinkDownAloneSendsCommandsButNothingComesBack() {
        val sim = warmedUp()
        sim.fault(FaultKind.DownlinkDown, FaultTarget.Drone(heron))
        sim.tick()
        sim.dispatch(ConsoleAction.IssueCommand(heron, CommandKind.HoldPosition))
        val s = sim.runUntil(sim.snapshot.nowMs + 10_000)
        assertEquals(CommandStatus.TimedOut, s.commands.single().status, "sent, never acknowledged: outcome unknown")
        assertTrue(s.drone(heron)!!.batteryPct.kind != EpistemicKind.Verified, "no telemetry from Heron")
        assertEquals(EpistemicKind.Verified, s.drone(kestrel)!!.batteryPct.kind)
    }

    @Test
    fun aDownRelayTakesItsDronesWithItInOneCard() {
        val sim = warmedUp()
        sim.fault(FaultKind.RouteViaRelay, FaultTarget.Drone(swift))
        sim.fault(FaultKind.RouteViaRelay, FaultTarget.Drone(plover))
        sim.tick()
        sim.fault(FaultKind.LinkDown, FaultTarget.Relay)
        val s = sim.runUntil(sim.snapshot.nowMs + 31_000)
        val link = s.decisions.filter { it.id.startsWith("link-") }
        assertEquals(1, link.size, link.toString())
        assertEquals(setOf(heron, swift, plover), link.single().droneIds.toSet())
        assertTrue(link.single().title.startsWith("Relay Heron down: no link to 3 drones"), link.single().title)
        assertEquals(EpistemicKind.Verified, s.drone(kestrel)!!.position.kind, "Kestrel is direct and fine")
    }

    @Test
    fun independentCausesAtTheSameMomentStaySeparate() {
        val sim = warmedUp()
        sim.fault(FaultKind.RouteViaRelay, FaultTarget.Drone(swift))
        sim.tick()
        sim.fault(FaultKind.LinkDown, FaultTarget.Relay)
        sim.fault(FaultKind.LinkDown, FaultTarget.Drone(kestrel))
        val link = sim.runUntil(sim.snapshot.nowMs + 31_000).decisions.filter { it.id.startsWith("link-") }
        assertEquals(setOf(setOf(heron, swift), setOf(kestrel)), link.map { it.droneIds.toSet() }.toSet())
    }

    @Test
    fun aFullLossRateSilencesALinkAndPartialLossIsDeterministic() {
        val full = warmedUp()
        full.fault(FaultKind.LossRate, FaultTarget.Drone(plover), value = 1.0)
        // Packets already on the air when the loss starts still arrive; wait out the 200 ms in flight.
        val before = full.runUntil(full.snapshot.nowMs + 500).drone(plover)!!.lastReceivedAtMs
        assertEquals(before, full.runUntil(full.snapshot.nowMs + 2_000).drone(plover)!!.lastReceivedAtMs, "nothing arrives")

        fun partial(): List<Long?> =
            warmedUp().run {
                fault(FaultKind.LossRate, FaultTarget.Drone(plover), value = 0.5)
                (1..30).map { tick().drone(plover)!!.lastReceivedAtMs }
            }
        val a = partial()
        assertEquals(a, partial(), "same seed, same losses")
        assertTrue(a.zipWithNext().any { (x, y) -> x == y }, "some packets were lost")
        assertTrue(a.zipWithNext().any { (x, y) -> x != y }, "some arrived")
    }

    @Test
    fun extraLatencyOnOneLinkDelaysOnlyThatDrone() {
        val sim = warmedUp()
        sim.fault(FaultKind.Latency, FaultTarget.Drone(swift), value = 1_500.0)
        val s = sim.runUntil(sim.snapshot.nowMs + 3_000)
        assertEquals(1_700L, s.drone(swift)!!.link.latencyMs)
        val swiftAge = s.nowMs - s.drone(swift)!!.batteryPct.lastSeenAtMs!!
        val kestrelAge = s.nowMs - s.drone(kestrel)!!.batteryPct.lastSeenAtMs!!
        assertTrue(swiftAge >= 1_500 && kestrelAge < 500, "swift $swiftAge ms, kestrel $kestrelAge ms")
    }

    @Test
    fun gnssLostOnOneDroneOnlyEstimatesItsPositionAndRaisesItsOwnCard() {
        val sim = warmedUp()
        sim.fault(FaultKind.GnssLost, FaultTarget.Drone(swift))
        val s = sim.runUntil(sim.snapshot.nowMs + 6_000)
        assertEquals(EpistemicKind.Extrapolated, s.drone(swift)!!.position.kind)
        assertEquals(EpistemicKind.Verified, s.drone(swift)!!.batteryPct.kind, "the rest of Swift's telemetry is live")
        assertEquals(EpistemicKind.Verified, s.drone(kestrel)!!.position.kind)
        assertNotNull(s.decisions.singleOrNull { it.title == "Swift: GNSS lost, link fine" })
    }

    @Test
    fun aStuckBatterySensorGoesStaleAloneAndItsCardLeavesWhenFixed() {
        val sim = warmedUp()
        sim.fault(FaultKind.BatterySensorStale, FaultTarget.Drone(kestrel))
        val s = sim.runUntil(sim.snapshot.nowMs + 11_000)
        assertEquals(EpistemicKind.Stale, s.drone(kestrel)!!.batteryPct.kind)
        assertEquals(EpistemicKind.Verified, s.drone(kestrel)!!.position.kind)
        assertNotNull(s.decisions.singleOrNull { it.title == "Kestrel: battery reading stuck" })
        sim.fault(FaultKind.ClearSensorFaults, FaultTarget.Drone(kestrel))
        val fixed = sim.runUntil(sim.snapshot.nowMs + 1_000)
        assertEquals(EpistemicKind.Verified, fixed.drone(kestrel)!!.batteryPct.kind)
        assertNull(fixed.decisions.singleOrNull { it.title == "Kestrel: battery reading stuck" }, "withdrawn once the sensor works")
    }

    @Test
    fun aFailedCameraLosesTheVideoWhileTelemetryStaysLive() {
        val sim = warmedUp()
        sim.fault(FaultKind.CameraFailed, FaultTarget.Drone(plover))
        val s = sim.runUntil(sim.snapshot.nowMs + 6_000)
        assertTrue(s.drone(plover)!!.video.kind == EpistemicKind.Stale, "video ${s.drone(plover)!!.video.kind}")
        assertEquals(EpistemicKind.Verified, s.drone(plover)!!.mode.kind)
        assertNotNull(s.decisions.singleOrNull { it.title == "Plover: camera feed stopped" })
    }

    @Test
    fun resetClearsLinksRoutingAndSensors() {
        val sim = warmedUp()
        sim.fault(FaultKind.RouteViaRelay, FaultTarget.All)
        sim.fault(FaultKind.LinkDown, FaultTarget.Relay)
        sim.fault(FaultKind.GnssLost, FaultTarget.All)
        sim.tick()
        sim.dispatch(ConsoleAction.ResetChaos)
        val s = sim.runUntil(sim.snapshot.nowMs + 3_000)
        assertTrue(s.link.up && s.drones.none { it.link.viaRelay })
        assertTrue(s.drones.all { it.position.kind == EpistemicKind.Verified })
    }

    @Test
    fun theRelayScenarioRunsFromItsJsonAndRaisesOneCard() {
        val script = BuiltInScenarios.all.single { it.name == "relay-outage" }
        val sim = ConsoleSimulation()
        var next = 0
        while (sim.snapshot.nowMs < 40_000) {
            val due = script.events.drop(next).takeWhile { it.atMs <= sim.snapshot.nowMs }
            due.flatMap { it.toActions() }.forEach(sim::dispatch)
            next += due.size
            sim.tick()
        }
        val link = sim.snapshot.decisions.filter { it.id.startsWith("link-") }
        assertEquals(1, link.size)
        assertTrue(link.single().title.startsWith("Relay Heron down"), link.single().title)
    }
}
