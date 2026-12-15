package dev.linklost.core

import dev.linklost.core.command.Command
import dev.linklost.core.command.CommandKind
import dev.linklost.core.command.CommandLifecycle
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.epistemic.bestValue
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.DroneMode
import dev.linklost.core.sim.CancelNotice
import dev.linklost.core.sim.CommandUplink
import dev.linklost.core.sim.Scenario
import dev.linklost.core.sim.SimEngine
import dev.linklost.core.sim.World
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CommandCancelTest {
    private val kestrel = DroneId(1)

    private fun ConsoleSimulation.runUntil(ms: Long): ConsoleSnapshot {
        while (snapshot.nowMs < ms) tick()
        return snapshot
    }

    private fun ConsoleSnapshot.hold(): Command = commands.single { it.droneId == kestrel && it.kind == CommandKind.HoldPosition }

    /**
     * Link dropped at 5 s; it returns about 30 s later. Hold is queued at [issueAtMs]: late in the outage (the default),
     * so it is still queued when the link returns, or early, so it expires first.
     */
    private fun queuedDuringOutage(issueAtMs: Long = 30_000): ConsoleSimulation =
        ConsoleSimulation().apply {
            runUntil(5_000)
            dispatch(ConsoleAction.DropLink)
            runUntil(issueAtMs)
            dispatch(ConsoleAction.IssueCommand(kestrel, CommandKind.HoldPosition))
            tick()
        }

    @Test
    fun aQueuedCommandIsCancelledAndNeverSentWhenTheLinkReturns() {
        val sim = queuedDuringOutage()
        assertEquals(CommandStatus.Queued, sim.snapshot.hold().status)
        sim.dispatch(ConsoleAction.CancelCommand(sim.snapshot.hold().id))
        val cancelled = sim.tick().hold()
        assertEquals(CommandStatus.Cancelled, cancelled.status)
        assertEquals(CommandLifecycle.CANCELLED_REASON, cancelled.failureReason)
        // After the link is back, the command is still cancelled, was never sent, and the drone never held.
        val later = sim.runUntil(45_000)
        assertEquals(CommandStatus.Cancelled, later.hold().status)
        assertEquals(null, later.hold().sentAtMs)
        assertEquals(DroneMode.Route, later.drone(kestrel)!!.mode.bestValue, "the drone never held")
    }

    @Test
    fun cancelOnTheSameTickTheLinkReturnsWins() {
        val sim = queuedDuringOutage()
        val restoresAt = sim.snapshot.link.restoresAtMs!!
        sim.runUntil(restoresAt - ConsoleSimulation.TICK_MS)
        assertTrue(!sim.snapshot.link.up)
        // Applied on the very tick the link comes back: actions run before the ground station sends.
        sim.dispatch(ConsoleAction.CancelCommand(sim.snapshot.hold().id))
        val back = sim.tick()
        assertTrue(back.link.up, "the link returned on this tick")
        assertEquals(CommandStatus.Cancelled, back.hold().status)
        assertEquals(CommandStatus.Cancelled, sim.runUntil(back.nowMs + 5_000).hold().status)
    }

    @Test
    fun cancelOneTickTooLateIsIgnoredAndTheCommandIsDelivered() {
        val sim = queuedDuringOutage()
        sim.runUntil(sim.snapshot.link.restoresAtMs!!)
        assertEquals(CommandStatus.Sent, sim.snapshot.hold().status, "sent on the tick the link came back")
        sim.dispatch(ConsoleAction.CancelCommand(sim.snapshot.hold().id))
        assertEquals(CommandStatus.Sent, sim.tick().hold().status, "a sent command cannot be called back")
        assertEquals(CommandStatus.Acknowledged, sim.runUntil(sim.snapshot.nowMs + 2_000).hold().status)
    }

    @Test
    fun cancellingAFinishedCommandOrAnUnknownIdChangesNothing() {
        val sim = ConsoleSimulation()
        sim.runUntil(2_000)
        sim.dispatch(ConsoleAction.IssueCommand(kestrel, CommandKind.HoldPosition))
        val acked = sim.runUntil(4_000)
        assertEquals(CommandStatus.Acknowledged, acked.hold().status)
        sim.dispatch(ConsoleAction.CancelCommand(acked.hold().id))
        sim.dispatch(ConsoleAction.CancelCommand("no-such-command"))
        val after = sim.tick()
        assertEquals(acked.hold(), after.hold(), "unchanged")
        assertEquals(acked.commands.size, after.commands.size)
    }

    @Test
    fun aTimedOutCommandCannotBeCancelled() {
        val sim = queuedDuringOutage(issueAtMs = 6_000)
        val timedOut = sim.runUntil(27_000).hold()
        assertEquals(CommandStatus.TimedOut, timedOut.status)
        sim.dispatch(ConsoleAction.CancelCommand(timedOut.id))
        assertEquals(CommandStatus.TimedOut, sim.tick().hold().status)
    }

    @Test
    fun theDroneRefusesACancelledCommandThatArrivesAnyway() {
        // Ground sends Hold; a cancel notice for it reaches the drone first (as if the ground had withdrawn it).
        var w: World = Scenario.initialWorld(ConsoleSimulation.DEFAULT_SEED)
        w = SimEngine.step(w, listOf(ConsoleAction.IssueCommand(kestrel, CommandKind.HoldPosition)))
        val uplink = w.inFlight.filterIsInstance<CommandUplink>().single()
        w = w.copy(inFlight = w.inFlight + CancelNotice(w.nowMs, kestrel, uplink.command.id))
        repeat(10) { w = SimEngine.step(w, emptyList()) }
        val command = w.ground.commands.single()
        assertEquals(CommandStatus.Failed, command.status, "refused by the drone, not executed")
        assertTrue(command.failureReason!!.contains("Cancelled"), command.failureReason)
        assertEquals(DroneMode.Route, w.drone(kestrel).mode, "the drone did not hold")
    }

    @Test
    fun aCopyCarryingTheCancelledStatusIsRefused() {
        var w: World = Scenario.initialWorld(ConsoleSimulation.DEFAULT_SEED)
        w = SimEngine.step(w, emptyList())
        val ghost = CommandLifecycle.markCancelled(CommandLifecycle.create("ghost", kestrel, CommandKind.ReturnHome, w.nowMs), w.nowMs)
        w = w.copy(inFlight = w.inFlight + CommandUplink(w.nowMs, ghost))
        repeat(5) { w = SimEngine.step(w, emptyList()) }
        assertEquals(DroneMode.Route, w.drone(kestrel).mode, "a cancelled copy never executes")
    }
}
