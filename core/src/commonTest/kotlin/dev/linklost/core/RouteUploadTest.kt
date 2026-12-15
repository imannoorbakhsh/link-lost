package dev.linklost.core

import dev.linklost.core.command.CommandKind
import dev.linklost.core.command.CommandLifecycle
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RouteUploadTest {
    private val kestrel = DroneId(1)
    private val newRoute = listOf(Vec2(1_000.0, 1_000.0), Vec2(1_600.0, 1_100.0), Vec2(1_300.0, 1_600.0))

    private fun ConsoleSimulation.runUntil(ms: Long): ConsoleSnapshot {
        while (snapshot.nowMs < ms) tick()
        return snapshot
    }

    @Test
    fun acknowledgedUploadReplacesTheRouteOnGroundAndDrone() {
        val sim = ConsoleSimulation()
        sim.runUntil(1_000)
        val before = sim.snapshot.drone(kestrel)!!.route
        sim.dispatch(ConsoleAction.UploadRoute(kestrel, newRoute))
        val sent = sim.tick()
        assertEquals(CommandStatus.Sent, sent.latestCommand(kestrel)!!.status)
        assertEquals(before, sent.drone(kestrel)!!.route, "ground keeps the old route until the ack")
        val acked = sim.runUntil(sent.nowMs + 1_000)
        assertEquals(CommandStatus.Acknowledged, acked.latestCommand(kestrel)!!.status)
        assertEquals(newRoute, acked.drone(kestrel)!!.route)
        assertEquals(newRoute, sim.currentWorld.drone(kestrel).route)
    }

    @Test
    fun routeOutsideTheGeofenceIsRefusedAndNothingChanges() {
        val sim = ConsoleSimulation()
        sim.runUntil(1_000)
        val before = sim.snapshot.drone(kestrel)!!.route
        sim.dispatch(ConsoleAction.UploadRoute(kestrel, listOf(Vec2(1_000.0, 1_000.0), Vec2(50.0, 50.0))))
        val after = sim.runUntil(2_500)
        val c = after.latestCommand(kestrel)!!
        assertEquals(CommandStatus.Failed, c.status)
        assertTrue(c.failureReason!!.contains("waypoint 2 is outside the geofence"))
        assertEquals(before, after.drone(kestrel)!!.route)
        assertTrue(after.decisions.any { it.id == "cmd-${c.id}" }, "failure raises a Retry card")
    }

    @Test
    fun withoutLinkTheUploadQueuesThenTimesOutAndNeverApplies() {
        val sim = ConsoleSimulation()
        sim.runUntil(1_000)
        val before = sim.snapshot.drone(kestrel)!!.route
        sim.dispatch(ConsoleAction.DropLink)
        sim.dispatch(ConsoleAction.UploadRoute(kestrel, newRoute))
        val created = sim.tick().latestCommand(kestrel)!!.createdAtMs
        assertEquals(CommandStatus.Queued, sim.runUntil(created + 19_900).latestCommand(kestrel)!!.status)
        assertEquals(CommandStatus.TimedOut, sim.runUntil(created + 20_000).latestCommand(kestrel)!!.status)
        val later = sim.runUntil(created + 35_000)
        assertTrue(later.link.up)
        assertEquals(before, later.drone(kestrel)!!.route)
        assertEquals(before, sim.currentWorld.drone(kestrel).route, "the expired upload never reached the drone")
    }

    @Test
    fun retryCarriesTheSameWaypoints() {
        val failed =
            CommandLifecycle.markFailed(
                CommandLifecycle.markSent(CommandLifecycle.create("C1", kestrel, CommandKind.UploadRoute, 0, route = newRoute), 100),
                200,
                "x",
            )
        assertEquals(newRoute, CommandLifecycle.retry(failed, "C2", 300).route)
    }

    @Test
    fun routePayloadOnlyGoesWithUploadRoute() {
        assertFailsWith<IllegalArgumentException> { CommandLifecycle.create("C1", kestrel, CommandKind.HoldPosition, 0, route = newRoute) }
        assertFailsWith<IllegalArgumentException> { CommandLifecycle.create("C1", kestrel, CommandKind.UploadRoute, 0) }
    }
}
