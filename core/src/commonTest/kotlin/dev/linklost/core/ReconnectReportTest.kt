package dev.linklost.core

import dev.linklost.core.command.CommandKind
import dev.linklost.core.console.CompassPoint
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.console.DecisionChoice
import dev.linklost.core.console.DroneReconnect
import dev.linklost.core.console.ExpiredCommand
import dev.linklost.core.console.Severity
import dev.linklost.core.epistemic.bestValue
import dev.linklost.core.model.DroneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ReconnectReportTest {
    private fun ConsoleSimulation.runUntil(ms: Long): ConsoleSnapshot {
        while (snapshot.nowMs < ms) tick()
        return snapshot
    }

    private fun ConsoleSnapshot.reports() = decisions.filter { it.id.startsWith("reconnect-") }

    @Test
    fun oneReportWhenTheLinkReturnsWithPositionsBatteryAndExpiredCommands() {
        val sim = ConsoleSimulation()
        sim.runUntil(5_000)
        sim.dispatch(ConsoleAction.DropLink)
        sim.dispatch(ConsoleAction.IssueCommand(DroneId(1), CommandKind.HoldPosition)) // queues, expires at 20 s
        sim.tick()
        assertTrue(sim.runUntil(30_000).reports().isEmpty(), "nothing while still disconnected")
        val back = sim.runUntil(40_000)
        val report = back.reports().single()
        assertEquals(Severity.Info, report.severity)
        assertTrue(report.title.startsWith("While you were disconnected · link down 00:3"), report.title)
        for (name in listOf("Kestrel", "Heron", "Swift", "Plover")) {
            assertTrue(report.detail.lines().any { it.startsWith("$name: ") && "battery" in it && "%" in it }, "line for $name")
        }
        assertTrue(report.detail.lines().any { it.contains(" of its last estimate") || it.contains("where estimated") })
        assertTrue("Expired while down: Kestrel Hold position" in report.detail, report.detail)
        assertEquals(listOf<DecisionChoice>(DecisionChoice.Dismiss), report.choices)

        val fields = assertNotNull(report.reconnect, "structured fields")
        assertEquals(listOf("Kestrel", "Heron", "Swift", "Plover"), fields.drones.map { it.callsign })
        assertTrue(fields.linkDownMs in 30_000L..36_000L, "link down ${fields.linkDownMs} ms")
        assertEquals(listOf(ExpiredCommand(DroneId(1), "Kestrel", CommandKind.HoldPosition)), fields.expired)
        for (d in fields.drones) {
            assertTrue(d.batteryChangePct <= 0.0, "${d.callsign} battery cannot rise in flight")
            assertEquals(d.batteryAfterPct, back.drone(d.droneId)!!.batteryPct.bestValue!!, 0.5, "after = what the drone reports now")
        }
        assertTrue(back.decisions.filter { it.reconnect != null }.all { it.id.startsWith("reconnect-") }, "only this card has fields")
    }

    @Test
    fun driftHasDistanceAndDirectionWhenGnssWasJammed() {
        val sim = ConsoleSimulation()
        sim.runUntil(5_000)
        sim.dispatch(ConsoleAction.SetGnssJammed(true))
        sim.dispatch(ConsoleAction.DropLink)
        val report =
            assertNotNull(
                sim
                    .runUntil(40_000)
                    .reports()
                    .single()
                    .reconnect,
            )
        val drifted = report.drones.filter { it.driftDirection != null }
        assertTrue(drifted.isNotEmpty(), "Dead-reckoning drift while jammed moves at least one drone off its estimate")
        assertTrue(drifted.all { it.driftM >= DroneReconnect.DRIFT_NONE_BELOW_M })
        assertTrue(report.drones.filter { it.driftDirection == null }.all { it.driftM < DroneReconnect.DRIFT_NONE_BELOW_M })
    }

    @Test
    fun noDriftDirectionWhenTheEstimateWasRight() {
        val sim = ConsoleSimulation()
        sim.runUntil(5_000)
        sim.dispatch(ConsoleAction.DropLink) // GNSS fine: the drones fly their routes exactly as dead-reckoned
        val report =
            assertNotNull(
                sim
                    .runUntil(40_000)
                    .reports()
                    .single()
                    .reconnect,
            )
        assertTrue(report.drones.all { it.driftDirection == null }, report.drones.toString())
    }

    @Test
    fun compassPointBoundaries() {
        assertEquals(CompassPoint.N, CompassPoint.of(0.0))
        assertEquals(CompassPoint.N, CompassPoint.of(22.4))
        assertEquals(CompassPoint.NE, CompassPoint.of(22.5))
        assertEquals(CompassPoint.E, CompassPoint.of(90.0))
        assertEquals(CompassPoint.S, CompassPoint.of(180.0))
        assertEquals(CompassPoint.NW, CompassPoint.of(337.4))
        assertEquals(CompassPoint.N, CompassPoint.of(337.5))
        assertEquals(CompassPoint.NW, CompassPoint.of(-45.0))
        assertEquals(CompassPoint.E, CompassPoint.of(450.0))
    }

    @Test
    fun dismissedReportIsNotRaisedAgain() {
        val sim = ConsoleSimulation()
        sim.runUntil(5_000)
        sim.dispatch(ConsoleAction.DropLink)
        val report = sim.runUntil(40_000).reports().single()
        sim.dispatch(ConsoleAction.ResolveDecision(report.id, DecisionChoice.Dismiss))
        assertTrue(sim.runUntil(60_000).reports().isEmpty())
    }

    @Test
    fun noReportWithoutADisconnection() {
        val sim = ConsoleSimulation()
        sim.dispatch(ConsoleAction.SetGnssJammed(true)) // degraded, but the link never drops
        sim.dispatch(ConsoleAction.SetExtraLatency(true)) // late, but continuous
        assertTrue(sim.runUntil(60_000).reports().isEmpty())
    }

    @Test
    fun noCommandsExpiredSaysSo() {
        val sim = ConsoleSimulation()
        sim.runUntil(5_000)
        sim.dispatch(ConsoleAction.DropLink)
        val report = sim.runUntil(40_000).reports().single()
        assertTrue(report.detail.endsWith("No commands expired."), report.detail)
    }
}
