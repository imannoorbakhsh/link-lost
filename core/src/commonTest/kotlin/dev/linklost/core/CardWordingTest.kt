package dev.linklost.core

import dev.linklost.core.command.CommandKind
import dev.linklost.core.command.CommandLifecycle
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.ConsoleSimulation
import dev.linklost.core.console.FaultEvent
import dev.linklost.core.console.FaultKind
import dev.linklost.core.console.FaultTarget
import dev.linklost.core.console.Severity
import dev.linklost.core.model.DroneId
import dev.linklost.core.sim.Scenario
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertTrue

/** The words on cards and commands quote the limits the sim really uses, so changing a constant changes the text. */
class CardWordingTest {
    private val expiry = "${CommandLifecycle.QUEUE_EXPIRY_MS / 1_000} s"
    private val ack = "${CommandLifecycle.ACK_TIMEOUT_MS / 1_000} s"
    private val reserve = "${Scenario.LOW_BATTERY_PCT.roundToInt()} %"

    @Test
    fun anExpiredCommandAndTheLinkCardQuoteTheQueueExpiry() {
        val sim = ConsoleSimulation()
        sim.advanceBy(3_000)
        sim.dispatch(ConsoleAction.DropLink)
        sim.tick()
        sim.dispatch(ConsoleAction.IssueCommand(DroneId(1), CommandKind.HoldPosition))
        sim.advanceBy(25_000)
        sim.dispatch(ConsoleAction.DropLink) // keep it down past the 30 s card
        val s = sim.advanceBy(7_000)
        val expired = s.commands.single { it.status == CommandStatus.TimedOut }
        assertTrue(expiry in expired.failureReason.orEmpty(), expired.failureReason)
        val link = s.decisions.first { it.severity == Severity.Critical }
        assertTrue("expire after $expiry" in link.detail, link.detail)
    }

    @Test
    fun anUnansweredCommandQuotesTheAckTimeout() {
        val sim = ConsoleSimulation()
        sim.advanceBy(3_000)
        sim.dispatch(ConsoleAction.InjectFault(FaultEvent(0, FaultTarget.Drone(DroneId(2)), FaultKind.DownlinkDown)))
        sim.tick()
        sim.dispatch(ConsoleAction.IssueCommand(DroneId(2), CommandKind.HoldPosition))
        val s = sim.advanceBy(10_000)
        val timedOut = s.commands.single { it.status == CommandStatus.TimedOut }
        assertTrue("within $ack" in timedOut.failureReason.orEmpty(), timedOut.failureReason)
    }

    @Test
    fun theBatteryCardAndRefusalQuoteTheReserve() {
        val sim = ConsoleSimulation()
        sim.advanceBy(3_000)
        val low = sim.snapshot.decisions.first { it.id.startsWith("battery-") }
        assertTrue("below $reserve reserve" in low.title, low.title)
        sim.dispatch(ConsoleAction.IssueCommand(low.droneId, CommandKind.ResumeRoute))
        val s = sim.advanceBy(3_000)
        val refused = s.commands.single { it.status == CommandStatus.Failed }
        assertTrue("$reserve reserve" in refused.failureReason.orEmpty(), refused.failureReason)
    }
}
