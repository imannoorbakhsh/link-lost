package dev.linklost.core

import dev.linklost.core.command.CommandKind
import dev.linklost.core.command.CommandLifecycle
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.console.ChaosDefaults
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleController
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.console.DecisionCard
import dev.linklost.core.console.DecisionChoice
import dev.linklost.core.console.DelayTickClock
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.epistemic.EpistemicKind
import dev.linklost.core.epistemic.kind
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.DroneMode
import dev.linklost.core.model.Vec2
import dev.linklost.core.model.formatMmSs
import dev.linklost.core.sim.CommandReply
import dev.linklost.core.sim.CommandUplink
import dev.linklost.core.sim.Scenario
import dev.linklost.core.sim.SimEngine
import dev.linklost.core.sim.World
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SimulationTest {
    private val kestrel = DroneId(1)
    private val plover = DroneId(4)

    private fun ConsoleSimulation.runUntil(ms: Long): ConsoleSnapshot {
        while (snapshot.nowMs < ms) tick()
        return snapshot
    }

    private fun ConsoleSnapshot.statusOf(id: String) = commands.first { it.id == id }.status

    @Test
    fun runsAtTenHertzWithFourDrones() {
        val sim = ConsoleSimulation()
        assertEquals(100, sim.tick().nowMs)
        assertEquals(4, sim.snapshot.drones.size)
    }

    @Test
    fun sameSeedAndInputsGiveIdenticalRuns() {
        fun run(seed: Long): ConsoleSnapshot {
            val sim = ConsoleSimulation(seed)
            sim.runUntil(5_000)
            sim.dispatch(ConsoleAction.SetGnssJammed(true))
            sim.dispatch(ConsoleAction.IssueCommand(kestrel, CommandKind.HoldPosition))
            return sim.runUntil(30_000)
        }
        assertEquals(run(11), run(11))
        assertNotEquals(run(11).drones.map { it.position }, run(12).drones.map { it.position })
    }

    @Test
    fun normalOperationIsVerified() {
        val s = ConsoleSimulation().runUntil(1_000)
        for (d in s.drones) {
            assertEquals(EpistemicKind.Verified, d.position.kind, d.callsign)
            assertEquals(EpistemicKind.Verified, d.batteryPct.kind, d.callsign)
        }
    }

    @Test
    fun linkDropTurnsTelemetryStaleThenAddsRecoveryCardAtThirtySeconds() {
        val sim = ConsoleSimulation()
        sim.runUntil(5_000)
        sim.dispatch(ConsoleAction.DropLink)
        val dropped = sim.tick()
        assertTrue(!dropped.link.up)
        val lastRx = dropped.drone(kestrel)!!.lastReceivedAtMs!!
        val lastMeasured = dropped.drone(kestrel)!!.batteryPct.lastSeenAtMs!!

        val stale = sim.runUntil(lastMeasured + 2_000)
        assertEquals(EpistemicKind.Stale, stale.drone(kestrel)!!.batteryPct.kind)
        assertEquals(EpistemicKind.Extrapolated, stale.drone(kestrel)!!.position.kind)

        val before = sim.runUntil(lastRx + 29_900)
        assertTrue(before.decisions.none { it.id.startsWith("link-") }, "no card before 30 s")
        val at = sim.runUntil(lastRx + 30_000)
        val cards = at.decisions.filter { it.id.startsWith("link-") }
        assertEquals(1, cards.size, "one card for the shared cause, not one per drone")
        val card = cards.single()
        assertEquals(4, card.droneIds.size)
        assertEquals("No link to 4 drones since T+${formatMmSs(lastRx)}", card.title)
        assertTrue(DecisionChoice.IssueAll(CommandKind.ReturnHome) in card.choices)
        assertTrue(DecisionChoice.IssueFor(kestrel, "Kestrel", CommandKind.HoldPosition) in card.choices)
    }

    @Test
    fun noLinkCardSurvivesOnceTheDronesReportAgain() {
        // A default 30 s drop: the 30 s card threshold is reached one tick before the link returns.
        val sim = ConsoleSimulation()
        sim.runUntil(5_000)
        sim.dispatch(ConsoleAction.DropLink)
        sim.tick()
        var raised = false
        while (!sim.snapshot.link.up) {
            val cards = sim.tick().decisions
            if (cards.any { it.id.startsWith("link-") }) raised = true
        }
        assertTrue(raised, "the card was raised while the link was down")
        val back = sim.runUntil(sim.snapshot.nowMs + 1_000)
        assertTrue(back.drones.all { it.position.kind == EpistemicKind.Verified }, "every drone reports again")
        assertTrue(back.decisions.none { it.id.startsWith("link-") }, "no 'No link' card while every drone reports")
    }

    @Test
    fun aDroneThatReportsAgainLeavesTheGroupedCard() {
        val sim = ConsoleSimulation()
        val card = groupedLinkCard(sim)
        sim.dispatch(ConsoleAction.ResetChaos)
        val back = sim.runUntil(sim.snapshot.nowMs + 1_000)
        assertTrue(back.link.up)
        assertTrue(back.decisions.none { it.id == card.id }, "all four reported, so the card closes")
    }

    private fun groupedLinkCard(sim: ConsoleSimulation): DecisionCard {
        sim.runUntil(5_000)
        sim.dispatch(ConsoleAction.DropLink)
        val lastRx = sim.tick().drone(kestrel)!!.lastReceivedAtMs!!
        sim.runUntil(lastRx + 25_000)
        sim.dispatch(ConsoleAction.DropLink) // keep the link down past the card, so commands stay queued
        return sim.runUntil(lastRx + 30_000).decisions.single { it.id.startsWith("link-") }
    }

    @Test
    fun perDroneActionRemovesOnlyThatDroneAndRetitlesTheCard() {
        val sim = ConsoleSimulation()
        val card = groupedLinkCard(sim)
        sim.dispatch(ConsoleAction.ResolveDecision(card.id, DecisionChoice.IssueFor(kestrel, "Kestrel", CommandKind.ReturnHome)))
        val after = sim.tick()
        val left = after.decisions.single { it.id == card.id }
        assertEquals(3, left.droneIds.size)
        assertTrue(kestrel !in left.droneIds)
        assertTrue(left.title.startsWith("No link to 3 drones"))
        assertTrue(left.choices.none { it is DecisionChoice.IssueFor && it.droneId == kestrel })
        assertEquals(CommandKind.ReturnHome, after.latestCommand(kestrel)!!.kind)
        assertEquals(CommandStatus.Queued, after.latestCommand(kestrel)!!.status, "link is still down")
    }

    @Test
    fun resolvingDroneByDroneEndsInASingleDroneCardThenCloses() {
        val sim = ConsoleSimulation()
        val card = groupedLinkCard(sim)
        for (n in 1..3) {
            sim.dispatch(ConsoleAction.ResolveDecision(card.id, DecisionChoice.IssueFor(DroneId(n), "x", CommandKind.HoldPosition)))
            sim.tick()
        }
        val last = sim.snapshot.decisions.single { it.id == card.id }
        assertEquals(listOf(plover), last.droneIds)
        assertEquals("Plover: no link since", last.title.substringBefore(" T+"))
        assertTrue(DecisionChoice.Issue(CommandKind.ReturnHome) in last.choices, "single drone: plain actions")
        sim.dispatch(ConsoleAction.ResolveDecision(card.id, DecisionChoice.Issue(CommandKind.ReturnHome)))
        val closed = sim.tick()
        assertTrue(closed.decisions.none { it.id == card.id })
        assertEquals(4, closed.commands.size)
    }

    @Test
    fun groupActionIssuesToEveryDroneAndClosesTheCard() {
        val sim = ConsoleSimulation()
        val card = groupedLinkCard(sim)
        sim.dispatch(ConsoleAction.ResolveDecision(card.id, DecisionChoice.IssueAll(CommandKind.HoldPosition)))
        val after = sim.tick()
        assertTrue(after.decisions.none { it.id == card.id })
        assertEquals((1..4).map { DroneId(it) }.toSet(), after.commands.map { it.droneId }.toSet())
        assertTrue(after.commands.all { it.kind == CommandKind.HoldPosition })
    }

    @Test
    fun aSecondOutageGetsItsOwnCard() {
        val sim = ConsoleSimulation()
        val first = groupedLinkCard(sim)
        sim.dispatch(ConsoleAction.ResolveDecision(first.id, DecisionChoice.Dismiss))
        sim.dispatch(ConsoleAction.ResetChaos)
        sim.runUntil(sim.snapshot.nowMs + 2_000) // link is back
        assertTrue(sim.snapshot.link.up)
        sim.dispatch(ConsoleAction.DropLink)
        sim.runUntil(sim.snapshot.nowMs + 25_000)
        sim.dispatch(ConsoleAction.DropLink) // keep it down past the 30 s card
        sim.runUntil(sim.snapshot.nowMs + 6_000)
        val second = sim.snapshot.decisions.filter { it.id.startsWith("link-") }
        assertEquals(1, second.size)
        assertNotEquals(first.id, second.single().id)
    }

    @Test
    fun linkReturnsAfterThirtySecondsAndTelemetryRecovers() {
        val sim = ConsoleSimulation()
        sim.runUntil(1_000)
        sim.dispatch(ConsoleAction.DropLink)
        sim.tick()
        val restored = sim.runUntil(1_100 + ChaosDefaults.LINK_DROP_MS + 1_000)
        assertTrue(restored.link.up)
        assertEquals(EpistemicKind.Verified, restored.drone(kestrel)!!.position.kind)
    }

    @Test
    fun telemetryIsLostAfterSixtySecondsWithoutData() {
        val sim = ConsoleSimulation()
        sim.runUntil(1_000)
        sim.dispatch(ConsoleAction.DropLink)
        val measured =
            sim
                .tick()
                .drone(kestrel)!!
                .batteryPct.lastSeenAtMs!!
        sim.runUntil(25_000)
        sim.dispatch(ConsoleAction.DropLink) // extend the outage
        sim.runUntil(50_000)
        sim.dispatch(ConsoleAction.DropLink)
        assertEquals(
            EpistemicKind.Stale,
            sim
                .runUntil(measured + 59_900)
                .drone(kestrel)!!
                .batteryPct.kind,
        )
        val lost = sim.runUntil(measured + 60_000).drone(kestrel)!!
        assertEquals(EpistemicKind.Lost, lost.batteryPct.kind)
        assertEquals(EpistemicKind.Lost, lost.position.kind)
    }

    @Test
    fun gnssJamExtrapolatesWithGrowingRingThatContainsTheTruth() {
        val sim = ConsoleSimulation(3)
        sim.runUntil(1_000)
        sim.dispatch(ConsoleAction.SetGnssJammed(true))
        var lastRadius = 0.0
        for (t in 6_000L..120_000L step 5_000) {
            val snap = sim.runUntil(t)
            for (truth in sim.currentWorld.drones) {
                val est = assertIs<Epistemic.Extrapolated<Vec2>>(snap.drone(truth.id)!!.position)
                // Operator's ring must contain the drone's real position (dead-reckoning drift < uncertainty growth).
                assertTrue(truth.position.distanceTo(est.value) <= est.uncertaintyM, "${truth.callsign} inside ring at $t")
            }
            val radius = assertIs<Epistemic.Extrapolated<Vec2>>(snap.drone(kestrel)!!.position).uncertaintyM
            assertTrue(radius > lastRadius, "radius grows")
            lastRadius = radius
        }
    }

    @Test
    fun commandIsNeverAcknowledgedBeforeTheReplyArrives() {
        val sim = ConsoleSimulation()
        sim.runUntil(1_000)
        sim.dispatch(ConsoleAction.IssueCommand(kestrel, CommandKind.HoldPosition))
        val sentAt = sim.tick()
        assertEquals(CommandStatus.Sent, sentAt.statusOf("C1"))
        val roundTrip = 2 * ChaosDefaults.BASE_LATENCY_MS
        sim.runUntil(sentAt.nowMs + roundTrip - 100)
        assertEquals(CommandStatus.Sent, sim.snapshot.statusOf("C1"))
        val acked = sim.runUntil(sentAt.nowMs + roundTrip)
        assertEquals(CommandStatus.Acknowledged, acked.statusOf("C1"))
        assertEquals(DroneMode.Hold, (sim.runUntil(acked.nowMs + 300).drone(kestrel)!!.mode as Epistemic.Verified).value)
    }

    @Test
    fun withoutLinkCommandStaysQueuedThenTimesOutAtTwentySecondsAndNeverFires() {
        val sim = ConsoleSimulation()
        sim.runUntil(1_000)
        sim.dispatch(ConsoleAction.DropLink)
        sim.dispatch(ConsoleAction.IssueCommand(kestrel, CommandKind.ReturnHome))
        val issuedAt =
            sim
                .tick()
                .commands
                .single()
                .createdAtMs
        assertEquals(CommandStatus.Queued, sim.runUntil(issuedAt + 19_900).statusOf("C1"))
        val expired = sim.runUntil(issuedAt + 20_000)
        assertEquals(CommandStatus.TimedOut, expired.statusOf("C1"))
        assertTrue(expired.decisions.any { it.id == "cmd-C1" })
        // Link returns at 30 s: the old command must not be sent or executed.
        val after = sim.runUntil(issuedAt + 35_000)
        assertTrue(after.link.up)
        assertEquals(CommandStatus.TimedOut, after.statusOf("C1"))
        assertEquals(DroneMode.Route, (after.drone(kestrel)!!.mode as Epistemic.Verified).value)
    }

    @Test
    fun queuedCommandIsSentWhenLinkReturnsBeforeExpiry() {
        val sim = ConsoleSimulation()
        sim.runUntil(1_000)
        sim.dispatch(ConsoleAction.DropLink)
        sim.dispatch(ConsoleAction.IssueCommand(kestrel, CommandKind.HoldPosition))
        sim.runUntil(10_000)
        assertEquals(CommandStatus.Queued, sim.snapshot.statusOf("C1"))
        sim.dispatch(ConsoleAction.ResetChaos)
        assertEquals(CommandStatus.Sent, sim.tick().statusOf("C1"))
        assertEquals(CommandStatus.Acknowledged, sim.runUntil(11_000).statusOf("C1"))
    }

    @Test
    fun sentCommandWithoutReplyTimesOutAfterAckTimeout() {
        val sim = ConsoleSimulation()
        sim.runUntil(1_000)
        sim.dispatch(ConsoleAction.IssueCommand(kestrel, CommandKind.HoldPosition))
        val sentAt = sim.tick().nowMs
        sim.dispatch(ConsoleAction.DropLink) // uplink is lost with the link
        sim.runUntil(sentAt + CommandLifecycle.ACK_TIMEOUT_MS - 100)
        assertEquals(CommandStatus.Sent, sim.snapshot.statusOf("C1"))
        assertEquals(CommandStatus.TimedOut, sim.runUntil(sentAt + CommandLifecycle.ACK_TIMEOUT_MS).statusOf("C1"))
    }

    @Test
    fun refusedCommandFailsAndCanBeRetriedFromItsCard() {
        val sim = ConsoleSimulation()
        sim.runUntil(1_000)
        sim.dispatch(ConsoleAction.IssueCommand(plover, CommandKind.ResumeRoute))
        val failed = sim.runUntil(2_000)
        val c1 = failed.commands.first { it.id == "C1" }
        assertEquals(CommandStatus.Failed, c1.status)
        assertTrue(c1.failureReason!!.contains("battery"))
        val card = failed.decisions.first { it.id == "cmd-C1" }
        sim.dispatch(ConsoleAction.ResolveDecision(card.id, DecisionChoice.Retry("C1")))
        val retried = sim.tick()
        assertEquals("C1", retried.commands.first { it.id == "C2" }.retryOf)
        assertTrue(retried.decisions.none { it.id == "cmd-C1" })
    }

    @Test
    fun lowBatteryCardIsRaisedOnceAndResolvingIssuesTheCommand() {
        val sim = ConsoleSimulation()
        val s = sim.runUntil(1_000)
        val card = s.decisions.single { it.id == "battery-4" }
        sim.dispatch(ConsoleAction.ResolveDecision(card.id, DecisionChoice.Issue(CommandKind.ReturnHome)))
        val after = sim.runUntil(2_000)
        assertTrue(after.decisions.none { it.id == "battery-4" }, "resolved and not re-raised")
        assertEquals(CommandKind.ReturnHome, after.latestCommand(plover)!!.kind)
        assertEquals(CommandStatus.Acknowledged, after.latestCommand(plover)!!.status)
    }

    @Test
    fun droneRefusesACommandThatArrivesAfterItsExpiry() {
        var w = Scenario.initialWorld(1)
        repeat(10) { w = SimEngine.step(w, listOf()) }
        val stale = CommandLifecycle.markSent(CommandLifecycle.create("C1", kestrel, CommandKind.ReturnHome, w.nowMs - 19_950), w.nowMs - 1)
        w = w.copy(ground = w.ground.copy(commands = listOf(stale)), inFlight = listOf(CommandUplink(w.nowMs + World.TICK_MS, stale)))
        repeat(5) { w = SimEngine.step(w, listOf()) }
        assertEquals(DroneMode.Route, w.drone(kestrel).mode, "expired command never executes")
        assertEquals(
            CommandStatus.Failed,
            w.ground.commands
                .single()
                .status,
        )
    }

    @Test
    fun lateReplyToATimedOutCommandIsIgnored() {
        var w = Scenario.initialWorld(1)
        repeat(10) { w = SimEngine.step(w, listOf()) }
        val sent = CommandLifecycle.markSent(CommandLifecycle.create("C1", kestrel, CommandKind.HoldPosition, 0), 100)
        val timedOut = CommandLifecycle.markTimedOut(sent, 900, "no ack")
        val lateAck = CommandReply(w.nowMs + 100, kestrel, "C1", true, null)
        w = w.copy(ground = w.ground.copy(commands = listOf(timedOut)), inFlight = listOf(lateAck))
        w = SimEngine.step(w, listOf())
        assertEquals(
            CommandStatus.TimedOut,
            w.ground.commands
                .single()
                .status,
        )
    }

    @Test
    fun resetChaosClearsEverything() {
        val sim = ConsoleSimulation()
        sim.dispatch(ConsoleAction.DropLink)
        sim.dispatch(ConsoleAction.SetGnssJammed(true))
        sim.dispatch(ConsoleAction.SetExtraLatency(true))
        val chaos = sim.tick()
        assertTrue(!chaos.link.up && chaos.gnss.jammed && chaos.latencyMs > ChaosDefaults.BASE_LATENCY_MS)
        sim.dispatch(ConsoleAction.ResetChaos)
        val calm = sim.tick()
        assertTrue(calm.link.up)
        assertTrue(!calm.gnss.jammed)
        assertNull(calm.link.downSinceMs)
        assertEquals(ChaosDefaults.BASE_LATENCY_MS, calm.latencyMs)
    }

    @Test
    fun extraLatencyMakesTelemetryStale() {
        val sim = ConsoleSimulation()
        sim.dispatch(ConsoleAction.SetExtraLatency(true))
        val s = sim.runUntil(10_000)
        assertEquals(EpistemicKind.Stale, s.drone(kestrel)!!.batteryPct.kind)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun controllerTicksOnTheInjectedClock() =
        runTest {
            val controller = ConsoleController(ConsoleSimulation(), DelayTickClock(timeSource = testScheduler.timeSource))
            val job = launch { controller.run() }
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(1_000, controller.state.value.nowMs)
            job.cancel()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun tickWorkDoesNotAccumulateAsDrift() =
        runTest {
            val clock = DelayTickClock(timeSource = testScheduler.timeSource)
            val start = testScheduler.currentTime
            repeat(50) {
                clock.awaitNextTick()
                delay(30) // 30 ms of work per tick
            }
            // Old pacing: 50 x (100 + 30) = 6500 ms. Deadline pacing: about 50 x 100 plus the final work.
            val elapsed = testScheduler.currentTime - start
            assertTrue(elapsed <= 5_030, "50 ticks took $elapsed ms of virtual time")
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aLongStallResetsInsteadOfBursting() =
        runTest {
            val clock = DelayTickClock(timeSource = testScheduler.timeSource)
            clock.awaitNextTick()
            delay(5_000) // e.g. the tab was in the background
            val before = testScheduler.currentTime
            clock.awaitNextTick() // catches up at once
            clock.awaitNextTick() // then paces normally: not a burst of 50 instant ticks
            assertTrue(testScheduler.currentTime - before >= 100, "after a stall the next tick waits a full interval")
        }
}
