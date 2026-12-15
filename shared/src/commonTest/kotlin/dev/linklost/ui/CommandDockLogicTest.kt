package dev.linklost.ui

import dev.linklost.core.command.Command
import dev.linklost.core.command.CommandKind
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.console.ConsoleAction
import dev.linklost.core.console.DecisionCard
import dev.linklost.core.console.DecisionChoice
import dev.linklost.core.console.Severity
import dev.linklost.core.model.DroneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommandDockLogicTest {
    private val kestrel = DroneId(1)
    private val heron = DroneId(2)
    private val base = ConsoleUiState(selected = kestrel, introDismissed = true)

    private fun cmd(
        drone: DroneId,
        kind: CommandKind,
        status: CommandStatus,
        id: String = "c-${drone.number}-$kind-$status",
    ) = Command(id, drone, kind, createdAtMs = 10_000, status = status, sentAtMs = 11_000, resolvedAtMs = 15_000)

    private val holdQueued = listOf(cmd(kestrel, CommandKind.HoldPosition, CommandStatus.Queued))

    // ---------- duplicates ----------

    @Test
    fun queuedOrSentCountsAsPendingFinishedDoesNot() {
        for (s in listOf(CommandStatus.Queued, CommandStatus.Sent)) {
            assertTrue(listOf(cmd(kestrel, CommandKind.HoldPosition, s)).isPending(kestrel, CommandKind.HoldPosition), "$s")
        }
        for (s in listOf(CommandStatus.Acknowledged, CommandStatus.TimedOut, CommandStatus.Failed)) {
            assertTrue(!listOf(cmd(kestrel, CommandKind.HoldPosition, s)).isPending(kestrel, CommandKind.HoldPosition), "$s")
        }
        assertTrue(!holdQueued.isPending(kestrel, CommandKind.ReturnHome), "a different kind is not a duplicate")
        assertTrue(!holdQueued.isPending(heron, CommandKind.HoldPosition), "another drone is not a duplicate")
    }

    @Test
    fun aDuplicateCannotBeStagedConfirmedOrSlid() {
        assertNull(base.reduce(UiIntent.Stage(CommandKind.HoldPosition), holdQueued).state.staged, "no staging a duplicate")
        val staged = base.copy(staged = StagedCommand(kestrel, CommandKind.HoldPosition))
        val confirmed = staged.reduce(UiIntent.ConfirmStaged, holdQueued)
        assertTrue(confirmed.actions.isEmpty(), "confirm sends nothing while the same command is pending")
        assertNull(confirmed.state.staged, "and the staged command is cleared")
        assertTrue(base.reduce(UiIntent.IssueNow(CommandKind.HoldPosition), holdQueued).actions.isEmpty(), "glove slide")
    }

    @Test
    fun aDifferentCommandStillGoesThrough() {
        val r = base.reduce(UiIntent.IssueNow(CommandKind.ReturnHome), holdQueued)
        assertEquals(listOf<ConsoleAction>(ConsoleAction.IssueCommand(kestrel, CommandKind.ReturnHome)), r.actions)
    }

    private val grouped =
        DecisionCard(
            id = "link-5000",
            droneId = kestrel,
            severity = Severity.Critical,
            title = "No link to 2 drones",
            detail = "",
            createdAtMs = 35_000,
            choices =
                listOf(
                    DecisionChoice.IssueAll(CommandKind.HoldPosition),
                    DecisionChoice.IssueFor(kestrel, "Kestrel", CommandKind.HoldPosition),
                    DecisionChoice.IssueFor(heron, "Heron", CommandKind.HoldPosition),
                ),
            droneIds = listOf(kestrel, heron),
        )

    @Test
    fun cardActionsSkipDronesThatAlreadyHaveTheCommand() {
        val one = base.reduce(UiIntent.Resolve(grouped, DecisionChoice.IssueFor(kestrel, "Kestrel", CommandKind.HoldPosition)), holdQueued)
        assertTrue(one.actions.isEmpty(), "per-drone duplicate blocked")
        val all = base.reduce(UiIntent.Resolve(grouped, DecisionChoice.IssueAll(CommandKind.HoldPosition)), holdQueued)
        assertEquals(
            listOf<ConsoleAction>(
                ConsoleAction.ResolveDecision(grouped.id, DecisionChoice.IssueFor(heron, "Heron", CommandKind.HoldPosition)),
            ),
            all.actions,
            "All: Hold goes only to the drone without one",
        )
        val none = base.reduce(UiIntent.Resolve(grouped, DecisionChoice.IssueAll(CommandKind.HoldPosition)), emptyList())
        assertEquals(
            listOf<ConsoleAction>(ConsoleAction.ResolveDecision(grouped.id, DecisionChoice.IssueAll(CommandKind.HoldPosition))),
            none.actions,
        )
    }

    @Test
    fun retryIsBlockedWhileTheSameCommandIsAlreadyPending() {
        val timedOut = cmd(kestrel, CommandKind.HoldPosition, CommandStatus.TimedOut, id = "old")
        val card = DecisionCard("cmd-old", kestrel, Severity.Warning, "Hold timed out", "", 30_000, listOf(DecisionChoice.Retry("old")))
        val blocked = base.reduce(UiIntent.Resolve(card, DecisionChoice.Retry("old")), listOf(timedOut) + holdQueued)
        assertTrue(blocked.actions.isEmpty())
        val allowed = base.reduce(UiIntent.Resolve(card, DecisionChoice.Retry("old")), listOf(timedOut))
        assertEquals(listOf<ConsoleAction>(ConsoleAction.ResolveDecision("cmd-old", DecisionChoice.Retry("old"))), allowed.actions)
    }

    @Test
    fun cancelGoesStraightToTheSim() {
        val r = base.reduce(UiIntent.CancelCommand("c-7"), holdQueued)
        assertEquals(listOf<ConsoleAction>(ConsoleAction.CancelCommand("c-7")), r.actions)
        assertEquals(base, r.state)
    }

    @Test
    fun aCancelledCommandIsNotPendingAndShowsWhenItWasCancelled() {
        val cancelled = cmd(kestrel, CommandKind.HoldPosition, CommandStatus.Cancelled)
        assertTrue(!listOf(cancelled).isPending(kestrel, CommandKind.HoldPosition), "a new Hold may be issued after a cancel")
        assertEquals("00:05 ago", commandDeadline(cancelled, 20_000))
    }

    // ---------- countdown ----------

    @Test
    fun deadlineSaysWhatMattersInEachState() {
        // Created at 10 s: a queued command expires at 30 s; sent at 11 s, its reply is due by 19 s.
        assertEquals("expires in 12 s", commandDeadline(cmd(kestrel, CommandKind.HoldPosition, CommandStatus.Queued), 18_000))
        assertEquals("expires in 1 s", commandDeadline(cmd(kestrel, CommandKind.HoldPosition, CommandStatus.Queued), 29_100))
        assertEquals("expires in 0 s", commandDeadline(cmd(kestrel, CommandKind.HoldPosition, CommandStatus.Queued), 31_000))
        assertEquals("3 s left for the reply", commandDeadline(cmd(kestrel, CommandKind.HoldPosition, CommandStatus.Sent), 16_000))
        assertEquals("00:05 ago", commandDeadline(cmd(kestrel, CommandKind.HoldPosition, CommandStatus.Acknowledged), 20_000))
        assertEquals("00:05 ago", commandDeadline(cmd(kestrel, CommandKind.HoldPosition, CommandStatus.TimedOut), 20_000))
    }
}
