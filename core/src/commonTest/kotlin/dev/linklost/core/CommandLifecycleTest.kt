package dev.linklost.core

import dev.linklost.core.command.CommandKind
import dev.linklost.core.command.CommandLifecycle
import dev.linklost.core.command.CommandStatus
import dev.linklost.core.command.CommandStatus.Acknowledged
import dev.linklost.core.command.CommandStatus.Cancelled
import dev.linklost.core.command.CommandStatus.Failed
import dev.linklost.core.command.CommandStatus.Queued
import dev.linklost.core.command.CommandStatus.Sent
import dev.linklost.core.command.CommandStatus.TimedOut
import dev.linklost.core.command.IllegalCommandTransition
import dev.linklost.core.model.DroneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CommandLifecycleTest {
    private val queued = CommandLifecycle.create("C1", DroneId(1), CommandKind.HoldPosition, nowMs = 1_000)
    private val sent = CommandLifecycle.markSent(queued, 1_100)

    @Test
    fun transitionTableIsExactlyTheLegalSet() {
        val expected =
            setOf(
                Queued to Sent,
                Queued to TimedOut,
                Queued to Cancelled,
                Sent to Acknowledged,
                Sent to Failed,
                Sent to TimedOut,
            )
        for (from in CommandStatus.entries) {
            for (to in CommandStatus.entries) {
                assertEquals((from to to) in expected, CommandLifecycle.canTransition(from, to), "$from -> $to")
            }
        }
    }

    @Test
    fun cannotShowSuccessBeforeSending() {
        assertFailsWith<IllegalCommandTransition> { CommandLifecycle.markAcknowledged(queued, 1_100) }
        assertFailsWith<IllegalCommandTransition> { CommandLifecycle.markFailed(queued, 1_100, "x") }
    }

    @Test
    fun terminalStatesAreFinal() {
        val acked = CommandLifecycle.markAcknowledged(sent, 1_500)
        val failed = CommandLifecycle.markFailed(sent, 1_500, "refused")
        val timedOut = CommandLifecycle.markTimedOut(sent, 9_100, "no ack")
        for (terminal in listOf(acked, failed, timedOut)) {
            assertTrue(terminal.status.isTerminal)
            assertFailsWith<IllegalCommandTransition> { CommandLifecycle.markAcknowledged(terminal, 20_000) }
            assertFailsWith<IllegalCommandTransition> { CommandLifecycle.markTimedOut(terminal, 20_000, "x") }
        }
    }

    @Test
    fun happyPathRecordsTimes() {
        assertEquals(1_100, sent.sentAtMs)
        val acked = CommandLifecycle.markAcknowledged(sent, 1_500)
        assertEquals(Acknowledged, acked.status)
        assertEquals(1_500, acked.resolvedAtMs)
    }

    @Test
    fun queuedExpiresAtExactlyTwentySeconds() {
        assertFalse(CommandLifecycle.isExpired(queued, 1_000 + 19_999))
        assertTrue(CommandLifecycle.isExpired(queued, 1_000 + 20_000))
        // A sent command is governed by the ack timeout instead.
        assertFalse(CommandLifecycle.isExpired(sent, 1_000 + 20_000))
    }

    @Test
    fun expiredCommandCannotBeSent() {
        assertFailsWith<IllegalStateException> { CommandLifecycle.markSent(queued, 21_000) }
    }

    @Test
    fun ackTimeoutBoundary() {
        assertFalse(CommandLifecycle.isAckOverdue(sent, 1_100 + 7_999))
        assertTrue(CommandLifecycle.isAckOverdue(sent, 1_100 + 8_000))
        assertFalse(CommandLifecycle.isAckOverdue(queued, 1_000_000))
    }

    @Test
    fun failedAndTimedOutCanBeRetriedAsNewCommands() {
        val failed = CommandLifecycle.markFailed(sent, 1_500, "refused")
        val retry = CommandLifecycle.retry(failed, "C2", 5_000)
        assertEquals(Queued, retry.status)
        assertEquals("C1", retry.retryOf)
        assertEquals(5_000 + CommandLifecycle.QUEUE_EXPIRY_MS, retry.expiresAtMs)
        assertEquals(Failed, failed.status, "the original stays terminal")

        val timedOut = CommandLifecycle.markTimedOut(queued, 21_000, "expired")
        assertEquals(Queued, CommandLifecycle.retry(timedOut, "C3", 22_000).status)
    }

    @Test
    fun liveOrSuccessfulCommandsCannotBeRetried() {
        for (c in listOf(queued, sent, CommandLifecycle.markAcknowledged(sent, 1_500))) {
            assertFalse(CommandLifecycle.canRetry(c))
            assertFailsWith<IllegalStateException> { CommandLifecycle.retry(c, "C9", 2_000) }
        }
    }

    @Test
    fun onlyAQueuedCommandCanBeCancelledAndCancelledIsFinal() {
        val cancelled = CommandLifecycle.markCancelled(queued, 1_500)
        assertEquals(Cancelled, cancelled.status)
        assertEquals(1_500L, cancelled.resolvedAtMs)
        assertTrue(cancelled.status.isTerminal)
        assertTrue(CommandLifecycle.canCancel(queued))
        val acked = CommandLifecycle.markAcknowledged(sent, 1_300)
        val failed = CommandLifecycle.markFailed(sent, 1_300, "refused")
        val timedOut = CommandLifecycle.markTimedOut(queued, 21_000, "expired")
        for (c in listOf(sent, acked, failed, timedOut, cancelled)) {
            assertFalse(CommandLifecycle.canCancel(c), "${c.status} cannot be cancelled")
            assertFailsWith<IllegalCommandTransition>("${c.status} -> Cancelled") { CommandLifecycle.markCancelled(c, 1_600) }
        }
        // A cancelled command can never be sent, acknowledged, failed, timed out or retried.
        assertFailsWith<IllegalCommandTransition> { CommandLifecycle.markSent(cancelled, 1_600) }
        assertFailsWith<IllegalCommandTransition> { CommandLifecycle.markAcknowledged(cancelled, 1_600) }
        assertFailsWith<IllegalCommandTransition> { CommandLifecycle.markFailed(cancelled, 1_600, "x") }
        assertFailsWith<IllegalCommandTransition> { CommandLifecycle.markTimedOut(cancelled, 1_600, "x") }
        assertFalse(CommandLifecycle.canRetry(cancelled))
    }
}
