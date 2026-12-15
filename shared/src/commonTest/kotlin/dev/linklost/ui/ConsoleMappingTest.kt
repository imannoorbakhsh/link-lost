package dev.linklost.ui

import dev.linklost.core.command.Command
import dev.linklost.core.command.CommandKind
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.console.ChaosDefaults
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.ConsoleSnapshot
import dev.linklost.core.console.DroneView
import dev.linklost.core.epistemic.Epistemic
import dev.linklost.core.epistemic.EpistemicKind
import dev.linklost.core.epistemic.kind
import dev.linklost.core.model.DroneId
import dev.linklost.core.model.DroneMode
import dev.linklost.core.model.Vec2
import dev.linklost.designsystem.Progress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Every figure the rails show comes from these functions, so each is checked against the snapshot it was read from. */
class ConsoleMappingTest {
    private val base: ConsoleSnapshot = ConsoleSimulation().advanceBy(5_000)

    private fun ConsoleSnapshot.edit(
        number: Int,
        change: (DroneView) -> DroneView,
    ) = copy(drones = drones.map { if (it.id.number == number) change(it) else it })

    private fun command(
        status: CommandStatus,
        sentAtMs: Long? = null,
        resolvedAtMs: Long? = null,
    ) = Command("C1", DroneId(1), CommandKind.HoldPosition, 10_000, status, sentAtMs, resolvedAtMs)

    // ---------- link ----------

    @Test
    fun linkSummaryNamesWhatIsDown() {
        val normal = ChaosDefaults.BASE_LATENCY_MS
        assertEquals(LinkSummary(LinkHealth.Up), linkSummary(base, normal))
        assertEquals(LinkSummary(LinkHealth.Slow), linkSummary(base.copy(latencyMs = normal + 1), normal))

        val deaf = base.edit(2) { it.copy(link = it.link.copy(uplinkUp = false)) }
        assertEquals(LinkSummary(LinkHealth.UplinkLost, 1), linkSummary(deaf, normal))

        val silent = base.edit(3) { it.copy(link = it.link.copy(downlinkUp = false), lastReceivedAtMs = base.nowMs - 4_000) }
        assertEquals(LinkSummary(LinkHealth.PartlyLost, 1, 4_000), linkSummary(silent, normal))
    }

    @Test
    fun linkSummaryDuringAFullOutageCountsEveryDrone() {
        val sim = ConsoleSimulation().apply { advanceBy(5_000) }
        sim.dispatch(ConsoleAction.DropLink)
        val s = sim.advanceBy(6_000)
        val summary = linkSummary(s, ChaosDefaults.BASE_LATENCY_MS)
        assertEquals(LinkHealth.AllLost, summary.health)
        assertEquals(4, summary.affected)
        assertEquals(s.drones.maxOf { s.nowMs - it.lastReceivedAtMs!! }, summary.forMs)
        assertTrue(s.drones.none { it.reachable })
    }

    // ---------- reasons ----------

    @Test
    fun positionReasonExplainsEveryTrustState() {
        val s = base.copy(gnss = base.gnss.copy(jammed = false))
        val d = s.drone(DroneId(1))!!
        val at = s.nowMs
        val estimated = Epistemic.Extrapolated(Vec2(1.0, 1.0), at, 20.0)
        val noFix = Epistemic.Verified(false, at)

        fun reason(
            view: DroneView,
            snapshot: ConsoleSnapshot = s,
        ) = positionReason(view, snapshot)
        val onRoute = d.copy(mode = Epistemic.Verified(DroneMode.Route, at), nextWaypoint = Epistemic.Verified(1, at))
        assertEquals("Kestrel · WP 2/${d.route.size}", reason(onRoute))
        assertEquals("Kestrel · Holding", reason(d.copy(mode = Epistemic.Verified(DroneMode.Hold, at))))
        assertEquals("Kestrel · last report may be old", reason(d.copy(position = Epistemic.Stale(Vec2.ZERO, at))))
        assertEquals("Kestrel · no GNSS", reason(d.copy(position = estimated, gnssFix = noFix)))
        assertEquals(
            "Kestrel · GNSS jammed",
            reason(d.copy(position = estimated, gnssFix = noFix), s.copy(gnss = s.gnss.copy(jammed = true))),
        )
        assertEquals("Kestrel · no link", reason(d.copy(position = estimated, gnssFix = Epistemic.Stale(true, at))))
        assertEquals("Kestrel · no link, no GNSS", reason(d.copy(position = estimated, gnssFix = Epistemic.Stale(false, at))))
        assertEquals("Kestrel · position unknown", reason(d.copy(position = Epistemic.Lost(Vec2.ZERO, at))))
    }

    // ---------- commands ----------

    @Test
    fun commandProgressCountsDownOnlyWhileSomethingIsRunning() {
        assertEquals(Progress("expires in", 20), commandProgress(command(CommandStatus.Queued), 10_000))
        assertEquals(Progress("expires in", 1), commandProgress(command(CommandStatus.Queued), 29_999))
        assertEquals(Progress("expires in", 0), commandProgress(command(CommandStatus.Queued), 30_500))
        assertEquals(Progress("reply due in", 8), commandProgress(command(CommandStatus.Sent, sentAtMs = 12_000), 12_000))
        assertEquals(Progress("drone confirmed"), commandProgress(command(CommandStatus.Acknowledged, 12_000, 13_000), 14_000))
        assertEquals(Progress("drone refused"), commandProgress(command(CommandStatus.Failed, 12_000, 13_000), 14_000))
        assertEquals(Progress("withdrawn before sending"), commandProgress(command(CommandStatus.Cancelled, null, 13_000), 14_000))
    }

    @Test
    fun aTimeoutSaysWhetherTheCommandWasEverSent() {
        // Never sent: nothing happened. Sent and unanswered: it may have. The two must never read the same.
        assertEquals(Progress("never sent"), commandProgress(command(CommandStatus.TimedOut, null, 30_000), 31_000))
        assertEquals(Progress("outcome unknown"), commandProgress(command(CommandStatus.TimedOut, 12_000, 20_000), 31_000))
    }

    @Test
    fun everyCommandKindHasItsOwnShortLabel() {
        assertEquals(CommandKind.entries.size, CommandKind.entries.distinctBy { it.shortLabel }.size)
    }

    // ---------- derived numbers ----------

    @Test
    fun groundSpeedIsOnlyAsTrustworthyAsThePosition() {
        val motion = Motion(Vec2(3.0, 4.0), 0)
        assertEquals(Epistemic.Verified(5.0, 9), groundSpeed(Epistemic.Verified(Vec2.ZERO, 9), motion))
        val estimated = groundSpeed(Epistemic.Extrapolated(Vec2.ZERO, 9, 40.0), motion)
        assertEquals(EpistemicKind.Extrapolated, estimated.kind)
    }

    private fun droneAt(p: Vec2) = base.drone(DroneId(1))!!.copy(position = Epistemic.Verified(p, base.nowMs))

    @Test
    fun returnPlanMeasuresFromTheBelievedPositionToHome() {
        val home = base.map.home
        val plan = returnPlan(droneAt(home + Vec2(300.0, 400.0)), base.map, Motion(Vec2(10.0, 0.0), 0))
        assertNotNull(plan)
        assertEquals(500.0, plan.distanceM, 1e-9)
        assertEquals(50, plan.seconds)
        assertEquals(false, plan.leavesGeofence)
    }

    @Test
    fun returnPlanLeavesOutTheTimeWhenTheDroneIsNotMoving() {
        val d = droneAt(base.map.home + Vec2(300.0, 400.0))
        assertNull(returnPlan(d, base.map, motion = null)?.seconds)
        assertNull(returnPlan(d, base.map, Motion(Vec2(STILL_M_PER_S / 2, 0.0), 0))?.seconds)
    }

    @Test
    fun returnPlanSaysWhenTheStraightLineLeavesTheGeofence() {
        // The fence has a notch on its upper left edge; a line home that starts outside always crosses it.
        val outside = Vec2(base.map.widthM, base.map.heightM)
        assertEquals(true, returnPlan(droneAt(outside), base.map, null)?.leavesGeofence)
    }

    @Test
    fun returnPlanNeedsSomePosition() {
        assertNull(returnPlan(base.drone(DroneId(1))!!.copy(position = Epistemic.Lost(null, null)), base.map, null))
    }

    @Test
    fun distancesSwitchToKilometresAtOneThousandMetres() {
        assertEquals("999" to "m", distanceParts(999.4))
        assertEquals("1.0" to "km", distanceParts(1_000.0))
        assertEquals("2.6" to "km", distanceParts(2_612.0))
    }

    // ---------- situation ----------

    @Test
    fun situationHeadlineCountsEveryState() {
        assertEquals("Everything is current", situationHeadline(base.drones))
        val mixed =
            base
                .edit(2) { it.copy(position = Epistemic.Extrapolated(Vec2.ZERO, 0, 9.0)) }
                .edit(3) { it.copy(position = Epistemic.Stale(Vec2.ZERO, 0)) }
                .edit(4) { it.copy(position = Epistemic.Lost(null, null)) }
        assertEquals("1 current · 1 stale · 1 estimated · 1 lost", situationHeadline(mixed.drones))
    }

    @Test
    fun oldestReportIsTheWorstAgeAndUnknownIfAnyDroneNeverReported() {
        val old = base.edit(2) { it.copy(position = Epistemic.Stale(Vec2.ZERO, base.nowMs - 3_000)) }
        assertEquals(3_000, oldestReportMs(old))
        assertNull(oldestReportMs(base.edit(2) { it.copy(position = Epistemic.Lost(null, null)) }))
    }
}
